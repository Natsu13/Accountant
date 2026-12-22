package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class WarrantiesTest {
    private val today = localDate(2026, 12, 22)
    private fun tx(id: Long, d: LocalDate) = Transaction(id = id, alias = "t$id", kind = TxKind.EXPENSE, accountId = 1, amount = 1,
        timestamp = startOfDayMillis(d) + 12 * 3_600_000L, title = "Alza")
    private fun item(tx: Long, name: String, months: Int?) = TransactionItem(transactionId = tx, name = name, amount = 1, warrantyMonths = months)

    @Test fun activeSoonestFirstThenExpired() {
        val txs = listOf(tx(1, localDate(2025, 1, 10)), tx(2, localDate(2024, 6, 1)))
        val l = Warranties.list(listOf(item(1, "Pračka", 60), item(1, "Mixér", 24), item(1, "Rohlík", null), item(1, "Nula", 0),
            item(2, "Myš", 24), item(2, "Kabel", 12), item(9, "Bez pohybu", 24)), txs, today)
        assertEquals(listOf("Mixér", "Pračka", "Myš", "Kabel"), l.map { it.item.name })
        assertEquals(localDate(2027, 1, 10), l[0].until)
        assertEquals(listOf(true, false, false, false), l.map { it.soon })
        assertEquals(listOf(true, true, false, false), l.map { it.active })
    }

    @Test fun endOfShortMonth() = assertEquals(localDate(2027, 2, 28), Warranties.until(tx(1, localDate(2026, 8, 31)).timestamp, 6))

    @Test fun texts() {
        assertEquals(listOf("1 rok", "2 roky", "5 let", "18 měsíců", "3 měsíce"), listOf(12, 24, 60, 18, 3).map(Warranties::length))
        fun left(until: LocalDate) = Warranties.left(Warranty(item(1, "x", 1), tx(1, today), until, until.toEpochDay() - today.toEpochDay()), today)
        assertEquals("končí dnes", left(today))
        assertEquals("zbývá 1 den", left(today.plusDays(1)))
        assertEquals("zbývají 3 dny", left(today.plusDays(3)))
        assertEquals("zbývá 45 dní", left(today.plusDays(45)))
        assertEquals("zbývají 2 měsíce", left(today.plusMonths(2)))
        assertEquals("zbývá 1 rok a 3 měsíce", left(today.plusMonths(15).plusDays(4)))
        assertEquals("zbývají 2 roky", left(today.plusMonths(24)))
        assertEquals("skončila", left(today.minusDays(1)))
    }

    @Test fun searchFindsWarranty() {
        val s = GlobalSearch(FinanceState(loaded = true, transactions = listOf(tx(1, localDate(2026, 1, 5)))), listOf(item(1, "Pračka Bosch", 24), item(1, "Prášek", null)))
        assertEquals(listOf("Pračka Bosch"), s.search("zaruka").single { it.group == SearchGroup.ITEM }.hits.map { it.title })
        assertEquals("Alza · 5. 1. 2026 · záruka do 5. 1. 2028", s.search("pracka").single().hits.single().subtitle)
    }
}
