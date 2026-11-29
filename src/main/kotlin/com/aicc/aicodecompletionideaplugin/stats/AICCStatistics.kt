package com.aicc.aicodecompletionideaplugin.stats

import com.aicc.aicodecompletionideaplugin.status.AICCStatusListener
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Service(Service.Level.APP)
class AICCStatistics internal constructor(private val onCacheCountersChanged: () -> Unit) {
    constructor() : this({ AICCStatusListener.publish() })

    private val completed = AtomicInteger()
    private val responseMillis = AtomicLong()
    private val shown = AtomicInteger()
    private val accepted = AtomicInteger()
    private val hits = AtomicInteger()
    private val misses = AtomicInteger()

    /** Requests answered by the model; cache hits, cancelled and failed requests are not counted. */
    val completedRequests: Int
        get() = completed.get()

    val shownSuggestions: Int
        get() = shown.get()

    val acceptedSuggestions: Int
        get() = accepted.get()

    val cacheHits: Int
        get() = hits.get()

    val cacheMisses: Int
        get() = misses.get()

    /** Accepted suggestions as a percentage of the shown ones. */
    val acceptanceRate: Int
        get() = shownSuggestions.let { if (it == 0) 0 else acceptedSuggestions * 100 / it }

    val averageResponseTime: Duration
        get() = completedRequests.let { if (it == 0) Duration.ZERO else (responseMillis.get() / it).milliseconds }

    fun onRequestCompleted(responseTime: Duration) {
        responseMillis.addAndGet(responseTime.inWholeMilliseconds)
        completed.incrementAndGet()
    }

    fun onSuggestionShown() {
        shown.incrementAndGet()
    }

    fun onSuggestionAccepted() {
        accepted.incrementAndGet()
    }

    fun onCacheHit() {
        hits.incrementAndGet()
        onCacheCountersChanged()
    }

    fun onCacheMiss() {
        misses.incrementAndGet()
        onCacheCountersChanged()
    }

    companion object {
        fun getInstance(): AICCStatistics = service()
    }
}
