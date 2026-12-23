package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class ScenarioTest {
    private fun d(y: Int, m: Int, day: Int) = yearMonth(y, m).atDay(day)
    private val today = d(2027, 1, 1)
    private val salary = PlannedPayment(id = 1, alias = "vyplata", title = "Výplata", kind = TxKind.INCOME, accountId = 1, amount = 30_000,
        startDate = d(2027, 1, 10).toEpochDay(), recurrence = Recurrence.MONTHLY)
    private val account = Account(id = 1, alias = "a", name = "Účet", typeId = 1, currency = "CZK", color = 0, initialBalance = 10_000)

    private fun run(vararg c: ScenarioChange): ForecastResult {
        val fin = FinanceState(accounts = listOf(account), planned = listOf(salary))
        val occ = Occurrences.build(listOf(salary), emptyList(), emptyList(), today, today.plusDays(90)) { _, _ -> null to null }
        return ForecastRun.compute(fin, listOf(account), occ, today, 90, SpendingMode.NONE, "CZK", NoRates, 1, c.toList())
    }

    @Test fun withoutChangesIsSame() {
        assertEquals(100_000L, run().series.last().second) // 10 000 + 3 výplaty
    }

    @Test fun oneOffExpenseLowersFromItsDay() {
        val r = run(ScenarioChange(ScenarioKind.EXPENSE, d(2027, 1, 5).toEpochDay(), "Kolo", 15_000))
        val byDay = r.series.toMap()
        assertEquals(10_000L, byDay[d(2027, 1, 4)])
        assertEquals(-5_000L, byDay[d(2027, 1, 5)])
        assertEquals(Forecast.Low(d(2027, 1, 5), -5_000), r.low)
        assertEquals(85_000L, r.series.last().second)
        assertEquals(listOf(ScenarioEvent(d(2027, 1, 5), "Kolo", -15_000)), r.added)
    }

    @Test fun repeatedIncomeWithEnd() {
        val r = run(ScenarioChange(ScenarioKind.INCOME, d(2027, 1, 1).toEpochDay(), "Brigáda", 1_000, Recurrence.MONTHLY, d(2027, 2, 1).toEpochDay()))
        assertEquals(102_000L, r.series.last().second)
        assertEquals(11_000L, r.series.first().second) // dnešní se počítá hned
    }

    @Test fun droppedPlanInRange() {
        val r = run(ScenarioChange(ScenarioKind.DROP, d(2027, 2, 1).toEpochDay(), until = d(2027, 2, 28).toEpochDay(), planId = 1))
        assertEquals(70_000L, r.series.last().second)
        assertEquals(listOf(d(2027, 1, 10), d(2027, 3, 10)), r.events.map { it.first })
        assertEquals(10_000L, run(ScenarioChange(ScenarioKind.DROP, today.toEpochDay(), planId = 1)).series.last().second)
        assertEquals(100_000L, run(ScenarioChange(ScenarioKind.DROP, today.toEpochDay(), planId = 2)).series.last().second)
    }

    @Test fun encodeAndPeriod() {
        val l = listOf(
            ScenarioChange(ScenarioKind.EXPENSE, d(2027, 2, 1).toEpochDay(), "Nový\tnájem", 5_000, Recurrence.MONTHLY, d(2027, 6, 30).toEpochDay()),
            ScenarioChange(ScenarioKind.DROP, d(2027, 2, 1).toEpochDay(), planId = 7),
        )
        assertEquals(listOf(l[0].copy(title = "Nový nájem"), l[1]), Scenario.decode(Scenario.encode(l)))
        assertEquals(emptyList(), Scenario.decode(""))
        assertEquals("měsíčně od 1. 2. 2027 do 30. 6. 2027", l[0].period())
        assertEquals("od 1. 2. 2027", l[1].period())
        assertEquals("1. 2. 2027", l[0].copy(recurrence = Recurrence.NONE).period())
    }
}
