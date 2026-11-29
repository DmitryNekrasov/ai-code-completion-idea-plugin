package com.aicc.aicodecompletionideaplugin.settings

import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import com.aicc.aicodecompletionideaplugin.completion.CompletionEngine
import com.aicc.aicodecompletionideaplugin.completion.FakeBackend
import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.options.ConfigurationException
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.runBlocking
import javax.swing.JTextField

class AICCConfigurableTest : BasePlatformTestCase() {
    private val serverStatus = AICCServerStatus(onChange = {}, announce = {})
    private val backend = FakeBackend().apply { replyWith("a + b") }
    private val engine = CompletionEngine({ backend }, { AICCStatistics {} }, { serverStatus }) { ENDPOINT }
    private lateinit var configurable: AICCConfigurable
    private lateinit var serverUrlField: JTextField
    private lateinit var modelField: JTextField

    override fun setUp() {
        super.setUp()
        val application = ApplicationManager.getApplication()
        application.replaceService(AICCServerStatus::class.java, serverStatus, testRootDisposable)
        application.replaceService(CompletionEngine::class.java, engine, testRootDisposable)
        configurable = AICCConfigurable()
        val fields = UIUtil.findComponentsOfType(configurable.createComponent(), JTextField::class.java)
        serverUrlField = fields[0]
        modelField = fields[1]
        configurable.reset()
    }

    override fun tearDown() {
        try {
            configurable.disposeUIResources()
            AICCSettings.getInstance().loadState(AICCSettings.State())
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun testShowsTheCurrentSettings() {
        assertEquals(AICCSettings.DEFAULT_SERVER_URL, serverUrlField.text)
        assertEquals(AICCSettings.DEFAULT_MODEL, modelField.text)
        assertFalse(configurable.isModified)
    }

    fun testAppliesNewSettingsAndForgetsTheServerStatusAndTheCache() {
        runBlocking { engine.complete(CONTEXT) }
        assertEquals(ServerStatus.Ok, serverStatus.status)
        serverUrlField.text = "http://gpu-box:11434"
        modelField.text = " qwen2.5-coder:1.5b "

        assertTrue(configurable.isModified)
        configurable.apply()

        assertEquals(ModelEndpoint("http://gpu-box:11434", "qwen2.5-coder:1.5b"), AICCSettings.getInstance().endpoint)
        assertFalse(configurable.isModified)
        assertEquals(ServerStatus.Unknown, serverStatus.status)
        runBlocking { engine.complete(CONTEXT) }
        assertEquals(2, backend.contexts.size)
    }

    fun testAppliesToSettingsLoadedWhileThePageIsOpen() {
        AICCSettings.getInstance().loadState(AICCSettings.State())
        modelField.text = "qwen2.5-coder:1.5b"

        configurable.apply()

        assertEquals("qwen2.5-coder:1.5b", AICCSettings.getInstance().endpoint.model)
    }

    fun testSurroundingWhitespaceIsNoChange() {
        serverUrlField.text = AICCSettings.DEFAULT_SERVER_URL + " "
        modelField.text = " " + AICCSettings.DEFAULT_MODEL

        assertFalse(configurable.isModified)
    }

    fun testRejectsABlankModel() {
        modelField.text = " "

        assertThrows(ConfigurationException::class.java) { configurable.apply() }
        // The endpoint would show the default model in place of a saved blank one.
        assertEquals(AICCSettings.DEFAULT_MODEL, AICCSettings.getInstance().state.model)
    }

    fun testRejectsAnInvalidServerUrl() {
        serverUrlField.text = "localhost:11434"

        assertThrows(ConfigurationException::class.java) { configurable.apply() }
        assertEquals(AICCSettings.DEFAULT_SERVER_URL, AICCSettings.getInstance().state.serverUrl)
    }

    private companion object {
        val ENDPOINT = ModelEndpoint("http://localhost:11434", "codellama:7b-code")
        val CONTEXT = CompletionContext(prefix = "val sum = ", suffix = "\n")
    }
}
