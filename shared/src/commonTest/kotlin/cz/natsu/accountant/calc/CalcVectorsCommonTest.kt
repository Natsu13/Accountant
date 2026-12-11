package cz.natsu.accountant.calc

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.time.localDate
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals

/** Příklady z aplikace (app CalcVectorsTest → docs/calc-vectors.json): web musí počítat stejně. */
class CalcVectorsCommonTest {
    private val rates = RateProvider { mapOf("CZK" to "1", "EUR" to "25.125", "USD" to "23.4", "JPY" to "0.1534", "GBP" to "29.9")[it]?.let(::decimal) }
    private fun ctx(comma: Boolean) = CalcContext(
        rates, comma, "CZK", date = localDate(2026, 12, 11),
        refs = { mapOf("bezny" to Value(decimal("12345.67"), "CZK"), "eurucet" to Value(decimal("150.5"), "EUR"),
            "\$vse" to Value(decimal("98765.4"), "CZK"))[it] },
    )
    private val v = Json.parseToJsonElement(CALC_VECTORS_JSON).jsonObject
    private fun JsonElement?.s() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.l() = (this as? JsonPrimitive)?.longOrNull

    @Test
    fun expressions() {
        val fails = mutableListOf<String>()
        for (c in v.getValue("expressions").jsonArray.map { it.jsonObject }) {
            val e = c["expr"].s()!!
            val comma = c.getValue("comma").jsonPrimitive.boolean
            val got = try {
                Calc.evaluateExpression(e, ctx(comma))?.let { Money.formatAmount(it.amount, it.currency, comma) } ?: "null"
            } catch (x: CalcException) { "E:" + x.message }
            val want = if ("error" in c) "E:" + c["error"].s() else c["value"].s() ?: "null"
            if (got != want) fails += "$e ($comma): $got ≠ $want"
            val a = evaluateAmountMinor(e, "CZK", ctx(comma))
            if (a != c["amountCzk"].l()) fails += "$e CZK: $a ≠ ${c["amountCzk"].l()}"
            val b = evaluateAmountMinor(e, "EUR", ctx(comma))
            if (b != c["amountEur"].l()) fails += "$e EUR: $b ≠ ${c["amountEur"].l()}"
        }
        assertEquals(emptyList(), fails)
    }

    @Test
    fun document() {
        val d = v.getValue("document").jsonObject
        val got = Calc.evaluateDocument(d["text"].s()!!, ctx(true)).map { line ->
            line.statements.map { listOf(it.name, it.value?.let { x -> Money.formatAmount(x.amount, x.currency, true) }, it.error) }
        }
        val want = d.getValue("lines").jsonArray.map { l -> l.jsonArray.map { o -> o.jsonObject.let { listOf(it["name"].s(), it["value"].s(), it["error"].s()) } } }
        assertEquals(want, got)
    }

    @Test
    fun format() {
        for (f in v.getValue("format").jsonArray.map { it.jsonObject }) {
            assertEquals(f["text"].s(), Money.format(f["minor"].l()!!, f["currency"].s()!!, true))
            assertEquals(f["input"].s(), Money.toInput(f["minor"].l()!!, f["currency"].s()!!, true))
        }
    }

    /** Stejně jako evaluateAmount v aplikaci (ui/AmountField.kt). */
    private fun evaluateAmountMinor(expr: String, currency: String, base: CalcContext): Long? {
        if (expr.isBlank()) return null
        val ctx = base.copy(defaultCurrency = currency)
        return try {
            val x = Calc.evaluateExpression(expr, ctx) ?: return null
            Money.toMinor(if (x.currency == null || x.currency == currency) x.amount else convert(x.amount, x.currency, currency, ctx.rates), currency)
        } catch (e: CalcException) { null } catch (e: ArithmeticException) { null }
    }
}
