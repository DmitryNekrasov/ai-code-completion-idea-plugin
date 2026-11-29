package com.aicc.aicodecompletionideaplugin.ui

import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.AICCStatusListener
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.StatusBar
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import java.lang.reflect.Proxy

class AICCStatusBarWidgetTest : BasePlatformTestCase() {
    private val serverStatus = AICCServerStatus(onChange = {}, announce = {})
    private val statistics = AICCStatistics {}

    override fun setUp() {
        super.setUp()
        val application = ApplicationManager.getApplication()
        application.replaceService(AICCServerStatus::class.java, serverStatus, testRootDisposable)
        application.replaceService(AICCStatistics::class.java, statistics, testRootDisposable)
    }

    fun testShowsTheServerStatus() {
        val widget = AICCStatusBarWidget(project)
        assertEquals("AICC", widget.getText())

        serverStatus.update(ServerStatus.ModelNotFound("codellama:7b-code"))

        assertEquals("AICC: No model", widget.getText())
    }

    fun testTooltipExplainsTheStatusAndShowsTheCacheCounters() {
        serverStatus.update(ServerStatus.ModelNotFound("codellama:7b-code"))
        statistics.onCacheHit()
        statistics.onCacheMiss()
        statistics.onCacheMiss()

        val tooltip = AICCStatusBarWidget(project).getTooltipText()

        assertTrue(tooltip, tooltip.contains("ollama pull codellama:7b-code"))
        assertTrue(tooltip, tooltip.contains("Server: http://localhost:11434"))
        assertTrue(tooltip, tooltip.contains("Cache hits: 1, misses: 2"))
    }

    fun testTooltipShowsLargeCountersWithoutGrouping() {
        repeat(1234) { statistics.onCacheHit() }

        val tooltip = AICCStatusBarWidget(project).getTooltipText()

        assertTrue(tooltip, tooltip.contains("Cache hits: 1234, misses: 0"))
    }

    fun testKeepsTheIdUnderWhichTheStatusBarStoresWhetherTheWidgetIsShown() {
        assertEquals("AICCStatusBarWidgetFactory", AICCStatusBarWidgetFactory().id)
        assertEquals("AICCStatusBarWidgetFactory", AICCStatusBarWidget(project).ID())
    }

    fun testRefreshesEveryStatusBarItIsInstalledInUntilItIsDisposed() {
        // Each project frame has a status bar with a widget of its own.
        val refreshes = List(2) { mutableListOf<String>() }
        val widgets = refreshes.map { refreshed ->
            AICCStatusBarWidget(project).also {
                Disposer.register(testRootDisposable, it)
                it.install(statusBar(refreshed))
            }
        }

        AICCStatusListener.publish()
        Disposer.dispose(widgets[0])
        AICCStatusListener.publish()

        assertEquals(listOf("AICCStatusBarWidgetFactory"), refreshes[0])
        assertEquals(listOf("AICCStatusBarWidgetFactory", "AICCStatusBarWidgetFactory"), refreshes[1])
    }

    /** A status bar that only records the IDs of the widgets it is asked to refresh. */
    private fun statusBar(refreshed: MutableList<String>) =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(StatusBar::class.java)) { proxy, method, args ->
            when (method.name) {
                "updateWidget" -> refreshed.add(args[0] as String)
                "equals" -> proxy === args[0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "StatusBar"
                else -> throw UnsupportedOperationException(method.name)
            }
        } as StatusBar
}
