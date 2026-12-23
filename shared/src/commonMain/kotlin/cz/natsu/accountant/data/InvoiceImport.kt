package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json

/**
 * Import vydaných faktur z jiného programu: ISDOC, Fakturoid XML a Peppol UBL (i víc dokladů v jednom souboru).
 * [parse] přečte soubory, [plan] je porovná s tím, co v aplikaci je, [build] připraví záznamy k uložení.
 * Čísla, data a údaje stran zůstávají přesně podle souboru.
 */
object InvoiceImport {
    /** Název položky, kterou se dorovná zaokrouhlení celkové částky. */
    const val ROUNDING = "Zaokrouhlení"

    /** Doklad ze souboru; [invoice] a [items] ještě bez vazeb (id = 0). */
    data class Doc(
        val invoice: Invoice, val items: List<InvoiceItem>, val supplier: InvoiceParty, val client: InvoiceParty,
        /** Číslo opravované faktury (dobropis). */
        val related: String = "",
        /** Soubor říká, jestli je uhrazená (ISDOC a UBL to neumí). */
        val paidKnown: Boolean = false,
        /** Celkem k úhradě podle souboru. */
        val total: Long? = null,
        val account: String = "", val warnings: List<String> = emptyList(),
        /** Proč doklad nejde importovat. */
        val skip: String? = null,
    )

    data class Parsed(val docs: List<Doc>, val errors: List<String>)

    enum class State(val label: String) { NEW("Nová"), CHECK("Ke kontrole"), DUPLICATE("Už tu je"), SKIP("Nejde převést") }

    data class Row(val doc: Doc, val supplier: InvoiceSupplier?, val clientId: Long?, val state: State, val notes: List<String>) {
        val selectable get() = state == State.NEW || state == State.CHECK
    }

    /** Záznamy k uložení; nové mají dočasná záporná id. Faktury jsou v pořadí, v jakém se smí ukládat (dobropis až po faktuře). */
    data class Batch(val clients: List<InvoiceClient>, val invoices: List<Pair<Invoice, List<InvoiceItem>>>)

    // ---------- čtení ----------

    /** [files] = (název, text souboru). */
    fun parse(files: List<Pair<String, String>>): Parsed {
        val errors = ArrayList<String>()
        val docs = files.flatMap { (name, text) ->
            try {
                parse(text).ifEmpty { errors += "$name: není tu žádná faktura"; emptyList() }
            } catch (e: Exception) {
                errors += "$name: ${(e as? IllegalArgumentException)?.message ?: "soubor se nepodařilo přečíst"}"; emptyList()
            }
        }
        return Parsed(docs, errors)
    }

    fun parse(text: String): List<Doc> {
        val root = Xml.parse(text.trimStart('\uFEFF'))
        val ns = root.attrs.filterKeys { it.startsWith("xmlns") }.values
        return when {
            ns.any { "isdoc.cz" in it } && root.key == "invoice" -> listOf(isdoc(root))
            ns.any { "oasis:names:specification:ubl" in it } && root.key in setOf("invoice", "creditnote") -> listOf(ubl(root))
            else -> {
                val found = ArrayList<XmlNode>()
                fun walk(n: XmlNode) { if (n.key == "invoice" && n.child("number") != null) found += n else n.children.forEach(::walk) }
                walk(root)
                require(found.isNotEmpty() || root.key == "invoices") { "neznámý formát (umím ISDOC, Fakturoid XML a Peppol UBL)" }
                found.map(::fakturoid)
            }
        }
    }

    private fun num(s: String): Decimal? = s.replace(" ", "").replace(',', '.').takeIf { it.isNotEmpty() }?.let { runCatching { decimal(it) }.getOrNull() }
    private fun day(s: String): Long? = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(s)?.destructured?.let { (y, m, d) ->
        runCatching { localDate(y.toInt(), m.toInt(), d.toInt()).toEpochDay() }.getOrNull()
    }
    private fun rate(s: String): Int = num(s)?.dToDouble()?.toInt() ?: 0
    private fun currency(s: String) = s.trim().uppercase().ifBlank { "CZK" }.also { require(it.length == 3) { "neznámá měna „$it“" } }
    private fun needDay(s: String, number: String): Long = requireNotNull(day(s)) { "u faktury $number chybí datum vystavení" }

    /**
     * Položka se součtem [total] přesně podle souboru. Když ho cena na haléře krát množství nedá,
     * uloží se jako 1 × celková částka a množství se připíše k názvu.
     */
    private fun line(name: String, qty: Decimal?, unit: String, total: Decimal?, price: Decimal?, vat: Int, cur: String): InvoiceItem? {
        val q = qty?.takeIf { it.dSignum() != 0 } ?: decimal(1L)
        val sum = Money.toMinor(total ?: price?.dTimes64(q) ?: return null, cur)
        val label = name.trim().ifBlank { "Položka" }
        val exact = listOfNotNull(price, total?.dDiv64(q))
            .map { InvoiceItem(invoiceId = 0, name = label, quantity = q.dToDouble(), unit = unit.trim(), unitPrice = Money.toMinor(it, cur), vatRate = vat) }
            .firstOrNull { InvoiceMath.lineAmount(it) == sum }
        return exact ?: InvoiceItem(invoiceId = 0, name = "$label (${InvoiceDocument.quantity(q.dToDouble())} ${unit.trim()}".trim() + ")", unitPrice = sum, vatRate = vat)
    }

    /** Znaménko dobropisu, dorovnání zaokrouhlení a kontrola součtu proti souboru. */
    private fun finish(d: Doc): Doc {
        var items = d.items; var total = d.total
        var sum = InvoiceMath.totals(items, d.invoice.vatMode).total
        if (d.invoice.kind == InvoiceKind.CREDIT_NOTE && sum > 0) {
            items = items.map { it.copy(unitPrice = -it.unitPrice) }; sum = -sum
            if (total != null && total > 0) total = -total
        }
        val diff = (total ?: sum) - sum
        if (diff != 0L && kotlin.math.abs(diff) <= Money.toMinor(decimal(1L), d.invoice.currency)) {
            items = items + InvoiceItem(invoiceId = 0, name = ROUNDING, unitPrice = diff); sum += diff
        }
        return d.copy(items = items.mapIndexed { i, it -> it.copy(sortOrder = i) }, total = total,
            skip = d.skip ?: if (items.isEmpty()) "Nemá žádné položky" else null)
    }

    private fun isdoc(r: XmlNode): Doc {
        val number = r.at("ID"); require(number.isNotBlank()) { "chybí číslo faktury" }
        val local = currency(r.at("LocalCurrencyCode"))
        val foreign = r.at("ForeignCurrencyCode").takeIf { it.isNotBlank() }?.let(::currency)?.takeIf { it != local }
        val cur = foreign ?: local
        val fx = foreign?.let { num(r.at("CurrRate"))?.let { c -> c.dDiv64(num(r.at("RefCurrRate"))?.takeIf { it.dSignum() > 0 } ?: decimal(1L)) } }?.takeIf { it.dSignum() > 0 }
        /** Částka v měně faktury (u cizí měny …Curr, jinak přepočet kurzem). */
        fun amount(n: XmlNode?, name: String): Decimal? = if (foreign == null) num(n?.at(name).orEmpty())
            else num(n?.at(name + "Curr").orEmpty()) ?: num(n?.at(name).orEmpty())?.let { v -> fx?.let { v.dDiv64(it) } }
        val type = r.at("DocumentType")
        val vatPayer = r.at("VATApplicable").lowercase() in setOf("true", "1")
        val lines = r.child("InvoiceLines")?.all("InvoiceLine").orEmpty()
        val gross = vatPayer && lines.isNotEmpty() && lines.all { it.at("ClassifiedTaxCategory/VATCalculationMethod") == "1" }
        var reverse = false
        val items = lines.mapNotNull { l ->
            val q = l.child("InvoicedQuantity")
            val rc = l.at("ClassifiedTaxCategory/LocalReverseCharge/LocalReverseChargeFlag").ifEmpty { l.at("ClassifiedTaxCategory/LocalReverseChargeFlag") }.lowercase() == "true"
            if (rc) reverse = true
            line(l.at("Item/Description"), num(q?.text.orEmpty()), q?.attrs?.get("unitCode").orEmpty(),
                amount(l, if (gross) "LineExtensionAmountTaxInclusive" else "LineExtensionAmount"),
                if (foreign == null) num(l.at(if (gross) "UnitPriceTaxInclusive" else "UnitPrice")) else null,
                if (vatPayer && !rc) rate(l.at("ClassifiedTaxCategory/Percent")) else 0, cur)
        }
        val sums = r.child("LegalMonetaryTotal")
        val total = amount(sums, "TaxInclusiveAmount")?.let { it.dPlus(amount(sums, "PayableRoundingAmount") ?: decimal(0L)) }
        val claimed = amount(sums, "AlreadyClaimedTaxInclusiveAmount")?.dSignum() ?: 0
        val deposits = amount(sums, "PaidDepositsAmount")?.dSignum() ?: 0
        val payment = r.node("PaymentMeans/Payment"); val det = payment?.child("Details")
        fun party(p: XmlNode?) = InvoiceParty(
            name = p?.at("PartyName/Name").orEmpty(), ico = p?.at("PartyIdentification/ID").orEmpty(), dic = p?.at("PartyTaxScheme/CompanyID").orEmpty(),
            street = listOf(p?.at("PostalAddress/StreetName"), p?.at("PostalAddress/BuildingNumber")).filter { !it.isNullOrBlank() }.joinToString(" "),
            city = p?.at("PostalAddress/CityName").orEmpty(), zip = p?.at("PostalAddress/PostalZone").orEmpty(),
            country = p?.at("PostalAddress/Country/IdentificationCode").orEmpty().ifBlank { "CZ" },
            email = p?.at("Contact/ElectronicMail").orEmpty(), phone = p?.at("Contact/Telephone").orEmpty(),
        )
        val issue = needDay(r.at("IssueDate"), number)
        return finish(Doc(
            Invoice(
                kind = when (type) { "2", "6" -> InvoiceKind.CREDIT_NOTE; "4" -> InvoiceKind.PROFORMA; else -> InvoiceKind.INVOICE },
                status = InvoiceStatus.ISSUED, supplierId = 0, number = number, issueDate = issue, taxDate = day(r.at("TaxPointDate")) ?: issue,
                dueDate = day(det?.at("PaymentDueDate").orEmpty()) ?: issue, currency = cur, exchangeRate = fx?.dToDouble(),
                vatMode = if (!vatPayer) VatMode.NONE else if (gross) VatMode.WITH_VAT else VatMode.WITHOUT_VAT,
                paymentMethod = when (payment?.at("PaymentMeansCode")) { "10" -> PaymentMethod.CASH; "48" -> PaymentMethod.CARD; else -> PaymentMethod.TRANSFER },
                variableSymbol = det?.at("VariableSymbol").orEmpty().filter(Char::isDigit).take(10),
                orderNumber = r.child("OrderReferences")?.children?.firstOrNull()?.at("SalesOrderID").orEmpty(),
                note = reverseNote(r.at("Note"), reverse),
            ),
            items, party(r.node("AccountingSupplierParty/Party")).copy(vatPayer = vatPayer), party(r.node("AccountingCustomerParty/Party")),
            related = r.child("OriginalDocumentReferences")?.children?.firstOrNull()?.at("ID").orEmpty(), total = total?.let { Money.toMinor(it, cur) },
            account = det?.at("IBAN").orEmpty().ifBlank { det?.let { x -> x.at("ID").takeIf(String::isNotBlank)?.let { "$it/${x.at("BankCode")}" } }.orEmpty() },
            warnings = listOfNotNull(DEPOSIT.takeIf { claimed != 0 || deposits != 0 }, NO_DUE.takeIf { day(det?.at("PaymentDueDate").orEmpty()) == null }),
            skip = if (type == "5") PAYMENT_DOC else if (type == "3") "Vrubopis aplikace neumí" else null,
        ))
    }

    private const val NO_DUE = "V souboru chybí splatnost, použije se den vystavení"
    private const val DEPOSIT = "Odečtená záloha se nepřenese, faktura bude na celou částku"
    private const val PAYMENT_DOC = "Daňový doklad k přijaté platbě aplikace neumí"
    private const val REVERSE = "Daň odvede zákazník."
    private fun reverseNote(note: String, reverse: Boolean) = if (reverse && !note.contains("daň odvede", true)) (note + "\n" + REVERSE).trim() else note

    private fun fakturoid(r: XmlNode): Doc {
        fun g(k: String) = r.at(k)
        fun flag(k: String) = g(k).lowercase() == "true"
        val number = g("number"); require(number.isNotBlank()) { "chybí číslo faktury" }
        val cur = currency(g("currency"))
        val type = g("document_type").ifBlank { if (flag("correction")) "correction" else if (flag("proforma") || flag("partial_proforma")) "proforma" else "invoice" }
        val lines = r.child("lines")?.children ?: r.all("line")
        val reverse = flag("transferred_tax_liability")
        val vat = !reverse && lines.any { rate(it.at("vat_rate")) > 0 }
        val gross = vat && g("vat_price_mode") in setOf("from_total_with_vat", "with_vat")
        val items = lines.mapNotNull { l ->
            val net = num(l.at("total_price_without_vat"))
            line(l.at("name"), num(l.at("quantity")), l.at("unit_name"),
                if (gross) num(l.at("total_vat"))?.let { net?.dPlus(it) } else net,
                num(l.at(if (gross) "unit_price_with_vat" else "unit_price_without_vat")) ?: num(l.at("unit_price")),
                if (reverse) 0 else rate(l.at("vat_rate")), cur)
        }
        val issue = needDay(g("issued_on"), number)
        val paid = day(g("paid_on")) ?: day(g("paid_at")) ?: r.child("payments")?.children?.mapNotNull { day(it.at("paid_on")) }?.maxOrNull()?.takeIf { g("status") == "paid" }
        fun party(p: String, own: Boolean) = InvoiceParty(g("${p}_name"), g("${p}_registration_no"), g("${p}_vat_no"), g("${p}_street"), g("${p}_city"), g("${p}_zip"),
            g("${p}_country").ifBlank { "CZ" }, if (own) "" else g("client_email"), if (own) "" else g("client_phone"), vatPayer = own && vat)
        return finish(Doc(
            Invoice(
                kind = when (type) { "correction" -> InvoiceKind.CREDIT_NOTE; "proforma", "partial_proforma" -> InvoiceKind.PROFORMA; else -> InvoiceKind.INVOICE },
                status = if (g("status") == "cancelled" || day(g("cancelled_at")) != null) InvoiceStatus.CANCELLED else InvoiceStatus.ISSUED,
                supplierId = 0, number = number, issueDate = issue, taxDate = day(g("taxable_fulfillment_due")) ?: issue,
                dueDate = day(g("due_on")) ?: (issue + (g("due").toIntOrNull() ?: 0)), currency = cur,
                exchangeRate = num(g("exchange_rate"))?.dToDouble()?.takeIf { cur != "CZK" && it > 0 },
                vatMode = if (!vat) VatMode.NONE else if (gross) VatMode.WITH_VAT else VatMode.WITHOUT_VAT,
                paymentMethod = when (g("payment_method")) { "cash", "cod" -> PaymentMethod.CASH; "card" -> PaymentMethod.CARD; "", "bank" -> PaymentMethod.TRANSFER; else -> PaymentMethod.OTHER },
                variableSymbol = g("variable_symbol").filter(Char::isDigit).take(10), orderNumber = g("order_number"),
                introText = g("note"), note = reverseNote(g("footer_note"), reverse), paidDate = paid,
            ),
            items, party("your", true), party("client", false), paidKnown = true, total = num(g("total"))?.let { Money.toMinor(it, cur) },
            account = g("iban").ifBlank { g("bank_account") },
            warnings = buildList {
                if (type == "final_invoice" || !r.child("paid_advances")?.children.isNullOrEmpty()) add(DEPOSIT)
                if (g("status") == "uncollectible") add("Ve Fakturoidu je nedobytná, tady zůstane neuhrazená")
            },
            skip = if (type == "tax_document") PAYMENT_DOC else null,
        ))
    }

    private val UBL_UNITS = mapOf("C62" to "ks", "H87" to "ks", "EA" to "ks", "XPP" to "ks", "HUR" to "h", "DAY" to "den", "MON" to "měsíc", "KGM" to "kg", "MTR" to "m",
        "MTK" to "m²", "LTR" to "l", "KMT" to "km", "ZZ" to "")

    private fun ubl(r: XmlNode): Doc {
        val number = r.at("ID"); require(number.isNotBlank()) { "chybí číslo faktury" }
        val cur = currency(r.at("DocumentCurrencyCode"))
        val credit = r.key == "creditnote"
        val code = r.at("InvoiceTypeCode")
        val lines = r.all(if (credit) "CreditNoteLine" else "InvoiceLine")
        var reverse = false
        fun cat(n: XmlNode?): Pair<String, Int> = (n?.at("ID").orEmpty()) to rate(n?.at("Percent").orEmpty())
        val cats = lines.map { cat(it.node("Item/ClassifiedTaxCategory")) }
        val vatPayer = cats.any { it.first.isNotEmpty() && it.first != "O" }
        val items = lines.mapIndexedNotNull { i, l ->
            val q = l.child(if (credit) "CreditedQuantity" else "InvoicedQuantity")
            if (cats[i].first == "AE") reverse = true
            val unit = q?.attrs?.get("unitCode").orEmpty()
            val price = num(l.at("Price/PriceAmount"))?.let { p -> num(l.at("Price/BaseQuantity"))?.takeIf { it.dSignum() > 0 }?.let { p.dDiv64(it) } ?: p }
            line(l.at("Item/Name").ifBlank { l.at("Item/Description") }, num(q?.text.orEmpty()), UBL_UNITS[unit] ?: unit, num(l.at("LineExtensionAmount")), price, cats[i].second, cur)
        } + r.all("AllowanceCharge").mapNotNull { a ->
            val charge = a.at("ChargeIndicator").lowercase() == "true"
            val v = num(a.at("Amount")) ?: return@mapNotNull null
            line(a.at("AllowanceChargeReason").ifBlank { if (charge) "Příplatek" else "Sleva" }, null, "", if (charge) v else v.dNeg(), null, cat(a.child("TaxCategory")).second, cur)
        }
        fun party(p: XmlNode?) = InvoiceParty(
            name = p?.at("PartyLegalEntity/RegistrationName").orEmpty().ifBlank { p?.at("PartyName/Name").orEmpty() }, ico = p?.at("PartyLegalEntity/CompanyID").orEmpty(),
            dic = p?.at("PartyTaxScheme/CompanyID").orEmpty(),
            street = listOf(p?.at("PostalAddress/StreetName"), p?.at("PostalAddress/AdditionalStreetName")).filter { !it.isNullOrBlank() }.joinToString(", "),
            city = p?.at("PostalAddress/CityName").orEmpty(), zip = p?.at("PostalAddress/PostalZone").orEmpty(),
            country = p?.at("PostalAddress/Country/IdentificationCode").orEmpty().ifBlank { "CZ" },
            email = p?.at("Contact/ElectronicMail").orEmpty(), phone = p?.at("Contact/Telephone").orEmpty(),
        )
        val issue = needDay(r.at("IssueDate"), number)
        val pay = r.child("PaymentMeans"); val sums = r.child("LegalMonetaryTotal")
        return finish(Doc(
            Invoice(
                kind = when { credit || code == "381" -> InvoiceKind.CREDIT_NOTE; code == "325" || code == "386" -> InvoiceKind.PROFORMA; else -> InvoiceKind.INVOICE },
                status = InvoiceStatus.ISSUED, supplierId = 0, number = number, issueDate = issue,
                taxDate = day(r.at("TaxPointDate")) ?: day(r.at("Delivery/ActualDeliveryDate")) ?: issue,
                dueDate = day(r.at("DueDate")) ?: day(pay?.at("PaymentDueDate").orEmpty()) ?: issue, currency = cur,
                vatMode = if (vatPayer) VatMode.WITHOUT_VAT else VatMode.NONE,
                paymentMethod = when (pay?.at("PaymentMeansCode")) { "10" -> PaymentMethod.CASH; "48", "54", "55" -> PaymentMethod.CARD; else -> PaymentMethod.TRANSFER },
                variableSymbol = pay?.at("PaymentID").orEmpty().filter(Char::isDigit).take(10),
                orderNumber = r.at("OrderReference/ID"), note = reverseNote(r.all("Note").joinToString("\n") { it.text }, reverse),
            ),
            items, party(r.node("AccountingSupplierParty/Party")).copy(vatPayer = vatPayer), party(r.node("AccountingCustomerParty/Party")),
            related = r.at("BillingReference/InvoiceDocumentReference/ID"),
            total = num(sums?.at("TaxInclusiveAmount").orEmpty())?.let { Money.toMinor(it.dPlus(num(sums!!.at("PayableRoundingAmount")) ?: decimal(0L)), cur) },
            account = pay?.at("PayeeFinancialAccount/ID").orEmpty(),
            warnings = listOfNotNull(DEPOSIT.takeIf { (num(sums?.at("PrepaidAmount").orEmpty())?.dSignum() ?: 0) != 0 },
                NO_DUE.takeIf { (day(r.at("DueDate")) ?: day(pay?.at("PaymentDueDate").orEmpty())) == null }),
        ))
    }

    // ---------- porovnání s aplikací ----------

    private fun code(s: String) = s.filter(Char::isLetterOrDigit).uppercase().trimStart('0')
    private fun name(s: String) = Spayd.ascii(s).filter(Char::isLetterOrDigit).lowercase()

    private fun findClient(p: InvoiceParty, clients: List<InvoiceClient>): InvoiceClient? {
        val ico = code(p.ico); val dic = code(p.dic)
        return (if (ico.isNotEmpty()) clients.firstOrNull { code(it.ico) == ico } else null)
            ?: (if (dic.isNotEmpty()) clients.firstOrNull { code(it.dic) == dic } else null)
            ?: clients.firstOrNull { name(it.name) == name(p.name) && (ico.isEmpty() || it.ico.isBlank()) }
    }

    fun plan(docs: List<Doc>, suppliers: List<InvoiceSupplier>, clients: List<InvoiceClient>, invoices: List<Invoice>): List<Row> {
        val seen = invoices.filter { it.status != InvoiceStatus.DRAFT }.mapTo(HashSet()) { Triple(it.supplierId, it.kind, it.number.trim()) }
        return docs.sortedWith(compareByDescending<Doc> { it.invoice.issueDate }.thenByDescending { it.invoice.number }).map { d ->
            val ico = code(d.supplier.ico)
            val sup = if (ico.isEmpty()) suppliers.firstOrNull() else suppliers.firstOrNull { code(it.ico) == ico } ?: suppliers.firstOrNull { it.ico.isBlank() }
            val client = findClient(d.client, clients)
            fun row(state: State, notes: List<String>) = Row(d, sup, client?.id, state, notes)
            if (d.skip != null) return@map row(State.SKIP, listOf(d.skip))
            if (sup == null) return@map row(State.SKIP, listOf(if (suppliers.isEmpty()) "Nejdřív vyplň svoje údaje (dodavatele)"
                else "Vystavil ji někdo jiný (${d.supplier.name}), přijaté faktury aplikace neeviduje"))
            if (!seen.add(Triple(sup.id, d.invoice.kind, d.invoice.number.trim()))) return@map row(State.DUPLICATE, emptyList())
            val sum = InvoiceMath.totals(d.items, d.invoice.vatMode).total
            val bad = d.total != null && d.total != sum
            row(if (bad) State.CHECK else State.NEW, buildList {
                if (bad) add("Součet položek ${Money.format(sum, d.invoice.currency)} nesedí s částkou v souboru ${Money.format(d.total!!, d.invoice.currency)}")
                addAll(d.warnings)
                if (d.invoice.currency != "CZK" && d.invoice.exchangeRate == null) add("V souboru chybí kurz")
            })
        }
    }

    // ---------- záznamy k uložení ----------

    private val JSON = Json { encodeDefaults = false }
    private fun snapshot(p: InvoiceParty) = JSON.encodeToString(InvoiceParty.serializer(), p)

    /** [markPaid] = doklady bez informace o úhradě uložit jako uhrazené (ke dni splatnosti). */
    fun build(
        rows: List<Row>, series: List<InvoiceSeries>, clients: List<InvoiceClient>, invoices: List<Invoice>,
        accounts: List<Pair<Account, PaymentAccounts.Info>>, markPaid: Boolean, today: Long,
    ): Batch {
        val added = ArrayList<InvoiceClient>()
        var temp = 0L
        fun clientId(p: InvoiceParty): Long? {
            if (p.name.isBlank()) return null
            findClient(p, clients + added)?.let { return it.id }
            return InvoiceClient(--temp, p.name, p.ico, p.dic, p.street, p.city, p.zip, p.country, p.email, p.phone).also { added += it }.id
        }
        val numbers = invoices.filter { it.status != InvoiceStatus.DRAFT }.associateTo(HashMap()) { Triple(it.supplierId, it.kind, it.number.trim()) to it.id }
        val out = rows.filter { it.selectable }.sortedWith(compareBy({ it.doc.invoice.kind == InvoiceKind.CREDIT_NOTE }, { it.doc.invoice.issueDate }, { it.doc.invoice.number })).map { r ->
            val d = r.doc; val i = d.invoice; val sup = r.supplier!!
            val date = dateOfEpochDay(i.issueDate)
            val mine = series.filter { it.supplierId == sup.id && it.kind == i.kind }
            val serie = mine.firstOrNull { InvoiceNumbering.sequenceOf(it.format, i.number, date.year, date.monthValue) != null } ?: InvoiceFlow.defaultSeries(series, sup.id, i.kind)
            val acc = code(d.account).takeIf { it.isNotEmpty() }?.let { a -> accounts.firstOrNull { (_, p) -> code(p.iban) == a || code(p.accountNumber) == a } }
            val own = InvoiceParty.of(sup)
            val from = if (d.supplier.name.isBlank()) own else d.supplier.copy(email = d.supplier.email.ifBlank { own.email }, phone = d.supplier.phone.ifBlank { own.phone },
                web = own.web, registryNote = own.registryNote)
            // Fakturoid u dokladu bez daně neříká, jestli je dodavatel plátce
            val payer = i.vatMode != VatMode.NONE || (d.paidKnown && sup.vatPayer)
            val inv = i.copy(
                id = --temp, supplierId = sup.id, seriesId = serie?.id, clientId = clientId(d.client), bankAccountId = acc?.first?.id ?: sup.defaultAccountId,
                vatMode = if (payer && i.vatMode == VatMode.NONE) VatMode.WITHOUT_VAT else i.vatMode,
                variableSymbol = i.variableSymbol.ifBlank { InvoiceNumbering.variableSymbol(i.number) },
                relatedInvoiceId = d.related.trim().takeIf { it.isNotEmpty() }?.let { n -> numbers[Triple(sup.id, InvoiceKind.INVOICE, n)] },
                paidDate = i.paidDate ?: if (markPaid && !d.paidKnown) minOf(i.dueDate, today) else null,
                supplierSnapshot = snapshot(from.copy(vatPayer = payer)), clientSnapshot = if (d.client.name.isBlank()) "" else snapshot(d.client),
            )
            numbers[Triple(sup.id, i.kind, i.number.trim())] = inv.id
            inv to d.items
        }
        return Batch(added, out)
    }
}
