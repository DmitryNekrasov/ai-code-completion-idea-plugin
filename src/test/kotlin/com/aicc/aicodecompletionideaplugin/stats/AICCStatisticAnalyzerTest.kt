package com.aicc.aicodecompletionideaplugin.stats

import kotlin.test.Test
import kotlin.test.assertEquals

class AICCStatisticAnalyzerTest {
    private val statistics = AICCStatistics {}

    private fun showSuggestions(count: Int, acceptEvery: Int) {
        repeat(count) {
            statistics.onSuggestionShown()
            if (it % acceptEvery == 0) {
                statistics.onSuggestionAccepted()
            }
        }
    }

    @Test
    fun `makeSingleLineIfNeeded converts multi-line suggestion to single line when thresholds are met`() {
        showSuggestions(100, acceptEvery = 4)

        val multiLineSuggestion = "first line;\nsecond line"
        val expected = "first line;"
        val result = AICCStatisticAnalyzer.makeSingleLineIfNeeded(multiLineSuggestion, statistics)
        assertEquals(expected, result)
    }

    @Test
    fun `makeSingleLineIfNeeded keeps multi-line suggestion when thresholds are not met`() {
        showSuggestions(15, acceptEvery = 1)

        val multiLineSuggestion = "first line;\nsecond line"
        val result = AICCStatisticAnalyzer.makeSingleLineIfNeeded(multiLineSuggestion, statistics)
        assertEquals(multiLineSuggestion, result)
    }

    @Test
    fun `makeSingleLineIfNeeded keeps multi-line suggestion when there is not semicolon at the end of line`() {
        showSuggestions(100, acceptEvery = 4)

        val multiLineSuggestion = "first line {\n\tsecond line\n}"
        val result = AICCStatisticAnalyzer.makeSingleLineIfNeeded(multiLineSuggestion, statistics)
        assertEquals(multiLineSuggestion, result)
    }

    @Test
    fun `makeSingleLineIfNeeded keeps single-line suggestion unchanged`() {
        showSuggestions(100, acceptEvery = 4)

        val singleLineSuggestion = "single line;"
        val result = AICCStatisticAnalyzer.makeSingleLineIfNeeded(singleLineSuggestion, statistics)
        assertEquals(singleLineSuggestion, result)
    }
}
