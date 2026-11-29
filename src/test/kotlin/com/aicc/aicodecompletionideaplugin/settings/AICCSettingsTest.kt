package com.aicc.aicodecompletionideaplugin.settings

import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.State
import com.intellij.openapi.util.JDOMUtil
import com.intellij.util.xmlb.XmlSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AICCSettingsTest {
    @Test
    fun `keeps the state name and the storage file of the former AICCState component`() {
        val state = AICCSettings::class.java.getAnnotation(State::class.java)
        val storage = state.storages.single()

        assertEquals("com.aicc.aicodecompletionideaplugin.config.AICCState", state.name)
        assertEquals("aicodecompletionideaplugin.xml", storage.value)
        assertEquals(RoamingType.DISABLED, storage.roamingType)
    }

    @Test
    fun `loads the model saved by the former AICCState component`() {
        val saved = JDOMUtil.load(
            """
            <component name="com.aicc.aicodecompletionideaplugin.config.AICCState">
              <option name="model" value="deepseek-coder:6.7b" />
            </component>
            """.trimIndent()
        )

        val state = XmlSerializer.deserialize(saved, AICCSettings.State::class.java)

        assertEquals("deepseek-coder:6.7b", state.model)
    }

    @Test
    fun `saves the model under the same option name`() {
        val state = AICCSettings.State().apply { model = "qwen2.5-coder:1.5b" }

        val option = XmlSerializer.serialize(state).getChild("option")

        assertEquals("model", option.getAttributeValue("name"))
        assertEquals("qwen2.5-coder:1.5b", option.getAttributeValue("value"))
    }

    @Test
    fun `blank values fall back to the defaults`() {
        val settings = AICCSettings().apply {
            state.model = "  "
            state.serverUrl = ""
        }

        assertEquals(ModelEndpoint(AICCSettings.DEFAULT_SERVER_URL, AICCSettings.DEFAULT_MODEL), settings.endpoint)
    }

    @Test
    fun `server URL is used without a trailing slash`() {
        val settings = AICCSettings().apply { state.serverUrl = "http://gpu-box:11434/" }

        assertEquals("http://gpu-box:11434", settings.endpoint.serverUrl)
    }

    @Test
    fun `server URL must be an http or https URL with a host`() {
        assertTrue(AICCSettings.isValidServerUrl("http://localhost:11434"))
        assertTrue(AICCSettings.isValidServerUrl(" https://ollama.example.com/ "))
        assertFalse(AICCSettings.isValidServerUrl("localhost:11434"))
        assertFalse(AICCSettings.isValidServerUrl("ftp://localhost:11434"))
        assertFalse(AICCSettings.isValidServerUrl("http://"))
        assertFalse(AICCSettings.isValidServerUrl("http://local host"))
        assertFalse(AICCSettings.isValidServerUrl("http://localhost:99999"))
        assertFalse(AICCSettings.isValidServerUrl("http://localhost:11434?x=1"))
        assertFalse(AICCSettings.isValidServerUrl("http://localhost:11434#x"))
        assertTrue(AICCSettings.isValidServerUrl("http://localhost:8080/ollama"))
    }
}
