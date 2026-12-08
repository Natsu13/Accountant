package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Měsíční přehled na vymyšlených datech. */
class MonthlyReportTest {
    private fun ts(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val acc = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0, initialBalance = 1_000_000)
    private val hidden = Account(id = 2, alias = "h", name = "Skrytý", typeId = 1, currency = "CZK", color = 0, inOverview = false)
    private val food = Category(id = 1, name = "Jídlo", color = 0xFF0000)
    private val shop = Category(id = 2, name = "Obchod", parentId = 1, color = 0x00FF00)
    private var n = 1L
    private fun tx(kind: TxKind, amount: Long, d: LocalDate, title: String, cat: Long? = null, account: Long = 1) =
        Transaction(id = n++, alias = "t$n", kind = kind, accountId = account, amount = amount, timestamp = ts(d), title = title, categoryId = cat)

    private val fin = FinanceState(
        loaded = true, accounts = listOf(acc, hidden), categories = listOf(food, shop),
        transactions = listOf(
            tx(TxKind.INCOME, 4_000_000, LocalDate.of(2026, 11, 15), "Výplata"),
            tx(TxKind.EXPENSE, 100_000, LocalDate.of(2026, 11, 3), "Lidl", 2),
            tx(TxKind.EXPENSE, 50_000, LocalDate.of(2026, 11, 20), "Restaurace <U Lva>", 1),
            tx(TxKind.EXPENSE, 30_000, LocalDate.of(2026, 11, 21), "Kino"),
            tx(TxKind.EXPENSE, 999_999, LocalDate.of(2026, 11, 22), "Skrytý účet", account = 2),
            tx(TxKind.EXPENSE, 80_000, LocalDate.of(2026, 10, 5), "Lidl", 2),
        ),
    )

    @Test fun totals() {
        val t = MonthlyReport.totals(fin, LocalDate.of(2026, 11, 1)..LocalDate.of(2026, 11, 30), NoRates, "CZK")
        assertEquals(4_000_000L, t.income)
        assertEquals(180_000L, t.expense)
        assertEquals(150_000L, t.byCategory[1L])   // podkategorie Obchod spadne pod Jídlo
        assertEquals(30_000L, t.byCategory[null])
    }

    @Test fun render() {
        val html = MonthlyReport.render(MonthlyReport.Input(fin, YearMonth.of(2026, 11), 1, NoRates, "CZK", true,
            today = LocalDate.of(2026, 12, 8)))
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("Přehled – listopad 2026"))
        assertTrue(html.contains("<h2>Tok peněz</h2>") && html.contains("<path d=\"M"))
        assertTrue(html.contains("Restaurace &lt;U Lva&gt;"))
        assertFalse(html.contains("Skrytý účet"))
        assertFalse(html.contains("<script"))
        assertTrue(html.contains("Bez kategorie"))
    }
}
