package cz.natsu.accountant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Hledání opakovaných plateb na vymyšlených datech. */
class RecurringTest {
    private val today = LocalDate.of(2026, 12, 8)
    private fun ts(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val acc = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0)
    private var nextId = 1L
    private fun tx(title: String, d: LocalDate, amount: Long, kind: TxKind = TxKind.EXPENSE, cat: Long? = null) =
        Transaction(id = nextId++, alias = "t$nextId", kind = kind, accountId = 1, amount = amount, timestamp = ts(d), title = title, categoryId = cat)

    private val history = buildList {
        // nájem 1.–3. každý měsíc
        listOf(1, 2, 1, 3, 1).forEachIndexed { i, day -> add(tx("Nájem Byt", LocalDate.of(2026, 7 + i, day), 1_500_000, cat = 4)) }
        // výplata 15. (mění se)
        (7..11).forEach { add(tx("Výplata ACME s.r.o.", LocalDate.of(2026, it, 15), 4_000_000L + it * 10_000, TxKind.INCOME)) }
        // Lidl nepravidelně
        listOf(3, 5, 19, 40, 41, 70, 95).forEach { add(tx("Lidl Praha", today.minusDays(it.toLong()), 50_000)) }
        // pojistka ročně
        add(tx("Pojišťovna XY", LocalDate.of(2025, 1, 10), 300_000)); add(tx("Pojišťovna XY", LocalDate.of(2026, 1, 9), 300_000))
        // skončené předplatné (poslední v srpnu)
        (4..8).forEach { add(tx("Netflix", LocalDate.of(2026, it, 5), 25_900)) }
    }

    @Test fun detects() {
        val r = Recurring.detect(FinanceState(loaded = true, accounts = listOf(acc), transactions = history), today)
        val byTitle = r.associateBy { it.title }
        assertEquals(setOf("Nájem Byt", "Výplata ACME s.r.o.", "Pojišťovna XY"), byTitle.keys)
        val rent = byTitle["Nájem Byt"]!!
        assertEquals(Recurrence.MONTHLY, rent.recurrence)
        assertEquals(1_500_000L, rent.amount)
        assertEquals(4L, rent.categoryId)
        assertEquals(LocalDate.of(2027, 1, 1), rent.next)
        val pay = byTitle["Výplata ACME s.r.o."]!!
        assertEquals(TxKind.INCOME, pay.kind)
        assertEquals(4_100_000L, pay.amount)
        assertEquals(LocalDate.of(2026, 12, 15), pay.next)
        assertEquals(Recurrence.YEARLY, byTitle["Pojišťovna XY"]!!.recurrence)
        assertEquals(LocalDate.of(2027, 1, 9), byTitle["Pojišťovna XY"]!!.next)
    }

    @Test fun skipsCoveredAndDismissed() {
        val plan = PlannedPayment(id = 1, alias = "najem", title = "Nájem", kind = TxKind.EXPENSE, accountId = 1, amount = 1_500_000,
            startDate = 0, recurrence = Recurrence.MONTHLY)
        val fin = FinanceState(loaded = true, accounts = listOf(acc), transactions = history, planned = listOf(plan))
        val r = Recurring.detect(fin, today, setOf(Recurring.groupKey(1, TxKind.EXPENSE, "Pojišťovna XY")))
        assertEquals(listOf("Výplata ACME s.r.o."), r.map { it.title })
        assertTrue(r.single().amountVaries.not())
    }
}
