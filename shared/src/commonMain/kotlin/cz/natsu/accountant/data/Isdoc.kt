package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*

/**
 * Export faktury do ISDOC 6.0.2 (český standard pro elektronické faktury, umí ho načíst většina účetních programů).
 * Pořadí prvků odpovídá schématu (xs:sequence). Faktura v Kč (nebo cizí měna bez kurzu) má jen LocalCurrencyCode s kurzem 1;
 * cizí měna s kurzem ČNB má LocalCurrencyCode CZK + ForeignCurrencyCode, částky v Kč a k nim prvky …Curr v cizí měně.
 */
object Isdoc {
    const val NS = "http://isdoc.cz/namespace/2013"

    fun fileName(inv: Invoice) = (if (inv.kind == InvoiceKind.CREDIT_NOTE) "dobropis-" else "faktura-") +
        inv.number.ifBlank { "koncept" }.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".isdoc"

    fun esc(s: String) = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;")
            '\n', '\t' -> append(c)
            else -> if (c.code >= 0x20) append(c)
        }
    }

    private fun date(d: Long) = dateOfEpochDay(d).let { "${it.year}-${p2(it.monthValue)}-${p2(it.dayOfMonth)}" }
    private fun p2(n: Int) = n.toString().padStart(2, '0')

    /** Stabilní UUID z dodavatele a čísla dokladu (opakovaný export = stejný doklad). */
    fun uuid(supplierIco: String, inv: Invoice): String {
        val src = "$supplierIco|${inv.kind}|${inv.number}|${inv.issueDate}"
        fun fnv(seed: Long): Long { var h = seed; for (c in src) { h = h xor c.code.toLong(); h *= 0x100000001b3L }; return h }
        val hex = (fnv(-0x340d631b7bdddcdbL).toULong().toString(16).padStart(16, '0') +
            fnv(0x6c62272e07bb0142L).toULong().toString(16).padStart(16, '0')).toCharArray()
        hex[12] = '4'; hex[16] = "89ab"[hex[16].digitToInt(16) and 3]
        val h = hex.concatToString().uppercase()
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }

    /** „Jankovcova 1522/53“ → ulice „Jankovcova“, číslo „1522/53“. */
    fun splitStreet(s: String): Pair<String, String> {
        val m = Regex("^(.*\\S)\\s+(\\d[\\w/-]*)$").find(s.trim()) ?: return s.trim() to ""
        return m.groupValues[1] to m.groupValues[2]
    }

    fun xml(input: InvoiceDocument.Input, original: Invoice? = null): String {
        val inv = input.invoice
        val fx = InvoiceFx.applies(inv)
        val cur = if (fx) "CZK" else inv.currency
        fun amt(minor: Long) = if (fx) Money.fromMinor(InvoiceFx.czk(minor, inv), "CZK").dPlain() else Money.fromMinor(minor, cur).dPlain()
        fun famt(minor: Long) = Money.fromMinor(minor, inv.currency).dPlain()
        val totals = InvoiceMath.totals(input.items, inv.vatMode)
        val vatPayer = inv.vatMode != VatMode.NONE
        val sb = StringBuilder()
        var depth = 0
        fun line(s: String) { repeat(depth) { sb.append("  ") }; sb.append(s).append('\n') }
        fun el(name: String, value: String, attrs: String = "") = line("<$name$attrs>${esc(value)}</$name>")
        fun open(name: String, attrs: String = "") { line("<$name$attrs>"); depth++ }
        fun close(name: String) { depth--; line("</$name>") }
        /** Prvek v Kč, u cizí měny před ním (nebo za ním) i …Curr. */
        fun pair(name: String, minor: Long, currAfter: Boolean = false) {
            if (fx && !currAfter) el(name + "Curr", famt(minor))
            el(name, amt(minor))
            if (fx && currAfter) el(name + "Curr", famt(minor))
        }

        fun party(tag: String, p: InvoiceParty?) {
            open(tag); open("Party")
            open("PartyIdentification"); el("ID", p?.ico.orEmpty()); close("PartyIdentification")
            open("PartyName"); el("Name", p?.name.orEmpty()); close("PartyName")
            val (street, no) = splitStreet(p?.street.orEmpty())
            open("PostalAddress")
            el("StreetName", street); el("BuildingNumber", no); el("CityName", p?.city.orEmpty()); el("PostalZone", p?.zip.orEmpty())
            open("Country"); el("IdentificationCode", p?.country?.ifBlank { "CZ" } ?: "CZ"); el("Name", ""); close("Country")
            close("PostalAddress")
            if (!p?.dic.isNullOrBlank()) { open("PartyTaxScheme"); el("CompanyID", p!!.dic); el("TaxScheme", "VAT"); close("PartyTaxScheme") }
            if (p != null && (p.email.isNotBlank() || p.phone.isNotBlank())) {
                open("Contact"); if (p.phone.isNotBlank()) el("Telephone", p.phone); if (p.email.isNotBlank()) el("ElectronicMail", p.email); close("Contact")
            }
            close("Party"); close(tag)
        }

        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        open("Invoice", " xmlns=\"$NS\" version=\"6.0.2\"")
        el("DocumentType", when (inv.kind) { InvoiceKind.CREDIT_NOTE -> "2"; InvoiceKind.PROFORMA -> "4"; InvoiceKind.INVOICE -> "1" })
        el("ID", inv.number)
        el("UUID", uuid(input.supplier?.ico.orEmpty(), inv))
        el("IssuingSystem", "Accountant")
        el("IssueDate", date(inv.issueDate))
        if (vatPayer) el("TaxPointDate", date(inv.taxDate))
        el("VATApplicable", vatPayer.toString())
        el("ElectronicPossibilityAgreementReference", "")
        listOf(inv.introText, inv.note).filter(String::isNotBlank).joinToString("\n").takeIf(String::isNotBlank)?.let { el("Note", it) }
        el("LocalCurrencyCode", cur)
        if (fx) el("ForeignCurrencyCode", inv.currency)
        el("CurrRate", if (fx) decimalOf64(inv.exchangeRate!!).dStripZeros().dPlain() else "1")
        el("RefCurrRate", "1")
        party("AccountingSupplierParty", input.supplier)
        party("AccountingCustomerParty", input.client)
        if (inv.orderNumber.isNotBlank()) {
            open("OrderReferences"); open("OrderReference", " id=\"OR1\""); el("SalesOrderID", inv.orderNumber); close("OrderReference"); close("OrderReferences")
        }
        if (inv.kind == InvoiceKind.CREDIT_NOTE && original != null) {
            open("OriginalDocumentReferences"); open("OriginalDocumentReference", " id=\"OD1\"")
            el("ID", original.number); el("IssueDate", date(original.issueDate))
            close("OriginalDocumentReference"); close("OriginalDocumentReferences")
        }
        open("InvoiceLines")
        totals.lines.forEachIndexed { i, l ->
            val it = l.item
            val (base, vat, total) = if (vatPayer) {
                val row = InvoiceMath.totals(listOf(it), inv.vatMode)
                Triple(row.base, row.vat, row.total)
            } else Triple(l.total, 0L, l.total)
            val q = if (it.quantity == 0.0) 1.0 else it.quantity
            open("InvoiceLine")
            el("ID", (i + 1).toString())
            el("InvoicedQuantity", InvoiceDocument.quantity(it.quantity, false), if (it.unit.isNotBlank()) " unitCode=\"${esc(it.unit)}\"" else "")
            pair("LineExtensionAmount", base)
            pair("LineExtensionAmountTaxInclusive", total)
            el("LineExtensionTaxAmount", amt(vat))
            el("UnitPrice", Money.fromMinor(if (fx) InvoiceFx.czk(base, inv) else base, cur).dDiv64(decimalOf64(q)).dPlain4())
            el("UnitPriceTaxInclusive", Money.fromMinor(if (fx) InvoiceFx.czk(total, inv) else total, cur).dDiv64(decimalOf64(q)).dPlain4())
            open("ClassifiedTaxCategory")
            el("Percent", if (vatPayer) it.vatRate.toString() else "0")
            el("VATCalculationMethod", if (inv.vatMode == VatMode.WITH_VAT) "1" else "0")
            if (!vatPayer) el("VATApplicable", "false")
            close("ClassifiedTaxCategory")
            open("Item"); el("Description", it.name); close("Item")
            close("InvoiceLine")
        }
        close("InvoiceLines")
        open("TaxTotal")
        val rows = if (vatPayer) totals.vatRows else listOf(InvoiceMath.VatRow(0, totals.total, 0, totals.total))
        for (r in rows) {
            open("TaxSubTotal")
            pair("TaxableAmount", r.base); pair("TaxAmount", r.vat); pair("TaxInclusiveAmount", r.total)
            pair("AlreadyClaimedTaxableAmount", 0); pair("AlreadyClaimedTaxAmount", 0); pair("AlreadyClaimedTaxInclusiveAmount", 0)
            pair("DifferenceTaxableAmount", r.base); pair("DifferenceTaxAmount", r.vat); pair("DifferenceTaxInclusiveAmount", r.total)
            open("TaxCategory"); el("Percent", r.rate.toString()); if (!vatPayer) el("VATApplicable", "false"); close("TaxCategory")
            close("TaxSubTotal")
        }
        pair("TaxAmount", totals.vat)
        close("TaxTotal")
        open("LegalMonetaryTotal")
        pair("TaxExclusiveAmount", totals.base, true); pair("TaxInclusiveAmount", totals.total, true)
        pair("AlreadyClaimedTaxExclusiveAmount", 0, true); pair("AlreadyClaimedTaxInclusiveAmount", 0, true)
        pair("DifferenceTaxExclusiveAmount", totals.base, true); pair("DifferenceTaxInclusiveAmount", totals.total, true)
        pair("PayableRoundingAmount", 0, true)
        pair("PaidDepositsAmount", 0, true)
        pair("PayableAmount", totals.total, true)
        close("LegalMonetaryTotal")
        open("PaymentMeans"); open("Payment")
        el("PaidAmount", amt(totals.total))
        val pay = input.payment
        if (inv.paymentMethod == PaymentMethod.TRANSFER && pay != null) {
            el("PaymentMeansCode", "42")
            open("Details")
            el("PaymentDueDate", date(inv.dueDate))
            el("ID", pay.accountNumber.substringBefore('/'))
            el("BankCode", pay.accountNumber.substringAfter('/', ""))
            el("Name", "")
            el("IBAN", pay.iban)
            el("BIC", pay.swift)
            el("VariableSymbol", InvoicePayments.vs(inv).ifEmpty { inv.number })
            close("Details")
        } else el("PaymentMeansCode", when (inv.paymentMethod) { PaymentMethod.CASH -> "10"; PaymentMethod.CARD -> "48"; else -> "42" })
        close("Payment"); close("PaymentMeans")
        close("Invoice")
        return sb.toString()
    }

    private fun Decimal.dPlain4(): String = dSetScale(4, Rounding.HALF_UP).dStripZeros().let {
        if (it.dScale() < 2) it.dSetScale(2, Rounding.HALF_UP) else it
    }.dPlain()
}
