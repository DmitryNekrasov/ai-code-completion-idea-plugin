/**
 * Decides from the characters around the caret whether a completion is worth requesting.
 *
 * It skips these positions:
 *
 * 1. If caret is inside literal:
 *      int x = 12|3;
 *      String str = "Hell|o, world!";
 *
 * 2. If caret is inside identifier or keyword:
 *      int myAm|azingVariable = 123;
 *      System.out.prin|tln();
 *      bool|ean f = true;
 *
 * 3. If caret is after semicolon:
 *      int x = 123;|
 *
 * 4. If caret is after left brace:
 *      if (condition) {|
 *
 * 5. If caret is after right brace:
 *      if (condition) {}|
 *
 * 6. If caret is before left parenthesis:
 *      System.out.println|();
 *
 * 7. If caret is after right parenthesis:
 *     static void myMethod()|
 *
 * 8. If caret is at the boundary of a string literal:
 *     String str1 = "Hello, world!|";
 *     String str2 = "|Hello, world!";
 *
 * 9. If caret is at the boundary of a char literal:
 *     char c1 = 'a|';
 *     char c2 = '|a';
 *
 * 10. If caret is at the end of a digital literal:
 *     int x = 123|;
 *     long y = 123L|;
 *     float z = 123.45f|;
 *     int a = 123| + 456|;
 *     int b = 123|*456|;
 */
package com.aicc.aicodecompletionideaplugin.completion

/**
 * Whether no completion should be requested at the caret, where [offset] is the index of the character
 * right before the caret. Positions outside the text read as a line break.
 */
fun CharSequence.shouldBeSkippedOnPosition(offset: Int) = checkElementUnderCaret(this, offset) {
    afterSemicolon()
            || afterLBrace()
            || afterRBrace()
            || beforeLParenthesis()
            || afterRParenthesis()
            || insideIdentifier()
            || atTheBoundaryOfStringLiteral()
            || atTheBoundaryOfCharLiteral()
            || atTheEndOfDigitalLiteral()
}

private fun Pair<Char, Char>.afterSemicolon(): Boolean {
    return first == ';'
}

private fun Pair<Char, Char>.afterLBrace(): Boolean {
    return first == '{'
}

private fun Pair<Char, Char>.afterRBrace(): Boolean {
    return first == '}'
}

private fun Pair<Char, Char>.beforeLParenthesis(): Boolean {
    return second == '('
}

private fun Pair<Char, Char>.afterRParenthesis(): Boolean {
    return first == ')'
}

private fun Pair<Char, Char>.insideIdentifier(): Boolean {
    return first.isLetterOrDigit() && second.isLetterOrDigit()
}

private fun Pair<Char, Char>.atTheBoundaryOfStringLiteral(): Boolean {
    return first == '"' || second == '"'
}

private fun Pair<Char, Char>.atTheBoundaryOfCharLiteral(): Boolean {
    return first == '\'' || second == '\''
}

/**
 * The character before the caret is a digit or a long/float suffix (`L`, `f`), and the one after it ends the literal:
 * a semicolon, a space, or an arithmetic or logical operator.
 */
private fun Pair<Char, Char>.atTheEndOfDigitalLiteral(): Boolean {
    fun Char.isArithmeticOperator() = this == '+' || this == '-' || this == '*' || this == '/'
    fun Char.isLogicalOperator() = this == '&' || this == '|' || this == '!' || this == '=' || this == '<' || this == '>'
    return (first.isDigit() || first == 'L' || first == 'f')
            && (second == ';' || second == ' ' || second.isArithmeticOperator() || second.isLogicalOperator())
}

private fun checkElementUnderCaret(
    text: CharSequence,
    offset: Int,
    satisfySkippedCriteria: Pair<Char, Char>.() -> Boolean
): Boolean {
    val beforeCaretChar = if (offset in 0..text.lastIndex) text[offset] else '\n'
    val afterCaretChar = if (offset + 1 in 0..text.lastIndex) text[offset + 1] else '\n'
    return (beforeCaretChar to afterCaretChar).satisfySkippedCriteria()
}
