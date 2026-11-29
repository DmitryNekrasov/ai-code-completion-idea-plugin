package com.aicc.aicodecompletionideaplugin.completion

/** The text around the caret that the model sees: it fills in the gap between [prefix] and [suffix]. */
data class CompletionContext(val prefix: String, val suffix: String) {
    val restOfLine: String = suffix.substringBefore('\n')

    /** In the middle of a line, a completion must not go past the end of that line. */
    val singleLine: Boolean = restOfLine.isNotBlank()

    companion object {
        private const val PREFIX_LENGTH = 4096
        private const val PREFIX_STEP = 1024
        private const val DENSE_PREFIX_STEP = 256
        private const val SUFFIX_LENGTH = 600

        /**
         * Ollama's default context is 4096 tokens. When the prompt and the generated tokens don't fit, Ollama cuts the
         * prompt from its start, so its prompt cache misses on every keystroke. Ordinary code reaches the character
         * limits above first, and these budgets cut dense text, such as a table of numbers or prose outside ASCII.
         */
        private const val PREFIX_TOKENS = 2048
        private const val SUFFIX_TOKENS = 256

        /**
         * Cuts the context around [caretOffset] out of [text], or returns null when there is only whitespace before the
         * caret. Only the text near the caret is read, so this is cheap even for a huge single-line file.
         *
         * The prefix starts at the beginning of a line and that start moves only in [PREFIX_STEP] steps as the caret
         * advances, or in [DENSE_PREFIX_STEP] steps in dense text, so consecutive requests share their beginning and
         * Ollama reuses the evaluated prompt instead of evaluating all of it again on every keystroke.
         */
        fun around(text: CharSequence, caretOffset: Int): CompletionContext? {
            val prefix = text.substring(text.wholeCharAt(prefixStart(text, caretOffset)), caretOffset)
            if (prefix.isBlank()) return null
            val suffix = text.substring(caretOffset, text.wholeCharAt(suffixEnd(text, caretOffset)))
            return CompletionContext(prefix, suffix)
        }

        /**
         * The start of the line with the first anchor from which the prefix is within [PREFIX_TOKENS]. The anchors are
         * the multiples of [PREFIX_STEP] from about [PREFIX_LENGTH] before the caret to [PREFIX_STEP] before it, so
         * that the prefix never shrinks to a few characters. Text that is too dense for all of them gets
         * [densePrefixStart].
         */
        private fun prefixStart(text: CharSequence, caretOffset: Int): Int {
            var anchor = (caretOffset - PREFIX_LENGTH).coerceAtLeast(0) / PREFIX_STEP * PREFIX_STEP
            do {
                val lineStart = lineStartNear(text, anchor)
                if (fitsInto(PREFIX_TOKENS, text, lineStart, caretOffset)) return lineStart
                anchor += PREFIX_STEP
            } while (anchor + PREFIX_STEP <= caretOffset)
            return densePrefixStart(text, caretOffset)
        }

        /**
         * As much text as [PREFIX_TOKENS] allows, cut at the first line start after a multiple of [DENSE_PREFIX_STEP],
         * or at that multiple.
         */
        private fun densePrefixStart(text: CharSequence, caretOffset: Int): Int {
            var start = caretOffset
            var quarters = 0
            while (start > 0) {
                quarters += quarterTokens(text[start - 1])
                if (quarters > PREFIX_TOKENS * 4) break
                start--
            }
            // A character takes at most 3 tokens, so more than 600 characters fit and the cut is well before the caret.
            val step = (start + DENSE_PREFIX_STEP - 1) / DENSE_PREFIX_STEP * DENSE_PREFIX_STEP
            for (i in step until step + DENSE_PREFIX_STEP) {
                if (text[i] == '\n') return i + 1
            }
            return step
        }

        /**
         * The start of the line that contains [anchor], or [anchor] itself when that line starts more than
         * [PREFIX_STEP] before it, so that a whole minified file that happens to be one line is not pulled in.
         */
        private fun lineStartNear(text: CharSequence, anchor: Int): Int {
            for (i in anchor - 1 downTo (anchor - PREFIX_STEP - 1).coerceAtLeast(0)) {
                if (text[i] == '\n') return i + 1
            }
            return if (anchor <= PREFIX_STEP) 0 else anchor
        }

        private fun fitsInto(budget: Int, text: CharSequence, start: Int, end: Int): Boolean {
            var quarters = 0
            for (i in start until end) {
                quarters += quarterTokens(text[i])
                if (quarters > budget * 4) return false
            }
            return true
        }

        /** Up to [SUFFIX_LENGTH] characters and [SUFFIX_TOKENS] tokens after the caret, cut at a line break if any. */
        private fun suffixEnd(text: CharSequence, caretOffset: Int): Int {
            val limit = (caretOffset + SUFFIX_LENGTH).coerceAtMost(text.length)
            var quarters = 0
            var end = caretOffset
            while (end < limit) {
                quarters += quarterTokens(text[end])
                if (quarters > SUFFIX_TOKENS * 4) break
                end++
            }
            if (end == text.length) return end
            for (i in end - 1 downTo caretOffset) {
                if (text[i] == '\n') return i + 1
            }
            return end
        }
    }
}

/** Moves [index] past the second half of a surrogate pair, so that a cut never sends half of a character. */
private fun CharSequence.wholeCharAt(index: Int): Int {
    val splitsPair = index in 1 until length && this[index].isLowSurrogate() && this[index - 1].isHighSurrogate()
    return if (splitsPair) index + 1 else index
}

/**
 * A cautious guess of how many tokens a llama-style tokenizer makes of [c], in quarters of a token. About four letters
 * make a token, while every digit, punctuation mark and line break can be a token of its own. A character outside
 * ASCII takes at most a token per byte of its UTF-8 encoding, which is what the tokenizer falls back to when it has no
 * token for the character.
 */
private fun quarterTokens(c: Char): Int = when {
    c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c == ' ' || c == '\t' -> 1
    c < '\u0080' -> 4
    // Two bytes, or one half of the four bytes of a surrogate pair.
    c < '\u0800' || c.isSurrogate() -> 8
    else -> 12
}
