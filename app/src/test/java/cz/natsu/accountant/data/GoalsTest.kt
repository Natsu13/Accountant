package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Pokrok spořicích cílů na vymyšlených datech. */
class GoalsTest {
    private val today = LocalDate.of(2026, 12, 1)
    private fun ts(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val acc = Account(id = 1, alias = "sporeni", name = "Spoření", typeId = 1, currency = "CZK", color = 0)

    private fun fin(balance: Long) = FinanceState(
        loaded = true, accounts = listOf(acc), balances = mapOf(1L to balance),
        // před 60 dny přišlo 30 000 → zůstatek před 90 dny 0, tempo ~10 000 měsíčně
        transactions = listOf(Transaction(id = 1, alias = "a", kind = TxKind.INCOME, accountId = 1, amount = 3_000_000,
            timestamp = ts(today.minusDays(60)), title = "Vklad")),
    )

    private fun goal(target: Long, date: LocalDate?, accountId: Long? = 1, saved: Long = 0, created: LocalDate = today) =
        Goal(id = 1, name = "Dovolená", target = target, currency = "CZK", accountId = accountId, saved = saved,
            targetDate = date?.toEpochDay(), color = 0, createdAt = ts(created))

    @Test fun accountOnTrack() {
        val p = Goals.progress(goal(6_000_000, today.plusMonths(6)), fin(3_000_000), NoRates, today)
        assertEquals(3_000_000L, p.remaining)
        assertEquals(GoalState.ON_TRACK, p.state)
        assertEquals(1_014_666L, p.pacePerMonth)   // 30 000 / (90 / 30,44)
        assertEquals(LocalDate.of(2027, 3, 2), p.eta)
    }

    @Test fun accountBehind() {
        val p = Goals.progress(goal(10_000_000, today.plusMonths(3)), fin(3_000_000), NoRates, today)
        assertEquals(GoalState.BEHIND, p.state)
        assertEquals(2_367_556L, p.perMonthNeeded)  // 70 000 / (90 dní / 30,44)
    }

    @Test fun reached() {
        val p = Goals.progress(goal(2_000_000, today.plusMonths(1)), fin(3_000_000), NoRates, today)
        assertEquals(GoalState.REACHED, p.state)
        assertEquals(0L, p.remaining)
        assertNull(p.perMonthNeeded)
    }

    @Test fun manual() {
        val young = Goals.progress(goal(1_000_000, null, accountId = null, saved = 200_000, created = today.minusDays(10)), fin(0), NoRates, today)
        assertEquals(GoalState.NO_PACE, young.state)
        assertNull(young.pacePerMonth)
        val old = Goals.progress(goal(1_000_000, null, accountId = null, saved = 400_000, created = today.minusDays(122)), fin(0), NoRates, today)
        assertEquals(400_000L, old.current)
        assertEquals(GoalState.NO_DATE, old.state)
        assertEquals(99_803L, old.pacePerMonth)  // 4 000 / (122 / 30,44)
    }
}
