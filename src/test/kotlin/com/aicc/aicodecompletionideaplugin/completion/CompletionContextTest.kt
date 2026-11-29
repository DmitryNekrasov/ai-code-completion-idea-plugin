package com.aicc.aicodecompletionideaplugin.completion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompletionContextTest {
    /** About 20 KB of code with lines of 47 characters. */
    private val largeText = "    val total = order.items.sumOf { it.price }\n".repeat(430)

    /** About 20 KB of numbers, which take about a token per character. */
    private val denseText = "    {0.1234, 0.5678, 0.9012, 0.3456},\n".repeat(530)

    /** Korean prose, of which the codellama tokenizer makes [KOREAN_TOKENS] tokens, about 1.5 per character. */
    private val korean = "이 플러그인은 로컬 Ollama 서버를 사용하여 코드를 자동으로 완성합니다. " +
        "커서 위치의 앞과 뒤에 있는 텍스트를 모델에 보내고, 모델이 그 사이에 들어갈 코드를 제안합니다.\n" +
        "설치하려면 설정에서 플러그인 메뉴를 열고 디스크에서 설치를 선택한 다음 빌드된 압축 파일을 고르세요. " +
        "서버 주소와 모델 이름은 도구 메뉴의 설정 페이지에서 바꿀 수 있습니다.\n"

    /**
     * Telugu prose, of which the codellama tokenizer makes [TELUGU_TOKENS] tokens, about 2.5 per character: it has
     * tokens for only a few Telugu letters and splits the others into a token per UTF-8 byte.
     */
    private val telugu = "ఈ ప్లగిన్ స్థానిక ఒల్లామా సర్వర్ సహాయంతో కోడ్‌ను పూర్తి చేస్తుంది. " +
        "ఇది కర్సర్ ముందు మరియు తర్వాత ఉన్న వచనాన్ని మోడల్‌కు పంపుతుంది, మోడల్ మధ్యలో రావలసిన కోడ్‌ను సూచిస్తుంది.\n" +
        "సూచన బూడిద రంగు అక్షరాలలో కనిపిస్తుంది మరియు ట్యాబ్ కీ నొక్కితే అంగీకరించబడుతుంది. " +
        "సర్వర్ అందుబాటులో లేకపోతే, స్థితి పట్టీలోని విడ్జెట్ సమస్యను తెలియజేస్తుంది.\n"

    private fun contextAt(text: CharSequence, caretOffset: Int) = assertNotNull(CompletionContext.around(text, caretOffset))

    private fun prefixStart(caretOffset: Int, text: String = largeText) =
        caretOffset - contextAt(text, caretOffset).prefix.length

    /** At most the tokens that llama-style tokenizers make of a table of numbers: one per character but spaces. */
    private fun tableTokens(text: String) = text.count { it != ' ' }

    @Test
    fun `takes the whole text of a small file`() {
        val text = "fun f() {\n    val x = 1\n}\n"

        val context = contextAt(text, text.indexOf("1"))

        assertEquals(CompletionContext("fun f() {\n    val x = ", "1\n}\n"), context)
    }

    @Test
    fun `no context when only whitespace precedes the caret`() {
        assertNull(CompletionContext.around("fun f() {}", 0))
        assertNull(CompletionContext.around("  \n    foo()", 5))
    }

    @Test
    fun `prefix of a large file starts at a line about 4 KB before the caret`() {
        val start = prefixStart(9000)

        assertEquals('\n', largeText[start - 1])
        assertTrue(9000 - start in 4096..6144, "prefix length ${9000 - start}")
    }

    @Test
    fun `prefix start stays put while typing so the prompt cache stays warm`() {
        val start = prefixStart(9000)

        assertTrue((9000..9200).all { prefixStart(it) == start })
        assertNotEquals(start, prefixStart(9000 + 1100))
    }

    @Test
    fun `only the text near the caret is read, even in a huge single-line file`() {
        val line = "x".repeat(1_000_000)
        var reads = 0
        val text = object : CharSequence {
            override val length get() = line.length

            override fun get(index: Int): Char {
                reads++
                return line[index]
            }

            override fun subSequence(startIndex: Int, endIndex: Int) = line.subSequence(startIndex, endIndex)
        }

        val context = contextAt(text, line.length / 2)

        assertTrue(context.prefix.length <= 4096 + 1024)
        assertEquals(600, context.suffix.length)
        assertTrue(reads < 10_000, "read $reads characters")
    }

    @Test
    fun `prefix of dense text is cut to fit the context of the model`() {
        val start = prefixStart(9500, denseText)

        assertEquals('\n', denseText[start - 1])
        assertTrue(tableTokens(denseText.substring(start, 9500)) + 128 < 4096)
        assertTrue(9500 - start >= 1024, "prefix length ${9500 - start}")
    }

    @Test
    fun `prefix start of dense text still moves in steps while typing`() {
        val starts = (9000..12000).map { prefixStart(it, denseText) }

        assertEquals(starts.sorted(), starts)
        assertTrue(starts.distinct().size <= 3000 / 256 + 2, "${starts.distinct().size} different starts")
    }

    @Test
    fun `prefix of code full of punctuation starts at a line near a 1 KB anchor`() {
        val text = "        assertEquals(\"a + b\", process(\" a + b\", CompletionContext(\"x(\", \")\\n\")))\n".repeat(200)
        val starts = (9000..12000).map { prefixStart(it, text) }

        assertTrue(starts.all { text[it - 1] == '\n' })
        // At most 2 starts for each of the 4 anchors that the carets pass: the line of the anchor while the prefix from
        // there fits, then the line of the next anchor.
        assertTrue(starts.distinct().size <= 8, "${starts.distinct().size} different starts")
    }

    @Test
    fun `prefix of dense text never shrinks to a few characters`() {
        // Prose in one long line, so no line start is near any cut.
        val text = korean.replace('\n', ' ').repeat(40)

        for (caretOffset in 1000..text.length) {
            val prefix = contextAt(text, caretOffset).prefix
            assertTrue(prefix.length >= 400, "prefix of ${prefix.length} characters at $caretOffset")
        }
    }

    @Test
    fun `suffix of dense text is cut to fit the context of the model`() {
        val suffix = contextAt(denseText, 10).suffix

        assertTrue(tableTokens(suffix) <= 256)
        assertTrue(suffix.length in 100..400, "suffix length ${suffix.length}")
        assertTrue(suffix.endsWith("},\n"))
    }

    /** The most tokens that the context takes anywhere in a long text made of [prose], by its count of [proseTokens]. */
    private fun maxContextTokens(prose: String, proseTokens: Int): Int {
        val text = prose.repeat(40)
        return (4000..text.length step 50).maxOf { caretOffset ->
            val context = contextAt(text, caretOffset)
            (context.prefix.length + context.suffix.length) * proseTokens / prose.length
        }
    }

    @Test
    fun `context of Korean prose fits into the context of the model`() {
        val tokens = maxContextTokens(korean, KOREAN_TOKENS)

        assertTrue(tokens + 128 < 4096, "up to about $tokens tokens")
    }

    @Test
    fun `context of Telugu prose fits into the context of the model`() {
        val tokens = maxContextTokens(telugu, TELUGU_TOKENS)

        assertTrue(tokens + 128 < 4096, "up to about $tokens tokens")
    }

    @Test
    fun `context never cuts a character outside the BMP in half`() {
        // The emoji start at odd offsets, so the anchors, which are multiples of 1024, fall inside them.
        val text = "\n" + "\uD83D\uDE80".repeat(3000)

        for (caretOffset in 1..text.length step 2) {
            val context = CompletionContext.around(text, caretOffset) ?: continue
            assertFalse(context.prefix.first().isLowSurrogate(), "prefix at $caretOffset")
            assertFalse(context.suffix.lastOrNull()?.isHighSurrogate() == true, "suffix at $caretOffset")
        }
    }

    @Test
    fun `suffix ends at a line break about 600 characters after the caret`() {
        val text = "val a = \n" + "    println(message.trim())\n".repeat(40)

        val suffix = contextAt(text, 8).suffix

        assertTrue(suffix.length <= 600)
        assertTrue(suffix.length > 500)
        assertTrue(suffix.endsWith("println(message.trim())\n"))
    }

    @Test
    fun `suffix without line breaks is cut at the limit`() {
        val text = "val a = " + "x".repeat(1000)

        assertEquals(600, contextAt(text, 8).suffix.length)
    }

    @Test
    fun `completes a single line when the rest of the caret line is not blank`() {
        val context = CompletionContext(prefix = "println(", suffix = ")\nfoo()")

        assertEquals(")", context.restOfLine)
        assertTrue(context.singleLine)
    }

    @Test
    fun `completes several lines at the end of a line`() {
        assertFalse(CompletionContext(prefix = "fun f() {", suffix = "  \n}").singleLine)
        assertFalse(CompletionContext(prefix = "fun f() {", suffix = "").singleLine)
    }

    private companion object {
        const val KOREAN_TOKENS = 289
        const val TELUGU_TOKENS = 836
    }
}
