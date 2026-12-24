package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnusualTest {
    private val acc = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0)
    private val cats = listOf(Category(id = 1, name = "Jídlo", color = 0), Category(id = 2, name = "Restaurace", parentId = 1, color = 0),
        Category(id = 3, name = "Bydlení", color = 0))
    private val today = localDate(2026, 12, 22)
    private var n = 1L
    /** Částky mají pevné mezery. */
    private fun plain(s: String) = s.replace(Regex("[\\u00A0\\u202F]"), " ")
    private fun tx(amount: Long, y: Int, m: Int, d: Int, title: String, cat: Long? = null, plan: Long? = null) = Transaction(
        id = n, alias = "t${n++}", kind = TxKind.EXPENSE, accountId = 1, amount = amount, categoryId = cat, title = title, plannedId = plan,
        occurrenceDate = plan?.let { localDate(y, m, d).toEpochDay() }, timestamp = startOfDayMillis(localDate(y, m, d)) + 12 * 3_600_000L)
    private val netflix = PlannedPayment(id = 7, alias = "netflix", kind = TxKind.EXPENSE, accountId = 1, amount = 19_900, title = "Netflix",
        startDate = localDate(2026, 1, 5).toEpochDay(), recurrence = Recurrence.MONTHLY)
    private fun detect(txs: List<Transaction>, plans: List<PlannedPayment> = emptyList(), changes: List<PlannedPriceChange> = emptyList()) =
        Unusual.detect(FinanceState(loaded = true, accounts = listOf(acc), categories = cats, transactions = txs, planned = plans,
            priceChanges = changes), 1, NoRates, "CZK", true, today)

    @Test fun plannedPriceRise() {
        val txs = listOf(tx(19_900, 2026, 10, 5, "Netflix", plan = 7), tx(19_900, 2026, 11, 5, "Netflix", plan = 7), tx(23_900, 2026, 12, 5, "Netflix", plan = 7))
        val a = detect(txs, listOf(netflix)).single()
        assertEquals("price:netflix:23900", a.key)
        assertEquals("199,00 Kč → 239,00 Kč (+20 %)", plain(a.text))
        assertEquals(listOf(3L, 2L), a.txIds)
        // plán už novou cenu zná
        assertEquals(emptyList(), detect(txs, listOf(netflix.copy(amount = 23_900)),
            listOf(PlannedPriceChange(plannedId = 7, effectiveFrom = localDate(2026, 12, 1).toEpochDay(), oldAmount = 19_900, newAmount = 23_900))))
        // vzorec a zlevnění se nehlásí
        assertEquals(emptyList(), detect(txs, listOf(netflix.copy(useFormula = true, expression = "1"))))
        assertEquals(emptyList(), detect(txs.dropLast(1) + tx(9_900, 2026, 12, 5, "Netflix", plan = 7), listOf(netflix)))
    }

    @Test fun varyingPaymentNeedsBiggerRise() {
        fun bills(last: Long) = listOf(tx(90_000, 2026, 9, 5, "Elektřina", plan = 7), tx(110_000, 2026, 10, 5, "Elektřina", plan = 7),
            tx(last, 2026, 12, 5, "Elektřina", plan = 7))
        assertEquals(0, detect(bills(120_000), listOf(netflix)).size)
        assertEquals(1, detect(bills(140_000), listOf(netflix)).size)
    }

    @Test fun priceRiseWithoutPlan() {
        val old = listOf(9, 10, 11).map { tx(12_900, 2026, it, 10, "Spotify AB") }
        assertEquals("price:b:spotify_ab:14900", detect(old + tx(14_900, 2026, 12, 10, "Spotify AB")).single().key)
        assertEquals(0, detect(old.drop(1) + tx(14_900, 2026, 12, 10, "Spotify AB")).size)
    }

    @Test fun duplicates() {
        val two = listOf(tx(50_000, 2026, 12, 10, "Alza.cz"), tx(50_000, 2026, 12, 10, "ALZA CZ"))
        assertEquals("dup:${two[0].alias}:${two[1].alias}", detect(two).single().key)
        assertEquals(1, detect(listOf(tx(50_000, 2026, 12, 10, "Alza"), tx(50_000, 2026, 12, 11, "Alza"))).size)
        assertEquals(0, detect(listOf(tx(50_000, 2026, 12, 10, "Alza"), tx(50_000, 2026, 12, 12, "Alza"))).size)
        assertEquals(0, detect(listOf(tx(50_000, 2026, 12, 10, "Alza"), tx(50_100, 2026, 12, 10, "Alza"))).size)
        // staré se neukazují; oběd za stejnou cenu každý den není omyl
        assertEquals(0, detect(listOf(tx(50_000, 2026, 9, 10, "Alza"), tx(50_000, 2026, 9, 10, "Alza"))).size)
        assertEquals(0, detect((14..18).map { tx(15_000, 2026, 12, it, "Menza") }).size)
        // zvyk: dvě jízdenky každý týden
        assertEquals(0, detect(listOf(1, 8, 15, 21).flatMap { d -> listOf(tx(4_000, 2026, 12, d, "DPP"), tx(4_000, 2026, 12, d, "DPP")) }).count { it.date >= localDate(2026, 12, 15) })
    }

    @Test fun occurrencePaidTwice() {
        val term = localDate(2026, 12, 10).toEpochDay()
        val a = tx(19_900, 2026, 12, 10, "Netflix", plan = 7).copy(occurrenceDate = term)
        val b = tx(18_900, 2026, 12, 11, "Netflix", plan = 7).copy(occurrenceDate = term)
        val hit = detect(listOf(a, b), listOf(netflix)).single()
        assertEquals("occ:" + listOf(a.alias, b.alias).sorted().joinToString(":"), hit.key)
        assertEquals("Termín zaplacený 2×: Netflix", hit.title)
        assertEquals("Termín 10. 12.: 199,00 Kč a 189,00 Kč", plain(hit.text))
        assertEquals(setOf(a.id, b.id), hit.txIds.toSet())
        // jiný termín není omyl
        assertEquals(0, detect(listOf(a, b.copy(occurrenceDate = term + 1)), listOf(netflix)).size)
    }

    @Test fun categoryAboveAverage() {
        val rent = (6..12).map { tx(1_500_000, 2026, it, 1, "Nájem $it", cat = 3) }
        val food = (6..11).map { tx(400_000L + it, 2026, it, 3, "Nákup $it", cat = 1) }
        val a = detect(rent + food + tx(300_000, 2026, 12, 4, "Albert", cat = 1) + tx(600_000, 2026, 12, 8, "Hostina", cat = 2)).single()
        assertEquals("cat:2026-12:jidlo", a.key)
        assertEquals(1L, a.categoryId)
        assertTrue(plain(a.text).startsWith("prosinec 2026: 9 000,00 Kč, obvykle 4 000,"), a.text)
        assertEquals(2, a.txIds.size)
        assertEquals(0, detect(rent + food + tx(500_000, 2026, 12, 4, "Albert", cat = 1)).size)
        // krátká historie nestačí na průměr
        assertEquals(0, detect((rent + food).filter { dateOfMillis(it.timestamp) >= localDate(2026, 10, 1) } + tx(900_000, 2026, 12, 4, "Albert", cat = 1)).size)
    }

    @Test fun dismissing() {
        val s = Unusual.setDismissed(Unusual.setDismissed("", "a", true), "b", true)
        assertEquals("a,b", s)
        assertEquals("b", Unusual.setDismissed(s, "a", false))
        assertEquals(200, Unusual.dismissed((1..250).fold("") { acc, i -> Unusual.setDismissed(acc, "k$i", true) }).size)
    }
}
