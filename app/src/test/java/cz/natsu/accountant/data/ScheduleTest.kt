package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class ScheduleTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun plan(start: LocalDate, rec: Recurrence, window: Int = 0, kind: TxKind = TxKind.EXPENSE,
                     endType: EndType = EndType.NEVER, endCount: Int? = null) =
        PlannedPayment(id = 1, alias = "p", title = "P", kind = kind, accountId = 1, amount = 1000,
            startDate = start.toEpochDay(), recurrence = rec, windowDays = window, endType = endType, endCount = endCount)

    @Test fun holidays() {
        assertEquals(d(2026, 4, 5), CzechHolidays.easterSunday(2026))
        assertTrue(CzechHolidays.isHoliday(d(2026, 4, 3)))   // Velký pátek
        assertTrue(CzechHolidays.isHoliday(d(2026, 4, 6)))   // Velikonoční pondělí
        assertTrue(CzechHolidays.isHoliday(d(2026, 12, 24)))
        assertFalse(CzechHolidays.isHoliday(d(2026, 12, 23)))
        assertEquals("Velký pátek", CzechHolidays.name(d(2026, 4, 3)))
        assertEquals("Den české státnosti", CzechHolidays.name(d(2026, 9, 28)))
        assertNull(CzechHolidays.name(d(2026, 4, 5)))
        // Prosinec 2026: 23 dní po–pá, minus 24., 25. (čt, pá) = 21
        assertEquals(21, CzechHolidays.workingDays(YearMonth.of(2026, 12)))
    }

    @Test fun pausedOccurrencesSkipped() {
        val p = plan(d(2026, 1, 10), Recurrence.MONTHLY)
            .copy(pausedFrom = d(2026, 2, 1).toEpochDay(), pausedUntil = d(2026, 3, 31).toEpochDay())
        val occ = Occurrences.build(listOf(p), emptyList(), emptyList(), d(2026, 1, 1), d(2026, 5, 31)) { _, _ -> null to null }
        assertEquals(listOf(d(2026, 1, 10), d(2026, 4, 10), d(2026, 5, 10)), occ.map { it.date })
        val forever = p.copy(pausedUntil = null)
        assertEquals(1, Occurrences.build(listOf(forever), emptyList(), emptyList(), d(2026, 1, 1), d(2026, 12, 31)) { _, _ -> null to null }.size)
    }

    @Test fun priceChangeAppliesFromDate() {
        val p = plan(d(2026, 1, 5), Recurrence.MONTHLY).copy(amount = 900)
        val ch = listOf(PlannedPriceChange(plannedId = 1, effectiveFrom = d(2026, 3, 1).toEpochDay(), oldAmount = 800, newAmount = 900))
        val occ = Occurrences.build(listOf(p), emptyList(), emptyList(), d(2026, 1, 1), d(2026, 4, 30), ch) { _, _ -> null to null }
        assertEquals(listOf(800L, 800L, 900L, 900L), occ.map { it.amount })
    }

    @Test fun foreignCurrencyFollowsRate() {
        val p = plan(d(2026, 12, 12), Recurrence.NONE).copy(expression = "50 USD", amount = 100_000)
        assertTrue(p.followsRate)
        assertFalse(plan(d(2026, 12, 12), Recurrence.NONE).copy(expression = "1000").followsRate)
        // Částka se bere z vyhodnocení (aktuální kurz), ne z uložené
        val occ = Occurrences.build(listOf(p), emptyList(), emptyList(), d(2026, 12, 1), d(2026, 12, 31)) { _, _ -> 104_000L to null }
        assertEquals(104_000L, occ.single().amount)
    }

    @Test fun monthlyKeepsDay31() {
        val p = plan(d(2026, 1, 31), Recurrence.MONTHLY)
        val dates = Schedule.dates(p, d(2026, 1, 1), d(2026, 4, 30))
        assertEquals(listOf(d(2026, 1, 31), d(2026, 2, 28), d(2026, 3, 31), d(2026, 4, 30)), dates)
    }

    @Test fun countAndOneOff() {
        assertEquals(3, Schedule.dates(plan(d(2026, 1, 1), Recurrence.WEEKLY, endType = EndType.COUNT, endCount = 3),
            d(2026, 1, 1), d(2027, 1, 1)).size)
        assertEquals(listOf(d(2026, 12, 8)), Schedule.dates(plan(d(2026, 12, 8), Recurrence.NONE), d(2026, 1, 1), d(2027, 1, 1)))
    }

    @Test fun occurrencesWithExceptionsAndConfirmation() {
        val p = plan(d(2026, 1, 10), Recurrence.MONTHLY, window = 5)
        val ex = listOf(
            PlannedException(plannedId = 1, occurrenceDate = d(2026, 2, 10).toEpochDay(), skip = true),
            PlannedException(plannedId = 1, occurrenceDate = d(2026, 3, 10).toEpochDay(), movedTo = d(2026, 3, 20).toEpochDay(), amount = 500),
        )
        val tx = Transaction(alias = "t", kind = TxKind.EXPENSE, accountId = 1, amount = 1000, timestamp = 0, title = "",
            plannedId = 1, occurrenceDate = d(2026, 1, 10).toEpochDay())
        val occ = Occurrences.build(listOf(p), ex, listOf(tx), d(2026, 1, 1), d(2026, 3, 31)) { _, _ -> null to null }
        assertEquals(3, occ.size)
        assertEquals(OccStatus.CONFIRMED, occ[0].status(d(2026, 2, 1)))
        assertEquals(OccStatus.SKIPPED, occ[1].status(d(2026, 2, 1)))
        assertEquals(d(2026, 3, 20), occ[2].date)
        assertEquals(d(2026, 3, 25), occ[2].windowEnd)
        assertEquals(500L, occ[2].amount)
    }

    @Test fun projectionCautiousVsOptimistic() {
        val today = d(2026, 12, 1)
        val income = plan(d(2026, 12, 10), Recurrence.NONE, window = 5, kind = TxKind.INCOME)
        val occ = Occurrences.build(listOf(income), emptyList(), emptyList(), today, d(2026, 12, 31)) { _, _ -> null to null }
        assertEquals(d(2026, 12, 15), Projection.effectiveDay(occ[0], today, optimistic = false))
        assertEquals(d(2026, 12, 10), Projection.effectiveDay(occ[0], today, optimistic = true))
        // Zpožděný příjem: opatrně se nepočítá
        assertNull(Projection.effectiveDay(occ[0], d(2026, 12, 20), optimistic = false))
        assertEquals(d(2026, 12, 20), Projection.effectiveDay(occ[0], d(2026, 12, 20), optimistic = true))
    }

    @Test fun workdayAdjust() {
        assertEquals(d(2026, 8, 14), CzechHolidays.adjustToWorkday(d(2026, 8, 15)))   // sobota → pátek
        assertEquals(d(2026, 11, 16), CzechHolidays.adjustToWorkday(d(2026, 11, 15))) // neděle → pondělí
        // So 26. 12. → zpět přes svátky 25. a 24. → st 23. 12.
        assertEquals(d(2026, 12, 23), CzechHolidays.adjustToWorkday(d(2026, 12, 26)))
        val p = plan(d(2026, 8, 15), Recurrence.MONTHLY).copy(workdayOnly = true)
        val occ = Occurrences.build(listOf(p), emptyList(), emptyList(), d(2026, 8, 1), d(2026, 8, 31)) { _, _ -> null to null }
        assertEquals(d(2026, 8, 14), occ[0].date)
        assertEquals(d(2026, 8, 15), occ[0].original)
    }

    @Test fun formulaFunctions() {
        val ctx = CalcContext(date = d(2026, 12, 15))
        assertEquals(0, BigDecimal(21 * 1200).compareTo(Calc.evaluateExpression("pracovni_dny() * 1200", ctx)!!.amount))
        assertEquals(0, BigDecimal(31).compareTo(Calc.evaluateExpression("dny_v_mesici()", ctx)!!.amount))
        // Listopad 2026: 21 dní po–pá, minus 17. 11. (út) = 20
        assertEquals(0, BigDecimal(20).compareTo(Calc.evaluateExpression("pracovni_dny(1)", ctx)!!.amount))
    }
    @Test fun transferFollowsSalary() {
        val salary = PlannedPayment(id = 1, alias = "v", title = "Výplata", kind = TxKind.INCOME, accountId = 1, amount = 40_000_00,
            startDate = d(2026, 1, 10).toEpochDay(), recurrence = Recurrence.MONTHLY, workdayOnly = true)
        val tr = PlannedPayment(id = 2, alias = "t", title = "Na spoření", kind = TxKind.TRANSFER, accountId = 1, toAccountId = 2,
            amount = 300_00, startDate = d(2026, 1, 1).toEpochDay(), followsPlanId = 1, followDays = 1)
        val ex = listOf(
            PlannedException(plannedId = 1, occurrenceDate = d(2026, 3, 10).toEpochDay(), movedTo = d(2026, 3, 12).toEpochDay()),
            PlannedException(plannedId = 1, occurrenceDate = d(2026, 4, 10).toEpochDay(), skip = true),
        )
        val occ = Occurrences.build(listOf(salary, tr), ex, emptyList(), d(2026, 1, 1), d(2026, 4, 30)) { _, _ -> null to null }
            .filter { it.planned.id == 2L }
        // 10. 1. 2026 je sobota → výplata v pátek 9. 1., převod den po ní
        assertEquals(listOf(d(2026, 1, 10), d(2026, 2, 11), d(2026, 3, 13), d(2026, 4, 11)), occ.map { it.date })
        assertTrue(occ.last().skipped)
        // i když se počítá jen převod (detail plánu), řídí se výplatou
        val only = Occurrences.build(listOf(tr), ex, emptyList(), d(2026, 1, 1), d(2026, 1, 31), linkSource = listOf(salary, tr)) { _, _ -> null to null }
        assertEquals(listOf(d(2026, 1, 10)), only.map { it.date })

        val deltas = Projection.deltas(occ, d(2026, 1, 1), false)
        assertEquals(mapOf(1L to -300_00L, 2L to 300_00L), deltas[d(2026, 1, 10)])
        val o = occ.first()
        assertEquals(-1, o.signIn(setOf(1L)))
        assertEquals(1, o.signIn(setOf(2L)))
        assertEquals(0, o.signIn(setOf(1L, 2L)))
        assertFalse(o.touches(setOf(3L)))
    }
    @Test fun followerStopsWithSalaryAndDetaches() {
        val salary = PlannedPayment(id = 1, alias = "v", title = "Výplata", kind = TxKind.INCOME, accountId = 1, amount = 40_000_00,
            startDate = d(2026, 1, 10).toEpochDay(), recurrence = Recurrence.MONTHLY, workdayOnly = true, windowDays = 2)
        val tr = PlannedPayment(id = 2, alias = "t", title = "Na spoření", kind = TxKind.TRANSFER, accountId = 1, toAccountId = 2,
            amount = 300_00, startDate = d(2026, 1, 1).toEpochDay(), followsPlanId = 1, followDays = 1)
        // vypnutá výplata → převod taky neběží
        assertTrue(Occurrences.build(listOf(salary.copy(active = false), tr), emptyList(), emptyList(), d(2026, 1, 1), d(2026, 3, 31)) { _, _ -> null to null }.isEmpty())
        // smazaná výplata → převod dostane vlastní měsíční opakování od dalšího termínu (10. 3. + 1 den)
        val own = Schedule.detach(tr, salary, d(2026, 2, 20))
        assertNull(own.followsPlanId)
        assertEquals(Recurrence.MONTHLY, own.recurrence)
        assertEquals(d(2026, 3, 11).toEpochDay(), own.startDate)
        assertEquals(2, own.windowDays)
        assertTrue(own.active)
    }
}
