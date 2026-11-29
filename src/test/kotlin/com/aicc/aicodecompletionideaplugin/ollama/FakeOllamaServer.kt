package com.aicc.aicodecompletionideaplugin.ollama

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** An in-process HTTP server that plays Ollama for one test. */
class FakeOllamaServer : AutoCloseable {
    data class Request(val path: String, val body: String)

    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = this@FakeOllamaServer.executor
        start()
    }

    val url = "http://${server.address.hostString}:${server.address.port}"
    val requests = CopyOnWriteArrayList<Request>()

    /** Counted down when [streamForever] has sent its first line. */
    val streaming = CountDownLatch(1)

    /** Counted down when [streamForever] notices that the client has closed the connection. */
    val disconnected = CountDownLatch(1)

    fun handle(path: String, handler: FakeOllamaServer.(HttpExchange) -> Unit) {
        handleBodies(path) { exchange, _ -> handler(exchange) }
    }

    fun handleBodies(path: String, handler: FakeOllamaServer.(HttpExchange, String) -> Unit) {
        server.createContext(path) { exchange ->
            val body = exchange.requestBody.readAllBytes().decodeToString()
            requests += Request(path, body)
            try {
                handler(this, exchange, body)
            } finally {
                exchange.close()
            }
        }
    }

    fun bodiesOf(path: String): List<String> = requests.filter { it.path == path }.map { it.body }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    fun HttpExchange.respond(status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    fun HttpExchange.streamLines(vararg lines: String) {
        sendResponseHeaders(200, 0)
        for (line in lines) {
            responseBody.write((line + "\n").encodeToByteArray())
            responseBody.flush()
        }
    }

    /** Streams tokens until the client goes away, like a model that never stops. */
    fun HttpExchange.streamForever() {
        sendResponseHeaders(200, 0)
        try {
            repeat(1_000) {
                responseBody.write((chunk("x") + "\n").encodeToByteArray())
                responseBody.flush()
                streaming.countDown()
                Thread.sleep(10)
            }
        } catch (_: IOException) {
            disconnected.countDown()
        }
    }

    companion object {
        fun chunk(response: String, done: Boolean = false, doneReason: String? = null): String = buildJsonObject {
            put("model", "codellama:7b-code")
            put("response", response)
            put("done", done)
            if (doneReason != null) put("done_reason", doneReason)
        }.toString()
    }
}
