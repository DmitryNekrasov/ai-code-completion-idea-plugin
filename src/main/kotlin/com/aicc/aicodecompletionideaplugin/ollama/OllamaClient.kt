package com.aicc.aicodecompletionideaplugin.ollama

import com.aicc.aicodecompletionideaplugin.completion.BackendException
import com.aicc.aicodecompletionideaplugin.completion.CompletionBackend
import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import com.aicc.aicodecompletionideaplugin.completion.Generation
import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection.HTTP_BAD_REQUEST
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_OK
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.HttpTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration

private val LOG = logger<OllamaClient>()

/**
 * Streams fill-in-the-middle completions from `/api/generate`.
 *
 * @param responseTimeout how long to wait for the response headers, which Ollama sends together with the first token,
 *   so it covers loading the model and evaluating the prompt.
 * @param generationTimeout the deadline for the whole request.
 */
@Service(Service.Level.APP)
class OllamaClient internal constructor(
    private val scope: CoroutineScope,
    private val responseTimeout: Duration,
    private val generationTimeout: Duration,
) : CompletionBackend, Disposable {
    constructor(scope: CoroutineScope) : this(scope, responseTimeout = 10.seconds, generationTimeout = 15.seconds)

    private val http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(CONNECT_TIMEOUT.toJavaDuration())
        .build()

    /**
     * Only successful lookups are cached, and only for a while, so a server that was down at the first request, or a
     * model that was pulled again, is asked again.
     */
    private val models = ConcurrentHashMap<ModelEndpoint, Pair<ModelInfo, TimeMark>>()

    /** When each model last answered, to guess whether Ollama still keeps it loaded. */
    private val lastAnswers = ConcurrentHashMap<ModelEndpoint, TimeMark>()
    private val loading: MutableSet<ModelEndpoint> = ConcurrentHashMap.newKeySet()

    /**
     * Ollama stops loading a model as soon as the request that asked for it goes away, and typing cancels requests
     * faster than a model loads on a slow machine. So the model is loaded by a request of its own that typing doesn't
     * cancel, unless it answered recently: Ollama keeps a model loaded for 5 minutes after its last request by default.
     */
    override fun warmUp(endpoint: ModelEndpoint) {
        if (lastAnswers[endpoint]?.let { it.elapsedNow() < LOADED_FOR } == true || !loading.add(endpoint)) return
        scope.launch {
            try {
                val request = post(endpoint, "/api/generate", OllamaProtocol.modelRequest(endpoint.model), LOAD_TIMEOUT)
                val response = interruptible { http.send(request, BodyHandlers.discarding()) }
                if (response.statusCode() == HTTP_OK) lastAnswers[endpoint] = TimeSource.Monotonic.markNow()
            } catch (e: IOException) {
                LOG.debug("Could not load ${endpoint.model} at ${endpoint.serverUrl}", e)
            } catch (e: BackendException) {
                LOG.debug("Could not load ${endpoint.model} at ${endpoint.serverUrl}", e)
            } catch (e: IllegalArgumentException) {
                LOG.debug("Could not load ${endpoint.model} at ${endpoint.serverUrl}", e)
            } finally {
                loading.remove(endpoint)
            }
        }
    }

    override suspend fun generate(
        endpoint: ModelEndpoint,
        context: CompletionContext,
        isEnough: (CharSequence) -> Boolean,
    ): Generation = withTimeoutOrNull(generationTimeout) {
        try {
            val info = modelInfo(endpoint)
            val body = OllamaProtocol.generateRequest(endpoint.model, context, info)
            val generation = interruptible { stream(post(endpoint, "/api/generate", body), endpoint, isEnough) }
            lastAnswers[endpoint] = TimeSource.Monotonic.markNow()
            generation.copy(text = OllamaProtocol.completionAtCaret(generation.text, context, info))
        } catch (e: IOException) {
            LOG.debug("Generation with ${endpoint.model} at ${endpoint.serverUrl} failed", e)
            val failure = e.toFailure(endpoint)
            if (failure == ServerStatus.Timeout) lastAnswers.remove(endpoint)
            throw BackendException(failure, e)
        } catch (e: IllegalArgumentException) {
            // The JDK client checks the port of the URL only when it sends the request.
            throw BackendException(ServerStatus.InvalidUrl(endpoint.serverUrl), e)
        }
    } ?: run {
        // Ollama may have unloaded the model since its last answer, so the next warm-up loads it again.
        lastAnswers.remove(endpoint)
        throw BackendException(ServerStatus.Timeout)
    }

    private fun stream(request: HttpRequest, endpoint: ModelEndpoint, isEnough: (CharSequence) -> Boolean): Generation {
        val response = sendForStream(request)
        // Closing the body before the end aborts the exchange, which makes Ollama stop generating.
        response.body().bufferedReader().use { reader ->
            if (response.statusCode() != HTTP_OK) {
                throw BackendException(failureOf(response.statusCode(), reader.readText(), endpoint))
            }
            val text = StringBuilder()
            for (line in reader.lineSequence()) {
                if (line.isBlank()) continue
                val chunk = OllamaProtocol.parseChunk(line)
                chunk.error?.let { throw BackendException(ServerStatus.Error(it)) }
                text.append(chunk.response)
                if (chunk.done) return Generation(text.toString(), chunk.doneReason)
                if (isEnough(text)) return Generation(text.toString(), doneReason = null)
            }
        }
        throw UnexpectedResponseException("The response ended before the generation was done")
    }

    /**
     * Unlike [HttpClient.send], never loses a response whose headers arrive together with the interrupt: its body
     * would stay open and Ollama would keep generating for nobody.
     */
    private fun sendForStream(request: HttpRequest): HttpResponse<InputStream> {
        val response = http.sendAsync(request, BodyHandlers.ofInputStream())
        try {
            return response.get()
        } catch (e: InterruptedException) {
            response.cancel(true)
            response.thenAccept { it.body().close() }
            throw e
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: e.cause as? IllegalArgumentException ?: IOException(e.cause)
        }
    }

    /**
     * Fails only when the server can't be reached, because the generation would then wait for another connection that
     * fails the same way, such as for the connect timeout of a host that doesn't answer.
     */
    private suspend fun modelInfo(endpoint: ModelEndpoint): ModelInfo {
        models[endpoint]?.takeIf { (_, fetched) -> fetched.elapsedNow() < MODEL_INFO_FOR }?.let { return it.first }
        val info = try {
            interruptible {
                val request = post(endpoint, "/api/show", OllamaProtocol.modelRequest(endpoint.model))
                val response = http.send(request, BodyHandlers.ofString())
                if (response.statusCode() == HTTP_OK) OllamaProtocol.parseModel(response.body()) else null
            }
        } catch (e: IOException) {
            if (e.toFailure(endpoint) is ServerStatus.Unreachable) throw e
            LOG.debug("Could not read the parameters of ${endpoint.model}", e)
            null
        }
        return info?.also { models[endpoint] = it to TimeSource.Monotonic.markNow() } ?: ModelInfo.UNKNOWN
    }

    private fun post(
        endpoint: ModelEndpoint,
        path: String,
        body: String,
        timeout: Duration = responseTimeout,
    ): HttpRequest =
        try {
            HttpRequest.newBuilder(URI.create(endpoint.serverUrl.trimEnd('/') + path))
                .timeout(timeout.toJavaDuration())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        } catch (e: IllegalArgumentException) {
            throw BackendException(ServerStatus.InvalidUrl(endpoint.serverUrl), e)
        }

    private fun failureOf(statusCode: Int, body: String, endpoint: ModelEndpoint): ServerStatus.Failure {
        val error = OllamaProtocol.parseError(body)
        return when {
            // Like `model 'codellama:7b-code' not found`; another server behind the URL can answer 404 as well.
            statusCode == HTTP_NOT_FOUND && error.orEmpty().startsWith("model ") && "not found" in error.orEmpty() ->
                ServerStatus.ModelNotFound(endpoint.model)
            statusCode == HTTP_BAD_REQUEST && error.orEmpty().contains("does not support insert") ->
                ServerStatus.ModelLacksFim(endpoint.model)
            error != null -> ServerStatus.Error(error)
            else -> ServerStatus.HttpError(statusCode)
        }
    }

    private fun IOException.toFailure(endpoint: ModelEndpoint): ServerStatus.Failure = when (this) {
        is ConnectException, is HttpConnectTimeoutException -> ServerStatus.Unreachable(endpoint.serverUrl)
        is HttpTimeoutException -> ServerStatus.Timeout
        is UnexpectedResponseException -> ServerStatus.UnexpectedResponse
        else -> ServerStatus.ConnectionFailed(message ?: javaClass.simpleName)
    }

    override fun dispose() {
        http.shutdownNow()
    }

    private companion object {
        /** A refused connection fails at once, so this only bounds a host that doesn't answer, like a remote one. */
        val CONNECT_TIMEOUT = 5.seconds

        /** Loading a model from a slow disk can take minutes. */
        val LOAD_TIMEOUT = 5.minutes

        /** A little less than the default `keep_alive` of Ollama. */
        val LOADED_FOR = 4.minutes
        val MODEL_INFO_FOR = 1.minutes
    }
}

/**
 * Runs blocking HTTP calls so that cancelling the coroutine interrupts the thread, which aborts the exchange.
 * `CompletableFuture.await()` would only cancel the future with `cancel(false)` and leave Ollama generating.
 */
private suspend fun <T> interruptible(block: () -> T): T = runInterruptible(Dispatchers.IO) {
    try {
        block()
    } catch (e: IOException) {
        // An interrupted read of the response body surfaces as a plain IOException.
        if (Thread.currentThread().isInterrupted) throw InterruptedException().apply { initCause(e) }
        throw e
    }
}
