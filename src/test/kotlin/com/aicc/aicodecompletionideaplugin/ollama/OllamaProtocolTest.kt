package com.aicc.aicodecompletionideaplugin.ollama

import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OllamaProtocolTest {
    private val multiLine = CompletionContext(prefix = "fun f() {\n    ", suffix = "\n}\n")
    private val singleLine = CompletionContext(prefix = "println(", suffix = ")\n")

    private val codeLlama = ModelInfo(stops = emptyList(), codeLlamaInfill = true)

    private fun request(context: CompletionContext, info: ModelInfo = ModelInfo.UNKNOWN): JsonObject =
        Json.parseToJsonElement(OllamaProtocol.generateRequest("codellama:7b-code", context, info)).jsonObject

    private fun JsonObject.string(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.option(name: String) = getValue("options").jsonObject.getValue(name)

    private fun JsonObject.stops() = option("stop").jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun `generate request uses native fill-in-the-middle with streaming`() {
        val json = request(singleLine)

        assertEquals("codellama:7b-code", json.string("model"))
        assertEquals("println(", json.string("prompt"))
        assertEquals(")\n", json.string("suffix"))
        assertEquals("true", json.string("stream"))
        assertEquals("0.2", json.option("temperature").jsonPrimitive.content)
    }

    @Test
    fun `generate request leaves the template to Ollama and never sends num_ctx`() {
        val json = request(multiLine)

        assertFalse("raw" in json)
        assertFalse("num_ctx" in json.getValue("options").jsonObject)
    }

    @Test
    fun `codellama request after a bracket puts the suffix first in raw mode`() {
        val json = request(singleLine, codeLlama)

        assertEquals("<PRE> <SUF>)\n <MID> println(", json.string("prompt"))
        assertEquals("true", json.string("raw"))
        assertFalse("suffix" in json)
    }

    @Test
    fun `codellama request leaves out the spaces and tabs before the caret`() {
        val json = request(CompletionContext(prefix = "val x = \t", suffix = "\n"), codeLlama)

        assertEquals("<PRE> <SUF>\n <MID> val x =", json.string("prompt"))
    }

    @Test
    fun `codellama request in the middle of a word or on a blank line keeps the order of the template`() {
        for (context in listOf(CompletionContext(prefix = "MathMisc.fiv", suffix = ");\n"), multiLine)) {
            val json = request(context, codeLlama)

            assertEquals(context.prefix, json.string("prompt"))
            assertEquals(context.suffix, json.string("suffix"))
            assertFalse("raw" in json)
        }
    }

    @Test
    fun `request for another model keeps the whitespace before the caret`() {
        assertEquals("val x = \t", request(CompletionContext(prefix = "val x = \t", suffix = "\n")).string("prompt"))
    }

    @Test
    fun `completion at the caret leaves out the whitespace that the codellama prompt leaves out`() {
        val afterSpace = CompletionContext(prefix = "val x = ", suffix = "\n")
        fun completion(generated: String, context: CompletionContext = afterSpace, info: ModelInfo = codeLlama) =
            OllamaProtocol.completionAtCaret(generated, context, info)

        assertEquals("1 + 2", completion(" 1 + 2"))
        assertEquals("1 + 2", completion("1 + 2"))
        assertEquals(" 1", completion("  1"))
        assertEquals(" 1 + 2", completion(" 1 + 2", info = ModelInfo.UNKNOWN))
        assertEquals("    return 1", completion("    return 1", context = multiLine))
    }

    @Test
    fun `empty suffix is sent as a newline to stay in fill-in-the-middle mode`() {
        val json = request(CompletionContext(prefix = "val x = ", suffix = ""))

        assertEquals("\n", json.getValue("suffix").jsonPrimitive.content)
    }

    @Test
    fun `multi-line request stops at a blank line`() {
        val json = request(multiLine)

        assertEquals("128", json.option("num_predict").jsonPrimitive.content)
        assertEquals(listOf(" <EOT>", "<EOT>", "\n\n"), json.stops())
    }

    @Test
    fun `single-line request also stops at the end of the line`() {
        val json = request(singleLine)

        assertEquals("48", json.option("num_predict").jsonPrimitive.content)
        assertEquals(listOf(" <EOT>", "<EOT>", "\n\n", "\n"), json.stops())
    }

    @Test
    fun `model stops come after the end of text with its space and are not repeated`() {
        val json = request(multiLine, ModelInfo(stops = listOf("<|endoftext|>", "<EOT>"), codeLlamaInfill = false))

        assertEquals(listOf(" <EOT>", "<|endoftext|>", "<EOT>", "\n\n"), json.stops())
    }

    @Test
    fun `show request names the model`() {
        assertEquals("""{"model":"qwen2.5-coder:1.5b"}""", OllamaProtocol.modelRequest("qwen2.5-coder:1.5b"))
    }

    @Test
    fun `parses stop parameters of a model`() {
        val response = """
            {"parameters": "stop                           \"<|endoftext|>\"\nstop                           \"<|fim_pad|>\"\nstop                           \"\\n\\n\"\ntemperature                    0.1"}
        """.trimIndent()

        assertEquals(listOf("<|endoftext|>", "<|fim_pad|>", "\n\n"), OllamaProtocol.parseModel(response).stops)
    }

    @Test
    fun `model without parameters has no stops`() {
        assertEquals(ModelInfo.UNKNOWN, OllamaProtocol.parseModel("""{"capabilities": ["completion", "insert"]}"""))
        assertEquals(emptyList(), OllamaProtocol.parseModel("""{"parameters": "rope_frequency_base   1e+06"}""").stops)
    }

    @Test
    fun `recognizes the infilling template of codellama`() {
        val codeLlama = """{"template": "{{- if .Suffix }}<PRE> {{ .Prompt }} <SUF>{{ .Suffix }} <MID>\n{{- else }}{{ .Prompt }}\n{{- end }}"}"""
        val qwen = """{"template": "{{- if .Suffix }}<|fim_prefix|>{{ .Prompt }}<|fim_suffix|>{{ .Suffix }}<|fim_middle|>"}"""

        assertTrue(OllamaProtocol.parseModel(codeLlama).codeLlamaInfill)
        assertFalse(OllamaProtocol.parseModel(qwen).codeLlamaInfill)
    }

    @Test
    fun `parses a stream chunk`() {
        val chunk = OllamaProtocol.parseChunk("""{"model":"m","response":" b","done":false}""")

        assertEquals(GenerateChunk(response = " b", done = false, doneReason = null, error = null), chunk)
    }

    @Test
    fun `parses the final stream chunk`() {
        val chunk = OllamaProtocol.parseChunk("""{"response":"","done":true,"done_reason":"length","context":[1,2,3]}""")

        assertTrue(chunk.done)
        assertEquals("length", chunk.doneReason)
    }

    @Test
    fun `parses an error in the stream`() {
        assertEquals("runner crashed", OllamaProtocol.parseChunk("""{"error":"runner crashed"}""").error)
    }

    @Test
    fun `malformed chunk is an IO failure`() {
        assertFailsWith<IOException> { OllamaProtocol.parseChunk("404 page not found") }
    }

    @Test
    fun `field of another type is an IO failure`() {
        assertFailsWith<IOException> { OllamaProtocol.parseChunk("""{"error":{"code":500,"message":"boom"}}""") }
        assertFailsWith<IOException> { OllamaProtocol.parseChunk("""{"response":["a"],"done":false}""") }
        assertFailsWith<IOException> { OllamaProtocol.parseChunk("""{"response":"a","done":"no"}""") }
        assertFailsWith<IOException> { OllamaProtocol.parseModel("""{"parameters":{"stop":["</s>"]}}""") }
    }

    @Test
    fun `parses error bodies`() {
        assertEquals("model 'nope:1b' not found", OllamaProtocol.parseError("""{"error":"model 'nope:1b' not found"}"""))
        assertNull(OllamaProtocol.parseError("404 page not found"))
        assertNull(OllamaProtocol.parseError("""{"error":{"code":404,"message":"File Not Found"}}"""))
    }
}
