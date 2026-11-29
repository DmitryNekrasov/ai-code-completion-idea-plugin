package com.aicc.aicodecompletionideaplugin.settings

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.aicc.aicodecompletionideaplugin.completion.CompletionEngine
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.COLUMNS_MEDIUM
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.MutableProperty
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import javax.swing.text.JTextComponent

class AICCConfigurable : BoundConfigurable(AICCBundle.message("settings.displayName")) {
    private lateinit var settingsPanel: DialogPanel

    /** Read on every use: loading the settings again replaces the state object. */
    private val state: AICCSettings.State
        get() = AICCSettings.getInstance().state

    override fun createPanel(): DialogPanel {
        settingsPanel = panel {
            row(AICCBundle.message("settings.serverUrl.label")) {
                textField()
                    .bindTrimmedText({ state.serverUrl.orEmpty() }, { state.serverUrl = it })
                    .columns(COLUMNS_MEDIUM)
                    .validationOnApply {
                        if (AICCSettings.isValidServerUrl(it.text)) null
                        else error(AICCBundle.message("settings.serverUrl.invalid"))
                    }
            }
            row(AICCBundle.message("settings.model.label")) {
                textField()
                    .bindTrimmedText({ state.model.orEmpty() }, { state.model = it })
                    .columns(COLUMNS_MEDIUM)
                    .validationOnApply { if (it.text.isBlank()) error(AICCBundle.message("settings.model.blank")) else null }
                    .comment(AICCBundle.message("settings.model.comment"))
            }
        }
        return settingsPanel
    }

    override fun apply() {
        // DslConfigurableBase applies the bindings without running the on-apply validations.
        settingsPanel.validateAll().firstOrNull()?.let { throw ConfigurationException(it.message) }
        val settings = AICCSettings.getInstance()
        val previousEndpoint = settings.endpoint
        super.apply()
        if (settings.endpoint != previousEndpoint) {
            CompletionEngine.getInstance().clearCache()
            AICCServerStatus.getInstance().update(ServerStatus.Unknown)
        }
    }
}

/**
 * Binds the text without its surrounding whitespace, which is what gets saved, so that the page is not modified after
 * applying a value with a trailing space.
 */
private fun <T : JTextComponent> Cell<T>.bindTrimmedText(getter: () -> String, setter: (String) -> Unit): Cell<T> =
    bind({ it.text.trim() }, { component, text -> component.text = text }, MutableProperty(getter, setter))
