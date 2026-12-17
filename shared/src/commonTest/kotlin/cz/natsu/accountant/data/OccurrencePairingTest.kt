package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class OccurrencePairingTest {
    private val plan = PlannedPayment(id = 7, alias = "kick", title = "Kickstarter", kind = TxKind.EXPENSE, accountId = 1,
        amount = 50000, startDate = localDate(2026, 12, 19).toEpochDay(), recurrence = Recurrence.MONTHLY)
    private val occ = Occurrence(plan, localDate(2026, 12, 19), localDate(2026, 12, 19), localDate(2026, 12, 19),
        50000, null, false, null, null)

    private fun tx(id: Long, amount: Long, day: Int, account: Long = 1, kind: TxKind = TxKind.EXPENSE, planned: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = account, amount = amount,
            timestamp = startDayMillis(day), title = "T$id", plannedId = planned)

    private fun startDayMillis(day: Int) = startOfDayMillis(localDate(2026, 12, day)) + 12 * 3600_000L

    @Test fun ordersByAmountThenDistance() {
        val list = listOf(
            tx(1, 49000, 19),              // jiná částka, ve dni termínu
            tx(2, 50000, 25),              // stejná částka, 6 dní po
            tx(3, 50000, 18),              // stejná částka, den před
            tx(4, 50000, 19, account = 2), // jiný účet
            tx(5, 50000, 19, kind = TxKind.INCOME),
            tx(6, 50000, 19, planned = 3), // už navázaný
            tx(7, 50000, 31),              // moc daleko (12 dní)
        )
        assertEquals(listOf(3L, 2L, 1L), OccurrencePairing.candidates(occ, list).map { it.id })
    }
}
