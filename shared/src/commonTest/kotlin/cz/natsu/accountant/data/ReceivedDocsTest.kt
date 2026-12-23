package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceivedDocsTest {
    private fun day(m: Int, d: Int, y: Int = 2026) = localDate(y, m, d).toEpochDay()
    private val account = Account(id = 1, alias = "a", name = "Účet", typeId = 1, currency = "CZK", color = 0)
    private val payer = InvoiceSupplier(id = 1, name = "Já", ico = "12345678", dic = "CZ7203212676", vatPayer = true, taxExpenses = TaxExpenses.ACTUAL)
    private val plain = payer.copy(vatPayer = false, dic = "")

    private fun doc(id: Long, base: Long, vat: Long, d: Long = day(5, 10), dic: String = "CZ12345678", kind: Int = ReceivedDocs.DOMESTIC, paid: Long? = d, tx: Long? = null,
                    claim: Long? = null, percent: Int = 100) =
        ReceivedDoc(id = id, supplierId = 1, kind = kind, partner = "Dodavatel $id", dic = dic, number = "P$id", taxDate = d, claimDate = claim, paidDate = paid, transactionId = tx,
            base21 = base, vat21 = vat, percent = percent)
    private fun tx(id: Long, amount: Long, d: Long, tags: String = "", kind: TxKind = TxKind.EXPENSE) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = 1, amount = amount, timestamp = startOfDayMillis(dateOfEpochDay(d)) + 3_600_000, title = "Platba $id", tags = tags)
    private fun fin(vararg t: Transaction) = FinanceState(accounts = listOf(account), transactions = t.toList())
    private fun report(sup: InvoiceSupplier, docs: List<ReceivedDoc>, fin: FinanceState = fin()) = TaxReport(sup, emptyList(), { true }, { emptyList() }, { null }, fin, { null }, true, docs)

    @Test fun controlStatementSplit() {
        val x = report(payer, listOf(
            doc(1, 10_000_00, 2_100_00),                      // B.2
            doc(2, 8_264_46, 1_735_54),                       // přesně 10 000 → B.3
            doc(3, 20_000_00, 4_200_00, dic = ""),            // bez DIČ → B.3
            doc(4, 1_000_00, 210_00, claim = day(6, 2)),      // uplatněno až v červnu
            doc(5, 1_000_00, 210_00, kind = ReceivedDocs.NO_DEDUCTION),
            doc(6, 1_000_00, 210_00, percent = 50),
        )).deduction(2026, 4)
        assertEquals(listOf(1L), x.b2.map { it.id }); assertEquals(listOf(2L, 3L, 6L), x.b3.map { it.id })
        assertEquals(2_100_00L + 1_735_54 + 4_200_00 + 105_00, x.total); assertEquals(0L, x.own)
        assertEquals(210_00L, report(payer, listOf(doc(4, 1_000_00, 210_00, claim = day(6, 2)))).deduction(2026, 5).total)
    }

    @Test fun selfAssessedTaxIsNeutralForPayer() {
        val docs = listOf(doc(1, 1_000_00, 210_00, kind = ReceivedDocs.FOREIGN, dic = "IE1234567X"), doc(2, 2_000_00, 420_00, kind = ReceivedDocs.REVERSE))
        assertEquals(1_000_00L, docs[0].total)
        val x = report(payer, docs).deduction(2026, 4)
        assertEquals(630_00L, x.own); assertEquals(630_00L, x.total); assertEquals(1, x.a2.size); assertEquals(1, x.b1.size)
        // identifikovaná osoba daň přizná, ale neodečte
        val id = report(plain, docs).deduction(2026, 4)
        assertEquals(630_00L, id.own); assertEquals(0L, id.total)
        assertTrue(report(plain, docs).vatSections(2026, 4).first().rows.any { it.label == "K zaplacení" })
        assertTrue(report(plain, listOf(doc(3, 100, 21))).vatSections(2026, 4).isEmpty())
    }

    @Test fun vatResult() {
        val s = report(payer, listOf(doc(1, 10_000_00, 2_100_00))).vatSections(2026, 4)
        assertEquals("Nadměrný odpočet", s.first().rows.last().label)
        assertEquals(1L, s.first { "B.2" in it.title }.rows.single().docId)
    }

    @Test fun expensesByPaymentWithoutDoubleCounting() {
        val f = fin(tx(1, 1_210_00, day(5, 12), "podnikání"), tx(2, 500_00, day(5, 13), "podnikání"))
        val linked = doc(1, 1_000_00, 210_00, tx = 1)
        assertEquals(1_500_00L, report(payer, listOf(linked), f).income(2026).expenses)
        assertEquals(1_710_00L, report(plain, listOf(linked), f).income(2026).expenses)
        // nespárovaná platba se pozná a ohlásí
        val loose = report(payer, listOf(linked.copy(transactionId = null)), f).income(2026)
        assertEquals(1, loose.doubled); assertEquals(0, report(payer, listOf(linked), f).income(2026).doubled)
        // nezaplacený doklad a doklad zaplacený příští rok se nepočítají; rozhoduje datum pohybu
        assertEquals(0L, report(payer, listOf(doc(2, 100_00, 21_00, paid = null), doc(3, 100_00, 21_00, paid = day(1, 5, 2027)))).income(2026).expenses)
        assertEquals(0L, report(payer, listOf(doc(4, 100_00, 21_00, tx = 9)), fin(tx(9, 121_00, day(1, 5, 2027)))).income(2026).expenses)
        // cizí podnikání
        assertEquals(0L, report(payer.copy(id = 2), listOf(linked), f).income(2026).documents)
    }

    @Test fun checks() {
        fun w(d: ReceivedDoc, o: List<ReceivedDoc> = emptyList()) = ReceivedDocs.check(d, true, o)
        assertTrue(w(doc(1, 1_000_00, 210_00)).let { it.errors.isEmpty() && it.warnings.isEmpty() })
        assertEquals(1, w(doc(1, 1_000_00, 120_00)).warnings.size)
        assertEquals(1, w(doc(1, 10_000_00, 2_100_00, dic = "")).warnings.size)
        assertEquals(1, w(doc(1, 1_000_00, 210_00, claim = day(4, 1))).errors.size)
        assertEquals(0, w(doc(1, 1_000_00, 210_00, claim = day(12, 31, 2028))).warnings.size)
        assertEquals(1, w(doc(1, 1_000_00, 210_00, claim = day(1, 1, 2029))).warnings.size)
        assertEquals(1, w(doc(2, 1_000_00, 210_00).copy(number = "p-1"), listOf(doc(1, 5, 1))).warnings.size)
        assertEquals(3, w(ReceivedDoc(partner = "", number = "", taxDate = 0)).errors.size)
    }

    @Test fun paymentOffers() {
        val f = fin(tx(1, 1_210_00, day(5, 20)), tx(2, 1_210_00, day(5, 11)), tx(3, 1_210_00, day(5, 10), kind = TxKind.INCOME), tx(4, 1_210_00, day(1, 1)), tx(5, 1_215_00, day(5, 10)))
        val d = doc(7, 1_000_00, 210_00, paid = null)
        assertEquals(listOf(2L, 1L), ReceivedDocs.payments(d, f, emptyList()).map { it.id })
        assertEquals(listOf(1L), ReceivedDocs.payments(d, f, listOf(doc(8, 1, 0, tx = 2))).map { it.id })
        assertEquals(listOf(3L), ReceivedDocs.payments(doc(7, -1_000_00, -210_00), f, emptyList()).map { it.id })
    }

    @Test fun amounts() {
        assertEquals(1_234_50L, ReceivedDocs.parse("1 234,5 Kč")); assertEquals(-20_00L, ReceivedDocs.parse("-20")); assertEquals(0L, ReceivedDocs.parse("")); assertNull(ReceivedDocs.parse("12x"))
        assertEquals("-1234,05", ReceivedDocs.input(-1_234_05)); assertEquals("", ReceivedDocs.input(0))
        assertEquals(-210L, ReceivedDocs.vatOf(-1000, 21))
    }

    @Test fun importIsdoc() {
        fun isdoc(number: String, from: String, to: String, rate: Int = 21) = """<?xml version="1.0"?><Invoice xmlns="http://isdoc.cz/namespace/2013" version="6.0.1"><DocumentType>1</DocumentType><ID>$number</ID>
            <IssueDate>2026-05-09</IssueDate><TaxPointDate>2026-05-10</TaxPointDate><VATApplicable>true</VATApplicable><LocalCurrencyCode>CZK</LocalCurrencyCode>
            <AccountingSupplierParty><Party><PartyIdentification><ID>$from</ID></PartyIdentification><PartyName><Name>Firma s.r.o.</Name></PartyName><PostalAddress><Country><IdentificationCode>CZ</IdentificationCode></Country></PostalAddress>
            <PartyTaxScheme><CompanyID>CZ$from</CompanyID></PartyTaxScheme></Party></AccountingSupplierParty>
            <AccountingCustomerParty><Party><PartyIdentification><ID>$to</ID></PartyIdentification><PartyName><Name>Já</Name></PartyName></Party></AccountingCustomerParty>
            <InvoiceLines><InvoiceLine><ID>1</ID><InvoicedQuantity>1</InvoicedQuantity><LineExtensionAmount>1000.00</LineExtensionAmount><UnitPrice>1000.00</UnitPrice>
            <ClassifiedTaxCategory><Percent>$rate</Percent><VATCalculationMethod>0</VATCalculationMethod></ClassifiedTaxCategory><Item><Description>Zboží</Description></Item></InvoiceLine></InvoiceLines>
            <LegalMonetaryTotal><TaxInclusiveAmount>${1000 + rate * 10}.00</TaxInclusiveAmount></LegalMonetaryTotal></Invoice>"""
        val docs = listOf(isdoc("F1", "87654321", "12345678"), isdoc("F1", "87654321", "12345678"), isdoc("F2", "12345678", "87654321"), isdoc("F3", "87654321", "99999999", 15)).flatMap { InvoiceImport.parse(it) }
        val r = ReceivedDocs.import(docs, listOf(payer), emptyList(), fin(tx(1, 1_210_00, day(5, 12))))
        val a = r[0].doc
        assertNull(r[0].skip); assertEquals(1_000_00L, a.base21); assertEquals(210_00L, a.vat21); assertEquals("CZ87654321", a.dic); assertEquals(day(5, 10), a.taxDate)
        assertEquals(1L, a.transactionId); assertEquals(day(5, 12), a.paidDate); assertEquals(1L, a.supplierId)
        assertTrue(r[1].notes.any { "už tu je" in it }); assertNull(r[1].doc.transactionId)
        assertEquals("Tohle je tvoje vydaná faktura", r[2].skip); assertEquals("Neznámá sazba DPH", r[3].skip)
    }
}
