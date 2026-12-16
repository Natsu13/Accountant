package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class InvoiceStatsTest {
    private val today = localDate(2026, 12, 16).toEpochDay()
    private val noRates = RateProvider { null }

    private fun inv(id: Long, total: Long, issue: Long, due: Long, paid: Long? = null, kind: InvoiceKind = InvoiceKind.INVOICE,
                    status: InvoiceStatus = InvoiceStatus.ISSUED, currency: String = "CZK", client: String = "A") =
        InvoiceStats.Row(Invoice(id = id, kind = kind, status = status, supplierId = 1, number = "2026$id", issueDate = issue,
            taxDate = issue, dueDate = due, paidDate = paid, currency = currency), total, client)

    private fun stats(vararg r: InvoiceStats.Row) = InvoiceStats(r.toList(), today, "CZK", noRates)

    @Test fun openAndOverdue() {
        val s = stats(
            inv(1, 1000_00, today - 20, today - 5),            // po splatnosti
            inv(2, 500_00, today - 3, today + 10),             // neuhrazená
            inv(3, 700_00, today - 40, today - 26, paid = today - 30), // uhrazená za 10 dní
            inv(4, 900_00, today - 1, today + 14, status = InvoiceStatus.DRAFT),
        )
        val o = s.open()
        assertEquals(2, o.count); assertEquals(1500_00, o.sum)
        assertEquals(1, o.overdueCount); assertEquals(1000_00, o.overdueSum)
        assertEquals(10, o.avgPayDays)
        assertEquals(listOf(1L), s.due(7).map { it.id })
        assertEquals(listOf(1L, 2L), s.due(30).map { it.id })
        assertEquals("po splatnosti 5 dní", s.dueLabel(s.due(0).first()))
    }

    @Test fun billedSkipsProformaAndCountsCreditNote() {
        val s = stats(
            inv(1, 1000_00, today - 2, today + 12),
            inv(2, -200_00, today - 1, today + 12, kind = InvoiceKind.CREDIT_NOTE),
            inv(3, 5000_00, today - 1, today + 12, kind = InvoiceKind.PROFORMA),
            inv(4, 300_00, localDate(2026, 11, 10).toEpochDay(), today),
            inv(5, 100_00, today - 1, today + 12, status = InvoiceStatus.CANCELLED),
        )
        val b = s.billed(Period.THIS_MONTH)
        assertEquals(800_00, b.sum); assertEquals(2, b.count); assertEquals(300_00, b.previous)
        assertEquals(1100_00, s.turnover(2_000_000).sum)
        assertEquals(2_000_000_00, s.turnover(2_000_000).limit)
    }

    @Test fun foreignWithoutRateIsSkipped() {
        val s = stats(inv(1, 100_00, today, today + 14, currency = "EUR"), inv(2, 50_00, today, today + 14, client = "B"))
        assertEquals(listOf("B" to 50_00L), s.byClient(Period.THIS_MONTH))
        assertEquals(setOf("EUR"), s.missing)
        assertEquals(50_00, s.monthly(3).last().billed)
    }
}
