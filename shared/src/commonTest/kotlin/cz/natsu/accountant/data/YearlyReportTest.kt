package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YearlyReportTest {
    private val acc = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0, initialBalance = 1_000_000)
    private val hidden = Account(id = 2, alias = "h", name = "Skrytý", typeId = 1, currency = "CZK", color = 0, inOverview = false)
    private var n = 1L
    private fun tx(kind: TxKind, amount: Long, y: Int, m: Int, d: Int, title: String, account: Long = 1) = Transaction(id = n++, alias = "t$n", kind = kind,
        accountId = account, amount = amount, timestamp = startOfDayMillis(localDate(y, m, d)) + 12 * 3_600_000L, title = title)
    private val thisYear = listOf(
        tx(TxKind.INCOME, 5_000_000, 2026, 1, 15, "Výplata"),
        tx(TxKind.EXPENSE, 100_000, 2026, 1, 20, "Albert Praha 5"),
        tx(TxKind.EXPENSE, 300_000, 2026, 3, 2, "ALBERT Brno"),
        tx(TxKind.EXPENSE, 20_000, 2026, 3, 2, "U Lva"),
        tx(TxKind.EXPENSE, 30_000, 2026, 3, 4, "U <Dubu>"),
        tx(TxKind.EXPENSE, 9_999_999, 2026, 3, 5, "Tajné", account = 2),
        tx(TxKind.EXPENSE, 70_000, 2026, 12, 30, "Budoucí"),
    )
    private val lastYear = listOf(
        tx(TxKind.EXPENSE, 200_000, 2025, 1, 5, "Albert"),
        tx(TxKind.EXPENSE, 50_000, 2025, 12, 28, "Dárky"),
    )
    private fun input(txs: List<Transaction>, year: Int = 2026, startDay: Int = 1, today: LocalDate = localDate(2026, 12, 22)) =
        YearlyReport.Input(FinanceState(loaded = true, accounts = listOf(acc, hidden), transactions = txs), year, startDay, NoRates, "CZK", true, today)

    @Test fun sumsAndMonths() {
        val d = YearlyReport.build(input(thisYear))
        assertTrue(d.running)
        assertEquals(5_000_000L, d.totals.income)
        assertEquals(450_000L, d.totals.expense)   // bez skrytého účtu a bez budoucího pohybu
        assertEquals(12, d.months.size)
        assertEquals(350_000L, d.months[2].expense)
        assertEquals(d.totals.expense, d.months.sumOf { it.expense })
        assertEquals(225_000L, d.averageExpense)   // leden a březen
        assertEquals(localDate(2026, 3, 2) to 320_000L, d.topDay)
        assertEquals(listOf(YearlyReport.Place("Albert", 2, 400_000)), d.places)
        // 15. 1. – 22. 12. = 342 dní, výdaj ve třech
        assertEquals(339, d.daysWithoutExpense)
        assertEquals(1_000_000L, d.worth.first().accounts)   // před první výplatou
        assertEquals(1_000_000L + 5_000_000 - 450_000 - 9_999_999, d.worth.last().accounts)
    }

    @Test fun comparesOnlySamePart() {
        assertNull(YearlyReport.build(input(thisYear)).previous)
        assertEquals(200_000L, assertNotNull(YearlyReport.build(input(lastYear + thisYear)).previous).expense)
        // celý rok zpětně
        assertEquals(250_000L, assertNotNull(YearlyReport.build(input(lastYear + thisYear, today = localDate(2027, 2, 1))).previous).expense)
        // minulý rok začatý až v prosinci se neporovnává
        assertNull(YearlyReport.build(input(lastYear.drop(1) + thisYear)).previous)
    }

    @Test fun budgetMonthMovesYear() {
        val txs = listOf(tx(TxKind.EXPENSE, 1_000, 2026, 1, 5, "Leden"), tx(TxKind.EXPENSE, 2_000, 2026, 1, 15, "Leden"))
        assertEquals(2_000L, YearlyReport.build(input(txs, startDay = 10)).totals.expense)
        assertEquals(1_000L, YearlyReport.build(input(txs, year = 2025, startDay = 10)).totals.expense)
        assertEquals(2025, YearlyReport.yearOf(localDate(2026, 1, 5), 10))
    }

    @Test fun render() {
        val html = YearlyReport.render(input(lastYear + thisYear))
        assertTrue(html.startsWith("<!DOCTYPE html>") && html.endsWith("</html>"))
        assertTrue(html.contains("U &lt;Dubu&gt;"))
        assertTrue(html.contains("Proti 2025") && html.contains("co z roku zbylo"))
        assertFalse(html.contains("Tajné") || html.contains("Budoucí") || html.contains("<script"))
        assertTrue(YearlyReport.render(input(emptyList())).contains("nejsou žádné příjmy ani výdaje"))
    }
}
