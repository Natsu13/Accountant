package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InvoicePaymentsTest {
    private val day = 20_800L
    private val client = InvoiceParty("Alza.cz a.s.", ico = "27082440", dic = "CZ27082440", street = "Jankovcova 1522/53", city = "Praha 7", zip = "170 00")
    private val supplier = InvoiceParty("Jan Novák", ico = "12345678", street = "Dlouhá 1", city = "Praha", zip = "110 00")

    private fun inv(id: Long, number: String, vs: String = number) = Invoice(
        id = id, status = InvoiceStatus.ISSUED, supplierId = 1, number = number, issueDate = day, taxDate = day, dueDate = day + 14,
        variableSymbol = vs, clientSnapshot = """{"name":"Alza.cz a.s."}""",
    )
    private fun tx(id: Long, amount: Long, title: String, note: String = "", d: Long = day + 5, kind: TxKind = TxKind.INCOME) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = 1, amount = amount, timestamp = startOfDayMillis(dateOfEpochDay(d)) + 43_200_000,
            title = title, note = note)

    @Test fun vsToken() {
        assertTrue(InvoicePayments.hasVs("VS0020260001 · KS0308", "20260001"))
        assertTrue(InvoicePayments.hasVs("Platba VS 20260001", "20260001"))
        assertFalse(InvoicePayments.hasVs("VS120260001", "20260001"))
        assertFalse(InvoicePayments.hasVs("VS202600011", "20260001"))
        assertFalse(InvoicePayments.hasVs("cokoli", ""))
    }

    @Test fun matchByVsAndName() {
        val invs = listOf(inv(1, "20260001"), inv(2, "20260002"), inv(3, "20260003"))
        val txs = listOf(
            tx(10, 8500_00, "ALZA CZ", "VS20260001"),          // jistá shoda (VS)
            tx(11, 1000_00, "Alza.cz a.s."),                   // jen jméno → možná shoda s fakturou 2
            tx(12, 2000_00, "Někdo", "VS20260003"),            // VS sedí, ale jiná částka → nic
            tx(13, 8500_00, "ALZA", "VS20260001", kind = TxKind.EXPENSE), // výdaj se nepočítá
            tx(14, 1000_00, "Alza", d = day - 30),             // dávno před vystavením
        )
        val totals = mapOf(1L to 8500_00L, 2L to 1000_00L, 3L to 3000_00L)
        val m = InvoicePayments.matches(invs, txs, { totals.getValue(it.id) }, { "CZK" }, emptySet())
        assertEquals(listOf(1L to 10L, 2L to 11L), m.map { it.invoice.id to it.tx.id })
        assertEquals(listOf(true, false), m.map { it.byVs })
        // Navázaný pohyb, jiná měna účtu, uhrazená faktura → nic
        assertTrue(InvoicePayments.matches(invs, txs, { totals.getValue(it.id) }, { "CZK" }, setOf(10L, 11L)).isEmpty())
        assertTrue(InvoicePayments.matches(invs, txs, { totals.getValue(it.id) }, { "EUR" }, emptySet()).isEmpty())
        assertTrue(InvoicePayments.matches(invs.map { it.copy(paidDate = day) }, txs, { totals.getValue(it.id) }, { "CZK" }, emptySet()).isEmpty())
    }

    @Test fun oneTxForOneInvoice() {
        val invs = listOf(inv(1, "20260001", vs = "111"), inv(2, "20260002", vs = "222"))
        val txs = listOf(tx(10, 500_00, "Alza", "VS222"))
        val m = InvoicePayments.matches(invs, txs, { 500_00 }, { "CZK" }, emptySet())
        assertEquals(listOf(2L to true), m.map { it.invoice.id to it.byVs })
    }

    @Test fun incomeTx() {
        val t = InvoicePayments.incomeTx(inv(1, "20260001"), 8500_00, 7, 3, day + 2, "Alza.cz a.s.", "faktura_20260001", true)
        assertEquals(TxKind.INCOME, t.kind)
        assertEquals(8500_00, t.amount)
        assertEquals("Faktura 20260001 – Alza.cz a.s.", t.title)
        assertEquals(day + 2, dateOfMillis(t.timestamp).toEpochDay())
        assertTrue(InvoicePayments.hasVs(t.note, "20260001"))
    }

    @Test fun repeat() {
        val start = localDate(2026, 1, 31).toEpochDay()
        val src = inv(1, "20260001").copy(issueDate = start, dueDate = start + 14, repeatMonths = 1, repeatNext = localDate(2026, 2, 28).toEpochDay(),
            publicId = "abc", paymentTxId = 5, paidDate = start)
        val items = listOf(InvoiceItem(id = 9, invoiceId = 1, name = "Hosting", unitPrice = 100_00))
        assertFalse(InvoiceRepeat.due(src, localDate(2026, 2, 27).toEpochDay()))
        val (made, next) = InvoiceRepeat.generate(src, items, localDate(2026, 4, 1).toEpochDay())
        assertEquals(listOf(localDate(2026, 2, 28), localDate(2026, 3, 28)).map { it.toEpochDay() }, made.map { it.first.issueDate })
        assertEquals(made[0].first.issueDate + 14, made[0].first.dueDate)
        made.forEach { (i, it) ->
            assertEquals(InvoiceStatus.DRAFT, i.status); assertEquals("", i.number); assertEquals(null, i.paidDate)
            assertEquals("", i.publicId); assertEquals(null, i.paymentTxId); assertEquals(0, i.repeatMonths)
            assertEquals(listOf(0L), it.map { x -> x.id })
        }
        assertEquals(localDate(2026, 4, 28).toEpochDay(), next.repeatNext)
        // Konec opakování
        val ended = src.copy(repeatUntil = localDate(2026, 3, 1).toEpochDay())
        assertEquals(1, InvoiceRepeat.generate(ended, items, localDate(2026, 6, 1).toEpochDay()).first.size)
    }

    @Test fun reminder() {
        val v = InvoiceReminder.vars(inv(1, "20260001"), "8 500,00 Kč", "Jan Novák", "Alza",
            PaymentAccounts.Info("19-2000145399/0800", "", ""), "https://x/f/a#k", day + 20)
        val b = InvoiceReminder.body(null, v)
        assertTrue("splatná 27. 12. 2026 (před 6 dny)." in b, b)
        assertTrue("Číslo účtu: 19-2000145399/0800" in b)
        assertTrue("Variabilní symbol: 20260001" in b)
        assertTrue("Faktura online: https://x/f/a#k" in b)
        assertEquals("Upomínka: faktura 20260001 po splatnosti", InvoiceReminder.subject(inv(1, "20260001"), null, v))
        // bez odkazu a účtu: řádky zmizí, prázdné řádky se nezdvojí
        val b2 = InvoiceReminder.body(null, v + mapOf("odkaz" to "", "ucet" to ""))
        assertFalse("Faktura online" in b2 || "Číslo účtu" in b2 || "\n\n\n" in b2, b2)
        // vlastní šablona, neznámá proměnná zůstane
        val sup = InvoiceSupplier(name = "X", reminderSubject = "Faktura {cislo}", reminderText = "Ahoj {odberatel}, {dni} dní. {neznamy}")
        assertEquals("Ahoj Alza, 6 dní. {neznamy}", InvoiceReminder.body(sup, v))
        assertEquals("Faktura 20260001", InvoiceReminder.subject(inv(1, "20260001"), sup, v))
    }

    private fun plan() = PlannedPayment(id = 5, alias = "najem", title = "Nájem", kind = TxKind.INCOME, accountId = 1, amount = 100_00, startDate = day)
    private fun occ(orig: Long, date: Long = orig, skipped: Boolean = false) =
        Occurrence(plan(), dateOfEpochDay(orig), dateOfEpochDay(date), dateOfEpochDay(date), 100_00, null, skipped, null, null)

    @Test fun plannedInvoices() {
        val src = inv(1, "20260001").copy(repeatPlannedId = 5, repeatDaysBefore = 7, repeatNext = day, repeatIssue = true)
        val items = listOf(InvoiceItem(id = 9, invoiceId = 1, name = "Nájem", unitPrice = 100_00))
        val occs = listOf(occ(day - 30), occ(day + 5, day + 6), occ(day + 35, skipped = true), occ(day + 65))
        // dnes: jen výskyt za 5 dní (posunutý na +6) je do 7 dní
        val (made, next) = InvoicePlanned.generate(src, items, occs, emptySet(), day)
        assertEquals(1, made.size)
        val (i, its) = made[0]
        assertEquals(day, i.issueDate); assertEquals(day + 6, i.dueDate)
        assertEquals(5L, i.plannedId); assertEquals(day + 5, i.occurrenceDate); assertEquals(null, i.repeatPlannedId)
        assertEquals(InvoiceStatus.DRAFT, i.status); assertEquals(listOf("Nájem"), its.map { it.name })
        assertEquals(day + 6, next.repeatNext)
        // znovu: nic (posunutý den i existující faktura)
        assertTrue(InvoicePlanned.generate(next, items, occs, emptySet(), day).first.isEmpty())
        assertTrue(InvoicePlanned.generate(src, items, occs, setOf(5L to day + 5), day).first.isEmpty())
        // za 2 měsíce: přeskočený výskyt se vynechá, další se vystaví
        val later = InvoicePlanned.generate(next, items, occs, emptySet(), day + 60).first
        assertEquals(listOf(day + 65), later.map { it.first.dueDate })
        // konec opakování
        assertTrue(InvoicePlanned.generate(next.copy(repeatUntil = day + 40), items, occs, emptySet(), day + 60).first.isEmpty())
        // klasické opakování se pro plán nespouští
        assertFalse(InvoiceRepeat.due(src.copy(repeatMonths = 1), day + 100))
    }

    @Test fun plannedPaySync() {
        val i = inv(1, "20260001").copy(plannedId = 5, occurrenceDate = day + 5)
        val t = tx(20, 100_00, "Nájem", d = day + 6).copy(plannedId = 5, occurrenceDate = day + 5)
        val paid = InvoicePlanned.sync(listOf(i, inv(2, "20260002")), listOf(t))
        assertEquals(listOf(Triple(1L, day + 6, 20L)), paid.map { Triple(it.id, it.paidDate, it.paymentTxId) })
        assertTrue(InvoicePlanned.sync(paid, listOf(t)).isEmpty())
        // potvrzení zrušeno → úhrada zrušena
        assertEquals(listOf(null), InvoicePlanned.sync(paid, emptyList()).map { it.paidDate })
    }

    @Test fun isdoc() {
        val items = listOf(
            InvoiceItem(invoiceId = 1, name = "Vývoj <aplikace>", quantity = 1.5, unit = "h", unitPrice = 1000_00, vatRate = 21),
            InvoiceItem(invoiceId = 1, name = "Kniha", quantity = 2.0, unit = "ks", unitPrice = 100_00, vatRate = 12),
        )
        val invoice = inv(1, "20260001").copy(vatMode = VatMode.WITHOUT_VAT)
        val input = InvoiceDocument.Input(invoice, items, supplier.copy(dic = "CZ12345678", vatPayer = true), client,
            PaymentAccounts.Info("19-2000145399/0800", "CZ6508000000192000145399", "GIBACZPX"))
        val x = Isdoc.xml(input)
        listOf(
            "<Invoice xmlns=\"http://isdoc.cz/namespace/2013\" version=\"6.0.2\">", "<DocumentType>1</DocumentType>",
            "<VATApplicable>true</VATApplicable>", "<Name>Vývoj &lt;aplikace&gt;</Name>".replace("Name", "Description"),
            "<InvoicedQuantity unitCode=\"h\">1.5</InvoicedQuantity>", "<LineExtensionAmount>1500.00</LineExtensionAmount>",
            "<LineExtensionTaxAmount>315.00</LineExtensionTaxAmount>", "<UnitPrice>1000.00</UnitPrice>",
            "<StreetName>Jankovcova</StreetName>", "<BuildingNumber>1522/53</BuildingNumber>",
            "<CompanyID>CZ27082440</CompanyID>", "<TaxExclusiveAmount>1700.00</TaxExclusiveAmount>",
            "<TaxInclusiveAmount>2039.00</TaxInclusiveAmount>", "<PayableAmount>2039.00</PayableAmount>",
            "<ID>19-2000145399</ID>", "<BankCode>0800</BankCode>", "<VariableSymbol>20260001</VariableSymbol>",
            "<IssueDate>2026-12-13</IssueDate>",
        ).forEach { assertTrue(it in x, "$it\n$x") }
        assertEquals(Isdoc.uuid("12345678", invoice), Regex("<UUID>(.*)</UUID>").find(x)!!.groupValues[1])
        assertTrue(Regex("^[0-9A-F]{8}-[0-9A-F]{4}-4[0-9A-F]{3}-[89AB][0-9A-F]{3}-[0-9A-F]{12}$").matches(Isdoc.uuid("1", invoice)))
        // dobropis: typ 2 a odkaz na původní fakturu
        val cn = Isdoc.xml(InvoiceDocument.Input(invoice.copy(kind = InvoiceKind.CREDIT_NOTE, number = "D1"), items, supplier, client, null), invoice)
        assertTrue("<DocumentType>2</DocumentType>" in cn && "<OriginalDocumentReference id=\"OD1\">" in cn, cn)
    }

    @Test fun foreignCurrency() {
        val items = listOf(InvoiceItem(invoiceId = 1, name = "Konzultace", quantity = 1.0, unitPrice = 100_00, vatRate = 21))
        val invoice = inv(1, "20260002").copy(vatMode = VatMode.WITHOUT_VAT, currency = "EUR", exchangeRate = 25.125)
        val input = InvoiceDocument.Input(invoice, items, supplier.copy(dic = "CZ12345678", vatPayer = true), client,
            PaymentAccounts.Info("19-2000145399/0800", "CZ6508000000192000145399", "GIBACZPX"))
        assertEquals(304013L, InvoiceFx.czk(121_00, invoice))
        assertEquals("25,125", InvoiceFx.rateText(25.125, true)); assertEquals("0,06512", InvoiceFx.rateText(0.06512, true))
        @Suppress("UNCHECKED_CAST") val ex = InvoiceDocument.view(input)["exchange"] as Map<String, Any?>
        assertEquals("25,125", ex["rate"]); assertTrue((ex["vat"] as String).startsWith("527,63"), ex.toString())
        for (t in InvoiceTemplates.BUILTIN) {
            val h = InvoiceDocument.html(t.html, input)
            assertTrue("Kurz ČNB k 13. 12. 2026: 1 EUR = 25,125 CZK" in h && "DPH celkem 527,63" in h, h)
        }
        val x = Isdoc.xml(input)
        println("ISDOC-FX-BEGIN\n$x\nISDOC-FX-END")
        listOf(
            "<LocalCurrencyCode>CZK</LocalCurrencyCode>", "<ForeignCurrencyCode>EUR</ForeignCurrencyCode>", "<CurrRate>25.125</CurrRate>",
            "<LineExtensionAmountCurr>100.00</LineExtensionAmountCurr>", "<LineExtensionAmount>2512.50</LineExtensionAmount>",
            "<TaxAmountCurr>21.00</TaxAmountCurr>", "<TaxAmount>527.63</TaxAmount>",
            "<PayableAmount>3040.13</PayableAmount>", "<PayableAmountCurr>121.00</PayableAmountCurr>",
        ).forEach { assertTrue(it in x, "$it\n$x") }
        // bez kurzu zůstává měna faktury jako místní
        assertTrue("<LocalCurrencyCode>EUR</LocalCurrencyCode>" in Isdoc.xml(InvoiceDocument.Input(invoice.copy(exchangeRate = null), items, supplier, client, null)))
        assertEquals(null, InvoiceFlow.duplicate(invoice, items, 1).first.exchangeRate)
    }
}
