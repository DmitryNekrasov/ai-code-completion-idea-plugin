package com.aicc.aicodecompletionideaplugin

import com.aicc.aicodecompletionideaplugin.completion.BackendException
import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import com.aicc.aicodecompletionideaplugin.completion.ModelEndpoint
import com.aicc.aicodecompletionideaplugin.ollama.OllamaClient
import com.aicc.aicodecompletionideaplugin.settings.AICCSettings
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import com.intellij.codeInsight.inline.completion.testInlineCompletion
import com.intellij.openapi.components.service
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

/**
 * Runs against the local Ollama server with the default model and against the network, so it runs only on request:
 * `AICC_OLLAMA_E2E=1 ./gradlew test --tests '*OllamaLiveTest'`.
 */
class OllamaLiveTest : BasePlatformTestCase() {
    // Gradle doesn't even load the class without the variable, but other test runners do.
    override fun shouldRunTest() = super.shouldRunTest() && System.getenv("AICC_OLLAMA_E2E") == "1"

    // The inline completion test DSL waits for the completion off the EDT.
    override fun runInDispatchThread() = false

    fun testSuggestsTheRestOfAnExpression() {
        // The first request loads the model, which takes seconds, so the timed suggestion comes after it, as in typing.
        runBlocking { service<OllamaClient>().generate(AICCSettings.getInstance().endpoint, GREETING) { false } }

        myFixture.testInlineCompletion(DEADLINE) {
            init(PlainTextFileType.INSTANCE, "fun sum(a: Int, b: Int): Int {\n    return <caret>\n}\n")

            val elapsed = measureTime {
                typeChar('a')
                delay()
            }

            assertTrue("took $elapsed", elapsed < SUGGESTION_DEADLINE)
            val suggestion = assertContextExists().textToInsert()
            assertTrue("suggested '$suggestion'", suggestion.isNotBlank() && 'b' in suggestion && '}' !in suggestion)
            assertEquals(ServerStatus.Ok, AICCServerStatus.getInstance().status)
        }
    }

    fun testSuggestsTheLoopConditionAfterASpace() {
        val text = """
            |public class Main {
            |    public static void main(String[] args) {
            |        System.out.println(MathMisc.twoSum(10, 20));
            |
            |        for (int i = 0; i <<caret>)
            |    }
            |}
            |""".trimMargin()

        myFixture.testInlineCompletion(DEADLINE) {
            init(PlainTextFileType.INSTANCE, text)

            typeChar(' ')
            delay()

            // Without the suffix first and the space left out of the prompt, codellama suggested `.out.println(...)`.
            val suggestion = assertContextExists().textToInsert()
            assertTrue("suggested '$suggestion'", "i++" in suggestion && ')' !in suggestion && !suggestion.startsWith(" "))
        }
    }

    fun testCancelledGenerationDoesNotDelayTheNextOne() = runBlocking {
        val client = service<OllamaClient>()
        val endpoint = AICCSettings.getInstance().endpoint
        val streaming = CompletableDeferred<Unit>()
        val longGeneration = launch(Dispatchers.Default) {
            client.generate(endpoint, COUNTING) { streaming.complete(Unit); false }
        }
        withTimeout(DEADLINE) { streaming.await() }
        delay(300.milliseconds)
        assertTrue("the generation ended on its own, so there is nothing to cancel", longGeneration.isActive)

        val cancellation = measureTime { longGeneration.cancelAndJoin() }
        val followUp = measureTime { client.generate(endpoint, GREETING) { false } }

        assertTrue("cancellation took $cancellation", cancellation < 1.seconds)
        // Ollama serves one request at a time: had it kept generating, this request would wait for 128 tokens.
        assertTrue("the next request took $followUp", followUp < 2.5.seconds)
    }

    fun testGivesUpOnAHostThatDoesNotAnswerAfterOneConnectTimeout() = runBlocking {
        val endpoint = ModelEndpoint(SILENT_URL, AICCSettings.DEFAULT_MODEL)

        val (failure, elapsed) = measureTimedValue {
            assertFailsWith<BackendException> { service<OllamaClient>().generate(endpoint, GREETING) { false } }.failure
        }

        assertEquals(ServerStatus.Unreachable(SILENT_URL), failure)
        // The client waits 5 seconds for a connection, and the model parameters come from another request.
        assertTrue("took $elapsed", elapsed < 7.5.seconds)
    }

    private companion object {
        val DEADLINE = 20.seconds

        /** An address reserved for documentation, so nothing answers there. */
        const val SILENT_URL = "http://192.0.2.1:11434"

        /**
         * A warm 7B model suggests in under half a second. The client gives up after 15 seconds and then shows nothing,
         * so a bound near that would never fail.
         */
        val SUGGESTION_DEADLINE = 3.seconds

        /** Nothing to stop at before the token limit. */
        val COUNTING = CompletionContext(
            prefix = "// The numbers from 1 to 1000\nval numbers = listOf(" + (1..40).joinToString(", ") + ", ",
            suffix = "",
        )

        val GREETING = CompletionContext(prefix = "fun greet(name: String) = println(\"Hello, ", suffix = "\")\n")
    }
}
