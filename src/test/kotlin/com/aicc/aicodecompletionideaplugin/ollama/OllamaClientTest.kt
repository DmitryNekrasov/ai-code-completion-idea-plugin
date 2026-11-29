package com.aicc.aicodecompletionideaplugin.ollama

import com.aicc.aicodecompletionideaplugin.completion.BackendException
import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import com.aicc.aicodecompletionideaplugin.completion.Generation
import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.aicc.aicodecompletionideaplugin.ollama.FakeOllamaServer.Companion.chunk
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class OllamaClientTest {
    private val server = FakeOllamaServer()
    private val clients = mutableListOf<OllamaClient>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val endpoint = ModelEndpoint(server.url, "codellama:7b-code")
    private val context = CompletionContext(prefix = "fun sum(a: Int, b: Int) =", suffix = "\n")

    private fun client(responseTimeout: Duration = 5.seconds, generationTimeout: Duration = 30.seconds) =
        OllamaClient(scope, responseTimeout, generationTimeout).also { clients += it }

    private suspend fun OllamaClient.generate(isEnough: (CharSequence) -> Boolean = { false }) =
        generate(endpoint, context, isEnough)

    private suspend fun failureOf(client: OllamaClient = client()): ServerStatus.Failure =
        assertFailsWith<BackendException> { client.generate() }.failure

    @AfterTest
    fun tearDown() {
        scope.cancel()
        clients.forEach { it.dispose() }
        server.close()
    }

    @Test
    fun `sends the model stop parameters with the request`() = runBlocking {
        server.handle("/api/show") { it.respond(200, """{"parameters": "stop  \"<|endoftext|>\""}""") }
        server.handle("/api/generate") { it.streamLines(chunk(" a + b", done = true, doneReason = "stop")) }

        client().generate()

        val request = Json.parseToJsonElement(server.bodiesOf("/api/generate").single()).jsonObject
        val stops = request.getValue("options").jsonObject.getValue("stop").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf(" <EOT>", "<|endoftext|>", "<EOT>", "\n\n"), stops)
        assertEquals(listOf("""{"model":"codellama:7b-code"}"""), server.bodiesOf("/api/show"))
    }

    @Test
    fun `asks codellama for the suffix first`() = runBlocking {
        server.handle("/api/show") { it.respond(200, CODE_LLAMA) }
        server.handle("/api/generate") { it.streamLines(chunk(" a + b", done = true, doneReason = "stop")) }

        assertEquals(Generation(" a + b", "stop"), client().generate())

        val request = Json.parseToJsonElement(server.bodiesOf("/api/generate").single()).jsonObject
        assertEquals("<PRE> <SUF>\n <MID> fun sum(a: Int, b: Int) =", request.getValue("prompt").jsonPrimitive.content)
        assertEquals("true", request.getValue("raw").jsonPrimitive.content)
    }

    @Test
    fun `leaves the whitespace before the caret out of the codellama prompt and out of the completion`() = runBlocking {
        server.handle("/api/show") { it.respond(200, CODE_LLAMA) }
        server.handle("/api/generate") { it.streamLines(chunk(" a + b", done = true, doneReason = "stop")) }
        val afterSpace = CompletionContext(prefix = "fun sum(a: Int, b: Int) = ", suffix = "\n")

        assertEquals(Generation("a + b", "stop"), client().generate(endpoint, afterSpace) { false })

        val request = Json.parseToJsonElement(server.bodiesOf("/api/generate").single()).jsonObject
        assertEquals("<PRE> <SUF>\n <MID> fun sum(a: Int, b: Int) =", request.getValue("prompt").jsonPrimitive.content)
    }

    @Test
    fun `asks for the model parameters once per endpoint`() = runBlocking {
        server.handle("/api/show") { it.respond(200, """{"parameters": ""}""") }
        server.handle("/api/generate") { it.streamLines(chunk("a", done = true, doneReason = "stop")) }
        val client = client()

        client.generate()
        client.generate()

        assertEquals(1, server.bodiesOf("/api/show").size)
    }

    @Test
    fun `generates without model stops when the parameters are unavailable`() = runBlocking {
        server.handle("/api/show") { it.respond(500, """{"error": "boom"}""") }
        server.handle("/api/generate") { it.streamLines(chunk("a", done = true, doneReason = "stop")) }

        assertEquals(Generation("a", "stop"), client().generate())
    }

    @Test
    fun `generates without model stops when the parameters are not text`() = runBlocking {
        server.handle("/api/show") { it.respond(200, """{"parameters": {"stop": ["</s>"]}}""") }
        server.handle("/api/generate") { it.streamLines(chunk("a", done = true, doneReason = "stop")) }

        assertEquals(Generation("a", "stop"), client().generate())
    }

    @Test
    fun `joins the streamed tokens and keeps the done reason`() = runBlocking {
        server.handle("/api/generate") {
            it.streamLines(chunk(" a"), "", chunk(" +"), chunk(" b"), chunk("", done = true, doneReason = "length"))
        }

        assertEquals(Generation(" a + b", "length"), client().generate())
    }

    @Test
    fun `stops reading once the caller has enough and closes the connection`() = runBlocking {
        server.handle("/api/generate") { it.streamForever() }

        val generation = client().generate { it.length >= 3 }

        assertEquals(Generation("xxx", doneReason = null), generation)
        assertTrue(server.disconnected.await(2, TimeUnit.SECONDS), "the server should see the client disconnect")
    }

    @Test
    fun `cancelling the coroutine aborts the request`() = runBlocking {
        server.handle("/api/generate") { it.streamForever() }
        val client = client()
        val generation = launch(Dispatchers.Default) { client.generate() }
        assertTrue(server.streaming.await(2, TimeUnit.SECONDS))

        val cancellation = measureTime { generation.cancelAndJoin() }

        assertTrue(cancellation < 1.seconds, "cancellation took $cancellation")
        assertTrue(server.disconnected.await(2, TimeUnit.SECONDS), "the server should see the client disconnect")
    }

    @Test
    fun `cancelling the coroutine before the response starts aborts the request`() = runBlocking {
        val requested = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        server.handle("/api/generate") {
            requested.countDown()
            // Like Ollama, which sends the headers only with the first token, after it has evaluated the prompt.
            cancelled.await(5, TimeUnit.SECONDS)
            it.streamForever()
        }
        val client = client()
        val generation = launch(Dispatchers.Default) { client.generate() }
        assertTrue(requested.await(2, TimeUnit.SECONDS))

        val cancellation = measureTime { generation.cancelAndJoin() }
        cancelled.countDown()

        assertTrue(cancellation < 1.seconds, "cancellation took $cancellation")
        assertTrue(server.disconnected.await(2, TimeUnit.SECONDS), "the server should see the client disconnect")
    }

    @Test
    fun `gives up on a generation that does not finish in time`() = runBlocking {
        server.handle("/api/generate") { it.streamForever() }

        assertEquals(ServerStatus.Timeout, failureOf(client(generationTimeout = 300.milliseconds)))
        assertTrue(server.disconnected.await(2, TimeUnit.SECONDS), "the server should see the client disconnect")
    }

    @Test
    fun `gives up when the response does not start in time`() = runBlocking {
        server.handle("/api/generate") { Thread.sleep(5_000) }

        assertEquals(ServerStatus.Timeout, failureOf(client(responseTimeout = 300.milliseconds)))
    }

    @Test
    fun `reports a missing model`() = runBlocking {
        server.handle("/api/generate") { it.respond(404, """{"error":"model 'codellama:7b-code' not found"}""") }

        assertEquals(ServerStatus.ModelNotFound("codellama:7b-code"), failureOf())
    }

    @Test
    fun `reports a 404 of another server behind the URL by its message`() = runBlocking {
        server.handle("/api/generate") { it.respond(404, """{"error":"route not found"}""") }

        assertEquals(ServerStatus.Error("route not found"), failureOf())
    }

    @Test
    fun `warming up loads the model with a request that a cancelled generation does not cancel`() = runBlocking {
        val loaded = CountDownLatch(1)
        server.handleBodies("/api/generate") { exchange, body ->
            if ("prompt" in body) {
                exchange.streamForever()
            } else {
                Thread.sleep(500)
                exchange.respond(200, chunk("", done = true, doneReason = "load"))
                loaded.countDown()
            }
        }
        val client = client()

        client.warmUp(endpoint)
        val generation = launch(Dispatchers.Default) { client.generate() }
        assertTrue(server.streaming.await(2, TimeUnit.SECONDS))
        generation.cancelAndJoin()

        assertTrue(loaded.await(2, TimeUnit.SECONDS), "the model should finish loading")
        assertEquals(listOf("""{"model":"codellama:7b-code"}"""), server.bodiesOf("/api/generate").filter { "prompt" !in it })
    }

    @Test
    fun `warming up starts one load at a time`() = runBlocking {
        val loaded = CountDownLatch(1)
        server.handle("/api/generate") {
            Thread.sleep(300)
            it.respond(200, chunk("", done = true, doneReason = "load"))
            loaded.countDown()
        }
        val client = client()

        repeat(5) { client.warmUp(endpoint) }

        assertTrue(loaded.await(2, TimeUnit.SECONDS))
        assertEquals(1, server.bodiesOf("/api/generate").size)
    }

    @Test
    fun `warming up skips a model that has just answered`() = runBlocking {
        server.handle("/api/generate") { it.streamLines(chunk(" a + b", done = true, doneReason = "stop")) }
        val client = client()
        client.generate()

        client.warmUp(endpoint)
        Thread.sleep(300)

        assertEquals(1, server.bodiesOf("/api/generate").size)
    }

    @Test
    fun `warming up loads the model again after a timeout`() = runBlocking {
        var generations = 0
        server.handleBodies("/api/generate") { exchange, body ->
            when {
                "prompt" !in body -> exchange.respond(200, chunk("", done = true, doneReason = "load"))
                generations++ == 0 -> exchange.streamLines(chunk(" a + b", done = true, doneReason = "stop"))
                else -> Thread.sleep(2_000)
            }
        }
        val client = client(responseTimeout = 300.milliseconds)
        client.generate()
        assertEquals(ServerStatus.Timeout, failureOf(client))

        client.warmUp(endpoint)
        Thread.sleep(300)

        assertEquals(listOf("""{"model":"codellama:7b-code"}"""), server.bodiesOf("/api/generate").filter { "prompt" !in it })
    }

    @Test
    fun `reports a model without fill-in-the-middle support`() = runBlocking {
        server.handle("/api/generate") {
            it.respond(400, """{"error":"registry.ollama.ai/library/llama3:latest does not support insert"}""")
        }

        assertEquals(ServerStatus.ModelLacksFim("codellama:7b-code"), failureOf())
    }

    @Test
    fun `reports other server errors with their message`() = runBlocking {
        server.handle("/api/generate") {
            it.respond(500, """{"error":"option \"num_predict\" must be of type integer"}""")
        }

        assertEquals(ServerStatus.Error("option \"num_predict\" must be of type integer"), failureOf())
    }

    @Test
    fun `reports an error sent in the middle of the stream`() = runBlocking {
        server.handle("/api/generate") { it.streamLines(chunk("a"), """{"error":"runner crashed"}""") }

        assertEquals(ServerStatus.Error("runner crashed"), failureOf())
    }

    @Test
    fun `reports an error of another kind of server by its HTTP status`() = runBlocking {
        server.handle("/api/generate") {
            it.respond(404, """{"error":{"code":404,"message":"File Not Found","type":"not_found_error"}}""")
        }

        assertEquals(ServerStatus.HttpError(404), failureOf())
    }

    @Test
    fun `reports a stream line of another shape`() = runBlocking {
        server.handle("/api/generate") { it.streamLines(chunk("a"), """{"error":{"message":"boom"}}""") }

        assertEquals(ServerStatus.UnexpectedResponse, failureOf())
    }

    @Test
    fun `reports a response that is not JSON`() = runBlocking {
        server.handle("/api/generate") { it.streamLines("<html><body>Hello</body></html>") }

        assertEquals(ServerStatus.UnexpectedResponse, failureOf())
    }

    @Test
    fun `reports a stream that ends before the generation is done`() = runBlocking {
        server.handle("/api/generate") { it.streamLines(chunk("a"), chunk(" + b")) }

        assertEquals(ServerStatus.UnexpectedResponse, failureOf())
    }

    @Test
    fun `reports an invalid server URL`() = runBlocking {
        val url = "http://local host:11434"

        val failure = assertFailsWith<BackendException> {
            client().generate(ModelEndpoint(url, "codellama:7b-code"), context) { false }
        }.failure

        assertEquals(ServerStatus.InvalidUrl(url), failure)
    }

    @Test
    fun `reports a server URL with a port out of range`() = runBlocking {
        val url = "http://localhost:99999"

        val failure = assertFailsWith<BackendException> {
            client().generate(ModelEndpoint(url, "codellama:7b-code"), context) { false }
        }.failure

        assertEquals(ServerStatus.InvalidUrl(url), failure)
    }

    @Test
    fun `reports a server that is not running`() = runBlocking {
        val url = "http://127.0.0.1:${ServerSocket(0).use { it.localPort }}"

        val failure = assertFailsWith<BackendException> {
            client().generate(ModelEndpoint(url, "codellama:7b-code"), context) { false }
        }.failure

        assertEquals(ServerStatus.Unreachable(url), failure)
    }

    private companion object {
        const val CODE_LLAMA = """{"template": "<PRE> {{ .Prompt }} <SUF>{{ .Suffix }} <MID>"}"""
    }
}
