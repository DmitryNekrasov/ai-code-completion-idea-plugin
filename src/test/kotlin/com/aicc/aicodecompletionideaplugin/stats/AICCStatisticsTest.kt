package com.aicc.aicodecompletionideaplugin.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AICCStatisticsTest {
    private var cacheCounterChanges = 0
    private val statistics = AICCStatistics { cacheCounterChanges++ }

    @Test
    fun `starts empty`() {
        assertEquals(0, statistics.completedRequests)
        assertEquals(0, statistics.shownSuggestions)
        assertEquals(0, statistics.acceptedSuggestions)
        assertEquals(0, statistics.acceptanceRate)
        assertEquals(Duration.ZERO, statistics.averageResponseTime)
    }

    @Test
    fun `counts completed requests`() {
        repeat(10) { statistics.onRequestCompleted(1.seconds) }

        assertEquals(10, statistics.completedRequests)
    }

    @Test
    fun `acceptance rate is relative to shown suggestions`() {
        for (i in 1..10) {
            statistics.onSuggestionShown()
            if (i % 2 == 0) {
                statistics.onSuggestionAccepted()
            }
        }

        assertEquals(10, statistics.shownSuggestions)
        assertEquals(5, statistics.acceptedSuggestions)
        assertEquals(50, statistics.acceptanceRate)
    }

    @Test
    fun `average response time`() {
        for (i in 1..10) {
            statistics.onRequestCompleted((i * 1000).milliseconds)
        }

        assertEquals(5500.milliseconds, statistics.averageResponseTime)
    }

    @Test
    fun `reports cache counter changes`() {
        statistics.onCacheHit()
        statistics.onCacheMiss()
        statistics.onCacheMiss()

        assertEquals(1, statistics.cacheHits)
        assertEquals(2, statistics.cacheMisses)
        assertEquals(3, cacheCounterChanges)
    }
}
