package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InvoiceImportTest {
    private fun day(m: Int, d: Int, y: Int = 2026) = localDate(y, m, d).toEpochDay()
    private val sup = InvoiceSupplier(id = 1, name = "Jan Test", ico = "12345678", vatPayer = true, dic = "CZ12345678", registryNote = "ŽR")
    private val series = listOf(InvoiceSeries(1, 1, "Faktury", InvoiceKind.INVOICE, isDefault = true), InvoiceSeries(2, 1, "Dobropisy", InvoiceKind.CREDIT_NOTE, "D{RRRR}{NNN}"),
        InvoiceSeries(3, 1, "Fakturoid", InvoiceKind.INVOICE, "{RRRR}-{NNNN}"))
    private val alza = InvoiceClient(id = 7, name = "Alza", ico = "27082440")
    private val iban = "CZ6508000000192000145399"
    private val account = Account(id = 4, alias = "fio", name = "Fio", typeId = 1, currency = "CZK", color = 0) to PaymentAccounts.Info("19-2000145399/0800", iban, "")

    private fun plan(docs: List<InvoiceImport.Doc>, existing: List<Invoice> = emptyList(), s: List<InvoiceSupplier> = listOf(sup)) = InvoiceImport.plan(docs, s, listOf(alza), existing)
    private fun build(rows: List<InvoiceImport.Row>, paid: Boolean = false, existing: List<Invoice> = emptyList()) =
        InvoiceImport.build(rows, series, listOf(alza), existing, listOf(account), paid, day(12, 23))

    private val fakturoid = """<?xml version="1.0" encoding="UTF-8"?>
<invoices type="array">
  <invoice><id type="integer">1</id><number>2026-0001</number><variable-symbol>20260001</variable-symbol><document-type>invoice</document-type><status>paid</status>
    <your-name>Jan Test</your-name><your-registration-no>12345678</your-registration-no>
    <client-name>Novák &amp; syn</client-name><client-registration-no>11111111</client-registration-no><client-city><![CDATA[Brno <střed>]]></client-city>
    <issued-on type="date">2026-11-03</issued-on><taxable-fulfillment-due>2026-11-01</taxable-fulfillment-due><due-on>2026-11-17</due-on><paid-on>2026-11-10</paid-on>
    <currency>CZK</currency><vat-price-mode>without_vat</vat-price-mode><total type="decimal">2039.0</total><iban>CZ65 0800 0000 1920 0014 5399</iban><private-note nil="true"/>
    <lines type="array">
      <line><name>Vývoj</name><quantity>1.5</quantity><unit-name>h</unit-name><unit-price>1000.0</unit-price><vat-rate>21</vat-rate><total-price-without-vat>1500.0</total-price-without-vat><total-vat>315.0</total-vat></line>
      <line><name>Kniha</name><quantity>2.0</quantity><unit-name>ks</unit-name><unit-price>100.0</unit-price><vat-rate>12</vat-rate></line>
    </lines></invoice>
  <invoice><number>D-1</number><document_type>correction</document_type><status>open</status><your_registration_no>12345678</your_registration_no><client_name>ALZA</client_name>
    <issued_on>2026-11-20</issued_on><due>14</due><currency>CZK</currency><total>-121.0</total>
    <lines><line><name>Sleva</name><quantity>1</quantity><unit_price>-100</unit_price><vat_rate>21</vat_rate></line></lines></invoice>
  <invoice><number>T-1</number><document_type>tax_document</document_type><your_registration_no>12345678</your_registration_no><issued_on>2026-11-20</issued_on><currency>CZK</currency>
    <lines><line><name>Záloha</name><unit_price>100</unit_price></line></lines></invoice>
  <invoice><number>X-1</number><your_registration_no>99999999</your_registration_no><your_name>Cizí</your_name><issued_on>2026-11-21</issued_on><currency>CZK</currency>
    <lines><line><name>Něco</name><unit_price>100</unit_price></line></lines></invoice>
</invoices>"""

    @Test fun fakturoidXml() {
        val docs = InvoiceImport.parse(fakturoid)
        assertEquals(4, docs.size)
        val rows = plan(docs).associateBy { it.doc.invoice.number }
        assertEquals(listOf(InvoiceImport.State.NEW, InvoiceImport.State.NEW, InvoiceImport.State.SKIP, InvoiceImport.State.SKIP), listOf("2026-0001", "D-1", "T-1", "X-1").map { rows[it]!!.state })
        val b = build(rows.values.toList(), paid = true)
        assertEquals(listOf("Novák & syn"), b.clients.map { it.name }); assertEquals("Brno <střed>", b.clients[0].city)
        val (i, items) = b.invoices[0]
        assertEquals(day(11, 3), i.issueDate); assertEquals(day(11, 1), i.taxDate); assertEquals(day(11, 17), i.dueDate); assertEquals(day(11, 10), i.paidDate)
        assertEquals(2039_00L, InvoiceMath.totals(items, i.vatMode).total); assertEquals(4L, i.bankAccountId); assertEquals(3L, i.seriesId)
        assertEquals(listOf("h", "ks"), items.map { it.unit }); assertEquals(b.clients[0].id, i.clientId); assertTrue(i.id < 0)
        val party = InvoiceFlow.party(i.supplierSnapshot)!!; assertTrue(party.vatPayer); assertEquals("ŽR", party.registryNote)
        val (c, ci) = b.invoices[1]
        assertEquals(InvoiceKind.CREDIT_NOTE, c.kind); assertEquals(7L, c.clientId); assertEquals(day(12, 4), c.dueDate); assertNull(c.paidDate)
        assertEquals(-121_00L, InvoiceMath.totals(ci, c.vatMode).total)
        // podruhé už tu jsou
        assertEquals(InvoiceImport.State.DUPLICATE, plan(docs, listOf(i.copy(id = 1))).first { it.doc.invoice.number == "2026-0001" }.state)
    }

    private fun input(inv: Invoice, items: List<InvoiceItem>) = InvoiceDocument.Input(inv, items, InvoiceParty.of(sup).copy(vatPayer = inv.vatMode != VatMode.NONE), InvoiceParty.of(alza), account.second)
    private fun invoice(n: String, mode: VatMode) = Invoice(id = 1, status = InvoiceStatus.ISSUED, supplierId = 1, clientId = 7, number = n, issueDate = day(11, 3), taxDate = day(11, 2),
        dueDate = day(11, 17), vatMode = mode, variableSymbol = "20260001", orderNumber = "OBJ 5", note = "Děkuji")

    /** Export ISDOC a zpátky dá stejnou fakturu. */
    @Test fun isdocRoundTrip() {
        val items = listOf(InvoiceItem(invoiceId = 1, name = "Práce", quantity = 1.5, unit = "h", unitPrice = 333_33, vatRate = 21), InvoiceItem(invoiceId = 1, name = "Kniha", quantity = 3.0, unit = "ks", unitPrice = 99_90, vatRate = 12))
        for (inv in listOf(invoice("20260001", VatMode.WITHOUT_VAT), invoice("20260002", VatMode.WITH_VAT), invoice("20260003", VatMode.NONE), invoice("Z1", VatMode.NONE).copy(kind = InvoiceKind.PROFORMA),
            invoice("20260004", VatMode.WITHOUT_VAT).copy(currency = "EUR", exchangeRate = 24.5), invoice("20260005", VatMode.NONE).copy(currency = "EUR"))) {
            val src = items.map { if (inv.vatMode == VatMode.NONE) it.copy(vatRate = 0) else it }
            val r = plan(InvoiceImport.parse(Isdoc.xml(input(inv, src)))).single()
            assertEquals(InvoiceImport.State.NEW, r.state, "${inv.number}: ${r.notes}")
            val b = build(listOf(r)); val (i, got) = b.invoices.single()
            assertTrue(b.clients.isEmpty()); assertEquals(7L, i.clientId); assertEquals(4L, i.bankAccountId)
            assertEquals(src.map { listOf(it.name, it.quantity, it.unit, it.unitPrice, it.vatRate) }, got.map { listOf(it.name, it.quantity, it.unit, it.unitPrice, it.vatRate) }, inv.number)
            assertEquals(inv.copy(id = 0, seriesId = null, bankAccountId = null, taxDate = 0, supplierSnapshot = "", clientSnapshot = "", createdAt = 0),
                i.copy(id = 0, seriesId = null, bankAccountId = null, taxDate = 0, supplierSnapshot = "", clientSnapshot = "", createdAt = 0))
            assertNull(i.paidDate); assertEquals(day(11, 17), build(listOf(r), paid = true).invoices.single().first.paidDate)
        }
    }

    @Test fun creditNoteLinksToInvoice() {
        val orig = invoice("20260001", VatMode.NONE); val it = listOf(InvoiceItem(invoiceId = 1, name = "A", unitPrice = 100_00))
        val credit = orig.copy(kind = InvoiceKind.CREDIT_NOTE, number = "D2026001")
        val docs = InvoiceImport.parse(listOf("d" to Isdoc.xml(input(credit, it.map { x -> x.copy(unitPrice = -x.unitPrice) }), orig), "f" to Isdoc.xml(input(orig, it)), "x" to "<a>", "y" to "<b/>"))
        assertEquals(2, docs.docs.size); assertEquals(listOf("x: Soubor není platné XML", "y: neznámý formát (umím ISDOC, Fakturoid XML a Peppol UBL)"), docs.errors)
        val b = build(plan(docs.docs))
        assertEquals(listOf(InvoiceKind.INVOICE, InvoiceKind.CREDIT_NOTE), b.invoices.map { it.first.kind })
        assertEquals(b.invoices[0].first.id, b.invoices[1].first.relatedInvoiceId); assertEquals(2L, b.invoices[1].first.seriesId)
        // původní faktura už v aplikaci je
        assertEquals(55L, build(plan(docs.docs.take(1)), existing = listOf(orig.copy(id = 55))).invoices.single().first.relatedInvoiceId)
    }

    @Test fun peppolUbl() {
        fun xml(root: String, line: String, qty: String) = """<$root xmlns="urn:oasis:names:specification:ubl:schema:xsd:$root-2" xmlns:cac="urn:cac" xmlns:cbc="urn:cbc">
<cbc:ID>U1</cbc:ID><cbc:IssueDate>2026-11-03</cbc:IssueDate><cbc:DueDate>2026-11-17</cbc:DueDate><cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
<cac:AccountingSupplierParty><cac:Party><cac:PartyLegalEntity><cbc:RegistrationName>Jan Test</cbc:RegistrationName><cbc:CompanyID schemeID="0154">12345678</cbc:CompanyID></cac:PartyLegalEntity></cac:Party></cac:AccountingSupplierParty>
<cac:AccountingCustomerParty><cac:Party><cac:PostalAddress><cbc:StreetName>Hauptstr. 1</cbc:StreetName><cbc:CityName>Berlin</cbc:CityName><cac:Country><cbc:IdentificationCode>DE</cbc:IdentificationCode></cac:Country></cac:PostalAddress>
<cac:PartyTaxScheme><cbc:CompanyID>DE123</cbc:CompanyID></cac:PartyTaxScheme><cac:PartyLegalEntity><cbc:RegistrationName>Firma GmbH</cbc:RegistrationName></cac:PartyLegalEntity></cac:Party></cac:AccountingCustomerParty>
<cac:PaymentMeans><cbc:PaymentID>123</cbc:PaymentID><cac:PayeeFinancialAccount><cbc:ID>$iban</cbc:ID></cac:PayeeFinancialAccount></cac:PaymentMeans>
<cac:AllowanceCharge><cbc:ChargeIndicator>false</cbc:ChargeIndicator><cbc:Amount>10.00</cbc:Amount><cac:TaxCategory><cbc:ID>S</cbc:ID><cbc:Percent>21</cbc:Percent></cac:TaxCategory></cac:AllowanceCharge>
<cac:LegalMonetaryTotal><cbc:TaxInclusiveAmount>108.90</cbc:TaxInclusiveAmount><cbc:PayableRoundingAmount>0.10</cbc:PayableRoundingAmount><cbc:PayableAmount>109.00</cbc:PayableAmount></cac:LegalMonetaryTotal>
<cac:$line><cbc:ID>1</cbc:ID><cbc:$qty unitCode="HUR">3</cbc:$qty><cbc:LineExtensionAmount>100.00</cbc:LineExtensionAmount><cac:Item><cbc:Name>Beratung</cbc:Name>
<cac:ClassifiedTaxCategory><cbc:ID>S</cbc:ID><cbc:Percent>21.0</cbc:Percent></cac:ClassifiedTaxCategory></cac:Item><cac:Price><cbc:PriceAmount>33.3333</cbc:PriceAmount></cac:Price></cac:$line></$root>"""
        val r = plan(InvoiceImport.parse(xml("Invoice", "InvoiceLine", "InvoicedQuantity"))).single()
        assertEquals(InvoiceImport.State.NEW, r.state); assertEquals(listOf("V souboru chybí kurz"), r.notes)
        val (i, items) = build(listOf(r)).invoices.single()
        // 3 × 33,3333 nejde zapsat na centy, zůstane přesná částka; zaokrouhlení jako položka
        assertEquals(listOf("Beratung (3 h)" to 100_00L, "Sleva" to -10_00L, InvoiceImport.ROUNDING to 10L), items.map { it.name to it.unitPrice })
        assertEquals(109_00L, InvoiceMath.totals(items, i.vatMode).total); assertEquals("DE", InvoiceFlow.party(i.clientSnapshot)!!.country); assertEquals(4L, i.bankAccountId)
        // UBL dobropis má kladné částky, v aplikaci je záporný
        val (c, ci) = build(plan(InvoiceImport.parse(xml("CreditNote", "CreditNoteLine", "CreditedQuantity")))).invoices.single()
        assertEquals(InvoiceKind.CREDIT_NOTE, c.kind); assertEquals(-109_00L, InvoiceMath.totals(ci, c.vatMode).total)
    }

    @Test fun mismatchAndMissingSupplier() {
        val docs = InvoiceImport.parse(fakturoid.replace("2039.0", "3000.0"))
        assertEquals(InvoiceImport.State.CHECK, plan(docs).first { it.doc.invoice.number == "2026-0001" }.state)
        assertTrue(plan(docs, s = emptyList()).all { it.state == InvoiceImport.State.SKIP })
        assertFailsWith<IllegalArgumentException> { InvoiceImport.parse("není xml") }
    }

    @Test fun xmlParser() {
        val n = Xml.parse("<?xml version='1.0'?><!-- x --><a:r k=\"1 > 0\" q='&quot;'>t&#269;&#x10D;<b/><c>1</c><c>2</c></a:r>")
        assertEquals("tčč", n.text); assertEquals("1 > 0", n.attrs["k"]); assertEquals("\"", n.attrs["q"]); assertEquals(listOf("1", "2"), n.all("C").map { it.text }); assertNotNull(n.child("b"))
        listOf("", "<a>", "<a></b>", "<a/><b/>", "<a", "<!-- ").forEach { assertFailsWith<IllegalArgumentException>(it) { Xml.parse(it) } }
    }

    // ---------- export ----------

    @Test fun exportSelection() {
        val a = invoice("1", VatMode.NONE).copy(paidDate = day(12, 1)); val b = invoice("2", VatMode.NONE).copy(id = 2, issueDate = day(12, 5), clientId = 8)
        val all = listOf(a, b, a.copy(id = 3, number = "3", status = InvoiceStatus.CANCELLED), a.copy(id = 4, status = InvoiceStatus.DRAFT), a.copy(id = 5, number = "5", kind = InvoiceKind.PROFORMA))
        val f = InvoiceExport.Filter(day(11, 1), day(11, 30))
        fun ids(x: InvoiceExport.Filter, t: InvoiceExport.Format = InvoiceExport.Format.PDF) = InvoiceExport.select(all, x, t, day(12, 23)).map { it.id }
        assertEquals(listOf(1L, 3L, 5L), ids(f)); assertEquals(listOf(1L, 5L), ids(f, InvoiceExport.Format.ISDOC))
        assertEquals(listOf(1L, 3L, 5L), ids(f.copy(from = day(12, 1), to = day(12, 31), by = InvoiceExport.DateBy.PAID)))
        assertEquals(listOf(5L), ids(f.copy(kinds = setOf(InvoiceKind.PROFORMA)))); assertEquals(listOf(2L), ids(f.copy(to = day(12, 31), clients = setOf(8))))
        assertEquals(listOf(3L), ids(f.copy(states = setOf(InvoiceState.CANCELLED))))
        assertEquals("faktury-2026-11-isdoc.zip", InvoiceExport.fileName(InvoiceExport.Format.ISDOC, f))
        assertEquals("faktury-2026.csv", InvoiceExport.fileName(InvoiceExport.Format.CSV, f.copy(from = day(1, 1), to = day(12, 31))))
    }

    @Test fun exportTables() {
        val d = input(invoice("20260001", VatMode.WITHOUT_VAT).copy(label = "a;\"b\""), listOf(InvoiceItem(invoiceId = 1, name = "R&D", quantity = 2.0, unitPrice = 50_00, vatRate = 21)))
        val csv = InvoiceExport.csv(listOf(d), day(11, 5)).split("\r\n")
        assertEquals(3, csv.size); assertTrue(csv[1].startsWith("20260001;Faktura;Neuhrazená;Alza;27082440;")); assertTrue("3. 11. 2026;2. 11. 2026;17. 11. 2026;;CZK;100,00;21,00;121,00;;121,00;" in csv[1], csv[1])
        assertTrue(csv[1].endsWith(";\"a;\"\"b\"\"\""))
        val x = InvoiceExport.xlsx(listOf(d), day(11, 5)).toMap()
        x.values.forEach { Xml.parse(it) }
        assertTrue("<c r=\"A1\" s=\"1\" t=\"inlineStr\"><is><t xml:space=\"preserve\">Číslo</t></is></c>" in x["xl/worksheets/sheet1.xml"]!!)
        assertTrue("<v>${day(11, 3) + 25569}</v>" in x["xl/worksheets/sheet1.xml"]!!); assertTrue("R&amp;D" in x["xl/worksheets/sheet2.xml"]!!)
        assertEquals(listOf("a.x", "a (2).x"), InvoiceExport.unique(listOf("a.x" to 1, "a.x" to 2)).map { it.first })
        val p = Xml.parse(InvoiceExport.pohoda(listOf(d), "1"))
        assertEquals("12345678", p.attrs["ico"]); val h = p.node("dataPackItem/invoice")!!
        assertEquals("issuedInvoice", h.at("invoiceHeader/invoiceType")); assertEquals("0800", h.at("invoiceHeader/account/bankCode")); assertEquals("high", h.at("invoiceDetail/invoiceItem/rateVAT"))
        assertEquals("100.00", h.at("invoiceDetail/invoiceItem/homeCurrency/price"))
    }
}
