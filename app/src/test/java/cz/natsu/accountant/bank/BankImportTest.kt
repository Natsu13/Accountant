package cz.natsu.accountant.bank

import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.Category
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.PlannedPayment
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Párování importu na vymyšlených datech. */
class BankImportTest {
    private fun ts(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val nov = { day: Int -> LocalDate.of(2026, 11, day) }

    private val main = Account(id = 1, alias = "bezny", name = "Běžný", typeId = 1, currency = "CZK", color = 0,
        fieldValues = mapOf("cislo_uctu" to "1234567890"))
    private val savings = Account(id = 2, alias = "sporeni", name = "Spoření", typeId = 1, currency = "CZK", color = 0,
        fieldValues = mapOf("cislo_uctu" to "1234567891 / 3030"))
    private val food = Category(id = 5, name = "Jídlo", color = 0)

    private fun row(code: String, amount: Long, day: Int, counter: String = "123456******7890", details: List<String> = emptyList(), exec: Int = day) =
        BankRow(nov(day), nov(exec), "Platba kartou", code, "Jan Novák", counter, details, amount, 0)

    @Test fun plan() {
        val plannedNetflix = PlannedPayment(id = 9, alias = "netflix", title = "Netflix", kind = TxKind.EXPENSE, accountId = 1,
            amount = 25_900, startDate = nov(5).toEpochDay())
        val occ = Occurrence(plannedNetflix, nov(5), nov(5), nov(5), 25_900, null, false, null, null)
        val fin = FinanceState(
            loaded = true, accounts = listOf(main, savings), categories = listOf(food),
            transactions = listOf(
                Transaction(id = 1, alias = "a", kind = TxKind.EXPENSE, accountId = 1, amount = 10_000, timestamp = ts(nov(1)),
                    title = "Starý import", externalId = "airbank:1"),
                Transaction(id = 2, alias = "b", kind = TxKind.EXPENSE, accountId = 1, amount = 99_890, timestamp = ts(nov(1)),
                    title = "Nákup ručně", categoryId = 5),
                Transaction(id = 3, alias = "c", kind = TxKind.EXPENSE, accountId = 1, amount = 5_000, timestamp = ts(LocalDate.of(2026, 10, 2)),
                    title = "Kaufland", categoryId = 5),
            ),
        )
        val st = BankStatement("Air Bank", "1234567890/3030", "CZK", nov(1), nov(30), 0, 0, listOf(
            row("1", -10_000, 2),                                          // už importované
            row("2", -99_890, 3, exec = 1),                                // ručně zapsaný nákup
            row("3", -25_900, 6),                                          // plánovaný Netflix
            row("4", 200_000, 7, counter = "1234567891 / 3030"),           // převod ze Spoření
            row("5", -78_541, 8, details = listOf("KAUFLAND CZ 1010 Ulice 3,")), // nový, kategorie podle „Kaufland“
            row("6", -1_000, 9, details = listOf("NECO NOVEHO 12")),       // nový bez kategorie
        ), owner = "Jan Novák")
        val rows = BankImport.plan(st, 1, fin, listOf(occ))
        assertEquals(listOf(RowStatus.DUPLICATE, RowStatus.MATCHED, RowStatus.PLANNED, RowStatus.NEW, RowStatus.NEW, RowStatus.NEW),
            rows.map { it.status })
        assertEquals(2L, rows[1].matchedTx?.id)
        assertEquals(9L, rows[2].occurrence?.planned?.id)
        assertEquals(TxKind.TRANSFER, rows[3].kind)
        assertEquals(2L, rows[3].otherAccountId)
        assertEquals(5L, rows[4].categoryId)
        assertEquals("KAUFLAND CZ", rows[4].title)
        assertNull(rows[5].categoryId)
        assertEquals(main, BankImport.findAccount(fin.accounts, "1234567890/3030"))
        // Zůstatek: nové + plánované do konce období
        assertEquals(-25_900L + 200_000 - 78_541 - 1_000, BankImport.importedEffect(rows, nov(30)))
    }

    @Test fun budgetPeriod() {
        val r = Budgets.period(YearMonth.of(2026, 11), 15)
        assertEquals(LocalDate.of(2026, 11, 15), r.start)
        assertEquals(LocalDate.of(2026, 12, 14), r.endInclusive)
        assertEquals(YearMonth.of(2026, 11), Budgets.monthOf(LocalDate.of(2026, 12, 8), 15))
        assertEquals(YearMonth.of(2026, 12), Budgets.monthOf(LocalDate.of(2026, 12, 15), 15))
        // 31 v únoru = poslední den
        assertEquals(LocalDate.of(2027, 2, 28), Budgets.period(YearMonth.of(2027, 2), 31).start)
    }
}
