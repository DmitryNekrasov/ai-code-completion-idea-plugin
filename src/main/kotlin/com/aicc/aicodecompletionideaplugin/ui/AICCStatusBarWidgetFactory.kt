package com.aicc.aicodecompletionideaplugin.ui

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory

class AICCStatusBarWidgetFactory : StatusBarWidgetFactory {
    override fun getId() = ID

    override fun getDisplayName() = AICCBundle.message("statusBar.widget.name")

    override fun createWidget(project: Project): StatusBarWidget = AICCStatusBarWidget(project)

    companion object {
        /** Also the widget ID; the status bar stores whether the widget is shown under this ID. */
        const val ID = "AICCStatusBarWidgetFactory"
    }
}
