package com.aicc.aicodecompletionideaplugin.stats

object AICCStatisticAnalyzer {
    /**
     * Shortens a multi-line suggestion to its first statement when the user rarely accepts suggestions, on the theory
     * that long ones get in the way.
     */
    fun makeSingleLineIfNeeded(suggestion: String, statistics: AICCStatistics): String {
        if (statistics.shownSuggestions > SHOWN_SUGGESTIONS_THRESHOLD &&
            statistics.acceptanceRate < ACCEPTANCE_RATE_THRESHOLD &&
            '\n' in suggestion
        ) {
            val line = suggestion.substringBefore('\n')
            if (line.endsWith(';')) {
                return line
            }
        }
        return suggestion
    }

    private const val SHOWN_SUGGESTIONS_THRESHOLD = 20
    private const val ACCEPTANCE_RATE_THRESHOLD = 30
}
