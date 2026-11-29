package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.settings.AICCSettings
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket

/** Runs the engine registered in `plugin.xml` against a closed port, without replacing it. */
class CompletionEngineServiceTest : BasePlatformTestCase() {
    override fun tearDown() {
        try {
            AICCSettings.getInstance().loadState(AICCSettings.State())
            AICCServerStatus.getInstance().update(ServerStatus.Unknown)
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun testUsesTheServicesThatAreRegisteredNow() {
        val replacement = Disposer.newDisposable(testRootDisposable)
        val replacedStatus = AICCServerStatus(onChange = {}, announce = {})
        ApplicationManager.getApplication().replaceService(AICCServerStatus::class.java, replacedStatus, replacement)
        CompletionEngine.getInstance()
        Disposer.dispose(replacement)
        val url = "http://127.0.0.1:${ServerSocket(0).use { it.localPort }}"
        AICCSettings.getInstance().state.serverUrl = url

        runBlocking { CompletionEngine.getInstance().complete(CompletionContext(prefix = "val sum = ", suffix = "\n")) }

        assertEquals(ServerStatus.Unreachable(url), AICCServerStatus.getInstance().status)
    }
}
