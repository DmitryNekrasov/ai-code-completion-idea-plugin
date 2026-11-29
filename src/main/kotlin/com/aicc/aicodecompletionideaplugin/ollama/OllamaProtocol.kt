package com.aicc.aicodecompletionideaplugin.ollama

import com.aicc.aicodecompletionideaplugin.completion.CompletionContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** One line of the NDJSON stream returned by `/api/generate`. */
internal data class GenerateChunk(
    val response: String,
    val done: Boolean,
    val doneReason: String?,
    val error: String?,
)

/** A response that doesn't look like one from Ollama. */
internal class UnexpectedResponseException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Request and response bodies of the Ollama `/api/generate` and `/api/show` endpoints. */
internal object OllamaProtocol {
    private const val TEMPERATURE = 0.2
    private const val SINGLE_LINE_TOKENS = 48
    private const val MULTI_LINE_TOKENS = 128

    /**
     * codellama prints its end of text as one token with the space, so stopping at `<EOT>` would leave that space at
     * the end of the completion, where it can't be told from a space that the model meant. It goes before any `<EOT>`
     * because some Ollama versions cut the text at the first listed stop that it contains.
     */
    private const val END_OF_TEXT = " <EOT>"
    private val COMMON_STOPS = listOf("<EOT>", "\n\n")
    private val STOP_PARAMETER = Regex("""stop\s+(.+)""")

    fun generateRequest(model: String, context: CompletionContext, modelStops: List<String>): String {
        // Request stops replace the model's own ones, so the model's sentinels must be repeated here.
        val lineEnd = if (context.singleLine) listOf("\n") else emptyList()
        val stops = listOf(END_OF_TEXT) + modelStops + COMMON_STOPS + lineEnd
        return buildJsonObject {
            put("model", model)
            put("prompt", context.prefix)
            // With an empty suffix Ollama falls back to plain completion, which garbles the indentation.
            put("suffix", context.suffix.ifEmpty { "\n" })
            put("stream", true)
            putJsonObject("options") {
                put("temperature", TEMPERATURE)
                put("num_predict", if (context.singleLine) SINGLE_LINE_TOKENS else MULTI_LINE_TOKENS)
                putJsonArray("stop") { stops.distinct().forEach { add(it) } }
            }
        }.toString()
    }

    /** The body of `/api/show`, and of `/api/generate` without a prompt, which only loads the model. */
    fun modelRequest(model: String): String = buildJsonObject { put("model", model) }.toString()

    /** Reads the `stop` lines of the `parameters` text, for example `stop    "<|endoftext|>"`. */
    fun parseStops(showResponse: String): List<String> {
        val parameters = parseObject(showResponse).string("parameters") ?: return emptyList()
        return parameters.lines().mapNotNull { STOP_PARAMETER.matchEntire(it.trim())?.groupValues?.get(1) }.map(::unquote)
    }

    fun parseChunk(line: String): GenerateChunk {
        val json = parseObject(line)
        return GenerateChunk(
            response = json.string("response").orEmpty(),
            done = json.boolean("done") ?: false,
            doneReason = json.string("done_reason"),
            error = json.string("error"),
        )
    }

    /** Returns the message of an `{"error": "..."}` body, or null when the body is something else. */
    fun parseError(body: String): String? =
        try {
            parseObject(body).string("error")
        } catch (_: IOException) {
            null
        }

    private fun parseObject(text: String): JsonObject =
        try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: IllegalArgumentException) {
            throw UnexpectedResponseException("Unexpected response from Ollama: ${text.take(100)}", e)
        }

    /** The value of a string field, or null when there is none. A value of another type is unexpected. */
    private fun JsonObject.string(key: String): String? {
        val value = get(key)
        if (value == null || value is JsonNull) return null
        return (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw unexpectedField(key, value)
    }

    private fun JsonObject.boolean(key: String): Boolean? {
        val value = get(key)
        if (value == null || value is JsonNull) return null
        return (value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: throw unexpectedField(key, value)
    }

    private fun unexpectedField(key: String, value: JsonElement) =
        UnexpectedResponseException("Unexpected `$key` in a response from Ollama: ${value.toString().take(100)}")

    /** Ollama prints the values Go-quoted, which matches JSON string syntax for everything a stop can contain. */
    private fun unquote(value: String): String =
        try {
            Json.parseToJsonElement(value).jsonPrimitive.content
        } catch (_: IllegalArgumentException) {
            value.removeSurrounding("\"")
        }
}
