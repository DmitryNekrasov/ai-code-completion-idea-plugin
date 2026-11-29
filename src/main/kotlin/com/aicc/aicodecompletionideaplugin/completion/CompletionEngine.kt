package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.ollama.OllamaClient
import com.aicc.aicodecompletionideaplugin.settings.AICCSettings
import com.aicc.aicodecompletionideaplugin.stats.AICCStatisticAnalyzer
import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import kotlin.time.TimeSource

/** Produces the suggestion for a context, from the cache or from the model, and records how that went. */
@Service(Service.Level.APP)
class CompletionEngine internal constructor(
    private val backend: () -> CompletionBackend,
    private val statistics: () -> AICCStatistics,
    private val serverStatus: () -> AICCServerStatus,
    private val endpoint: () -> ModelEndpoint,
) {
    // The other services are looked up on every use rather than kept, as the platform requires.
    constructor() : this(
        backend = { service<OllamaClient>() },
        statistics = { AICCStatistics.getInstance() },
        serverStatus = { AICCServerStatus.getInstance() },
        endpoint = { AICCSettings.getInstance().endpoint },
    )

    private val cache = CompletionCache()

    suspend fun complete(context: CompletionContext): String? {
        val endpoint = endpoint()
        val statistics = statistics()
        val key = CompletionCache.Key(endpoint, context)
        val completion = cache[key]?.also { statistics.onCacheHit() }
            ?: generate(endpoint, context, statistics)?.also { cache[key] = it }
            ?: return null
        return AICCStatisticAnalyzer.makeSingleLineIfNeeded(completion, statistics)
    }

    fun clearCache() {
        cache.clear()
    }

    /**
     * A cancelled request counts as no cache miss: it leaves this function with an exception. The answer to a request
     * sent before the settings changed is dropped, because it says nothing about the server and the model set now.
     */
    private suspend fun generate(
        requested: ModelEndpoint,
        context: CompletionContext,
        statistics: AICCStatistics,
    ): String? {
        val start = TimeSource.Monotonic.markNow()
        val generation = try {
            val backend = backend()
            backend.warmUp(requested)
            backend.generate(requested, context, CompletionPostProcessor::isEnough)
        } catch (e: BackendException) {
            if (requested == endpoint()) {
                statistics.onCacheMiss()
                serverStatus().update(e.failure)
            }
            return null
        }
        if (requested != endpoint()) return null
        statistics.onCacheMiss()
        statistics.onRequestCompleted(start.elapsedNow())
        serverStatus().update(ServerStatus.Ok)
        return CompletionPostProcessor.process(generation, context)
    }

    companion object {
        fun getInstance(): CompletionEngine = service()
    }
}
