package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.codeInsight.inline.completion.testInlineCompletion
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService

/** Drives the provider registered in `plugin.xml` through the editor, with the model replaced by [FakeBackend]. */
class AICCInlineCompletionProviderTest : BasePlatformTestCase() {
    private val backend = FakeBackend()
    private val statistics = AICCStatistics {}
    private val serverStatus = AICCServerStatus(onChange = {}, announce = {})

    // The inline completion test DSL waits for the completion off the EDT.
    override fun runInDispatchThread() = false

    override fun setUp() {
        super.setUp()
        val application = ApplicationManager.getApplication()
        val engine = CompletionEngine({ backend }, { statistics }, { serverStatus }) { ENDPOINT }
        application.replaceService(AICCStatistics::class.java, statistics, testRootDisposable)
        application.replaceService(AICCServerStatus::class.java, serverStatus, testRootDisposable)
        application.replaceService(CompletionEngine::class.java, engine, testRootDisposable)
    }

    fun testTypedCharacterSplitsTheTextAtTheCaret() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val x = <caret>\nprintln(x)\n")
        backend.replyWith(" + 2")

        typeChar('4')
        delay()

        assertInlineRender(" + 2")
        assertEquals(listOf(CompletionContext("val x = 4", "\nprintln(x)\n")), backend.contexts)
    }

    fun testEnterPutsTheNewIndentIntoThePrefix() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "    foo<caret>bar")
        backend.replyWith("Baz(")

        typeChar('\n')
        delay()

        assertInlineRender("Baz(")
        assertEquals(listOf(CompletionContext("    foo\n    ", "bar")), backend.contexts)
    }

    fun testSkipsThePositionAfterASemicolon() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val x = 1<caret>\n")
        backend.replyWith("2")

        typeChar(';')
        delay()

        assertInlineHidden()
        assertEmpty(backend.contexts)
    }

    fun testManualInvocation() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val answer = <caret>\n")
        backend.replyWith("42")

        callInlineCompletion()
        delay()

        assertInlineRender("42")
    }

    fun testAcceptedSuggestionIsCounted() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val x = <caret>\n")
        backend.replyWith(" + 2")

        typeChar('4')
        delay()
        insertWithTab()
        delay()

        assertFileContent("val x = 4 + 2<caret>\n")
        assertEquals(1, statistics.shownSuggestions)
        assertEquals(1, statistics.acceptedSuggestions)
    }

    fun testRetypedTextIsServedFromTheCache() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val x = <caret>\n")
        backend.replyWith(" + 2")

        typeChar('4')
        delay()
        escape()
        backSpace()
        typeChar('4')
        delay()

        assertInlineRender(" + 2")
        assertEquals(1, backend.contexts.size)
        assertEquals(1, statistics.cacheHits)
    }

    fun testServerFailureShowsNothingAndUpdatesTheStatus() = myFixture.testInlineCompletion {
        init(PlainTextFileType.INSTANCE, "val x = <caret>\n")
        backend.reply = { throw BackendException(ServerStatus.Unreachable(ENDPOINT.serverUrl)) }

        typeChar('4')
        delay()

        assertInlineHidden()
        assertEquals(ServerStatus.Unreachable(ENDPOINT.serverUrl), serverStatus.status)
    }

    private companion object {
        val ENDPOINT = ModelEndpoint("http://localhost:11434", "codellama:7b-code")
    }
}
