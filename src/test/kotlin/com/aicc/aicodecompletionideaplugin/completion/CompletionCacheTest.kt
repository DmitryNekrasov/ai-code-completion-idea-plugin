package com.aicc.aicodecompletionideaplugin.completion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CompletionCacheTest {
    private val cache = CompletionCache(capacity = 2)
    private val endpoint = ModelEndpoint("http://localhost:11434", "codellama:7b-code")

    private fun key(prefix: String, suffix: String = "\n", endpoint: ModelEndpoint = this.endpoint) =
        CompletionCache.Key(endpoint, CompletionContext(prefix, suffix))

    @Test
    fun `returns the stored completion`() {
        cache[key("val x = ")] = "42"

        assertEquals("42", cache[key("val x = ")])
    }

    @Test
    fun `miss returns null`() {
        assertNull(cache[key("val x = ")])
    }

    @Test
    fun `contexts that differ only in whitespace are different keys`() {
        cache[key("foo(")] = "bar)"

        assertNull(cache[key("foo(  \n\n   ")])
    }

    @Test
    fun `key includes the suffix`() {
        cache[key("val x = ", suffix = "\n}")] = "42"

        assertNull(cache[key("val x = ", suffix = "\nval y = x")])
    }

    @Test
    fun `key includes the model and the server`() {
        cache[key("val x = ")] = "42"

        assertNull(cache[key("val x = ", endpoint = endpoint.copy(model = "qwen2.5-coder:1.5b"))])
        assertNull(cache[key("val x = ", endpoint = endpoint.copy(serverUrl = "http://gpu-box:11434"))])
    }

    @Test
    fun `evicts the least recently used entry`() {
        cache[key("a")] = "1"
        cache[key("b")] = "2"
        cache[key("a")]

        cache[key("c")] = "3"

        assertEquals("1", cache[key("a")])
        assertNull(cache[key("b")])
        assertEquals("3", cache[key("c")])
    }

    @Test
    fun `clear removes all entries`() {
        cache[key("a")] = "1"

        cache.clear()

        assertNull(cache[key("a")])
    }
}
