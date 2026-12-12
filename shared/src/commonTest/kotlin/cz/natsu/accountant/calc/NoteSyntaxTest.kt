package cz.natsu.accountant.calc

import kotlin.test.Test
import kotlin.test.assertEquals

class NoteSyntaxTest {
    private fun kinds(text: String) = NoteSyntax.spans(text, decimalComma = true).map { text.substring(it.start, it.end) to it.kind }

    @Test
    fun obarveniRadku() {
        val k = kinds("nájem = 15 000 Kč\nzbyde = @bezny - nájem na EUR # pozn\nx = round(zbyde)")
        assertEquals(SyntaxKind.ASSIGN, k.first { it.first == "nájem" }.second)
        assertEquals(SyntaxKind.NUMBER, k.first { it.first == "15 000" }.second)
        assertEquals(SyntaxKind.CURRENCY, k.first { it.first == "Kč" }.second)
        assertEquals(SyntaxKind.REF, k.first { it.first == "@bezny" }.second)
        assertEquals(SyntaxKind.VARIABLE, k.last { it.first == "nájem" }.second)
        assertEquals(SyntaxKind.KEYWORD, k.first { it.first == "na" }.second)
        assertEquals(SyntaxKind.COMMENT, k.first { it.first == "# pozn" }.second)
        assertEquals(SyntaxKind.FUNCTION, k.first { it.first == "round" }.second)
    }

    @Test
    fun definovanePromenne() = assertEquals(listOf("a", "b"), NoteSyntax.defined("a = 1\n  b=2\n3 + a\na = 4"))
}
