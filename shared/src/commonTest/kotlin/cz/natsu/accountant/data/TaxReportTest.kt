package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TaxReportTest {
    private fun day(m: Int, d: Int, y: Int = 2026) = localDate(y, m, d).toEpochDay()
    private val account = Account(id = 1, alias = "a", name = "Účet", typeId = 1, currency = "CZK", color = 0)

    private fun inv(id: Long, issue: Long, paid: Long? = null, kind: InvoiceKind = InvoiceKind.INVOICE, vat: VatMode = VatMode.NONE,
                    client: Long = 1, related: Long? = null, txId: Long? = null, status: InvoiceStatus = InvoiceStatus.ISSUED,
                    currency: String = "CZK", rate: Double? = null) =
        Invoice(id = id, kind = kind, status = status, supplierId = 1, clientId = client, number = "F$id", issueDate = issue, taxDate = issue, dueDate = issue + 14,
            paidDate = paid, vatMode = vat, relatedInvoiceId = related, paymentTxId = txId, currency = currency, exchangeRate = rate)

    private fun tx(id: Long, kind: TxKind, amount: Long, tags: String, d: Long = day(5, 5)) = Transaction(id = id, alias = "t$id", kind = kind, accountId = 1,
        amount = amount, timestamp = startOfDayMillis(dateOfEpochDay(d)) + 3_600_000, title = "T", tags = tags)

    /** [prices] = id faktury → (cena, sazba) položek. */
    private fun report(sup: InvoiceSupplier, invoices: List<Invoice>, prices: Map<Long, List<Pair<Long, Int>>>, txs: List<Transaction> = emptyList()) =
        TaxReport(sup, invoices, { true }, { id -> prices[id].orEmpty().mapIndexed { i, (p, r) -> InvoiceItem(id = i + 1L, invoiceId = id, name = "x", unitPrice = p, vatRate = r) } },
            { InvoiceParty("Odběratel", dic = if (it.clientId == 1L) "CZ12345678" else "") }, FinanceState(accounts = listOf(account), transactions = txs),
            RateProvider { null }, true)

    private val sup = InvoiceSupplier(id = 1, name = "Já")
    private val payer = sup.copy(vatPayer = true, dic = "CZ1")

    @Test fun incomeByPaymentWithFlatExpenses() {
        val r = report(sup, listOf(
            inv(1, day(12, 20, 2025), paid = day(1, 5)),  // vystavená loni, uhrazená letos
            inv(2, day(12, 20), paid = null),             // neuhrazená
            inv(3, day(3, 1), paid = day(3, 2), kind = InvoiceKind.PROFORMA),
            inv(4, day(3, 1), paid = day(3, 2), status = InvoiceStatus.CANCELLED),
        ), (1L..4L).associateWith { listOf(100_000_00L to 0) }).income(2026)
        assertEquals(100_000_00L, r.income); assertEquals(60_000_00L, r.expenses); assertEquals(40_000_00L, r.base)
        assertEquals(1, r.paidProformas)
    }

    @Test fun flatExpensesAreCapped() {
        val r = report(sup.copy(taxExpenses = 80), listOf(inv(1, day(1, 1), paid = day(1, 5))), mapOf(1L to listOf(3_000_000_00L to 0))).income(2026)
        assertEquals(1_600_000_00L, r.expenses); assertEquals(1_400_000_00L, r.base)
    }

    @Test fun actualExpensesAndOtherIncomeByTag() {
        val txs = listOf(
            tx(1, TxKind.INCOME, 5_000_00, "Podnikání"), tx(2, TxKind.INCOME, 9_000_00, "podnikání"), tx(3, TxKind.INCOME, 700_00, "dar"),
            tx(4, TxKind.EXPENSE, 2_000_00, "auto,podnikání"), tx(5, TxKind.EXPENSE, 300_00, ""), tx(6, TxKind.EXPENSE, 100_00, "podnikání", day(5, 5, 2025)),
        )
        val invoices = listOf(inv(1, day(1, 1), paid = day(1, 5), txId = 2))
        val r = report(sup.copy(taxExpenses = TaxExpenses.ACTUAL), invoices, mapOf(1L to listOf(9_000_00L to 0)), txs).income(2026)
        assertEquals(9_000_00L, r.invoiced); assertEquals(5_000_00L, r.other) // platba faktury se nepočítá podruhé
        assertEquals(2_000_00L, r.expenses); assertEquals(12_000_00L, r.base)
        assertEquals(0L, report(sup.copy(taxExpenses = TaxExpenses.FLAT_TAX), invoices, mapOf(1L to listOf(9_000_00L to 0)), txs).income(2026).expenses)
    }

    @Test fun creditNoteOnlyAfterPaidInvoice() {
        val prices = mapOf(1L to listOf(1000_00L to 0), 2L to listOf(-400_00L to 0))
        fun sum(paid: Long?) = report(sup, listOf(inv(1, day(1, 1), paid = paid), inv(2, day(2, 1), kind = InvoiceKind.CREDIT_NOTE, related = 1)), prices).income(2026).income
        assertEquals(600_00L, sum(day(1, 5)))
        assertEquals(0L, sum(null))
    }

    @Test fun vatByRateAndControlStatement() {
        val r = report(payer, listOf(
            inv(1, day(1, 10), vat = VatMode.WITHOUT_VAT), inv(2, day(1, 20), vat = VatMode.WITHOUT_VAT), inv(3, day(1, 25), vat = VatMode.WITHOUT_VAT, client = 2),
            inv(4, day(2, 1), vat = VatMode.WITHOUT_VAT), inv(5, day(1, 31), vat = VatMode.WITH_VAT), inv(6, day(1, 31), vat = VatMode.WITHOUT_VAT, currency = "EUR", rate = 25.0),
        ), mapOf(1L to listOf(10_000_00L to 21, 1_000_00L to 12), 2L to listOf(1_000_00L to 21, 500_00L to 0), 3L to listOf(50_000_00L to 21),
            4L to listOf(1_00L to 21), 5L to listOf(10_000_00L to 21), 6L to listOf(1_000_00L to 21)))
        val v = r.vat(2026, 0)
        assertEquals(listOf(1L, 6L), v.a4.map { it.invoice.id })      // nad 10 000 Kč s českým DIČ
        assertEquals(listOf(2L, 3L, 5L), v.a5.map { it.invoice.id })  // malý, bez DIČ, přesně 10 000 Kč
        assertEquals(listOf(2L), v.zero.map { it.invoice.id })
        assertEquals(TaxReport.VatRow(12, 1_000_00, 120_00), v.rows.last())
        assertEquals(10_000_00L + 1_000_00 + 50_000_00 + 8_264_46 + 25_000_00, v.rows.first().base)
        assertEquals(2_100_00L + 210_00 + 10_500_00 + 1_735_54 + 5_250_00, v.rows.first().vat)
        assertEquals(12, r.periods)
        // čtvrtletí zahrne i únor
        val q = report(payer.copy(vatMonths = 3), listOf(inv(1, day(1, 10), vat = VatMode.WITHOUT_VAT), inv(4, day(2, 1), vat = VatMode.WITHOUT_VAT)),
            mapOf(1L to listOf(100_00L to 21), 4L to listOf(100_00L to 21)))
        assertEquals(4, q.periods); assertEquals(200_00L, q.vat(2026, 0).rows.single().base); assertEquals("1. čtvrtletí 2026", q.periodLabel(2026, 0))
    }

    @Test fun sectionsFollowSettings() {
        val none = report(sup, emptyList(), emptyMap())
        assertTrue(none.vatSections(2026, 0).isEmpty())
        assertEquals(listOf("Daň z příjmů 2026", "Obrat pro DPH 2026"), none.incomeSections(2026).map { it.title })
        val p = report(payer, emptyList(), emptyMap())
        assertEquals(1, p.incomeSections(2026).size); assertEquals(3, p.vatSections(2026, 0).size)
        assertTrue(report(sup.copy(taxExpenses = -1), emptyList(), emptyMap()).incomeSections(2026)[0].rows.none { "základ" in it.label })
        assertTrue("Daň celkem" in TaxReport.text("Daně", p.vatSections(2026, 0)))
    }
}
