package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class NetWorthTest {
    private val d0 = localDate(2026, 1, 1)
    private fun ts(days: Long) = startOfDayMillis(d0.plusDays(days)) + 12 * 3_600_000L
    private fun tx(id: Long, kind: TxKind, acc: Long, amount: Long, days: Long, to: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = acc, toAccountId = to, amount = amount, timestamp = ts(days), title = "x")

    private val fin = FinanceState(
        loaded = true,
        accounts = listOf(
            Account(id = 1, alias = "a", name = "Běžný", typeId = 1, currency = "CZK", color = 0, initialBalance = 1000),
            Account(id = 2, alias = "b", name = "Spoření", typeId = 1, currency = "CZK", color = 0),
        ),
        transactions = listOf(
            tx(1, TxKind.INCOME, 1, 500, 1),
            tx(2, TxKind.TRANSFER, 1, 300, 2, to = 2), // převod jmění nemění
            tx(3, TxKind.EXPENSE, 2, 100, 3),
        ),
        debtItems = listOf(
            DebtItem(id = 1, personId = 1, direction = DebtDirection.OWED_TO_ME, title = "x", amount = 200, currency = "CZK", timestamp = ts(2)),
            DebtItem(id = 2, personId = 1, direction = DebtDirection.OWED_TO_ME, title = "s", amount = -50, currency = "CZK", timestamp = ts(3)),
            DebtItem(id = 3, personId = 1, direction = DebtDirection.I_OWE, title = "y", amount = 30, currency = "CZK", timestamp = ts(3)),
        ),
    )

    @Test fun dailySeries() {
        val s = NetWorth.series(fin, d0.toEpochDay(), d0.toEpochDay() + 3, "CZK", NoRates)
        assertEquals(listOf(1000L, 1500L, 1500L, 1400L), s.map { it.accounts })
        assertEquals(listOf(0L, 0L, 200L, 120L), s.map { it.debts })
        assertEquals(1520L, s.last().total)
    }

    @Test fun stepKeepsLastDayAndStartState() {
        val s = NetWorth.series(fin, d0.toEpochDay() + 2, d0.toEpochDay() + 3, "CZK", NoRates, withDebts = false, maxPoints = 1)
        assertEquals(listOf(1500L, 1400L), s.map { it.accounts })
        assertEquals(d0.toEpochDay() + 1, NetWorth.firstDay(fin))
    }
}
