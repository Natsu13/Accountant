package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubscriptionsTest {
    private val today = localDate(2026, 12, 17)

    private fun plan(id: Long, amount: Long, rec: Recurrence, interval: Int = 1, kind: TxKind = TxKind.EXPENSE, shares: String = "") =
        PlannedPayment(id = id, alias = "p$id", title = "P$id", kind = kind, accountId = 1, amount = amount,
            startDate = localDate(2025, 1, 1).toEpochDay(), recurrence = rec, interval = interval, shares = shares)

    @Test fun parseAndFormatShares() {
        val list = PlanShares.parse("petr 10000\njana 33,5%\n\nspatne\nx abc")
        assertEquals(listOf(PlanShare("petr", amount = 10000), PlanShare("jana", percent = 33.5)), list)
        assertEquals("petr 10000\njana 33.5%\nkuba 50%", PlanShares.format(list + PlanShare("kuba", percent = 50.0)))
        assertEquals(3350, list[1].of(10000))
    }

    @Test fun rowsMonthlyYearlySortedAndShares() {
        val fin = FinanceState(
            planned = listOf(
                plan(1, 120000, Recurrence.YEARLY),                       // 1 200 Kč ročně = 100 Kč měsíčně
                plan(2, 29900, Recurrence.MONTHLY, shares = "petr 10000\njana 50%"),
                plan(3, 50000, Recurrence.MONTHLY, kind = TxKind.INCOME), // příjem se nepočítá
                plan(4, 9900, Recurrence.NONE),                           // jednorázově taky ne
            ),
            priceChanges = listOf(
                PlannedPriceChange(plannedId = 2, effectiveFrom = localDate(2026, 6, 1).toEpochDay(), oldAmount = 24900, newAmount = 29900),
            ),
        )
        val rows = Subscriptions.rows(fin, today)
        assertEquals(listOf(2L, 1L), rows.map { it.plan.id })
        val r = rows[0]
        assertEquals(29900, r.monthly)
        assertEquals(358800, r.yearly)
        assertEquals(24900, r.yearAgo)
        assertEquals(10000 + 14950, r.othersMonthly)
        assertEquals(10000, rows[1].monthly)
        assertNull(rows[1].yearAgo)
    }

    @Test fun sharesNeverExceedAmount() {
        val fin = FinanceState(planned = listOf(plan(1, 10000, Recurrence.MONTHLY, shares = "a 8000\nb 8000")))
        assertEquals(0, Subscriptions.rows(fin, today).single().myMonthly)
    }
}
