package com.aicc.aicodecompletionideaplugin.ui

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.aicc.aicodecompletionideaplugin.settings.AICCSettings
import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.AICCStatusListener
import com.aicc.aicodecompletionideaplugin.status.description
import com.aicc.aicodecompletionideaplugin.status.shortText
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil.escapeXmlEntities
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.util.Consumer
import java.awt.Component
import java.awt.event.MouseEvent

/** Shows the Ollama server status; clicking it opens the statistics. */
class AICCStatusBarWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.TextPresentation {
    override fun ID() = AICCStatusBarWidgetFactory.ID

    override fun getPresentation() = this

    override fun install(statusBar: StatusBar) {
        // Updates come from background threads; updateWidget passes them to the EDT itself.
        ApplicationManager.getApplication().messageBus.connect(this)
            .subscribe(AICCStatusListener.TOPIC, AICCStatusListener { statusBar.updateWidget(ID()) })
    }

    override fun getText() = AICCServerStatus.getInstance().status.shortText

    override fun getTooltipText(): String {
        val endpoint = AICCSettings.getInstance().endpoint
        val statistics = AICCStatistics.getInstance()
        return AICCBundle.message(
            "statusBar.widget.tooltip",
            AICCServerStatus.getInstance().status.description,
            escapeXmlEntities(endpoint.serverUrl),
            escapeXmlEntities(endpoint.model),
            // Strings, so that MessageFormat doesn't group the digits.
            statistics.cacheHits.toString(),
            statistics.cacheMisses.toString(),
        )
    }

    override fun getAlignment() = Component.CENTER_ALIGNMENT

    override fun getClickConsumer() = Consumer<MouseEvent> { showStatisticsDialog(project) }
}
