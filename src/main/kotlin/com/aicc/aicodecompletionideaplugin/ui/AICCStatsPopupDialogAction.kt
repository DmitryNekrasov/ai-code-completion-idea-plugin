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
        // Strings, so that MessageFormat doesn't group the digits.
        statistics.completedRequests.toString(),
        statistics.averageResponseTime.inWholeMilliseconds.toString(),
        statistics.shownSuggestions.toString(),
        statistics.acceptedSuggestions.toString(),
        statistics.acceptanceRate.toString(),
        statistics.cacheHits.toString(),
        statistics.cacheMisses.toString(),
    )
    Messages.showInfoMessage(project, message, AICCBundle.message("statistics.dialog.title"))
}
