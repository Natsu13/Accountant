package cz.natsu.accountant.calc

import cz.natsu.accountant.money.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class CalcTest {
    // 1 EUR = 25 CZK, 100 JPY = 16 CZK
    private val rates = RateProvider {
        when (it) {
            "CZK" -> BigDecimal.ONE
            "EUR" -> BigDecimal("25")
            "JPY" -> BigDecimal("0.16")
            else -> null
        }
    }
    private val ctx = CalcContext(rates, decimalComma = true)

    private fun expr(s: String, c: CalcContext = ctx) = Calc.evaluateExpression(s, c)!!
    private fun fmt(v: Value) = Money.formatAmount(v.amount, v.currency)

    @Test fun arithmetic() {
        assertEquals("14", fmt(expr("2 + 3 * 4")))
        assertEquals("20", fmt(expr("(2 + 3) * 4")))
        assertEquals("-4", fmt(expr("-2^2")))
        assertEquals("0,5", fmt(expr("1 / 2")))
        assertEquals("12,5", fmt(expr("12,5")))
        assertEquals("12,5", fmt(expr("12.5")))
        assertEquals("5 000 000", fmt(expr("5 000 000")))
        assertEquals("21", fmt(expr("100 * 21 %")))
    }

    @Test fun currencies() {
        assertEquals(Value(BigDecimal("125"), "CZK"), expr("125 Kč"))
        assertEquals("250,00 Kč", fmt(expr("125 Kč * 2")))
        assertEquals("75,00 Kč", fmt(expr("100 Kč - 1 EUR")))
        assertEquals("4,00 €", fmt(expr("100 Kč in EUR")))
        assertEquals("4,00 €", fmt(expr("100 Kč EUR")))
        assertEquals("€50 → 1250", "1 250,00 Kč", fmt(expr("€50 -> CZK")))
        assertEquals("625 ¥", fmt(expr("100 Kč JPY")))
    }

    @Test fun plainNumberTakesDefaultCurrency() {
        val czk = CalcContext(rates, true, defaultCurrency = "CZK")
        assertEquals("275,00 Kč", fmt(expr("2 * 125 + 1 EUR", czk)))
        assertEquals("10", fmt(expr("5 * 2", czk)))
    }

    @Test fun documentWithVariables() {
        val doc = """
            vydaj = 125 Kč # nákup
            dvojity = vydaj * 2; trojity = vydaj * 3
            vydaj_jpy = vydaj JPY
            nic
        """.trimIndent()
        val r = Calc.evaluateDocument(doc, ctx)
        assertEquals("125,00 Kč", fmt(r[0].statements[0].value!!))
        assertEquals("vydaj", r[0].statements[0].name)
        assertEquals("250,00 Kč", fmt(r[1].statements[0].value!!))
        assertEquals("375,00 Kč", fmt(r[1].statements[1].value!!))
        assertEquals("781 ¥", fmt(r[2].statements[0].value!!))
        assertNotNull(r[3].statements[0].error)
    }

    @Test fun variableShadowsCurrency() {
        val r = Calc.evaluateDocument("eur = 3\nx = eur * 2", ctx)
        assertEquals("6", fmt(r[1].statements[0].value!!))
    }

    @Test fun dotModeUsesCommaAsArgumentSeparator() {
        val dot = CalcContext(rates, decimalComma = false)
        assertEquals("3", fmt(expr("max(1, 3)", dot)))
        assertEquals("1,25", fmt(expr("round(1.2468; 2)")))
    }

    @Test fun refs() {
        val c = CalcContext(rates, true) { if (it == "fio") Value(BigDecimal("1000"), "CZK") else null }
        assertEquals("500,00 Kč", fmt(expr("@fio / 2", c)))
    }

    @Test fun errors() {
        val bad = listOf("2 +", "1 / 0", "100 Kč * 2 EUR", "100 USD in CZK", "neznama", "2 3")
        for (s in bad) {
            val r = Calc.evaluateDocument(s, ctx)
            assertNotNull(s, r[0].statements[0].error)
        }
        assertNull(Calc.evaluateExpression("   # jen komentář", ctx))
    }
}
