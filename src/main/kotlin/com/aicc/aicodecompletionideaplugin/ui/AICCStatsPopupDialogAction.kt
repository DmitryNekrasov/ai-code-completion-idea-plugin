package com.aicc.aicodecompletionideaplugin.ui

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages

class AICCStatsPopupDialogAction : DumbAwareAction() {
    override fun actionPerformed(event: AnActionEvent) {
        showStatisticsDialog(event.project)
    }
}

internal fun showStatisticsDialog(project: Project?) {
    val statistics = AICCStatistics.getInstance()
    val message = AICCBundle.message(
        "statistics.dialog.message",
        statistics.completedRequests,
        // A string, so that MessageFormat doesn't group the digits.
        statistics.averageResponseTime.inWholeMilliseconds.toString(),
        statistics.shownSuggestions,
        statistics.acceptedSuggestions,
        statistics.acceptanceRate,
        statistics.cacheHits,
        statistics.cacheMisses,
    )
    Messages.showInfoMessage(project, message, AICCBundle.message("statistics.dialog.title"))
}
