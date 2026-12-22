package cz.natsu.accountant.data

import cz.natsu.accountant.bank.*
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForeignPayTest {
    private val rates = RateProvider { mapOf("CZK" to "1", "USD" to "22.5", "JPY" to "0.14", "EUR" to "25")[it]?.let(::decimal) }
    private fun s(v: Any?) = v.toString().replace('\u00a0', ' ')
    private val day = localDate(2026, 11, 6)
    private val ts = startOfDayMillis(day) + 12 * 3_600_000L
    private val czk = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0)
    private val yen = Account(id = 2, alias = "j", name = "Jeny", typeId = 1, currency = "JPY", color = 0)
    private fun tx(id: Long, amount: Long, est: Boolean = false, kind: TxKind = TxKind.EXPENSE, title: String = "Claude") = Transaction(id = id, alias = "t$id", kind = kind,
        accountId = 1, amount = amount, timestamp = ts, title = title, foreignAmount = 5_000, foreignCurrency = "USD", foreignEstimate = est)
    private fun fin(vararg t: Transaction) = FinanceState(loaded = true, accounts = listOf(czk, yen), transactions = t.toList())

    @Test fun readsForeignAmount() {
        val ctx = CalcContext(rates, true, "CZK") { null }
        assertEquals(ForeignAmount(5_000, "USD"), ForeignPay.ofExpression("50 USD", "CZK", ctx))
        assertEquals(ForeignAmount(10_000, "USD"), ForeignPay.ofExpression("2 * $50", "CZK", ctx))
        assertEquals(ForeignAmount(1_250, "JPY"), ForeignPay.ofExpression("1250 JPY", "CZK", ctx))
        listOf("50", "50 CZK", "", "abc @x", "-5 USD").forEach { assertNull(ForeignPay.ofExpression(it, "CZK", ctx), it) }
        assertEquals(ForeignAmount(2_000, "USD"), ForeignPay.ofStatement("20,00 USD kurz: 22,462 CZK/USD"))
        assertEquals(ForeignAmount(123_456, "EUR"), ForeignPay.ofStatement("-1 234,56 EUR kurz: 25,1 CZK/EUR"))
        assertNull(ForeignPay.ofStatement("Kaufland"))
        val p = PlannedPayment(alias = "c", title = "C", kind = TxKind.EXPENSE, accountId = 1, expression = "50 USD", startDate = 0)
        assertEquals(ForeignAmount(5_000, "USD"), ForeignPay.ofPlan(p, "CZK", true))
        assertNull(ForeignPay.ofPlan(p.copy(expression = "50"), "CZK", true))
    }

    @Test fun comparesWithCnb() {
        val r = ForeignPay.rate(tx(1, 115_500), fin(), rates)!!
        assertEquals(3_000L, r.cost)
        assertEquals(listOf("50,00 $ · 1 USD = 23,10 Kč", "ČNB: 1 USD = 22,50 Kč · přepočet stál navíc 30,00 Kč (2,7 %)"), ForeignPay.lines(r, true).map(::s))
        assertEquals("ČNB: 1 USD = 22,50 Kč · o 25,00 Kč líp než ČNB (2,2 %)", s(ForeignPay.lines(ForeignPay.rate(tx(1, 110_000), fin(), rates)!!, true)[1]))
        assertEquals("ČNB: 1 USD = 22,50 Kč · přesně podle ČNB", s(ForeignPay.lines(ForeignPay.rate(tx(1, 112_500), fin(), rates)!!, true)[1]))
        assertEquals("Odhad podle ČNB – banka nejspíš strhne trochu jinou částku", ForeignPay.lines(ForeignPay.rate(tx(1, 112_500, true), fin(), rates)!!, true)[1])
        assertEquals("Kurz ČNB z toho dne chybí", ForeignPay.lines(ForeignPay.rate(tx(1, 115_500), fin(), cz.natsu.accountant.calc.NoRates)!!, true)[1])
        // příjem: banka si bere tím, že připíše míň
        assertEquals(2_500L, ForeignPay.rate(tx(1, 110_000, kind = TxKind.INCOME), fin(), rates)!!.cost)
        assertNull(ForeignPay.rate(tx(1, 100).copy(foreignCurrency = null), fin(), rates))
    }

    @Test fun exchangeBetweenAccounts() {
        val t = Transaction(id = 1, alias = "v", kind = TxKind.TRANSFER, accountId = 1, toAccountId = 2, amount = 150_000, toAmount = 10_000, timestamp = ts, title = "Výběr")
        assertEquals(listOf("10 000 ¥ · 100 JPY = 15,00 Kč", "ČNB: 100 JPY = 14,00 Kč · přepočet stál navíc 100,00 Kč (7,1 %)"),
            ForeignPay.lines(ForeignPay.rate(t, fin(), rates)!!, true).map(::s))
        // zpátky na koruny: dostal jsem míň než podle ČNB
        val back = t.copy(accountId = 2, toAccountId = 1, amount = 10_000, toAmount = 130_000)
        assertEquals(10_000L, ForeignPay.rate(back, fin(), rates)!!.cost)
        assertNull(ForeignPay.rate(t.copy(toAmount = null), fin(), rates))
    }

    @Test fun totals() {
        val f = fin(tx(1, 115_500), tx(2, 114_000), tx(3, 112_500, est = true), tx(4, 100).copy(foreignAmount = null, foreignCurrency = null))
        assertEquals(setOf(day.toEpochDay()), ForeignPay.days(f.transactions, f))
        val t = ForeignPay.total(f.transactions, f, "CZK") { rates }
        assertEquals(PayRateTotal(4_500, 225_000, 2, 1, 0), t)
        assertEquals("Přepočet měn stál navíc 45,00 Kč (2,0 %) · 2 platby · jen odhad: 1 platba", s(ForeignPay.totalText(t, "CZK", true)))
        assertNull(ForeignPay.totalText(PayRateTotal(0, 0, 0, 0, 0), "CZK", true))
    }

    private fun row(amount: Long, foreign: String?, title: String = "ANTHROPIC") =
        BankRow(day, day, "Platba kartou", "9", "Jan", "1234******11", listOf(title), amount, 0, foreign)
    private fun plan(r: BankRow, f: FinanceState, occ: List<Occurrence> = emptyList()) =
        BankImport.plan(BankStatement("Air Bank", null, "CZK", day, day, 0, 0, listOf(r)), 1, f, occ).single()

    @Test fun statementCorrectsEstimate() {
        val r = plan(row(-115_500, "50,00 USD kurz: 23,1 CZK/USD"), fin(tx(1, 112_500, est = true)))
        assertEquals(RowStatus.MATCHED, r.status)
        assertEquals(-3_000L, r.correction)
        assertEquals(-3_000L, BankImport.importedEffect(listOf(r), day))
        val t = r.applyTo(r.matchedTx!!) { "$it" }
        assertEquals(listOf<Any?>(115_500L, "115500", false, "airbank:9", 5_000L), listOf(t.amount, t.expression, t.foreignEstimate, t.externalId, t.foreignAmount))
        // jiná cizí částka nebo už skutečná částka = jiný pohyb
        assertEquals(RowStatus.NEW, plan(row(-115_500, "51,00 USD kurz: 23,1 CZK/USD"), fin(tx(1, 112_500, est = true))).status)
        assertEquals(RowStatus.NEW, plan(row(-115_500, "50,00 USD kurz: 23,1 CZK/USD"), fin(tx(1, 112_500))).status)
        // výpis bez cizí měny (CSV): stejný název a podobná částka
        assertEquals(-3_000L, plan(row(-115_500, null), fin(tx(1, 112_500, est = true, title = "Anthropic"))).correction)
        assertEquals(RowStatus.NEW, plan(row(-145_500, null), fin(tx(1, 112_500, est = true, title = "Anthropic"))).status)
        assertEquals(RowStatus.NEW, plan(row(-115_500, null), fin(tx(1, 112_500, est = true))).status)
    }

    @Test fun statementFillsForeignAndConfirmsPlan() {
        val plain = tx(1, 115_500).copy(foreignAmount = null, foreignCurrency = null)
        val r = plan(row(-115_500, "50,00 USD kurz: 23,1 CZK/USD"), fin(plain))
        assertNull(r.correction)
        assertEquals(ForeignAmount(5_000, "USD"), ForeignPay.of(r.applyTo(plain) { "" }))
        val p = PlannedPayment(id = 9, alias = "c", title = "Claude", kind = TxKind.EXPENSE, accountId = 1, expression = "50 USD", startDate = day.toEpochDay())
        val o = Occurrence(p, day, day, day, 112_500, null, false, null, null)
        assertEquals(RowStatus.PLANNED, plan(row(-115_500, "50,00 USD kurz: 23,1 CZK/USD"), fin(), listOf(o)).status)
        assertEquals(RowStatus.NEW, plan(row(-115_500, "40,00 USD kurz: 23,1 CZK/USD"), fin(), listOf(o)).status)
    }
}
