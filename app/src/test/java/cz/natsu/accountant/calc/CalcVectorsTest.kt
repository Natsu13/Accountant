package cz.natsu.accountant.calc

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.evaluateAmount
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Sada příkladů pro webovou verzi (webapp/test/calc.test.ts): stejné výrazy musí dát stejné výsledky.
 * Zapisuje docs/calc-vectors.json; po změně kalkulačky spusť a commitni.
 */
class CalcVectorsTest {
    private val rates = RateProvider { mapOf("CZK" to "1", "EUR" to "25.125", "USD" to "23.4", "JPY" to "0.1534", "GBP" to "29.9")[it]?.let(::BigDecimal) }
    private fun ctx(comma: Boolean) = CalcContext(
        rates, comma, "CZK", date = LocalDate.of(2026, 12, 11),
        refs = { mapOf("bezny" to Value(BigDecimal("12345.67"), "CZK"), "eurucet" to Value(BigDecimal("150.5"), "EUR"),
            "\$vse" to Value(BigDecimal("98765.4"), "CZK"))[it] },
    )

    private val exprs = listOf(
        "120 + 3 * 45", "1 000 + 2 500,50", "5 000 000", "10 / 3", "2 / 3 * 3", "-5 + 2", "2^10", "2^-2", "2^0,5", "(1+2)*3",
        "50 EUR", "50 €", "€50", "100 $", "\$100", "250 + 1 EUR", "1 EUR + 250", "100 EUR na CZK", "1000 Kč -> EUR", "100 JPY",
        "10 %", "200 * 15 %", "@bezny", "@bezny / 2", "@eurucet", "@eurucet + 100", "\$vse", "@neznamy", "round(10 / 3; 2)", "round(2,5)",
        "floor(-2,5)", "ceil(2,1)", "abs(-3)", "min(5; 3; 8)", "max(1 EUR; 20 Kč)", "pracovni_dny()", "pracovni_dny(1)", "pracovni_dny(2026; 5)",
        "dny_v_mesici()", "den()", "mesic()", "rok()", "1 / 0", "2 EUR * 3 EUR", "5 / 2 EUR", "2 EUR / 1 EUR", "1 +", "(1 + 2", "1 2", "3 ? 4",
        "1,5 + 1.5", "0,1 + 0,2", "1/7", "100 GBP", "12 × 3 ÷ 4", "10 − 2", "neco(1)", "x + 1", "",
    )

    private fun JsonObjectBuilder.str(k: String, v: String?) = put(k, v?.let(::JsonPrimitive) ?: JsonNull)
    private fun JsonObjectBuilder.num(k: String, v: Long?) = put(k, v?.let(::JsonPrimitive) ?: JsonNull)

    @Test
    fun generate() {
        val cases = buildJsonArray {
            for (comma in listOf(true, false)) for (e in exprs) add(buildJsonObject {
                str("expr", e); put("comma", comma)
                try {
                    val v = Calc.evaluateExpression(e, ctx(comma))
                    str("value", v?.let { Money.formatAmount(it.amount, it.currency, comma) })
                } catch (x: CalcException) {
                    str("error", x.message)
                }
                val a = evaluateAmount(e, "CZK", ctx(comma))
                num("amountCzk", a.minor); str("amountError", a.error)
                num("amountEur", evaluateAmount(e, "EUR", ctx(comma)).minor)
            })
        }
        val doc = listOf("a = 100", "b = a * 2 # komentář", "a + b; c = 5; c * 2", "chyba +", "d = 1 EUR", "d + 10").joinToString("\n")
        val lines = buildJsonArray {
            Calc.evaluateDocument(doc, ctx(true)).forEach { line ->
                add(buildJsonArray {
                    line.statements.forEach { s -> add(buildJsonObject {
                        str("name", s.name); str("value", s.value?.let { Money.formatAmount(it.amount, it.currency, true) }); str("error", s.error)
                    }) }
                })
            }
        }
        val format = buildJsonArray {
            listOf(123456L to "CZK", -5L to "CZK", 100L to "JPY", 99999999L to "EUR", 0L to "USD").forEach { (m, c) ->
                add(buildJsonObject { num("minor", m); str("currency", c); str("text", Money.format(m, c, true)); str("input", Money.toInput(m, c, true)) })
            }
        }
        val out = buildJsonObject {
            put("expressions", cases)
            put("document", buildJsonObject { str("text", doc); put("lines", lines) })
            put("format", format)
        }
        File("../docs/calc-vectors.json").writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), out) + "\n")
    }
}
