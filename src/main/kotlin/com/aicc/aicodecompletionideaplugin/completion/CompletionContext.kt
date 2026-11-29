package com.aicc.aicodecompletionideaplugin.completion

/** The text around the caret that the model sees: it fills in the gap between [prefix] and [suffix]. */
data class CompletionContext(val prefix: String, val suffix: String) {
    val restOfLine: String = suffix.substringBefore('\n')

    /** In the middle of a line, a completion must not go past the end of that line. */
    val singleLine: Boolean = restOfLine.isNotBlank()

    companion object {
        private const val PREFIX_LENGTH = 4096
        private const val PREFIX_STEP = 1024
        private const val SUFFIX_LENGTH = 600

        /**
         * Ollama's default context is 4096 tokens. When the prompt and the generated tokens don't fit, Ollama cuts the
         * prompt from its start, so its prompt cache misses on every keystroke. Ordinary code reaches the character
         * limits above first, and these budgets cut dense text, such as a table of numbers or prose outside ASCII. The
         * last [PREFIX_STEP] characters before the caret are never cut, even when they take up to 3072 tokens, because
         * then the start would move on every keystroke. With the suffix and the generated tokens they still fit.
         */
        private const val PREFIX_TOKENS = 2048
        private const val SUFFIX_TOKENS = 256

        /**
         * Cuts the context around [caretOffset] out of [text], or returns null when there is only whitespace before the
         * caret. Only the text near the caret is read, so this is cheap even for a huge single-line file.
         *
         * The prefix starts at the beginning of a line and that start moves only in [PREFIX_STEP] steps as the caret
         * advances, so consecutive requests share their beginning and Ollama reuses the evaluated prompt instead of
         * evaluating all of it again on every keystroke.
         */
        fun around(text: CharSequence, caretOffset: Int): CompletionContext? {
            val prefix = text.substring(text.wholeCharAt(prefixStart(text, caretOffset)), caretOffset)
            if (prefix.isBlank()) return null
            val suffix = text.substring(caretOffset, text.wholeCharAt(suffixEnd(text, caretOffset)))
            return CompletionContext(prefix, suffix)
        }

        /**
         * The first of the possible starts that keeps the prefix within [PREFIX_TOKENS], or the last one when none
         * does. The possible starts are the anchors every [PREFIX_STEP] characters from about [PREFIX_LENGTH] before
         * the caret, each preceded by the start of its line.
         */
        private fun prefixStart(text: CharSequence, caretOffset: Int): Int {
            var anchor = (caretOffset - PREFIX_LENGTH).coerceAtLeast(0) / PREFIX_STEP * PREFIX_STEP
            while (true) {
                val lineStart = lineStartNear(text, anchor)
                if (fitsInto(PREFIX_TOKENS, text, lineStart, caretOffset)) return lineStart
                if (anchor + PREFIX_STEP > caretOffset) return anchor
                if (lineStart < anchor && fitsInto(PREFIX_TOKENS, text, anchor, caretOffset)) return anchor
                anchor += PREFIX_STEP
            }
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
 * make a token, while every digit, punctuation mark and line break can be a token of its own, and a character outside
 * ASCII can take up to three byte tokens.
 */
private fun quarterTokens(c: Char): Int = when (c) {
    in 'a'..'z', in 'A'..'Z', '_', ' ', '\t' -> 1
    in '\u0000'..'\u007F' -> 4
    else -> 12
}
