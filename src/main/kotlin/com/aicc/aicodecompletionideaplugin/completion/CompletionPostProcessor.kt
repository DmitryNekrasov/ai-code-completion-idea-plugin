package com.aicc.aicodecompletionideaplugin.completion

/** Turns raw model output into the text shown at the caret. Leading whitespace is always kept: it is meaningful. */
object CompletionPostProcessor {
    private const val MAX_LINES = 8
    private const val TOKEN_LIMIT_REACHED = "length"
    private val BRACKETS = mapOf(')' to '(', ']' to '[', '}' to '{')

    /** End-of-text and fill-in-the-middle markers that models sometimes print as plain text. */
    private val SENTINELS = listOf(
        // codellama prints its end of text as one token with the space.
        " <EOT>",
        "<EOT>",
        "<|endoftext|>",
        "<|fim_prefix|>",
        "<|fim_suffix|>",
        "<|fim_middle|>",
        "<|fim_pad|>",
        "<|file_sep|>",
        "<|file_separator|>",
        "<fim_prefix>",
        "<fim_suffix>",
        "<fim_middle>",
        "<file_sep>",
        "<|im_end|>",
    )

    /** Whether generating more is pointless because nothing after this point would be shown. */
    fun isEnough(text: CharSequence): Boolean =
        text.count { it == '\n' } >= MAX_LINES || SENTINELS.any { text.contains(it) }

    fun process(generation: Generation, context: CompletionContext): String? {
        // The document only has line feeds, and inserting a carriage return into it fails.
        val raw = generation.text.replace("\r\n", "\n").replace('\r', '\n')
        val sentinel = SENTINELS.map { raw.indexOf(it) }.filter { it >= 0 }.minOrNull()
        val text = if (sentinel == null) raw else raw.substring(0, sentinel)
        val completion = if (context.singleLine) {
            completeLine(text, context)
        } else {
            completeLines(text, context, cutByTokenLimit = sentinel == null && generation.doneReason == TOKEN_LIMIT_REACHED)
        }
        return completion.ifBlank { null }
    }

    /**
     * Keeps the first line, without its end if the rest of the caret line starts with that end, like `;` of `alue();`
     * in `int x = v|;` or `)` of `x > 0)` in `if (|) {`: the suggestion is inserted right before the rest, so that end
     * would show up twice in a row.
     *
     * An end that closes a bracket opened earlier in the suggestion, like `)` in `getName()`, belongs to the suggestion
     * and is kept. A bracket that closes one opened before the caret, when the rest of the line starts with it, ends the
     * suggestion together with what follows it, like `) {` of `10; i++) {` in `for (int i = 0; i < |)`, since the rest
     * of the line closes that bracket already. The whitespace at the end of what is kept separates it from the rest of
     * the line, so it stays as far as the rest of the line doesn't start with its own, like the space of `b, ` before
     * `c)` or of `1 + ` before a repeated `value;`.
     */
    private fun completeLine(text: String, context: CompletionContext): String {
        val firstLine = text.substringBefore('\n')
        val rest = context.restOfLine.trim()
        val brackets = brackets(context.prefix.substringAfterLast('\n'), firstLine, context.restOfLine)
        val end = brackets.outerClosers.firstOrNull { rest.startsWith(firstLine[it]) } ?: firstLine.length
        val line = firstLine.substring(0, end)
        val trimmed = line.trimEnd(' ', '\t')
        val repeated = (minOf(trimmed.length, rest.length) downTo 1).firstOrNull { length ->
            val start = trimmed.length - length
            rest.startsWith(trimmed.substring(start)) &&
                brackets.pairs.none { (closer, opener) -> closer in start..<trimmed.length && opener < start }
        }
        val kept = if (repeated == null) line else trimmed.dropLast(repeated)
        val spaces = minOf(kept.takeLastWhile(::isSpace).length, context.restOfLine.takeWhile(::isSpace).length)
        return kept.dropLast(spaces)
    }

    /**
     * The brackets of [line] that close one opened before them. [pairs] maps the index of a bracket that closes one
     * opened earlier in [line] to the index of that opener, and [outerClosers] are the indexes of brackets that close
     * one opened before the caret.
     */
    private class Brackets(val pairs: Map<Int, Int>, val outerClosers: List<Int>)

    /**
     * Reads [lineBeforeCaret] first, so that the brackets opened before the caret and a literal the caret is in are
     * known. Brackets in double-quoted literals don't count. `<` counts only when a `>` closes it, as in `List<Int>`:
     * on its own it is a comparison.
     */
    private fun brackets(lineBeforeCaret: String, line: String, restOfLine: String): Brackets {
        val text = lineBeforeCaret + line
        val ignoredQuotes = mutableSetOf<Int>()
        while (true) {
            val (brackets, openQuote) = scanBrackets(text, lineBeforeCaret.length, ignoredQuotes)
            // A quote that nothing on the line closes, like the one in `'"'`, opens no literal.
            if (openQuote == null || '"' in restOfLine) return brackets
            ignoredQuotes += openQuote
        }
    }

    /** The [Brackets] of the part of [text] from [offset], and the start of a literal still open at its end, if any. */
    private fun scanBrackets(text: String, offset: Int, ignoredQuotes: Set<Int>): Pair<Brackets, Int?> {
        val pairs = mutableMapOf<Int, Int>()
        val outerClosers = mutableListOf<Int>()
        val opened = ArrayDeque<Int>()
        fun innermost() = opened.lastOrNull()?.let { text[it] }
        fun close(index: Int) {
            val opener = opened.removeLast()
            if (opener >= offset) {
                pairs[index - offset] = opener - offset
            } else if (index >= offset) {
                outerClosers += index - offset
            }
        }
        var literalStart: Int? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                literalStart != null -> if (c == '\\') i++ else if (c == '"') literalStart = null
                c == '"' && i !in ignoredQuotes -> literalStart = i
                c in BRACKETS.values || c == '<' -> opened.addLast(i)
                // Not the end of `->` or `=>`.
                c == '>' -> if (innermost() == '<' && text[i - 1] != '-' && text[i - 1] != '=') close(i)
                c in BRACKETS -> {
                    while (innermost() == '<') opened.removeLast()
                    if (innermost() == BRACKETS[c]) close(i)
                }
            }
            i++
        }
        return Brackets(pairs, outerClosers) to literalStart
    }

    private fun isSpace(c: Char) = c == ' ' || c == '\t'

    private fun completeLines(text: String, context: CompletionContext, cutByTokenLimit: Boolean): String {
        var lines = text.split('\n')
        if (cutByTokenLimit && lines.size > 1) lines = lines.dropLast(1)
        // A line break at the end leaves a blank last line, which no line of the suffix would match.
        lines = lines.take(MAX_LINES).dropLastWhile { it.isBlank() }
        return lines.take(firstRepeatedLine(lines, context)).joinToString("\n").trimEnd()
    }

    /**
     * The index of the first of [lines] that repeats the line of code that follows the caret, such as the closing
     * brace of the enclosing block, or the size of [lines]. The model has written past the gap then, and what follows
     * repeats the suffix or replaces it. Lines are compared with their indentation, so a brace that closes a block
     * opened by the completion itself is not mistaken for the one in the suffix.
     */
    private fun firstRepeatedLine(lines: List<String>, context: CompletionContext): Int {
        val caretLineStart = context.prefix.substringAfterLast('\n')
        val following = context.suffix.lines().drop(1).map { it.trimEnd() }.firstOrNull { it.isNotEmpty() }
        val repeated = lines.indices.firstOrNull { i ->
            (if (i == 0) caretLineStart + lines[i] else lines[i]).trimEnd() == following
        }
        return repeated ?: lines.size
    }
}
