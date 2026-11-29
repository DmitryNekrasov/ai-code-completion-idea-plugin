package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.aicc.aicodecompletionideaplugin.status.AICCServerStatus
import com.aicc.aicodecompletionideaplugin.status.ServerStatus
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CompletionEngineTest {
    private val backend = FakeBackend()
    private val statistics = AICCStatistics {}
    private val serverStatus = AICCServerStatus(onChange = {}, announce = {})
    private var endpoint = ModelEndpoint("http://localhost:11434", "codellama:7b-code")
    private val engine = CompletionEngine({ backend }, { statistics }, { serverStatus }) { endpoint }
    private val context = CompletionContext(prefix = "val sum = ", suffix = "\n")

    private fun complete(context: CompletionContext = this.context) = runBlocking { engine.complete(context) }

    @Test
    fun `returns the post-processed generation`() {
        backend.replyWith("a + b <EOT>")

        assertEquals("a + b", complete())
        assertEquals(listOf(context), backend.contexts)
    }

    @Test
    fun `serves a repeated context from the cache`() {
        backend.replyWith("a + b")

        complete()
        assertEquals("a + b", complete())

        assertEquals(1, backend.contexts.size)
        assertEquals(1, statistics.cacheHits)
        assertEquals(1, statistics.cacheMisses)
    }

    @Test
    fun `different context is a cache miss`() {
        backend.replyWith("a + b")

        complete()
        complete(context.copy(suffix = "\nprintln(sum)\n"))

        assertEquals(2, backend.contexts.size)
        assertEquals(0, statistics.cacheHits)
    }

    @Test
    fun `another model is a cache miss`() {
        backend.replyWith("a + b")

        complete()
        endpoint = endpoint.copy(model = "qwen2.5-coder:1.5b")
        complete()

        assertEquals(2, backend.contexts.size)
    }

    @Test
    fun `cleared cache asks the model again`() {
        backend.replyWith("a + b")

        complete()
        engine.clearCache()
        complete()

        assertEquals(2, backend.contexts.size)
    }

    @Test
    fun `blank completion is not cached`() {
        backend.replyWith(" <EOT>")

        assertNull(complete())
        assertNull(complete())

        assertEquals(2, backend.contexts.size)
    }

    @Test
    fun `successful request is counted and marks the server as working`() {
        backend.replyWith("a + b")

        complete()

        assertEquals(1, statistics.completedRequests)
        assertEquals(ServerStatus.Ok, serverStatus.status)
    }

    @Test
    fun `backend failure gives no completion and updates the server status`() {
        backend.reply = { throw BackendException(ServerStatus.ModelNotFound("codellama:7b-code")) }

        assertNull(complete())

        assertEquals(ServerStatus.ModelNotFound("codellama:7b-code"), serverStatus.status)
        assertEquals(0, statistics.completedRequests)
    }

    @Test
    fun `failure of a request sent before the settings changed changes nothing`() {
        val previous = endpoint
        backend.reply = {
            endpoint = endpoint.copy(serverUrl = "http://localhost:11435")
            throw BackendException(ServerStatus.Unreachable(previous.serverUrl))
        }

        assertNull(complete())

        assertEquals(ServerStatus.Unknown, serverStatus.status)
        assertEquals(0, statistics.cacheMisses)
    }

    @Test
    fun `answer to a request sent before the settings changed is dropped`() {
        backend.reply = {
            endpoint = endpoint.copy(model = "qwen2.5-coder:1.5b")
            Generation("a + b", "stop")
        }

        assertNull(complete())

        assertEquals(ServerStatus.Unknown, serverStatus.status)
        assertEquals(0, statistics.cacheMisses)
        assertEquals(0, statistics.completedRequests)
    }

    @Test
    fun `cancelled request is no cache miss`() {
        backend.reply = { throw CancellationException("the user typed on") }

        assertFailsWith<CancellationException> { complete() }

        assertEquals(0, statistics.cacheMisses)
    }

    @Test
    fun `server status recovers after a failure`() {
        backend.reply = { throw BackendException(ServerStatus.Timeout) }
        complete()

        backend.replyWith("a + b")
        complete()

        assertEquals(ServerStatus.Ok, serverStatus.status)
    }
}
