package com.aicc.aicodecompletionideaplugin.completion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompletionPostProcessorTest {
    private val endOfStatement = CompletionContext(prefix = "fun find(email: String): User? {\n    return", suffix = "\n}\n")
    private val emptyBody = CompletionContext(prefix = "fun f(x: Boolean) {\n    ", suffix = "\n}\n")
    private val insideCall = CompletionContext(prefix = "println(", suffix = ")\n")

    private fun process(text: String, context: CompletionContext = endOfStatement, doneReason: String? = "stop") =
        CompletionPostProcessor.process(Generation(text, doneReason), context)

    @Test
    fun `keeps the leading space`() {
        assertEquals(" users.values.find { it.email == email }", process(" users.values.find { it.email == email }"))
    }

    @Test
    fun `keeps a leading line break and the indentation`() {
        val completion = "\n    if (x) {\n        println(x)\n    }"

        assertEquals(completion, process(completion, CompletionContext(prefix = "fun f(x: Boolean) {", suffix = "\n}\n")))
    }

    @Test
    fun `strips the end-of-text marker and everything after it`() {
        assertEquals(" a + b", process(" a + b <EOT> fun g() {}"))
    }

    @Test
    fun `strips the space that is a part of the end-of-text token of codellama`() {
        assertEquals("b, ", process("b,  <EOT>", CompletionContext(prefix = "foo(a, ", suffix = "c)\n")))
        assertEquals("b,", process("b, <EOT>", CompletionContext(prefix = "foo(a, ", suffix = "c)\n")))
    }

    @Test
    fun `strips other model sentinels`() {
        assertEquals(" a", process(" a<|endoftext|>b"))
        assertEquals(" a", process(" a<|file_sep|>src/Main.kt"))
        assertEquals(" a", process(" a<|fim_pad|><|fim_pad|>"))
    }

    @Test
    fun `keeps the closing tag of HTML strikethrough`() {
        val html = CompletionContext(prefix = "<p><s>", suffix = "\n</p>\n")

        assertEquals("\$20</s> \$15", process("\$20</s> \$15", html))
    }

    @Test
    fun `trims trailing spaces and tabs`() {
        assertEquals(" a + b", process(" a + b \t"))
    }

    @Test
    fun `blank completion is no completion`() {
        assertNull(process(""))
        assertNull(process(" <EOT>"))
        assertNull(process("  \n    "))
    }

    @Test
    fun `single-line completion ends with the line`() {
        assertEquals("\"Hello\"", process("\"Hello\"\nprintln(\"World\")", insideCall))
    }

    @Test
    fun `single-line completion drops a repeated rest of the line`() {
        assertEquals("\"Hello\"", process("\"Hello\")", insideCall))
        assertEquals("x > 0", process("x > 0) {", CompletionContext(prefix = "if (", suffix = ") {\n")))
    }

    @Test
    fun `single-line completion drops a repeated rest of the line without brackets`() {
        val beforeSemicolon = CompletionContext(prefix = "        int x = v", suffix = ";\n    }\n}\n")

        assertEquals("alue()", process("alue();", beforeSemicolon))
        assertEquals("x > 0", process("x > 0 {", CompletionContext(prefix = "if ", suffix = " {\n")))
    }

    @Test
    fun `single-line completion drops a repeated start of the rest of the line`() {
        assertEquals("x > 0", process("x > 0)", CompletionContext(prefix = "if (", suffix = ") {\n")))
        assertEquals("a", process("a)", CompletionContext(prefix = "foo(", suffix = ") // c\n")))
        assertEquals("x", process("x,", CompletionContext(prefix = "f(", suffix = ", y)\n")))
    }

    @Test
    fun `single-line completion keeps the space before a repeated end when the rest of the line has none`() {
        assertEquals("1 + ", process("1 + value;", CompletionContext(prefix = "int x = ", suffix = "value;\n")))
        assertEquals("0, ", process("0, 1", CompletionContext(prefix = "listOf(", suffix = "1, 2)\n")))
    }

    @Test
    fun `single-line completion keeps the space that separates it from the rest of the line`() {
        assertEquals("b, ", process("b, ", CompletionContext(prefix = "fun f() = foo(a, ", suffix = "c)\n")))
        assertEquals("1, 2, ", process("1, 2, ", CompletionContext(prefix = "val xs = listOf(", suffix = "3, 4)\n")))
        assertEquals("y > 0 && ", process("y > 0 && ", CompletionContext(prefix = "if (", suffix = "x > 0)\n")))
    }

    @Test
    fun `single-line completion drops the space that the rest of the line starts with`() {
        assertEquals("b,", process("b, ", CompletionContext(prefix = "foo(a, ", suffix = " c)\n")))
    }

    @Test
    fun `single-line completion keeps a closing parenthesis of its own`() {
        assertEquals("os.listdir(path)", process("os.listdir(path)", CompletionContext("files = sorted(", ")\n")))
        assertEquals("getName()", process("getName()", CompletionContext("println(user.", ")\n")))
        assertEquals("et(\"Kotlin\")", process("et(\"Kotlin\")", CompletionContext("println(gre", ")\n")))
    }

    @Test
    fun `single-line completion drops only the closing parentheses that are already there`() {
        assertEquals("baz()", process("baz())", CompletionContext(prefix = "foo(bar(", suffix = "))\n")))
        assertEquals("b", process("b))", CompletionContext(prefix = "f(g(a, ", suffix = "));\n")))
    }

    @Test
    fun `single-line completion ends before a bracket that the rest of the line closes already`() {
        val forHeader = CompletionContext(prefix = "        for (int i = 0; i < ", suffix = ")\n    }\n")

        assertEquals("10; i++", process("10; i++) {", forHeader))
        assertEquals("x > 0", process("x > 0) {", CompletionContext(prefix = "if (", suffix = ")\n")))
        assertEquals("a[i]", process("a[i]] = 0", CompletionContext(prefix = "b[", suffix = "]\n")))
        assertEquals("n && j > 5", process("n && j > 5) {", CompletionContext(prefix = "if (i < ", suffix = ")\n")))
    }

    @Test
    fun `single-line completion keeps a bracket that closes one opened before the caret if the rest of the line does not`() {
        assertEquals("a)", process("a)", CompletionContext(prefix = "foo(", suffix = " // note\n")))
    }

    @Test
    fun `single-line completion pairs the angle brackets of type arguments like brackets`() {
        val typeArguments = CompletionContext(prefix = "val m = HashMap<", suffix = ">()\n")

        assertEquals("String", process("String>", typeArguments))
        assertEquals("String, List<Int>", process("String, List<Int>", typeArguments))
        assertEquals("g(a<b)", process("g(a<b)", insideCall))
    }

    @Test
    fun `single-line completion drops a repeated closing quote`() {
        val insideString = CompletionContext(prefix = "println(\"Hello, ", suffix = "\")\n")

        assertEquals("World", process("World\")", insideString))
        assertEquals("World", process("World\"", insideString))
        assertEquals("World", process("World')", CompletionContext(prefix = "print('Hello, ", suffix = "')\n")))
    }

    @Test
    fun `brackets in a string literal do not close anything`() {
        assertEquals("\"(\"", process("\"(\")", insideCall))
        assertEquals("\"a\\\"(\"", process("\"a\\\"(\")", insideCall))
    }

    @Test
    fun `quote that nothing on the line closes does not hide brackets`() {
        val afterCharLiteral = CompletionContext(prefix = "    if (c == '\"') foo(", suffix = ")\n")

        assertEquals("bar()", process("bar()", afterCharLiteral))
        assertEquals("bar", process("bar)", afterCharLiteral))
    }

    @Test
    fun `apostrophes do not hide brackets`() {
        val rustCall = CompletionContext(prefix = "    let n: &'static str = f(", suffix = ");\n")
        val rustBound = CompletionContext(prefix = "    let f: Box<dyn Fn() + 'static> = Box::new(", suffix = ");\n")

        assertEquals("x", process("x)", rustCall))
        assertEquals("g(y)", process("g(y)", rustCall))
        assertEquals("g(y)", process("g(y)", rustBound))
        assertEquals("(g y')", process("(g y')", CompletionContext("    print (x' + ", ")\n")))
        assertEquals("g(x)", process("g(x)", CompletionContext("// Don't call it with f(", ") here\n")))
    }

    @Test
    fun `single-line completion that only repeats the rest of the line is no completion`() {
        assertNull(process(")", insideCall))
        assertNull(process(";", CompletionContext(prefix = "        int x = v", suffix = ";\n    }\n}\n")))
    }

    @Test
    fun `carriage returns become line feeds`() {
        assertEquals("b", process("b\r", insideCall))
        assertEquals("a()\n    b()", process("a()\r\n    b()\r\n", emptyBody))
        assertEquals("a()\n    b()", process("a()\r    b()", emptyBody))
    }

    @Test
    fun `multi-line completion drops the closing brace that follows the caret`() {
        assertEquals("return 1", process("return 1\n}", emptyBody))
    }

    @Test
    fun `multi-line completion drops the closing brace that follows the caret before a line break`() {
        assertEquals("return 1", process("return 1\n}\n", emptyBody))
        assertEquals("return 1", process("return 1\n}\n <EOT>", emptyBody))
        assertEquals("return 1", process("return 1\n}\n    \n", emptyBody))
    }

    @Test
    fun `multi-line completion ends before it repeats the line that follows the caret`() {
        val context = CompletionContext(
            prefix = "        if (a == 0 || b == 0) {\n            return Math.ma",
            suffix = "\n        }\n        while (b != 0) {\n",
        )

        assertEquals("x(a, b);", process("x(a, b);\n        }\n        if (a < 0) {\n            a = -a;\n        }", context))
    }

    @Test
    fun `multi-line completion keeps the closing brace of its own block`() {
        val completion = "if (x) {\n        println(x)\n    }"

        assertEquals(completion, process(completion, emptyBody))
    }

    @Test
    fun `multi-line completion drops every repeated line`() {
        val context = CompletionContext(prefix = "class A {\n    fun f() {\n        ", suffix = "\n    }\n}\n")

        assertEquals("return 1", process("return 1\n    }\n}", context))
    }

    @Test
    fun `multi-line completion is limited to eight lines`() {
        val lines = (1..12).map { "println($it)" }

        assertEquals(lines.take(8).joinToString("\n"), process(lines.joinToString("\n"), emptyBody))
    }

    @Test
    fun `drops the unfinished last line of a generation cut by the token limit`() {
        assertEquals("a()\n    b()", process("a()\n    b()\n    c(", emptyBody, doneReason = "length"))
    }

    @Test
    fun `keeps a single line cut by the token limit`() {
        assertEquals("listOf(1, 2, 3", process("listOf(1, 2, 3", emptyBody, doneReason = "length"))
    }

    @Test
    fun `generation that reached a sentinel is complete even at the token limit`() {
        assertEquals("a()\n    b()", process("a()\n    b()<EOT>", emptyBody, doneReason = "length"))
    }

    @Test
    fun `drops trailing line breaks`() {
        assertEquals("a()", process("a()\n", emptyBody, doneReason = null))
    }

    @Test
    fun `generating more is pointless past the line limit or a sentinel`() {
        assertFalse(CompletionPostProcessor.isEnough("a()\nb()\n"))
        assertTrue(CompletionPostProcessor.isEnough("1\n2\n3\n4\n5\n6\n7\n8\n"))
        assertTrue(CompletionPostProcessor.isEnough("a()<|endoftext|>"))
    }
}
