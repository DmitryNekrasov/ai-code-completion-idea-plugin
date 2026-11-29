package com.aicc.aicodecompletionideaplugin.settings

import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import java.net.URI
import java.net.URISyntaxException

/**
 * The state name and storage file are inherited from the former `AICCState` component, so existing settings keep
 * loading. Roaming is disabled because the server and the model depend on the machine.
 */
@Service(Service.Level.APP)
@State(
    name = "com.aicc.aicodecompletionideaplugin.config.AICCState",
    storages = [Storage("aicodecompletionideaplugin.xml", roamingType = RoamingType.DISABLED)],
)
class AICCSettings : SimplePersistentStateComponent<AICCSettings.State>(State()) {
    class State : BaseState() {
        var model by string(DEFAULT_MODEL)
        var serverUrl by string(DEFAULT_SERVER_URL)
    }

    /** The configured server and model, with defaults in place of blank values. */
    val endpoint: ModelEndpoint
        get() = ModelEndpoint(
            serverUrl = state.serverUrl.orDefault(DEFAULT_SERVER_URL).trimEnd('/'),
            model = state.model.orDefault(DEFAULT_MODEL),
        )

    private fun String?.orDefault(default: String) = this?.trim()?.ifEmpty { null } ?: default

    companion object {
        const val DEFAULT_MODEL = "codellama:7b-code"
        const val DEFAULT_SERVER_URL = "http://localhost:11434"

        fun getInstance(): AICCSettings = service()

        fun isValidServerUrl(url: String): Boolean {
            val uri = try {
                URI(url.trim())
            } catch (_: URISyntaxException) {
                return false
            }
            // The request paths are appended to the URL, so a query or a fragment would end up before them.
            return uri.scheme in setOf("http", "https") && !uri.host.isNullOrEmpty() && uri.port in -1..65535 &&
                uri.rawQuery == null && uri.rawFragment == null
        }
    }
}
