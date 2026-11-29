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

    private suspend fun generate(
        endpoint: ModelEndpoint,
        context: CompletionContext,
        statistics: AICCStatistics,
    ): String? {
        statistics.onCacheMiss()
        val start = TimeSource.Monotonic.markNow()
        val generation = try {
            backend().generate(endpoint, context, CompletionPostProcessor::isEnough)
        } catch (e: BackendException) {
            serverStatus().update(e.failure)
            return null
        }
        statistics.onRequestCompleted(start.elapsedNow())
        serverStatus().update(ServerStatus.Ok)
        return CompletionPostProcessor.process(generation, context)
    }

    companion object {
        fun getInstance(): CompletionEngine = service()
    }
}
