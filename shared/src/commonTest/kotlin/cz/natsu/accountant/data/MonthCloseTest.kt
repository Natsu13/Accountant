package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MonthCloseTest {
    private fun ts(m: Int, d: Int) = startOfDayMillis(localDate(2026, m, d)) + 12 * 3_600_000L
    private fun tx(id: Long, m: Int, d: Int, title: String = "x", cat: Long? = null, kind: TxKind = TxKind.EXPENSE, person: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = 1, amount = 100, categoryId = cat, timestamp = ts(m, d), title = title, personId = person)
    private val nov = yearMonth(2026, 11)

    private val fin = FinanceState(
        loaded = true,
        accounts = listOf(Account(id = 1, alias = "a", name = "Běžný", typeId = 1, currency = "CZK", color = 0)),
        categories = listOf(Category(id = 5, name = "Jídlo", color = 0), Category(id = 6, name = "Domov", color = 0)),
        transactions = listOf(
            tx(1, 10, 3, "Albert Praha", cat = 5), tx(2, 10, 20, "ALBERT  Praha 4", cat = 6),
            tx(3, 11, 1, "Albert Praha"), tx(4, 11, 30, "Neznámý"),
            tx(5, 11, 5, kind = TxKind.TRANSFER), tx(6, 11, 6, kind = TxKind.INCOME, person = 9),
            tx(7, 11, 7, cat = 5), tx(8, 12, 1), tx(9, 11, 8, cat = 99), // 99 = smazaná kategorie
        ),
    )

    @Test fun uncategorizedOnlyInPeriod() {
        assertEquals(listOf(4L, 9L, 3L), MonthClose.uncategorized(fin, Budgets.period(nov, 1)).map { it.id })
    }

    @Test fun suggestsLatestCategoryOfMerchant() {
        assertEquals(6L, MonthClose.suggestCategory(fin.transactions[2], fin))
        assertNull(MonthClose.suggestCategory(fin.transactions[3], fin))
    }

    @Test fun waitingSkipsConfirmedAndOtherMonths() {
        val p = PlannedPayment(id = 1, alias = "p", title = "Nájem", kind = TxKind.EXPENSE, accountId = 1, amount = 10,
            startDate = localDate(2026, 10, 10).toEpochDay(), recurrence = Recurrence.MONTHLY)
        val today = localDate(2026, 12, 15)
        val range = Budgets.period(nov, 1)
        fun waiting(txs: List<Transaction>) = MonthClose.waiting(
            Occurrences.build(listOf(p), emptyList(), txs, range.start, today) { _, _ -> null to null }, range, today).map { it.original }
        val due = localDate(2026, 11, 10)
        assertEquals(listOf(due), waiting(emptyList()))
        assertEquals(emptyList(), waiting(listOf(tx(1, 11, 10).copy(plannedId = 1, occurrenceDate = due.toEpochDay()))))
    }

    @Test fun remindsOnlyAtStartOfPeriod() {
        assertEquals(nov, MonthClose.shouldRemind(fin, localDate(2026, 12, 1), 1, emptySet()))
        assertEquals(nov, MonthClose.shouldRemind(fin, localDate(2026, 12, 7), 1, emptySet()))
        assertNull(MonthClose.shouldRemind(fin, localDate(2026, 12, 8), 1, emptySet()))
        assertNull(MonthClose.shouldRemind(fin, localDate(2026, 12, 1), 1, setOf("2026-11")))
        assertNull(MonthClose.shouldRemind(FinanceState(loaded = true), localDate(2026, 12, 1), 1, emptySet()))
        // období od 15.: 14. 12. ještě běží listopadové
        assertEquals(yearMonth(2026, 10), MonthClose.lastFinished(localDate(2026, 12, 14), 15))
        assertEquals(nov, MonthClose.lastFinished(localDate(2026, 12, 15), 15))
    }

    @Test fun checkedAccountsBelongToMonth() {
        val saved = MonthClose.saveChecked(nov, setOf(3, 1))
        assertEquals("2026-11:1,3", saved)
        assertEquals(setOf(1L, 3L), MonthClose.checkedAccounts(saved, nov))
        assertEquals(emptySet(), MonthClose.checkedAccounts(saved, yearMonth(2026, 12)))
        assertEquals(emptySet(), MonthClose.checkedAccounts("", nov))
    }
}
