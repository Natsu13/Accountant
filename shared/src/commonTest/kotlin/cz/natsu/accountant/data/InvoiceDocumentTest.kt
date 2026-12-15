package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InvoiceDocumentTest {
    private fun String.n() = replace('\u00A0', ' ').replace('\u202F', ' ')

    @Test fun mustacheBasics() {
        val data = mapOf(
            "name" to "<Jan & spol>", "list" to listOf(mapOf("x" to 1), mapOf("x" to 2)), "empty" to emptyList<Any>(),
            "obj" to mapOf("a" to mapOf("b" to "hluboko")), "yes" to true, "no" to false, "blank" to "",
        )
        assertEquals("&lt;Jan &amp; spol&gt;|<Jan & spol>|<Jan & spol>",
            Mustache.render("{{name}}|{{{name}}}|{{& name}}", data))
        assertEquals("[1][2]", Mustache.render("{{#list}}[{{x}}]{{/list}}", data))
        assertEquals("prázdno", Mustache.render("{{#empty}}x{{/empty}}{{^empty}}prázdno{{/empty}}", data))
        assertEquals("hluboko hluboko", Mustache.render("{{obj.a.b}} {{#obj}}{{#a}}{{b}}{{/a}}{{/obj}}", data))
        assertEquals("ano", Mustache.render("{{#yes}}ano{{/yes}}{{#no}}ne{{/no}}{{#blank}}b{{/blank}}{{#missing}}m{{/missing}}{{! komentář }}", data))
        // vnitřní kontext vidí i vnější proměnné
        assertEquals("1<Jan & spol>2<Jan & spol>", Mustache.render("{{#list}}{{x}}{{{name}}}{{/list}}", data))
        assertEquals("a,b,", Mustache.render("{{#l}}{{.}},{{/l}}", mapOf("l" to listOf("a", "b"))))
    }

    @Test fun mustacheErrors() {
        assertNotNull(Mustache.validate("{{#a}}bez konce"))
        assertNotNull(Mustache.validate("{{#a}}x{{/b}}"))
        assertNotNull(Mustache.validate("{{/a}}"))
        assertNotNull(Mustache.validate("{{neuzavřeno"))
        assertNull(Mustache.validate("{{#a}}{{b}}{{/a}}"))
        InvoiceTemplates.BUILTIN.forEach { assertNull(Mustache.validate(it.html), it.id) }
        assertNull(Mustache.validate(InvoiceTemplates.download(InvoiceTemplates.BUILTIN.first().html)))
    }

    private val day = 20_800L
    private val supplier = InvoiceParty("Jan Novák", ico = "12345678", street = "Dlouhá 1", city = "Praha", zip = "110 00",
        registryNote = "Zapsán v živnostenském rejstříku.")
    private val client = InvoiceParty("Alza.cz a.s.", ico = "27082440", dic = "CZ27082440", city = "Praha 7", zip = "170 00")

    private fun invoice(vat: VatMode) = Invoice(
        id = 1, kind = InvoiceKind.INVOICE, status = InvoiceStatus.ISSUED, supplierId = 1, number = "20260001",
        issueDate = day, taxDate = day, dueDate = day + 14, vatMode = vat, variableSymbol = "20260001",
    )

    @Test fun nonPayerInvoice() {
        val items = listOf(InvoiceItem(invoiceId = 1, name = "Vývoj <aplikace>", quantity = 1.5, unit = "h", unitPrice = 1000_00))
        val input = InvoiceDocument.Input(invoice(VatMode.NONE), items, supplier, client,
            PaymentAccounts.Info("19-2000145399/0800", "CZ6508000000192000145399", ""), qrImage = "data:image/png;base64,AAA",
            footer = "Děkuji")
        InvoiceTemplates.BUILTIN.forEach { t ->
            val html = InvoiceDocument.html(t.html, input).n()
            assertTrue("20260001" in html, t.id)
            assertTrue("1 500,00 Kč" in html, t.id)
            assertTrue("1,5 h" in html, t.id)
            assertTrue("Vývoj &lt;aplikace&gt;" in html, t.id)
            assertTrue("Nejsem plátce DPH." in html, t.id)
            assertTrue("src=\"data:image/png;base64,AAA\"" in html, t.id)
            assertTrue("Děkuji" in html && "Alza.cz a.s." in html && "19-2000145399/0800" in html, t.id)
            assertFalse("{{" in html, t.id)
            assertFalse("DUZP" in html || "Datum zdan" in html, t.id)
        }
        assertEquals("Faktura", InvoiceDocument.view(input)["title"])
    }

    @Test fun payerInvoice() {
        val items = listOf(
            InvoiceItem(invoiceId = 1, name = "Práce", quantity = 2.0, unitPrice = 1000_00, vatRate = 21),
            InvoiceItem(invoiceId = 1, name = "Kniha", quantity = 1.0, unitPrice = 100_00, vatRate = 12),
        )
        val input = InvoiceDocument.Input(invoice(VatMode.WITHOUT_VAT), items, supplier.copy(vatPayer = true, dic = "CZ12345678"), client, null)
        val v = InvoiceDocument.view(input)
        assertEquals("Faktura – daňový doklad", v["title"])
        assertEquals("2 532,00 Kč", (v["total"] as String).n())
        val html = InvoiceDocument.html(InvoiceTemplates.builtin("classic").html, input).n()
        assertTrue("420,00 Kč" in html && "12,00 Kč" in html && "Datum zdan" in html)
        assertFalse("Nejsem plátce" in html)
    }

    @Test fun customTemplateFallback() {
        val s = InvoiceSupplier(name = "X", template = InvoiceTemplates.CUSTOM, customTemplate = "{{#a}}rozbitá")
        assertEquals(InvoiceTemplates.BUILTIN.first().html, InvoiceTemplates.forSupplier(s))
        assertEquals("ok {{number}}", InvoiceTemplates.forSupplier(s.copy(customTemplate = "ok {{number}}")))
        assertEquals(InvoiceTemplates.builtin("modern").html, InvoiceTemplates.forSupplier(s.copy(template = "modern")))
        assertEquals("1,25", InvoiceDocument.quantity(1.25))
        assertEquals("3", InvoiceDocument.quantity(3.0))
    }
}
