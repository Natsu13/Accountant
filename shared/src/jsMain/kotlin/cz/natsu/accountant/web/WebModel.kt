@file:OptIn(ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.bank.BankCsv
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.DECIMAL_ONE
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.sync.RecordModel
import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

@JsExport
class JsDebtSum(val sum: Double, val missing: Array<String>)

/** Splatnost položky dluhu: [state] UPCOMING / TODAY / OVERDUE, [days] do splatnosti (záporné = po). */
@JsExport
class JsDue(val itemUid: String, val remaining: Double, val dueEpochDay: Double, val state: String, val days: Double, val label: String)

internal fun jsRates(rates: (String) -> String?) = RateProvider { c -> if (c == "CZK") DECIMAL_ONE else rates(c)?.let(::decimal) }

/**
 * Data webu jako entity aplikace (RecordModel → FinanceState) a výpočty nad nimi.
 * Web předává uid, výsledky vrací s uid.
 */
@JsExport
class WebModel(recordsJson: String) {
    internal val m = RecordModel().apply { load(Json.parseToJsonElement(recordsJson).jsonArray) }
    private val fin get() = m.state

    private fun id(table: String, uid: String?) = m.idOrNull(table, uid)
    private fun uid(id: Long?) = id?.let { m.uidOf(it) }

    fun balance(accountUid: String): Double = id("accounts", accountUid)?.let { fin.balance(it).toDouble() } ?: 0.0

    fun resolveRef(alias: String, rates: (String) -> String?, defaultCurrency: String): JsValue? =
        fin.resolveRef(alias, jsRates(rates), defaultCurrency)?.let { JsValue(it.amount.dPlain(), it.currency) }

    fun refHint(alias: String): String? = fin.refHint(alias)

    fun debtSum(itemUids: Array<String>, currency: String, rates: (String) -> String?): JsDebtSum {
        val items = itemUids.mapNotNull { m.row("debt_items", it) as? DebtItem }
        val (sum, missing) = DebtMath.sum(items, currency, jsRates(rates))
        return JsDebtSum(sum.toDouble(), missing.toTypedArray())
    }

    private fun due(e: DebtDue.Entry) = JsDue(uid(e.item.id) ?: "", e.remaining.toDouble(),
        e.due.toEpochDay().toDouble(), e.state.name, e.days.toDouble(), DebtDue.label(e))

    fun debtDue(itemUid: String): JsDue? {
        val item = m.row("debt_items", itemUid) as? DebtItem ?: return null
        return DebtDue.entry(item, fin.debtItems)?.let(::due)
    }

    /** Otevřené dluhy se splatností (osoby [personUid], nebo všech), nejbližší první. */
    fun dueEntries(personUid: String?): Array<JsDue> {
        val pid = personUid?.let { id("persons", it) }
        val items = fin.debtItems.filter { pid == null || it.personId == pid }
        return DebtDue.entries(items, fin.debtItems).map(::due).toTypedArray()
    }

    /** Zbývá splatit z dluhu (částka minus přiřazené splátky). */
    fun debtRemaining(itemUid: String): Double {
        val item = m.row("debt_items", itemUid) as? DebtItem ?: return 0.0
        return DebtDue.remaining(item, fin.debtItems).toDouble()
    }

    private fun subs(json: String): List<DebtSubItem> =
        Json.parseToJsonElement(json).jsonArray.mapIndexedNotNull { i, e ->
            m.decode("debt_sub_items", "web-sub-$i", e.jsonObject) as? DebtSubItem
        }

    private fun item(uid: String, json: String) = m.decode("debt_items", uid, Json.parseToJsonElement(json).jsonObject) as? DebtItem

    /** Text historie pro nově přidanou položku ([itemJson] = pole záznamu, [subJson] = pole polí rozpisu). */
    fun debtDescribe(uid: String, itemJson: String, subJson: String, decimalComma: Boolean): String =
        item(uid, itemJson)?.let { DebtLog(decimalComma).describe(it, subs(subJson)) } ?: ""

    /** Popis změn položky (prázdné = beze změny). */
    fun debtChanges(uid: String, oldJson: String, oldSubJson: String, newJson: String, newSubJson: String, decimalComma: Boolean): String {
        val old = item(uid, oldJson) ?: return ""
        val new = item(uid, newJson) ?: return ""
        return DebtLog(decimalComma).changes(old, subs(oldSubJson), new, subs(newSubJson))
    }

    fun debtPaidText(uid: String, itemJson: String, decimalComma: Boolean): String =
        item(uid, itemJson)?.let { DebtLog(decimalComma).paid(it) } ?: ""

    fun formatMinor(minor: Double, currency: String, decimalComma: Boolean) = Money.format(minor.toLong(), currency, decimalComma)

    // ---------- faktury ----------

    private val inv by lazy {
        val items = m.all<InvoiceItem>("invoice_items").groupBy { it.invoiceId }
        object {
            val suppliers = m.all<InvoiceSupplier>("invoice_suppliers").sortedWith(compareBy({ !it.isDefault }, { it.sortOrder }, { it.id }))
            val clients = m.all<InvoiceClient>("invoice_clients").associateBy { it.id }
            val invoices = m.all<Invoice>("invoices").sortedWith(compareByDescending<Invoice> { it.issueDate }.thenByDescending { it.createdAt })
            fun items(id: Long) = items[id].orEmpty()
            fun supplier(i: Invoice) = suppliers.firstOrNull { it.id == i.supplierId } ?: suppliers.firstOrNull()
            fun total(i: Invoice) = InvoiceMath.totals(items(i.id), i.vatMode).total
            fun client(i: Invoice) = InvoiceFlow.party(i.clientSnapshot) ?: i.clientId?.let { clients[it] }?.let(InvoiceParty::of)
        }
    }

    private fun invoiceJson(i: Invoice, today: Long, dc: Boolean) = buildJsonObject {
        val st = InvoiceFlow.state(i, today)
        val total = inv.total(i)
        put("uid", uid(i.id)); put("kind", i.kind.name); put("kindLabel", i.kind.label); put("status", i.status.name)
        put("state", st.name); put("stateLabel", st.label); put("number", i.number)
        put("title", if (i.status == InvoiceStatus.DRAFT) "Koncept – ${i.kind.label.lowercase()}" else "${i.kind.label} ${i.number}")
        put("client", inv.client(i)?.name ?: "Bez odběratele"); put("clientUid", uid(i.clientId))
        put("total", total.toDouble()); put("totalText", Money.format(total, i.currency, dc)); put("currency", i.currency)
        put("issueDate", i.issueDate.toInt()); put("taxDate", i.taxDate.toInt()); put("dueDate", i.dueDate.toInt())
        put("paidDate", i.paidDate?.toInt()); put("reminderDate", i.reminderDate?.toInt())
        put("label", i.label); put("locked", i.locked)
    }

    /** Faktury (nejnovější první) jako JSON pole pro seznam. */
    fun invoiceList(today: Int, decimalComma: Boolean): String =
        kotlinx.serialization.json.JsonArray(inv.invoices.map { invoiceJson(it, today.toLong(), decimalComma) }).toString()

    /** Detail faktury: pole seznamu + text QR platby, údaje stran a HTML dokumentu ([qrImage] = text QR → data URI obrázku). */
    fun invoiceDetail(uid: String, today: Int, decimalComma: Boolean, qrImage: (String) -> String): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        val t = today.toLong()
        val live = inv.supplier(i)
        val (input, qr) = docInput(i, t, decimalComma, qrImage)
        val supplier = input.supplier; val client = input.client; val pay = input.payment; val qrUri = input.qrImage
        return buildJsonObject {
            invoiceJson(i, t, decimalComma).forEach { (k, v) -> put(k, v) }
            put("docTitle", InvoiceDocument.title(i, supplier?.vatPayer == true))
            put("supplier", supplier?.name.orEmpty()); put("vatPayer", supplier?.vatPayer == true)
            put("clientEmail", client?.email.orEmpty())
            put("qrText", qr); put("qrImage", qrUri)
            put("paymentMethod", i.paymentMethod.label)
            put("account", pay?.let { listOf(it.accountNumber, it.iban.chunked(4).joinToString(" ")).filter(String::isNotBlank).joinToString(" · ") })
            put("variableSymbol", i.variableSymbol.ifBlank { i.number }); put("orderNumber", i.orderNumber)
            put("relatedUid", uid(i.relatedInvoiceId)); put("publicId", i.publicId)
            put("html", InvoiceDocument.html(InvoiceTemplates.forSupplier(live), input))
        }.toString()
    }

    private fun pay(i: Invoice) = i.bankAccountId?.let { fin.accountById[it] }?.let { a -> PaymentAccounts.of(a, fin.types.firstOrNull { it.id == a.typeId }) }

    /** Podklad dokumentu (stejný pro náhled, PDF i ISDOC) a text QR platby. */
    private fun docInput(i: Invoice, t: Long, decimalComma: Boolean, qrImage: (String) -> String): Pair<InvoiceDocument.Input, String?> {
        val live = inv.supplier(i)
        val supplier = InvoiceFlow.party(i.supplierSnapshot) ?: live?.let(InvoiceParty::of)
        val pay = pay(i)
        val qr = InvoiceFlow.qrText(i, inv.total(i), pay, supplier?.name.orEmpty(), InvoiceFlow.state(i, t))
        return InvoiceDocument.Input(i, inv.items(i.id), supplier, inv.client(i), pay, qrImage = qr?.let(qrImage).orEmpty(),
            accentColor = live?.accentColor ?: InvoiceTemplates.DEFAULT_COLOR, logo = live?.logo.orEmpty(),
            footer = live?.footer.orEmpty(), decimalComma = decimalComma, today = t) to qr
    }

    // ---------- akce s vystavenou fakturou ----------

    private fun txLine(tx: Transaction, decimalComma: Boolean): String {
        val a = fin.accountById[tx.accountId]
        return "${InvoiceDocument.day(dateOfMillis(tx.timestamp).toEpochDay())} · ${Money.format(tx.amount, a?.currency ?: "CZK", decimalComma)} · ${tx.title} · ${a?.name.orEmpty()}"
    }

    /** Podklad dialogu úhrady: částka, účty v měně faktury (výchozí = účet na faktuře), navázaný příjem. */
    fun invoicePayInfo(uid: String, decimalComma: Boolean): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        val accounts = fin.accounts.filter { !it.archived && it.currency == i.currency }
        val tx = i.paymentTxId?.let { id -> fin.transactions.firstOrNull { it.id == id } }
        return buildJsonObject {
            put("totalText", Money.format(inv.total(i), i.currency, decimalComma)); put("currency", i.currency)
            put("accounts", JsonArray(accounts.map { a -> buildJsonObject { put("uid", uid(a.id)); put("name", a.name) } }))
            put("account", uid(accounts.firstOrNull { it.id == i.bankAccountId }?.id))
            put("txUid", tx?.let { uid(it.id) }); put("txLine", tx?.let { txLine(it, decimalComma) })
        }.toString()
    }

    /** Pole nového příjmu za uhrazenou fakturu (záznam „transactions“). */
    fun invoicePayTx(uid: String, accountUid: String, categoryUid: String?, day: Int, alias: String, decimalComma: Boolean): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        val acc = id("accounts", accountUid) ?: return null
        val tx = InvoicePayments.incomeTx(i, inv.total(i), acc, categoryUid?.let { id("categories", it) }, day.toLong(),
            inv.client(i)?.name.orEmpty(), alias, decimalComma)
        return m.encode("transactions", tx).toString()
    }

    /** Nalezené platby k neuhrazeným fakturám: [{invoiceUid, number, txUid, line, byVs, day}]. */
    fun invoiceMatches(decimalComma: Boolean): String {
        val linked = inv.invoices.mapNotNull { it.paymentTxId }.toSet()
        val list = InvoicePayments.matches(inv.invoices, fin.transactions, inv::total, { fin.accountById[it]?.currency }, linked,
            { inv.client(it)?.name })
        return JsonArray(list.map { mt ->
            buildJsonObject {
                put("invoiceUid", uid(mt.invoice.id)); put("number", mt.invoice.number); put("txUid", uid(mt.tx.id))
                put("line", txLine(mt.tx, decimalComma)); put("byVs", mt.byVs); put("day", dateOfMillis(mt.tx.timestamp).toEpochDay().toInt())
            }
        }).toString()
    }

    /** Upomínka: {to, subject, body}; [link] = veřejný odkaz na fakturu, nebo null. */
    fun invoiceReminder(uid: String, today: Int, decimalComma: Boolean, link: String?): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        val live = inv.supplier(i)
        val supplier = InvoiceFlow.party(i.supplierSnapshot) ?: live?.let(InvoiceParty::of)
        val client = inv.client(i)
        val vars = InvoiceReminder.vars(i, Money.format(inv.total(i), i.currency, decimalComma), supplier?.name.orEmpty(),
            client?.name.orEmpty(), pay(i), link, today.toLong())
        return buildJsonObject {
            put("to", i.clientId?.let { inv.clients[it] }?.email?.ifBlank { null } ?: client?.email.orEmpty())
            put("subject", InvoiceReminder.subject(i, live, vars)); put("body", InvoiceReminder.body(live, vars))
        }.toString()
    }

    private fun draftJson(p: Pair<Invoice, List<InvoiceItem>>) = buildJsonObject {
        put("invoice", m.encode("invoices", p.first))
        put("items", JsonArray(p.second.map { m.encode("invoice_items", it) }))
    }.toString()

    /** Koncept dobropisu k faktuře: {invoice, items} (pole záznamů, položky bez invoiceId). */
    fun invoiceCreditNote(uid: String, today: Int): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        return draftJson(InvoiceFlow.creditNote(i, inv.items(i.id), InvoiceFlow.defaultSeries(series, i.supplierId, InvoiceKind.CREDIT_NOTE), today.toLong()))
    }

    /** Kopie faktury jako nový koncept: {invoice, items}. */
    fun invoiceDuplicate(uid: String, today: Int): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        return draftJson(InvoiceFlow.duplicate(i, inv.items(i.id), today.toLong()))
    }

    /** Export ISDOC: {name, xml}. */
    fun invoiceIsdoc(uid: String, today: Int, decimalComma: Boolean): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        if (i.status != InvoiceStatus.ISSUED) return null
        val (input, _) = docInput(i, today.toLong(), decimalComma) { "" }
        val orig = i.relatedInvoiceId?.let { r -> inv.invoices.firstOrNull { it.id == r } }
        return buildJsonObject { put("name", Isdoc.fileName(i)); put("xml", Isdoc.xml(input, orig)) }.toString()
    }

    /**
     * Obsah veřejného odkazu (jako InvoicePublisher.Payload v aplikaci, bez „updated“); null = koncept.
     * Čte ho webapp/src/screens/PublicInvoice.svelte.
     */
    fun invoicePublicPayload(uid: String, today: Int, decimalComma: Boolean, qrImage: (String) -> String): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        if (i.status == InvoiceStatus.DRAFT) return null
        val t = today.toLong()
        val (input, _) = docInput(i, t, decimalComma, qrImage)
        val state = InvoiceFlow.state(i, t).let { if (it == InvoiceState.OVERDUE) InvoiceState.UNPAID else it }
        return buildJsonObject {
            put("v", 1); put("title", InvoiceDocument.title(i, input.supplier?.vatPayer == true) + " " + i.number); put("number", i.number)
            put("supplier", input.supplier?.name.orEmpty()); put("client", input.client?.name.orEmpty()); put("state", state.name)
            put("total", Money.format(InvoiceMath.totals(input.items, i.vatMode).total, i.currency, decimalComma))
            put("dueDate", i.dueDate); put("paidDate", i.paidDate)
            put("html", InvoiceDocument.html(InvoiceTemplates.forSupplier(inv.supplier(i)), input))
        }.toString()
    }

    /** Opakování: popis nastavení, intervaly a plánované příjmy k výběru. */
    fun invoiceRepeatInfo(uid: String): String? {
        val i = m.row("invoices", uid) as? Invoice ?: return null
        val plan = i.repeatPlannedId?.let { id -> fin.planned.firstOrNull { it.id == id } }
        val on = i.repeatPlannedId != null || i.repeatMonths > 0
        val text = when {
            i.repeatPlannedId != null -> "Podle plánu „${plan?.title ?: "smazaný plán"}“, ${i.repeatDaysBefore} dní před platbou"
            i.repeatMonths > 0 -> "${InvoiceRepeat.label(i.repeatMonths).replaceFirstChar { it.uppercase() }}, další ${i.repeatNext?.let(InvoiceDocument::day) ?: "–"}"
            else -> "Neopakuje se"
        } + if (on) (i.repeatUntil?.let { " · do ${InvoiceDocument.day(it)}" } ?: "") + if (i.repeatIssue) " · rovnou vystavit" else " · jako koncept" else ""
        return buildJsonObject {
            put("on", on); put("text", text)
            put("intervals", JsonArray(InvoiceRepeat.INTERVALS.map { (n, l) -> buildJsonObject { put("months", n); put("label", l) } }))
            put("plans", JsonArray(fin.planned.filter { it.kind == TxKind.INCOME && !it.isTransfer }.map { p -> buildJsonObject { put("uid", uid(p.id)); put("title", p.title) } }))
            put("nextDefault", InvoiceRepeat.next(i.issueDate, i.repeatMonths.takeIf { it > 0 } ?: 1).toInt())
            put("untilDefault", InvoiceRepeat.next(i.issueDate, 12).toInt())
        }.toString()
    }

    /** Den o [months] měsíců později (výchozí „další vystavení“ při změně intervalu). */
    fun addMonths(day: Int, months: Int): Int = InvoiceRepeat.next(day.toLong(), months).toInt()

    // ---------- editor faktury (pole záznamů jako JSON, odkazy uid) ----------

    private val series get() = m.all<InvoiceSeries>("invoice_series").sortedWith(compareBy({ it.sortOrder }, { it.id }))

    private fun draftOf(uid: String, fieldsJson: String): Invoice? =
        m.decode("invoices", uid, Json.parseToJsonElement(fieldsJson).jsonObject) as? Invoice

    private fun itemsOf(uid: String, itemsJson: String): List<InvoiceItem> {
        val invId = m.idOf("invoices", uid)
        return Json.parseToJsonElement(itemsJson).jsonArray.mapIndexedNotNull { i, e ->
            val o = JsonObject(e.jsonObject + ("invoiceId" to JsonPrimitive(uid)))
            (m.decode("invoice_items", "web-item-$uid-$i", o) as? InvoiceItem)?.copy(invoiceId = invId, sortOrder = i)
        }
    }

    /** Čísla vystavených dokladů v řadě kromě faktury [exceptUid]. */
    private fun numbers(seriesId: Long?, exceptUid: String): List<String> =
        inv.invoices.filter { it.seriesId == seriesId && it.status != InvoiceStatus.DRAFT && uid(it.id) != exceptUid }.map { it.number }

    /** Nový koncept (pole záznamu) s výchozími hodnotami dodavatele a odběratele; null = chybí dodavatel. */
    fun invoiceNew(uid: String, today: Int, clientUid: String?): String? {
        val sup = inv.suppliers.firstOrNull() ?: return null
        val client = clientUid?.let { m.row("invoice_clients", it) as? InvoiceClient }
        m.idOf("invoices", uid)
        val draft = InvoiceFlow.draft(sup, client, InvoiceFlow.defaultSeries(series, sup.id, InvoiceKind.INVOICE), today.toLong())
        return m.encode("invoices", draft).toString()
    }

    /** Účty, na které jde fakturovat: [{uid, name, currency, text}] (text = číslo účtu · IBAN). */
    fun invoiceAccounts(): String = kotlinx.serialization.json.JsonArray(PaymentAccounts.list(fin.accounts, fin.types).map { (a, p) ->
        buildJsonObject {
            put("uid", uid(a.id)); put("name", a.name); put("currency", a.currency)
            put("text", listOf(p.accountNumber, p.iban.chunked(4).joinToString(" ")).filter(String::isNotBlank).joinToString(" · "))
        }
    }).toString()

    /** Splatnost ve dnech pro odběratele (jeho vlastní, jinak dodavatele). */
    fun invoiceDueDays(supplierUid: String?, clientUid: String?): Int {
        val sup = supplierUid?.let { m.row("invoice_suppliers", it) as? InvoiceSupplier } ?: inv.suppliers.firstOrNull() ?: return 14
        return InvoiceFlow.dueDays(sup, clientUid?.let { m.row("invoice_clients", it) as? InvoiceClient })
    }

    /** Výchozí řada pro druh dokladu (uid), nebo null. */
    fun invoiceDefaultSeries(supplierUid: String, kind: String): String? {
        val sid = id("invoice_suppliers", supplierUid) ?: return null
        val k = InvoiceKind.entries.firstOrNull { it.name == kind } ?: return null
        return uid(InvoiceFlow.defaultSeries(series, sid, k)?.id)
    }

    /** Průběžná kontrola formuláře: číslo z řady, obsazené číslo, problémy pro vystavení a součty. */
    fun invoiceEval(uid: String, fieldsJson: String, itemsJson: String, decimalComma: Boolean): String {
        val i = draftOf(uid, fieldsJson) ?: return "{}"
        val items = itemsOf(uid, itemsJson)
        val se = series.firstOrNull { it.id == i.seriesId }
        val nums = numbers(se?.id, uid)
        val client = i.clientId?.let { inv.clients[it] }
        val t = InvoiceMath.totals(items, i.vatMode)
        fun money(v: Long) = Money.format(v, i.currency, decimalComma)
        return buildJsonObject {
            put("autoNumber", se?.let { InvoiceFlow.nextNumber(i, it, nums) })
            put("numberTaken", i.number.isNotBlank() && i.number.trim() in nums)
            put("problems", kotlinx.serialization.json.JsonArray(InvoiceFlow.problems(i, items, client, se, nums).map(::JsonPrimitive)))
            put("base", money(t.base)); put("vat", money(t.vat)); put("total", money(t.total)); put("totalMinor", t.total.toDouble())
            put("vatRows", kotlinx.serialization.json.JsonArray(t.vatRows.map { r ->
                buildJsonObject { put("rate", r.rate); put("base", money(r.base)); put("vat", money(r.vat)); put("total", money(r.total)) }
            }))
            put("lines", kotlinx.serialization.json.JsonArray(t.lines.map { JsonPrimitive(money(if (i.vatMode == VatMode.WITH_VAT) it.total else it.base)) }))
        }.toString()
    }

    /** Vystavení (nebo uložení vystavené): pole záznamu s číslem, VS a zmrazenými stranami; null = nejde (viz invoiceEval). */
    fun invoiceIssue(uid: String, fieldsJson: String, itemsJson: String): String? {
        val i = draftOf(uid, fieldsJson) ?: return null
        val items = itemsOf(uid, itemsJson)
        val se = series.firstOrNull { it.id == i.seriesId } ?: return null
        val client = i.clientId?.let { inv.clients[it] } ?: return null
        val sup = inv.supplier(i) ?: return null
        val nums = numbers(se.id, uid)
        if (InvoiceFlow.problems(i, items, client, se, nums).isNotEmpty()) return null
        return m.encode("invoices", InvoiceFlow.issue(i, sup, client, se, nums)).toString()
    }

    // ---------- hromadný export a import ----------

    private fun exportFilter(json: String): InvoiceExport.Filter {
        val o = Json.parseToJsonElement(json).jsonObject
        fun list(k: String) = o[k]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        return InvoiceExport.Filter(o["from"]!!.jsonPrimitive.content.toLong(), o["to"]!!.jsonPrimitive.content.toLong(), InvoiceExport.DateBy.valueOf(o["by"]!!.jsonPrimitive.content),
            list("states").map(InvoiceState::valueOf).toSet(), list("clients").mapNotNull { id("invoice_clients", it) }.toSet(), list("kinds").map(InvoiceKind::valueOf).toSet())
    }

    /** Formáty exportu: [[jméno, název, popis]]. */
    fun invoiceExportFormats(): String = JsonArray(InvoiceExport.Format.entries.map { f -> JsonArray(listOf(f.name, f.label, f.hint).map(::JsonPrimitive)) }).toString()

    /** Co se vyexportuje: {uids, name, sums}. */
    fun invoiceExportInfo(filterJson: String, format: String, today: Int, decimalComma: Boolean): String {
        val f = exportFilter(filterJson); val t = InvoiceExport.Format.valueOf(format)
        val list = InvoiceExport.select(inv.invoices, f, t, today.toLong())
        return buildJsonObject {
            put("uids", JsonArray(list.map { JsonPrimitive(uid(it.id)) })); put("name", InvoiceExport.fileName(t, f))
            put("sums", list.groupBy { it.currency }.map { (c, l) -> Money.format(l.sumOf { inv.total(it) }, c, decimalComma) }.joinToString(" + "))
        }.toString()
    }

    /** Obsah exportu jako [[název, text]]: u PDF jsou to HTML dokumenty, u ZIPu a Excelu soubory k zabalení. */
    fun invoiceExport(filterJson: String, format: String, today: Int, decimalComma: Boolean, qrImage: (String) -> String): String {
        val t = InvoiceExport.Format.valueOf(format); val f = exportFilter(filterJson); val day = today.toLong()
        val pdf = t == InvoiceExport.Format.PDF || t == InvoiceExport.Format.PDF_ZIP
        val docs = InvoiceExport.select(inv.invoices, f, t, day).map { docInput(it, day, decimalComma, if (pdf) qrImage else { _ -> "" }).first }
        val files = when (t) {
            InvoiceExport.Format.PDF, InvoiceExport.Format.PDF_ZIP -> docs.map { it.invoice.number to InvoiceDocument.html(InvoiceTemplates.forSupplier(inv.supplier(it.invoice)), it) }
            InvoiceExport.Format.XLSX -> InvoiceExport.xlsx(docs, day)
            InvoiceExport.Format.CSV -> listOf("" to InvoiceExport.csv(docs, day))
            InvoiceExport.Format.ISDOC -> InvoiceExport.isdoc(docs) { i -> i.relatedInvoiceId?.let { r -> inv.invoices.firstOrNull { it.id == r } } }
            InvoiceExport.Format.POHODA -> listOf("" to InvoiceExport.pohoda(docs, "accountant-${nowMillis()}"))
        }
        return JsonArray(files.map { (n, x) -> JsonArray(listOf(JsonPrimitive(n), JsonPrimitive(x))) }).toString()
    }

    private fun importRows(filesJson: String): Pair<List<InvoiceImport.Row>, List<String>> {
        val p = InvoiceImport.parse(Json.parseToJsonElement(filesJson).jsonArray.map { it.jsonArray[0].jsonPrimitive.content to it.jsonArray[1].jsonPrimitive.content })
        return InvoiceImport.plan(p.docs, inv.suppliers, inv.clients.values.toList(), inv.invoices) to p.errors
    }

    /** Náhled importu ([filesJson] = [[název, text]]): {rows, errors, unknownPaid}. */
    fun invoiceImportPlan(filesJson: String, decimalComma: Boolean): String {
        val (rows, errors) = importRows(filesJson)
        return buildJsonObject {
            put("errors", JsonArray(errors.map(::JsonPrimitive)))
            put("rows", JsonArray(rows.map { r ->
                val i = r.doc.invoice
                buildJsonObject {
                    put("number", i.number); put("kind", i.kind.label); put("client", r.doc.client.name.ifBlank { "Bez odběratele" }); put("newClient", r.clientId == null && r.doc.client.name.isNotBlank())
                    put("issueDate", i.issueDate.toInt()); put("paid", i.paidDate != null); put("paidKnown", r.doc.paidKnown)
                    put("total", Money.format(InvoiceMath.totals(r.doc.items, i.vatMode).total, i.currency, decimalComma))
                    put("state", r.state.name); put("stateLabel", r.state.label); put("selectable", r.selectable); put("notes", JsonArray(r.notes.map(::JsonPrimitive)))
                }
            }))
        }.toString()
    }

    /** Záznamy k uložení pro vybrané řádky náhledu: [[tabulka, uid, pole]]. */
    fun invoiceImportBuild(filesJson: String, selected: Array<Int>, markPaid: Boolean, today: Int, newUid: () -> String): String {
        val rows = importRows(filesJson).first.filterIndexed { i, _ -> i in selected }
        val b = InvoiceImport.build(rows, series, inv.clients.values.toList(), inv.invoices, PaymentAccounts.list(fin.accounts, fin.types), markPaid, today.toLong())
        // dočasná záporná id → id nových uid v modelu, aby šly odkazy převést zpátky na uid
        val clients = b.clients.associate { it.id to newUid() }; val invoices = b.invoices.associate { it.first.id to newUid() }
        val cid = clients.mapValues { m.idOf("invoice_clients", it.value) }; val iid = invoices.mapValues { m.idOf("invoices", it.value) }
        fun put(table: String, uid: String, fields: JsonObject) = JsonArray(listOf(JsonPrimitive(table), JsonPrimitive(uid), fields))
        return JsonArray(b.clients.map { put("invoice_clients", clients.getValue(it.id), m.encode("invoice_clients", it)) } + b.invoices.flatMap { (i, items) ->
            val saved = i.copy(id = iid.getValue(i.id), clientId = cid[i.clientId] ?: i.clientId, relatedInvoiceId = iid[i.relatedInvoiceId] ?: i.relatedInvoiceId)
            listOf(put("invoices", invoices.getValue(i.id), m.encode("invoices", saved))) + items.map { put("invoice_items", newUid(), m.encode("invoice_items", it.copy(invoiceId = saved.id))) }
        }).toString()
    }

    // ---------- odběratelé a nastavení ----------

    /** Souhrn faktur odběratele a graf za 12 měsíců (vystaveno × uhrazeno, v Kč přes kurz na faktuře). */
    /**
     * Data fakturační dlaždice přehledu (InvoiceTile v HomeScreen) jako JSON; tvar podle [type] (INV_…).
     * [period] = název Period, [limit] = limit obratu v celých jednotkách [currency].
     */
    fun invoiceTile(type: String, period: String, months: Int, days: Int, limit: Double, today: Int, currency: String,
                    rates: (String) -> String?, decimalComma: Boolean): String {
        val st = InvoiceStats(inv.invoices.map { InvoiceStats.Row(it, inv.total(it), inv.client(it)?.name ?: "Bez odběratele") },
            today.toLong(), currency, jsRates(rates))
        fun f(v: Long) = Money.format(v, currency, decimalComma)
        fun major(v: Long) = Money.fromMinor(v, currency).dPlain().toDouble()
        val p = Period.entries.firstOrNull { it.name == period } ?: Period.THIS_MONTH
        return when (type) {
            "INV_OPEN" -> st.open().let { o -> buildJsonObject {
                put("count", o.count); put("sum", f(o.sum)); put("overdueCount", o.overdueCount); put("overdue", f(o.overdueSum))
                put("avgPayDays", o.avgPayDays)
            } }
            "INV_DUE" -> buildJsonObject { put("rows", JsonArray(st.due(days).map { r -> buildJsonObject {
                put("uid", uid(r.id)); put("number", r.invoice.number); put("client", r.client); put("label", st.dueLabel(r))
                put("over", r.invoice.dueDate < today); put("total", Money.format(r.total, r.invoice.currency, decimalComma))
            } })) }
            "INV_BILLED" -> st.billed(p).let { b -> buildJsonObject {
                put("sum", f(b.sum)); put("count", b.count); put("previous", f(b.previous)); put("hasPrevious", p != Period.ALL)
                put("pct", if (b.previous > 0) (b.sum - b.previous) * 100 / b.previous else null); put("up", b.sum >= b.previous)
            } }
            "INV_MONTHLY" -> buildJsonObject { put("groups", JsonArray(st.monthly(months).map { m -> buildJsonObject {
                put("label", "${m.month}/${m.year % 100}"); put("values", JsonArray(listOf(JsonPrimitive(major(m.billed)), JsonPrimitive(major(m.paid)))))
            } })) }
            "INV_CLIENTS" -> buildJsonObject { put("slices", JsonArray(st.byClient(p).mapIndexed { i, (name, v) -> buildJsonObject {
                put("label", name); put("value", major(v)); put("color", InvoiceStats.CLIENT_COLORS[i % InvoiceStats.CLIENT_COLORS.size].toLong() and 0xFFFFFFFFL)
                put("text", f(v))
            } })) }
            "INV_TURNOVER" -> st.turnover(limit.toLong()).let { t -> buildJsonObject {
                put("year", t.year); put("sum", f(t.sum)); put("limit", f(t.limit)); put("ratio", t.ratio)
                put("over", t.sum >= t.limit); put("rest", f(kotlin.math.abs(t.limit - t.sum)))
            } }
            "INV_RECENT" -> buildJsonObject { put("rows", JsonArray(st.rows.map { r -> buildJsonObject {
                val s = st.state(r)
                put("uid", uid(r.id)); put("title", if (r.invoice.status == InvoiceStatus.DRAFT) "Koncept – ${r.invoice.kind.label.lowercase()}" else "${r.invoice.kind.label} ${r.invoice.number}")
                put("client", r.client); put("total", Money.format(r.total, r.invoice.currency, decimalComma)); put("state", s.name); put("stateLabel", s.label)
            } })) }
            else -> JsonObject(emptyMap())
        }.toString()
    }

    fun clientOverview(clientUid: String, today: Int, decimalComma: Boolean): String {
        val cid = id("invoice_clients", clientUid)
        val t = today.toLong()
        val rows = inv.invoices.filter { cid != null && it.clientId == cid }
        val issued = rows.filter { it.status == InvoiceStatus.ISSUED }
        fun sums(l: List<Invoice>) = l.groupBy { it.currency }.map { (c, x) -> Money.format(x.sumOf { inv.total(it) }, c, decimalComma) }.joinToString(" + ")
        val open = issued.filter { InvoiceFlow.state(it, t).let { s -> s == InvoiceState.UNPAID || s == InvoiceState.OVERDUE } && it.kind != InvoiceKind.CREDIT_NOTE }
        val overdue = open.filter { InvoiceFlow.state(it, t) == InvoiceState.OVERDUE }
        val paidDays = issued.mapNotNull { i -> i.paidDate?.let { it - i.issueDate } }
        fun czk(i: Invoice): Long? = when {
            i.currency == "CZK" -> inv.total(i)
            InvoiceFx.applies(i) -> InvoiceFx.czk(inv.total(i), i)
            else -> null
        }
        val now = dateOfEpochDay(t)
        val months = (11 downTo 0).map { yearMonth(now.year, now.monthValue).minusMonths(it.toLong()) }
        val billed = HashMap<Pair<Int, Int>, Long>(); val paid = HashMap<Pair<Int, Int>, Long>()
        fun key(d: Long) = dateOfEpochDay(d).let { it.year to it.monthValue }
        issued.forEach { i ->
            val v = czk(i) ?: return@forEach
            billed[key(i.issueDate)] = (billed[key(i.issueDate)] ?: 0L) + v
            if (i.kind != InvoiceKind.CREDIT_NOTE) i.paidDate?.let { paid[key(it)] = (paid[key(it)] ?: 0L) + v }
        }
        return buildJsonObject {
            put("count", issued.size); put("billed", sums(issued))
            put("openCount", open.size); put("open", sums(open)); put("overdueCount", overdue.size); put("overdue", sums(overdue))
            put("avgPayDays", if (paidDays.isEmpty()) null else kotlin.math.round(paidDays.average()).toInt())
            put("months", JsonArray(months.map { ym ->
                val k = ym.year to ym.monthValue
                buildJsonObject { put("label", ym.monthValue.toString()); put("billed", (billed[k] ?: 0L).coerceAtLeast(0).toDouble()); put("paid", (paid[k] ?: 0L).toDouble()) }
            }))
        }.toString()
    }

    /** Číselné řady s příkladem dalšího čísla: [{uid, supplierUid, name, kind, kindLabel, format, isDefault, next}]. */
    fun invoiceSeriesInfo(today: Int): String {
        val d = dateOfEpochDay(today.toLong())
        return JsonArray(series.map { sr ->
            val nums = inv.invoices.filter { it.seriesId == sr.id && it.status != InvoiceStatus.DRAFT }.map { it.number }
            buildJsonObject {
                put("uid", uid(sr.id)); put("supplierUid", uid(sr.supplierId)); put("name", sr.name); put("kind", sr.kind.name); put("kindLabel", sr.kind.label)
                put("format", sr.format); put("isDefault", sr.isDefault); put("next", InvoiceNumbering.next(sr.format, nums, d.year, d.monthValue))
            }
        }).toString()
    }

    /** HTML ukázkové faktury pro náhled šablony ([supplierJson] = pole záznamu dodavatele, i rozepsaná). */
    fun invoiceSample(supplierJson: String, today: Int, decimalComma: Boolean, qrImage: (String) -> String): String {
        val sup = m.decode("invoice_suppliers", "web-sample", Json.parseToJsonElement(supplierJson).jsonObject) as? InvoiceSupplier
            ?: InvoiceSupplier(name = "")
        return InvoiceDocument.html(InvoiceTemplates.forSupplier(sup), InvoiceTemplates.sampleInput(sup, decimalComma, today.toLong(), qrImage))
    }

    // ---------- plány ----------

    /** Výskyty plánů ve dnech [fromDay, toDay] (epoch day); [planUid] = jen jeden plán. */
    fun occurrences(fromDay: Int, toDay: Int, ctx: JsCalcContext, planUid: String?): Array<JsOcc> {
        val f = fin
        val base = ctx.toCtx()
        val plans = if (planUid == null) f.planned else f.planned.filter { it.id == id("planned", planUid) }
        val today = todayDate()
        return Occurrences.build(plans, f.plannedExceptions, f.transactions, dateOfEpochDay(fromDay.toLong()), dateOfEpochDay(toDay.toLong()),
            f.priceChanges, f.planned) { p, d -> PlanAmount.formula(p, d, f, base) }.map { o ->
            val st = o.status(today)
            JsOcc(uid(o.planned.id) ?: "", o.original.toEpochDay().toInt(), o.date.toEpochDay().toInt(), o.windowEnd.toEpochDay().toInt(),
                o.amount?.toDouble(), o.amountError, o.skipped, uid(o.confirmedTx?.id), st.name, st.label,
                o.exception?.let { uid(it.id) }, o.exception?.movedTo?.toInt(), o.exception?.amount?.toDouble())
        }.toTypedArray()
    }

    fun planDescribe(planUid: String): String = id("planned", planUid)?.let { pid -> f0(pid) }?.let { Schedule.describe(it) } ?: ""
    private fun f0(pid: Long) = fin.planned.firstOrNull { it.id == pid }

    /** Náhled vzorce plánu k [epochDay] v měně účtu: [částka nebo null, chyba nebo null]. */
    fun planFormula(expression: String, accountUid: String, epochDay: Int, ctx: JsCalcContext): JsPlanAmount {
        val acc = id("accounts", accountUid) ?: return JsPlanAmount(null, "Vyber účet")
        val p = PlannedPayment(alias = "", title = "", kind = TxKind.EXPENSE, accountId = acc, expression = expression, startDate = 0)
        val (a, e) = PlanAmount.formula(p, dateOfEpochDay(epochDay.toLong()), fin, ctx.toCtx())
        return JsPlanAmount(a?.toDouble(), e)
    }

    /** Pole navázaného plánu po smazání zdroje (Schedule.detach) jako JSON se sloupci záznamu. */
    fun planDetach(followerUid: String, srcUid: String): String {
        val f = id("planned", followerUid)?.let { f0(it) } ?: return "{}"
        val src = id("planned", srcUid)?.let { f0(it) } ?: return "{}"
        val d = Schedule.detach(f, src, todayDate())
        return buildJsonObject {
            put("followsPlanId", JsonNull); put("followDays", 0); put("startDate", d.startDate); put("recurrence", d.recurrence.name)
            put("interval", d.interval); put("windowDays", d.windowDays); put("workdayOnly", if (d.workdayOnly) 1 else 0); put("active", if (d.active) 1 else 0)
        }.toString()
    }

    /** Nabídka odkazů do poznámek (@účet, @osoba, @plán, $součty). */
    fun refOptions(): Array<JsRefOption> = fin.refOptions().map { JsRefOption(it.token, it.label, it.section) }.toTypedArray()

    // ---------- kalendář a výhled ----------

    private fun accountsOf(uids: Array<String>): List<Account> {
        val ids = uids.mapNotNull { id("accounts", it) }.toSet()
        return fin.accounts.filter { it.id in ids }
    }

    private fun occFor(from: LocalDate, to: LocalDate, ctx: JsCalcContext): List<Occurrence> {
        val f = fin
        val base = ctx.toCtx()
        return Occurrences.build(f.planned, f.plannedExceptions, f.transactions, from, to, f.priceChanges, f.planned) { p, d -> PlanAmount.formula(p, d, f, base) }
    }

    /** Zůstatky ke konci dnů [fromDay, toDay] pro účty [accountUids] (kalendář). */
    fun calendar(fromDay: Int, toDay: Int, accountUids: Array<String>, optimistic: Boolean, ctx: JsCalcContext,
                 defaultCurrency: String, totalRed: Double?, totalGreen: Double?): Array<JsDay> {
        val accounts = accountsOf(accountUids)
        val today = todayDate()
        val from = dateOfEpochDay(fromDay.toLong()); val to = dateOfEpochDay(toDay.toLong())
        val occ = occFor(minOf(from, today).plusYears(-1), to, ctx)
        val days = (fromDay..toDay).map { dateOfEpochDay(it.toLong()) }
        val proj = DayProjection.project(fin, accounts, occ, days, today, optimistic, defaultCurrency, totalRed?.toLong(), totalGreen?.toLong(), ctx.toCtx().rates)
        return days.map { d ->
            val b = proj[d]
            JsDay(d.toEpochDay().toInt(), b?.total?.toDouble(), b?.ratio?.toDouble(),
                accounts.map { uid(it.id) ?: "" }.toTypedArray(), accounts.map { (b?.byAccount?.get(it.id) ?: 0L).toDouble() }.toTypedArray())
        }.toTypedArray()
    }

    fun compact(minor: Double, currency: String, decimalComma: Boolean) = DayProjection.compact(minor.toLong(), currency, decimalComma)

    /** Výhled na [days] dní: řada zůstatků, nejnižší bod, plánované pohyby. [mode] = NONE / AVERAGE / BUDGET, [scenario] = změny „co když“. */
    fun forecast(accountUids: Array<String>, days: Int, mode: String, ctx: JsCalcContext, currency: String, budgetStartDay: Int,
                 scenario: Array<JsScenario> = emptyArray()): JsForecast {
        val accounts = accountsOf(accountUids)
        val today = todayDate()
        val occ = occFor(today.plusYears(-1), today.plusDays(days.toLong()), ctx)
        val m = SpendingMode.entries.firstOrNull { it.name == mode } ?: SpendingMode.NONE
        val r = ForecastRun.compute(fin, accounts, occ, today, days, m, currency, ctx.toCtx().rates, budgetStartDay,
            scenario.map { it.toChange(id("planned", it.planUid)) })
        val ids = accounts.map { it.id }.toSet()
        return JsForecast(
            r.series.map { it.first.toEpochDay().toInt() }.toTypedArray(), r.series.map { it.second.toDouble() }.toTypedArray(),
            r.low?.date?.toEpochDay()?.toInt(), r.low?.value?.toDouble(),
            r.events.map { (d, o) ->
                JsEvent(d.toEpochDay().toInt(), uid(o.planned.id) ?: "", o.planned.title, o.signIn(ids), (o.amount ?: 0L).toDouble(),
                    fin.accountById[o.planned.accountId]?.currency ?: "CZK")
            }.toTypedArray(), r.dailySpending.toDouble(),
            r.added.map { JsEvent(it.date.toEpochDay().toInt(), "", it.title, if (it.amount < 0) -1 else 1, kotlin.math.abs(it.amount).toDouble(), currency) }.toTypedArray(),
        )
    }

    // ---------- rozpočty a cíle ----------

    /** Rozpočtový měsíc, do kterého patří dnešek: [rok, měsíc]. */
    fun budgetMonth(startDay: Int): Array<Int> = Budgets.monthOf(todayDate(), startDay).let { arrayOf(it.year, it.monthValue) }

    fun budgetPeriod(year: Int, month: Int, startDay: Int): Array<Int> =
        Budgets.period(yearMonth(year, month), startDay).let { arrayOf(it.start.toEpochDay().toInt(), it.endInclusive.toEpochDay().toInt()) }

    fun budgets(year: Int, month: Int, rates: (String) -> String?, startDay: Int): Array<JsBudget> =
        Budgets.compute(fin, yearMonth(year, month), jsRates(rates), startDay).map {
            JsBudget(uid(it.category.id) ?: "", it.currency, it.limit.toDouble(), it.spent.toDouble(), it.projected.toDouble())
        }.toTypedArray()

    // ---------- statistiky ----------

    /** Měsíční přehled jako samostatné HTML (stejný jako v aplikaci). */
    fun monthlyReport(year: Int, month: Int, startDay: Int, ctx: JsCalcContext, currency: String, decimalComma: Boolean): String {
        val ym = yearMonth(year, month)
        val next = Budgets.period(ym.plusMonths(1), startDay)
        val occ = occFor(next.start.minusDays(7), next.endInclusive, ctx)
        return MonthlyReport.render(MonthlyReport.Input(fin, ym, startDay, ctx.toCtx().rates, currency, decimalComma,
            m.all<Goal>("goals"), occ, todayDate()))
    }

    /** Roční přehled jako samostatné HTML (stejný jako v aplikaci). */
    fun yearlyReport(year: Int, startDay: Int, ctx: JsCalcContext, currency: String, decimalComma: Boolean): String =
        YearlyReport.render(YearlyReport.Input(fin, year, startDay, ctx.toCtx().rates, currency, decimalComma))

    fun monthName(year: Int, month: Int) = MonthlyReport.monthName(yearMonth(year, month))

    /** Tok peněz za rozpočtový měsíc, rozložený do plochy [width] × [height]. */
    fun flow(year: Int, month: Int, startDay: Int, mode: String, rates: (String) -> String?, currency: String,
             width: Double, height: Double, nodeW: Double, gap: Double): JsFlow {
        val range = Budgets.period(yearMonth(year, month), startDay)
        val g = MoneyFlow.build(fin, range, jsRates(rates), currency, FlowMode.entries.firstOrNull { it.name == mode } ?: FlowMode.ACCOUNTS)
        if (g.nodes.isEmpty()) return JsFlow(emptyArray(), emptyArray(), g.columns, g.income.toDouble(), g.expense.toDouble(), 0.0)
        val lay = MoneyFlow.layout(g, width.toFloat(), height.toFloat(), nodeW.toFloat(), gap.toFloat())
        return JsFlow(
            g.nodes.map { n -> val b = lay.boxes[n.id]!!
                JsFlowNode(n.id, n.label, n.color, n.column, n.value.toDouble(), b.x.toDouble(), b.y.toDouble(), b.w.toDouble(), b.h.toDouble()) }.toTypedArray(),
            lay.bands.map { b -> JsFlowLink(b.link.from, b.link.to, b.link.value.toDouble(), b.link.color,
                b.x0.toDouble(), b.y0.toDouble(), b.x1.toDouble(), b.y1.toDouble(), b.w.toDouble()) }.toTypedArray(),
            g.columns, g.income.toDouble(), g.expense.toDouble(), lay.labelW.toDouble())
    }

    // ---------- ceny ----------

    private val pricePoints by lazy { Prices.points(m.all<TransactionItem>("transaction_items"), fin) }
    private fun jsPoint(p: PricePoint) = JsPricePoint(uid(p.tx.id) ?: "", p.item.name, p.date.toEpochDay().toInt(), p.shop,
        p.price.toDouble(), p.currency, p.unit, p.item.quantity, p.item.unit, p.lineAmount.toDouble())

    fun priceCount(): Int = pricePoints.size

    /** Výrobky odpovídající dotazu (nejčastěji kupované první). */
    fun priceProducts(query: String): Array<JsProduct> = Prices.products(Prices.search(pricePoints, query)).map { p ->
        JsProduct(p.key, p.name, p.count, jsPoint(p.last), p.min.toDouble(), p.max.toDouble(), p.shops.toTypedArray())
    }.toTypedArray()

    /** Koupě pro detail: [exact] = jen přesný (normalizovaný) název, jinak hledání. */
    fun pricePoints(query: String, exact: Boolean): Array<JsPricePoint> =
        (if (exact) pricePoints.filter { Prices.normalize(it.item.name) == query } else Prices.search(pricePoints, query)).map(::jsPoint).toTypedArray()

    fun priceShops(query: String, exact: Boolean): Array<JsShopPrice> =
        Prices.byShop(if (exact) pricePoints.filter { Prices.normalize(it.item.name) == query } else Prices.search(pricePoints, query)).map {
            JsShopPrice(it.shop, jsPoint(it.last), it.min.toDouble(), it.avg.toDouble(), it.count)
        }.toTypedArray()

    // ---------- denní limit, půjčky, energie, poukazy ----------

    private fun pairs(l: List<Pair<String, String>>) = JsonArray(l.map { (a, b) -> JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(b))) })

    internal fun daily(accountUids: Array<String>, skipGoals: Boolean, ctx: JsCalcContext, currency: String, reserve: Double): DailyLimit.Result {
        val today = todayDate()
        val list = accountsOf(accountUids).let { if (skipGoals) DailyLimit.withoutGoals(it, m.all("goals")) else it }
        return DailyLimit.compute(fin, list, occFor(today.plusYears(-1), today.plusDays(DailyLimit.HORIZON_DAYS), ctx), today, currency, ctx.toCtx().rates, reserve.toLong())
    }

    /**
     * Položky faktury z ceníku: {vatMode, items: [{name, quantity, unit, unitPrice, vatRate}], missing}. [picksJson] = [[uid, množství]],
     * [vatMode] null = zvolí se podle cen v ceníku.
     */
    fun priceRows(picksJson: String, supplierUid: String?, vatMode: String?, currency: String, rates: (String) -> String?): String {
        val payer = (supplierUid?.let { m.row("invoice_suppliers", it) as? InvoiceSupplier } ?: inv.suppliers.firstOrNull())?.vatPayer == true
        val picks = Json.parseToJsonElement(picksJson).jsonArray.mapNotNull { e ->
            (m.row("price_items", e.jsonArray[0].jsonPrimitive.content) as? PriceItem)?.let { it to e.jsonArray[1].jsonPrimitive.content.toDouble() }
        }
        val r = PriceList.rows(picks, payer, VatMode.entries.firstOrNull { it.name == vatMode }, currency, jsRates(rates))
        return buildJsonObject {
            put("vatMode", r.vatMode.name); put("missing", r.missing.joinToString())
            put("items", JsonArray(r.items.map { i -> buildJsonObject { put("name", i.name); put("quantity", i.quantity); put("unit", i.unit); put("unitPrice", i.unitPrice.toDouble()); put("vatRate", i.vatRate) } }))
        }.toString()
    }

    /** „Kolik můžu dnes utratit“ ([DailyLimit]); [accountUids] = vybrané účty, [skipGoals] = bez účtů spořicích cílů. */
    fun dailyLimit(accountUids: Array<String>, skipGoals: Boolean, ctx: JsCalcContext, currency: String, reserve: Double, decimalComma: Boolean): String {
        val list = accountsOf(accountUids).let { if (skipGoals) DailyLimit.withoutGoals(it, m.all("goals")) else it }
        val r = daily(accountUids, skipGoals, ctx, currency, reserve)
        val ids = list.map { it.id }.toSet()
        return buildJsonObject {
            put("title", DailyLimit.title(r)); put("main", DailyLimit.main(r, decimalComma)); put("bad", r.left < 0)
            put("until", DailyLimit.until(r)); put("hint", DailyLimit.hint(r, decimalComma)); put("rows", pairs(DailyLimit.rows(r, decimalComma)))
            put("notes", JsonArray(DailyLimit.notes(r).map(::JsonPrimitive)))
            put("upcoming", JsonArray(r.upcoming.map { (d, o) ->
                buildJsonObject {
                    put("plan", uid(o.planned.id)); put("title", o.planned.title); put("day", d.toEpochDay().toInt())
                    put("amount", Money.format((o.amount ?: 0L) * o.signIn(ids), fin.accountById[o.planned.accountId]?.currency ?: currency, decimalComma))
                }
            }))
        }.toString()
    }

    /** Půjčky: [{uid, name, color, balance, ratio, percent, rows, chart: [[den, dluh]], events: [{uid, day, text}]}]. */
    fun loans(decimalComma: Boolean): String = JsonArray(fin.loans.sortedWith(compareBy({ it.archived }, { it.sortOrder }, { it.id })).map { l ->
        val s = Loans.status(l, fin.loanEvents)
        buildJsonObject {
            put("uid", uid(l.id)); put("name", l.name); put("color", l.color); put("archived", l.archived); put("done", s.done); put("never", s.plan.end == null)
            put("balance", Money.format(s.balance, l.currency, decimalComma)); put("principal", Money.format(l.principal, l.currency, decimalComma)); put("ratio", s.ratio)
            put("rows", pairs(Loans.rows(s, decimalComma)))
            put("events", JsonArray(fin.loanEvents.filter { it.loanId == l.id }.sortedByDescending { it.day }.map { e ->
                buildJsonObject { put("uid", uid(e.id)); put("day", e.day.toInt()); put("text", Loans.eventText(l, e, decimalComma)) }
            }))
        }
    }).toString()
    fun loanWhatIf(loanUid: String, extra: Double, more: Double, decimalComma: Boolean): String =
        fin.loans.firstOrNull { uid(it.id) == loanUid }?.let { Loans.whatIfText(it, Loans.whatIf(it, fin.loanEvents, extra.toLong(), more.toLong()), decimalComma) } ?: ""
    fun parseNumber(s: String): Double? = Loans.parse(s)
    fun formatNumber(v: Double, decimalComma: Boolean): String = Loans.number(v, decimalComma)

    /** Druhy měřičů: [[kód, název, jednotka, přepočet, účtovaná jednotka]]. */
    fun meterKinds(): String = JsonArray(Meters.KINDS.map { JsonArray(listOf(JsonPrimitive(it.code), JsonPrimitive(it.label), JsonPrimitive(it.unit), JsonPrimitive(it.factor), JsonPrimitive(it.billed))) }).toString()
    /** Měřiče: [{uid, name, kind, headline: [popis, částka] | null, bad, rows, note, last, readings: [{uid, day, value, usage}]}]. */
    fun meters(decimalComma: Boolean): String {
        val readings = m.all<MeterReading>("meter_readings")
        return JsonArray(m.all<Meter>("meters").sortedWith(compareBy({ it.archived }, { it.sortOrder }, { it.id })).map { x ->
            val e = Meters.estimate(x, readings)
            buildJsonObject {
                put("uid", uid(x.id)); put("name", x.name); put("kind", Meters.kind(x.kind).label); put("unit", x.unit); put("archived", x.archived)
                if (e != null) put("headline", Meters.headline(x, e, decimalComma).let { (a, b) -> JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(b))) })
                put("bad", e != null && x.advance > 0 && e.difference < 0)
                put("rows", if (e != null) pairs(Meters.rows(x, e, decimalComma)) else JsonArray(emptyList()))
                put("note", if (e != null) Meters.note(x, e) else Meters.NO_ESTIMATE)
                put("readings", JsonArray(Meters.history(x, readings).map { u ->
                    buildJsonObject {
                        put("uid", uid(u.reading.id)); put("day", u.reading.day.toInt()); put("value", "${Loans.number(u.reading.value, decimalComma)} ${x.unit}")
                        put("usage", Meters.usageText(x, u, decimalComma))
                    }
                }))
            }
        }).toString()
    }

    /** Poukazy a karty v pořadí k zobrazení: [{uid, name, color, dark, icon, value, validity, active, soon, code, format}]. */
    fun vouchers(decimalComma: Boolean): String = todayDate().let { t ->
        JsonArray(Vouchers.sort(m.all("vouchers"), t).map { v ->
            buildJsonObject {
                put("uid", uid(v.id)); put("name", v.name); put("color", v.color); put("dark", Vouchers.darkText(v.color)); put("icon", v.icon ?: Vouchers.DEFAULT_ICON); put("note", v.note)
                put("value", Vouchers.value(v, decimalComma)); put("validity", Vouchers.validity(v, t)); put("active", Vouchers.active(v, t)); put("soon", Vouchers.soon(v, t))
                put("code", v.code); put("format", v.format)
            }
        }).toString()
    }
    fun barcodeFormats(): String = pairs(Barcodes.FORMATS).toString()
    fun barcodeGuess(code: String): String = Barcodes.guess(code)
    fun barcodeBars(format: String, code: String): String? = Barcodes.bars(format, code)

    /** Osobní inflace ([Inflation]): {periods, title, pct, pctText, summary, notes, official: [[popis, hodnota]], items}. CSV z ČSÚ můžou chybět. */
    fun inflation(period: Int, currency: String, yearly: String, rolling: String, decimalComma: Boolean): String {
        val r = Inflation.compute(pricePoints, currency, period)
        fun pct(v: Double) = Inflation.percent(v, decimalComma)
        return buildJsonObject {
            put("periods", JsonArray(Inflation.periods(pricePoints, currency).map { JsonArray(listOf(JsonPrimitive(it), JsonPrimitive(Inflation.title(it)))) }))
            r.pct?.let { put("pct", it); put("pctText", pct(it)); put("summary", Inflation.summary(r, currency, decimalComma)) }
            put("notes", JsonArray((if (r.items.isEmpty()) listOf(Inflation.EMPTY) else Inflation.notes(r)).map { JsonPrimitive(it) }))
            put("official", JsonArray(Inflation.officialRows(yearly, rolling, period, currency, decimalComma).map { (l, v) -> JsonArray(listOf(JsonPrimitive(l), JsonPrimitive(v))) }))
            put("items", JsonArray(r.items.map { i ->
                buildJsonObject {
                    put("key", i.key); put("name", i.name); put("pct", i.pct); put("pctText", pct(i.pct))
                    put("prices", Inflation.prices(i, currency, decimalComma))
                }
            }))
        }.toString()
    }

    // ---------- opakované pohyby ----------

    fun recurring(dismissed: Array<String>): Array<JsRecurring> = Recurring.detect(fin, todayDate(), dismissed.toSet()).map { c ->
        JsRecurring(c.key, c.title, c.kind.name, uid(c.accountId) ?: "", uid(c.categoryId), c.recurrence.name, c.interval, c.amount.toDouble(),
            c.amountVaries, c.count, c.last.toEpochDay().toInt(), c.next.toEpochDay().toInt(), c.periodLabel,
            c.txIds.mapNotNull { uid(it) }.toTypedArray())
    }.toTypedArray()

    fun goals(rates: (String) -> String?): Array<JsGoal> = m.all<Goal>("goals").map { g ->
        val p = Goals.progress(g, fin, jsRates(rates))
        JsGoal(uid(g.id) ?: "", p.current.toDouble(), p.remaining.toDouble(), p.ratio, p.perMonthNeeded?.toDouble(), p.pacePerMonth?.toDouble(),
            p.eta?.toEpochDay()?.toInt(), p.state.name, p.state.label)
    }.toTypedArray()

    private fun figure(f: TripFigure) = buildJsonObject {
        put("title", f.title); put("main", f.main); put("local", f.local); put("bad", f.bad); put("lines", JsonArray(f.lines.map(::JsonPrimitive)))
    }

    /**
     * Výlety a projekty v pořadí k zobrazení: JSON pole s čísly {uid, spent, remaining, ratio, state, …} a hotovými texty
     * {left, today, countdown} (TripTiles), days = [[epoch day, částka]].
     */
    fun trips(rates: (String) -> String?, comma: Boolean): String = jsRates(rates).let { r ->
        JsonArray(Trips.sort(m.all<Trip>("trips").map { Trips.progress(it, fin, r) }).map { p ->
            buildJsonObject {
                put("uid", uid(p.trip.id)); put("spent", p.spent); put("remaining", p.remaining); put("ratio", p.ratio)
                put("state", p.state.name); put("daysLeft", p.daysLeft); put("perDay", p.perDay); put("missing", p.missingRates)
                put("missingBudget", p.missingBudget.joinToString())
                put("dates", Trips.dates(p, todayDate()))
                val d = TripDebts.build(p.trip, fin, r)
                val x = TripTiles(p, r, comma, debts = d)
                put("purses", JsonArray(x.purses().map { (text, over) -> buildJsonObject { put("text", text); put("bad", over) } }))
                put("left", figure(x.left())); put("today", figure(x.todayLeft())); put("countdown", figure(x.countdown()))
                put("debts", JsonArray(d.groups.map { g -> buildJsonObject {
                    put("person", uid(g.person.id)); put("direction", g.direction.name); put("figure", figure(x.debt(g)))
                    put("items", JsonArray(g.rows.map { JsonPrimitive(uid(it.item.id)) }))
                } }))
                put("debtCandidates", JsonArray(d.candidates.map { JsonPrimitive(uid(it.id)) })); put("debtMissing", d.missingRates)
                put("debtFigure", figure(x.debts()))
                put("spentText", x.both(p.spent)); put("dayLimit", p.dayLimit)
                put("days", JsonArray(p.days.map { JsonArray(listOf(JsonPrimitive(it.first), JsonPrimitive(it.second))) }))
                put("other", buildJsonObject { p.transactions.forEach { tx -> x.txOther(tx, fin)?.let { put(uid(tx.id) ?: "", it) } } })
                put("categories", JsonArray(p.categories.map { c -> buildJsonObject { put("uid", uid(c.categoryId)); put("amount", c.amount) } }))
                put("txs", JsonArray(p.transactions.map { JsonPrimitive(uid(it.id)) }))
                put("candidates", JsonArray(p.candidates.map { JsonPrimitive(uid(it.id)) }))
            }
        }).toString()
    }

    /** Původní částka z výrazu „50 USD“: [částka, měna]; null = je v měně účtu. */
    fun foreignOf(expression: String, currency: String, ctx: JsCalcContext): Array<String>? =
        ForeignPay.ofExpression(expression, currency, ctx.toCtx())?.let { arrayOf(it.amount.toString(), it.currency) }

    /** Texty porovnání s ČNB pro rozdělanou platbu (kurz ze dne platby); prázdné = není co porovnat. */
    fun payRate(foreignMinor: Double, foreignCurrency: String, minor: Double, currency: String, income: Boolean, estimate: Boolean, rates: (String) -> String?, comma: Boolean): Array<String> =
        ForeignPay.rate(ForeignAmount(foreignMinor.toLong(), foreignCurrency), minor.toLong(), currency, income, estimate, jsRates(rates))
            ?.let { ForeignPay.lines(it, comma).toTypedArray() } ?: emptyArray()

    /** Totéž pro převod mezi účty v různých měnách. */
    fun exchangeRate(fromMinor: Double, from: String, toMinor: Double, to: String, rates: (String) -> String?, comma: Boolean): Array<String> =
        if (to == "CZK") payRate(fromMinor, from, toMinor, to, true, false, rates, comma) else payRate(toMinor, to, fromMinor, from, false, false, rates, comma)

    private fun txs(uids: Array<String>) = uids.mapNotNull { id("transactions", it) }.toSet().let { s -> fin.transactions.filter { it.id in s } }

    /** Dny (epoch day), ke kterým [payRateTotal] potřebuje kurzy ČNB. */
    fun payRateDays(txUids: Array<String>): Array<Int> = ForeignPay.days(txs(txUids), fin).map { it.toInt() }.toTypedArray()

    fun payRateTotal(txUids: Array<String>, currency: String, ratesAt: (Int, String) -> String?, comma: Boolean): String? =
        ForeignPay.totalText(ForeignPay.total(txs(txUids), fin, currency) { day -> jsRates { c -> ratesAt(day.toInt(), c) } }, currency, comma)

    /** Cena v místní měně → [částka v měně výletu, podíl z denní částky nebo null]; null = chybí kurz. */
    fun tripQuick(tripUid: String, localMinor: Double, rates: (String) -> String?, comma: Boolean): Array<String?>? {
        val t = m.all<Trip>("trips").firstOrNull { uid(it.id) == tripUid } ?: return null
        val r = jsRates(rates)
        return TripTiles(Trips.progress(t, fin, r), r, comma).quick(localMinor.toLong())?.let { arrayOf(it.first, it.second) }
    }

    /** Dlaždice nového přehledu výletu: JSON pole {type, width, height, config} s uid v nastavení. */
    fun tripBoard(tripUid: String, board: String): String {
        val t = m.all<Trip>("trips").first { uid(it.id) == tripUid }
        return JsonArray(TripTiles.board(t, board, fin.accounts).map { w ->
            buildJsonObject {
                put("type", w.type.name); put("width", w.width); put("height", w.height)
                put("config", buildJsonObject { w.config.forEach { (k, v) -> put(k, if (k == "tripId" || k == "accountId") uid(v.toLong()) else v) } })
            }
        }).toString()
    }

    private fun trip(tripUid: String) = m.all<Trip>("trips").firstOrNull { uid(it.id) == tripUid }

    /**
     * Vyúčtování výletu pro osobu (TripSettlement): [název souboru, HTML, text QR platby nebo null].
     * [accountUid] = účet pro zaplacení, null = bez platby; [qrImage] = text QR → data URI obrázku.
     */
    fun tripSettlement(tripUid: String, personUid: String, subItems: Boolean, notes: Boolean, accountUid: String?, qrImage: (String) -> String,
                       rates: (String) -> String?, comma: Boolean): Array<String?>? {
        val t = trip(tripUid) ?: return null
        val person = id("persons", personUid)?.let { fin.personById[it] } ?: return null
        val r = jsRates(rates)
        val d = TripDebts.build(t, fin, r)
        val acc = accountUid?.let { id("accounts", it) }?.let { fin.accountById[it] }
        val info = acc?.let { a -> PaymentAccounts.of(a, fin.types.firstOrNull { it.id == a.typeId }) }
        val qr = if (acc != null && info != null) TripSettlement.qrText(t, d, person, acc, info, r) else null
        val sub = m.all<DebtSubItem>("debt_sub_items").groupBy { it.debtItemId }.mapValues { (_, l) -> l.sortedBy { it.sortOrder } }
        val html = TripSettlement.html(t, d, person, sub, r, TripSettlement.Options(subItems, notes, comma,
            info?.takeIf { qr != null }?.text.orEmpty(), qr?.let(qrImage).orEmpty()))
        return arrayOf(TripSettlement.fileName(t, person, "html"), html, qr)
    }

    /** uid výletu, ke kterému štítky patří. */
    fun tripOfTags(tags: String): String? = TripDebts.tripOf(m.all("trips"), tags)?.let { uid(it.id) }
    fun tagsWithTrip(tags: String, tripUid: String?): String = TripDebts.withTrip(m.all("trips"), tags, tripUid?.let(::trip))

    /** Rozpočet složený z částí (JSON pole TripMoney) v měně výletu: [text, chybějící měny]. */
    fun tripBudgetTotal(json: String, currency: String, local: String?, localRate: String?, rates: (String) -> String?, comma: Boolean): Array<String> {
        val t = Trip(name = "", tag = "", currency = currency, color = 0, localCurrency = local, localRate = localRate, budgetExtra = json)
        val p = Trips.progress(t, FinanceState(), jsRates(rates))
        return arrayOf(Money.format(p.budget ?: 0, currency, comma), p.missingBudget.joinToString())
    }
    fun parseTripRate(text: String, code: String): String? = Trips.parseRate(text, code)
    fun tripRateInput(rate: String?, code: String, comma: Boolean): String = Trips.rateInput(rate, code, comma)

    /** Štítky nového výdaje: k [tags] přidá štítky probíhajících výletů. */
    fun autoTags(timestamp: Double, tags: String): String = Trips.autoTags(m.all("trips"), timestamp.toLong(), tags)

    fun cleanTag(s: String): String = Trips.cleanTag(s)

    // ---------- import výpisu z banky (BankImport) a dluhů z CSV ----------

    /** Řádky CSV (tabulka JSON) podle nastavení → pohyby výpisu. */
    fun bankCsvRows(tableJson: String, mappingJson: String, currency: String): String =
        bankCsvRows(BankCsv.evaluate(table(tableJson), bankMapping(mappingJson), currency))

    /** Odhad sloupců výpisu podle záhlaví / obsahu. */
    fun bankCsvGuess(tableJson: String, mappingJson: String): String = BankCsv.guess(table(tableJson), bankMapping(mappingJson)).json()

    /** Připraví import CSV na účet: spárování s pohyby a plány, naučené kategorie (JSON řádků). */
    fun bankPlan(tableJson: String, mappingJson: String, fileName: String, accountUid: String, ctx: JsCalcContext): String {
        val acc = id("accounts", accountUid) ?: return "[]"
        val currency = fin.accountById[acc]?.currency ?: "CZK"
        val st = BankCsv.statement(BankCsv.evaluate(table(tableJson), bankMapping(mappingJson), currency), fileName, currency, null)
        if (st.rows.isEmpty()) return "[]"
        val days = st.rows.flatMap { listOf(it.booked, it.executed) }
        val from = days.minWith { a, b -> a.compareTo(b) }.minusDays(40)
        val to = days.maxWith { a, b -> a.compareTo(b) }.plusDays(10)
        return importRows(cz.natsu.accountant.bank.BankImport.plan(st, acc, fin, occFor(from, to, ctx)), ::uid)
    }

    /** Zůstatek účtu v aplikaci na konci dne (kontrola proti výpisu). */
    fun bankAppBalance(accountUid: String, epochDay: Int): Double =
        id("accounts", accountUid)?.let { Ledger.appBalance(fin, it, dateOfEpochDay(epochDay.toLong())).toDouble() } ?: 0.0

    /** Účet, jehož číslo účtu / IBAN odpovídá [number]. */
    fun bankFindAccount(number: String): String? = uid(cz.natsu.accountant.bank.BankImport.findAccount(fin.accounts, number)?.id)

    /**
     * Export dluhů (DebtExport): [optionsJson] = {personUid, direction (null = obě), from, to (epoch day), includeRepayments,
     * includePaid, includeSubItems, includeNotes, includeArchived, delimiter, decimalComma, columns: [{header, template}] | null}.
     * Vrací [název souboru, obsah, počet položek].
     */
    fun debtExport(optionsJson: String, format: String): Array<String> {
        val o = Json.parseToJsonElement(optionsJson).jsonObject
        fun b(k: String, d: Boolean) = o[k]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() } ?: d
        fun day(k: String) = o[k]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() }?.let(::dateOfEpochDay)
        val dir = o["direction"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.let { d -> DebtDirection.entries.firstOrNull { it.name == d } }
        val cols = (o["columns"] as? kotlinx.serialization.json.JsonArray)?.map { c ->
            val x = c.jsonObject
            DebtExport.CsvColumn((x["header"] as kotlinx.serialization.json.JsonPrimitive).content, (x["template"] as kotlinx.serialization.json.JsonPrimitive).content)
        }
        val opts = DebtExport.Options(
            personId = o["personUid"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.let { id("persons", it) },
            directions = dir?.let { setOf(it) } ?: DebtDirection.entries.toSet(), from = day("from"), to = day("to"),
            includeRepayments = b("includeRepayments", true), includePaid = b("includePaid", true), includeSubItems = b("includeSubItems", true),
            includeNotes = b("includeNotes", true), includeArchived = b("includeArchived", false),
            csvDelimiter = o["delimiter"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.firstOrNull() ?: ';',
            decimalComma = b("decimalComma", true), csvColumns = cols,
            trip = o["tripUid"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }?.let(::trip)
                ?.let { t -> t.name to TripDebts.members(t, fin).mapTo(HashSet()) { it.id } },
        )
        val sub = m.all<DebtSubItem>("debt_sub_items").groupBy { it.debtItemId }.mapValues { (_, l) -> l.sortedBy { it.sortOrder } }
        val data = DebtExport.prepare(fin.persons, fin.debtItems, sub, opts, todayDate())
        val f = DebtExport.Format.valueOf(format)
        return arrayOf(DebtExport.suggestedName(data, f), DebtExport.render(data, f), data.count.toString())
    }

    /** Pole pro šablony sloupců CSV exportu: [klíč, popis]. */
    fun debtExportFields(): Array<Array<String>> = DebtExport.CSV_FIELDS.map { arrayOf(it.first, it.second) }.toTypedArray()
    fun debtExportDefaultColumns(): String = kotlinx.serialization.json.buildJsonArray {
        DebtExport.defaultCsvColumns().forEach { c -> add(buildJsonObject { put("header", c.header); put("template", c.template) }) }
    }.toString()

    /** data.json zálohy ve formátu aplikace; [settingsJson] = sdílená nastavení {klíč: text}. */
    fun backupJson(settingsJson: String, exportedAt: Double): String {
        val settings = Json.parseToJsonElement(settingsJson).jsonObject.mapValues { (it.value as kotlinx.serialization.json.JsonPrimitive).content }
        return WebBackup.build(m, settings, exportedAt.toLong())
    }

    /** Řádky CSV dluhů osoby: kontrola a duplicity proti položkám, které osoba už má. */
    fun debtCsvRows(tableJson: String, mappingJson: String, personUid: String): String {
        val pid = id("persons", personUid)
        val existing = fin.debtItems.filter { it.personId == pid }
            .map { DebtCsvImport.key(dateOfMillis(it.timestamp), it.amount, it.currency, it.title) }.toSet()
        return debtCsvRows(DebtCsvImport.evaluate(table(tableJson), debtMapping(mappingJson), existing))
    }

    // ---------- předplatné, vývoj majetku ----------

    /**
     * Předplatné (Subscriptions.rows): částky ve výchozí měně [currency]. JSON pole
     * {uid, title, amount, monthly, yearly, yearAgo, others, perYear, shares:[{alias, monthly}]}.
     */
    fun subscriptions(ctx: JsCalcContext, currency: String): String {
        val base = ctx.toCtx()
        val today = todayDate()
        fun conv(v: Long, from: String) = if (from == currency) v else try {
            Money.toMinor(cz.natsu.accountant.calc.convert(Money.fromMinor(v, from), from, currency, base.rates), currency)
        } catch (e: Exception) { v }
        val rows = Subscriptions.rows(fin, today) { p ->
            val cur = fin.accountById[p.accountId]?.currency ?: currency
            val own = if (p.useFormula || p.followsRate) PlanAmount.formula(p, today, fin, base).first ?: p.amount else p.amount
            conv(own, cur)
        }
        return JsonArray(rows.map { r ->
            val perYear = Subscriptions.perYear(r.plan.recurrence, r.plan.interval)
            buildJsonObject {
                put("uid", uid(r.plan.id)); put("title", r.plan.title); put("amount", r.amount); put("monthly", r.monthly)
                put("yearly", r.yearly); put("yearAgo", r.yearAgo); put("others", r.othersMonthly); put("perYear", perYear)
                put("shares", JsonArray(PlanShares.parse(r.plan.shares).map { sh ->
                    buildJsonObject { put("alias", sh.alias); put("monthly", sh.of(r.amount) * perYear / 12) }
                }))
            }
        }).toString()
    }

    // ---------- hledání ----------

    /** Staví se až při prvním hledání. */
    private val searchIndex by lazy {
        GlobalSearch(fin, m.all("transaction_items"), m.all("notes"), m.all("invoices"), m.all("invoice_items"), m.all("invoice_clients"), m.all("goals"))
    }

    /** Přečtené účtenky pro hledání: JSON pole {image, shop, total, code, items}. */
    fun setSearchReceipts(json: String) = searchIndex.setReceipts(Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }.map { o ->
        fun text(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        SearchReceipt(text("image"), text("shop"), text("total"), text("code"), o["items"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content })
    })

    /**
     * Hledání napříč aplikací: JSON pole skupin {group, label, count, hits}; v každé skupině nejvýš [limit] nálezů.
     */
    fun search(query: String, limit: Int, decimalComma: Boolean): String = JsonArray(searchIndex.search(query, limit).map { r ->
        buildJsonObject {
            put("group", r.group.name); put("label", r.group.label); put("count", r.count)
            put("hits", JsonArray(r.hits.map { h ->
                buildJsonObject {
                    put("uid", if (h.image != null) h.image else uid(h.id)); put("parentUid", uid(h.parentId)); put("title", h.title); put("subtitle", h.subtitle)
                    put("snippet", h.snippet); put("sign", h.sign); put("amount", h.amount?.let { Money.format(it, h.currency, decimalComma) })
                }
            }))
        }
    }).toString()

    /** Den prvního záznamu (epoch day); -1 = nic. */
    fun netWorthFirstDay(): Int = NetWorth.firstDay(fin)?.toInt() ?: -1

    /** Vývoj majetku: JSON pole [den, účty, dluhy] (nejmenší jednotka [currency]). */
    fun netWorth(fromDay: Int, toDay: Int, currency: String, rates: (String) -> String?, withDebts: Boolean, maxPoints: Int): String =
        JsonArray(NetWorth.series(fin, fromDay.toLong(), toDay.toLong(), currency, jsRates(rates), withDebts, maxPoints = maxPoints).map {
            JsonArray(listOf(JsonPrimitive(it.day), JsonPrimitive(it.accounts), JsonPrimitive(it.debts)))
        }).toString()

    /** Poslední skončené rozpočtové období (to se uzavírá): [rok, měsíc]. */
    fun monthCloseLast(startDay: Int): Array<Int> = MonthClose.lastFinished(todayDate(), startDay).let { arrayOf(it.year, it.monthValue) }

    /**
     * Měsíční uzávěrka jako JSON: uncategorized = [{uid, suggest}], waiting = [[uid plánu, původní den]],
     * income / expense a největší výdajová kategorie (top = {uid, amount} nebo null) v [currency].
     */
    fun monthClose(year: Int, month: Int, startDay: Int, ctx: JsCalcContext, currency: String): String {
        val f = fin
        val range = Budgets.period(yearMonth(year, month), startDay)
        val totals = MonthlyReport.totals(f, range, ctx.toCtx().rates, currency)
        return buildJsonObject {
            put("uncategorized", JsonArray(MonthClose.uncategorized(f, range).map { t ->
                buildJsonObject { put("uid", uid(t.id)); put("suggest", uid(MonthClose.suggestCategory(t, f))) }
            }))
            put("waiting", JsonArray(MonthClose.waiting(occFor(range.start, range.endInclusive, ctx), range, todayDate()).map { o ->
                JsonArray(listOf(JsonPrimitive(uid(o.planned.id)), JsonPrimitive(o.original.toEpochDay())))
            }))
            put("income", totals.income); put("expense", totals.expense)
            put("top", totals.byCategory.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let { (c, v) ->
                buildJsonObject { put("uid", uid(c)); put("amount", v) }
            } ?: JsonNull)
        }.toString()
    }

    /** Neobvyklé platby: JSON pole {key, kind, title, text, txs, planUid, categoryUid}. */
    fun unusual(startDay: Int, ctx: JsCalcContext, currency: String, decimalComma: Boolean): String =
        JsonArray(Unusual.detect(fin, startDay, ctx.toCtx().rates, currency, decimalComma).map { a ->
            buildJsonObject {
                put("key", a.key); put("kind", a.kind.name); put("title", a.title); put("text", a.text)
                put("txs", JsonArray(a.txIds.map { JsonPrimitive(uid(it)) }))
                put("planUid", uid(a.plannedId)); put("categoryUid", uid(a.categoryId))
            }
        }).toString()

    /** Nová hodnota nastavení dismissedAlerts po skrytí / vrácení upozornění. */
    fun unusualDismiss(saved: String, key: String, on: Boolean): String = Unusual.setDismissed(saved, key, on)

    /** Záruky: JSON pole {name, tx, amount, until (epoch day), left, state: soon|active|expired}. */
    /** Podklad pro daně ([TaxReport]): {supplier, suppliers, periods, period, income, vat, text}; prázdné = není dodavatel. [period] -1 = aktuální. */
    fun taxReport(supplierUid: String?, year: Int, period: Int, rates: (String) -> String?, decimalComma: Boolean, taxYears: String = ""): String {
        val sup = supplierUid?.let { u -> inv.suppliers.firstOrNull { uid(it.id) == u } } ?: inv.suppliers.firstOrNull() ?: return ""
        val r = TaxReport(sup, inv.invoices, { inv.supplier(it)?.id == sup.id }, { inv.items(it) }, { inv.client(it) }, fin, jsRates(rates), decimalComma, received)
        val p = if (period < 0) r.periodOf(todayDate().toEpochDay()) else period.coerceAtMost(r.periods - 1)
        val income = r.incomeSections(year)
        val vat = r.vatSections(year, p)
        fun json(l: List<TaxReport.Section>) = JsonArray(l.map { s ->
            buildJsonObject {
                put("title", s.title); put("notes", JsonArray(s.notes.map(::JsonPrimitive)))
                put("rows", JsonArray(s.rows.map { x ->
                    buildJsonObject { put("label", x.label); put("value", x.value); put("note", x.note); put("strong", x.strong); put("invoice", uid(x.invoiceId)); put("doc", uid(x.docId)) }
                }))
            }
        })
        val f = VatReturn(sup, r, sup.taxData, year, p, TaxTools.years(taxYears).of(year))
        return buildJsonObject {
            put("supplier", uid(sup.id)); put("suppliers", JsonArray(inv.suppliers.map { s -> buildJsonObject { put("value", uid(s.id)); put("label", s.name) } }))
            if (f.needed) {
                put("fieldsTitle", f.fieldsTitle); put("fields", taxFields(f.fields()) { f[it] })
                put("files", JsonArray(listOfNotNull(taxFile(f.section(), f.problems, f.fileName, "Přiznání k DPH"),
                    taxFile(f.controlSection(), f.controlProblems - f.problems.toSet(), f.controlFileName, "Kontrolní hlášení", f.controlProblems.isEmpty()).takeIf { f.hasControl })))
            }
            put("periods", JsonArray((0 until r.periods).map { JsonPrimitive(r.periodLabel(year, it)) })); put("period", p)
            put("income", json(income)); put("vat", json(vat))
            put("text", TaxReport.text("Podklad pro daně – ${sup.name}", income + vat.map { it.copy(title = "${it.title} (${r.periodLabel(year, p)})") }))
        }.toString()
    }

    /** Pole formuláře pro TaxFields.svelte. */
    private fun taxFields(l: List<TaxReturn.Field>, value: (String) -> String) = JsonArray(l.map { f ->
        buildJsonObject {
            put("key", f.key); put("label", f.label); put("type", f.type.name); put("hint", f.hint); put("value", value(f.key))
            put("options", JsonArray(f.options.map { (v, l) -> JsonArray(listOf(JsonPrimitive(v), JsonPrimitive(l))) }))
        }
    })
    /** Výpočet a tlačítko se souborem pro TaxFile.svelte. */
    private fun taxFile(s: TaxReport.Section, problems: List<String>, file: String, button: String, ready: Boolean = problems.isEmpty()) = buildJsonObject {
        put("title", s.title); put("notes", JsonArray(s.notes.map(::JsonPrimitive))); put("problems", JsonArray(problems.map(::JsonPrimitive))); put("file", file); put("button", button); put("ready", ready)
        put("rows", JsonArray(s.rows.map { x -> buildJsonObject { put("label", x.label); put("value", x.value); put("note", x.note); put("strong", x.strong) } }))
    }

    /** Přiznání k DPH nebo [control] = kontrolní hlášení za období; [today] = epoch day. */
    fun vatFile(supplierUid: String, year: Int, period: Int, control: Boolean, today: Int, rates: (String) -> String?, decimalComma: Boolean, taxYears: String = ""): String {
        val sup = inv.suppliers.first { uid(it.id) == supplierUid }
        val r = TaxReport(sup, inv.invoices, { inv.supplier(it)?.id == sup.id }, { inv.items(it) }, { inv.client(it) }, fin, jsRates(rates), decimalComma, received)
        return VatReturn(sup, r, sup.taxData, year, period, TaxTools.years(taxYears).of(year)).let { if (control) it.controlXml(today.toLong()) else it.xml(today.toLong()) }
    }

    private fun taxReturn(supplierUid: String?, year: Int, rates: (String) -> String?, decimalComma: Boolean, taxYears: String): TaxReturn? {
        val sup = supplierUid?.let { u -> inv.suppliers.firstOrNull { uid(it.id) == u } } ?: inv.suppliers.firstOrNull() ?: return null
        val r = TaxReport(sup, inv.invoices, { inv.supplier(it)?.id == sup.id }, { inv.items(it) }, { inv.client(it) }, fin, jsRates(rates), decimalComma, received)
        val y = TaxTools.years(taxYears).let { l -> if (year in l.years) year else l.current(todayDate().year) }
        return TaxReturn(sup, r.income(y), sup.taxData, y, TaxTools.years(taxYears).of(y))
    }

    /** Přiznání a přehledy pojistného ([TaxReturn]): {supplier, suppliers, year, years, form, sections: [taxFile]}; prázdné = není dodavatel. [year] 0 = výchozí, [taxYears] = pravidla ze serveru. */
    fun taxReturnForm(supplierUid: String?, year: Int, rates: (String) -> String?, decimalComma: Boolean, taxYears: String): String {
        val t = taxReturn(supplierUid, year, rates, decimalComma, taxYears) ?: return ""
        return buildJsonObject {
            put("supplier", uid(t.supplier.id)); put("year", t.year); put("years", JsonArray(TaxTools.years(taxYears).years.map { JsonPrimitive(it) }))
            put("suppliers", JsonArray(inv.suppliers.map { s -> buildJsonObject { put("value", uid(s.id)); put("label", s.name) } }))
            put("form", JsonArray(t.form().map { g ->
                buildJsonObject {
                    put("title", g.title); put("note", g.note)
                    put("fields", taxFields(g.fields) { t[it] })
                }
            }))
            put("sections", JsonArray(listOf(taxFile(t.taxSection(), t.taxProblems, t.taxFileName, "Soubor pro finanční úřad"),
                taxFile(t.socialSection(), t.socialProblems, t.socialFileName, "Soubor pro ČSSZ"), taxFile(t.healthSection(), t.healthProblems, t.healthFileName, "Podklad pro zdravotní pojišťovnu")) +
                t.extraFiles.map { taxFile(t.extraSection(it), t.extraProblems(it), t.extraName(it), it.label) }))
        }.toString()
    }

    /** Obsah souboru podle pořadí v sections: 0 = finanční úřad, 1 = ČSSZ, 2 = podklad pro zdravotní pojišťovnu, další = soubory navíc; [today] RRRR-MM-DD. */
    fun taxReturnFile(supplierUid: String?, year: Int, which: Int, today: String, rates: (String) -> String?, decimalComma: Boolean, taxYears: String): String =
        taxReturn(supplierUid, year, rates, decimalComma, taxYears)!!.let { when (which) { 0 -> it.taxXml(); 1 -> it.socialXml(today); 2 -> it.healthText(); else -> it.extraText(it.extraFiles[which - 3], today) } }

    /** Náhled pravidel [year] na vlastních údajích dodavatele ([TaxTools.preview] je ukázka). */
    fun taxYearPreview(supplierUid: String?, year: Int, data: String, rates: (String) -> String?, decimalComma: Boolean): String {
        val sup = supplierUid?.let { u -> inv.suppliers.firstOrNull { uid(it.id) == u } } ?: inv.suppliers.firstOrNull() ?: return ""
        val r = TaxReport(sup, inv.invoices, { inv.supplier(it)?.id == sup.id }, { inv.items(it) }, { inv.client(it) }, fin, jsRates(rates), decimalComma, received)
        val rules = TaxTools.year(year, data); val today = todayDate().toEpochDay()
        return TaxTools.json(TaxPreview(rules, TaxReturn(sup, r.income(year), sup.taxData, year, rules), VatReturn(sup, r, sup.taxData, year, r.periodOf(today), rules), today))
    }

    /** Termíny podání ([TaxDeadlines]) {supplier, year, hidden, items: [{id, label, date, left, late, progress, done}]}; [year] 0 = karta na přehledu, prázdné = nic neukazovat. */
    fun taxDeadlines(supplierUid: String?, year: Int, today: Int, taxYears: String): String {
        val sup = supplierUid?.let { u -> inv.suppliers.firstOrNull { uid(it.id) == u } } ?: inv.suppliers.firstOrNull() ?: return ""
        val years = TaxTools.years(taxYears)
        val t = (if (year == 0) TaxDeadlines.current(sup.taxData, years, today.toLong()) else TaxDeadlines(sup.taxData, year, years.of(year), today.toLong())) ?: return ""
        return buildJsonObject {
            put("supplier", uid(sup.id)); put("year", t.year); put("hidden", t.hidden)
            put("items", JsonArray(t.items.map { i -> buildJsonObject {
                put("id", i.id); put("label", i.label); put("date", i.dateText); put("left", i.leftText); put("late", i.left < 0 && !i.done); put("progress", i.progress); put("done", i.done)
            } }))
        }.toString()
    }

    /** Nová hodnota taxData po změně jednoho pole formuláře. */
    fun taxReturnSet(data: String, key: String, value: String, year: Int): String = TaxReturn.set(data, year, key, value)

    // ---------- přijaté doklady ----------

    private val received: List<ReceivedDoc> get() = m.all("received_docs")

    fun receivedKinds(): String = JsonArray(ReceivedDocs.KINDS.map { (v, l) -> JsonArray(listOf(JsonPrimitive(v), JsonPrimitive(l))) }).toString()
    /** Volby pro vatCode podle druhu; prázdné = nevyplňuje se. */
    fun receivedCodes(kind: Int): String = JsonArray(ReceivedDocs.codes(kind).map { (v, l) -> JsonArray(listOf(JsonPrimitive(v), JsonPrimitive(l))) }).toString()
    /** Částka z textu v haléřích; null = nesmysl. */
    fun receivedAmount(s: String): Double? = ReceivedDocs.parse(s)?.toDouble()
    fun receivedInput(minor: Double): String = ReceivedDocs.input(minor.toLong())
    fun receivedVat(base: Double, rate: Int): Double = ReceivedDocs.vatOf(base.toLong(), rate).toDouble()

    /** Seznam od nejnovějších: [{uid, supplier, partner, number, taxDate, paid, total, totalText}]. */
    fun receivedList(decimalComma: Boolean): String = JsonArray(received.sortedWith(compareByDescending<ReceivedDoc> { it.taxDate }.thenByDescending { it.createdAt }).map { d ->
        buildJsonObject {
            put("uid", uid(d.id)); put("supplier", uid(d.supplierId)); put("partner", d.partner); put("number", d.number); put("taxDate", d.taxDate.toInt())
            put("paid", ReceivedDocs.paidDay(d, fin)?.toInt()); put("total", d.total.toDouble()); put("totalText", Money.format(d.total, "CZK", decimalComma))
        }
    }).toString()

    /** Kontrola rozepsaného dokladu ([fields] jako záznam bez odkazů) a možné platby: {errors, warnings, total, payments: [{uid, day, label}]}. */
    fun receivedCheck(fields: String, uid: String?, payer: Boolean, decimalComma: Boolean): String {
        val f = JsonObject((Json.parseToJsonElement(fields) as JsonObject) - setOf("id", "supplierId", "transactionId"))
        val d = Json { ignoreUnknownKeys = true }.decodeFromJsonElement(ReceivedDoc.serializer(), f).copy(id = uid?.let { m.idOf("received_docs", it) } ?: -1L)
        val c = ReceivedDocs.check(d, payer, received)
        return buildJsonObject {
            put("errors", JsonArray(c.errors.map(::JsonPrimitive))); put("warnings", JsonArray(c.warnings.map(::JsonPrimitive)))
            put("total", Money.format(d.total, "CZK", decimalComma))
            put("payments", JsonArray(ReceivedDocs.payments(d, fin, received).take(10).map(::payment)))
        }.toString()
    }
    private fun payment(t: Transaction) = buildJsonObject {
        val day = ReceivedDocs.payDay(t); val x = dateOfEpochDay(day)
        put("uid", uid(t.id)); put("day", day.toInt()); put("label", "${x.dayOfMonth}. ${x.monthValue}. ${x.year} · ${t.title}")
    }
    /** Popis spárované platby; null = pohyb už není. */
    fun receivedPayment(txUid: String): String? = fin.transactions.firstOrNull { uid(it.id) == txUid }?.let { payment(it).toString() }

    private fun receivedImport(filesJson: String): Pair<List<ReceivedDocs.Import>, List<String>> {
        val files = (Json.parseToJsonElement(filesJson) as JsonArray).map { f -> (f as JsonArray).let { it[0].jsonPrimitive.content to it[1].jsonPrimitive.content } }
        val p = InvoiceImport.parse(files)
        return ReceivedDocs.import(p.docs, inv.suppliers, received, fin) to p.errors
    }
    fun receivedImportPlan(filesJson: String, decimalComma: Boolean): String = receivedImport(filesJson).let { (rows, errors) ->
        buildJsonObject {
            put("errors", JsonArray(errors.map(::JsonPrimitive)))
            put("rows", JsonArray(rows.map { r ->
                buildJsonObject {
                    put("partner", r.doc.partner); put("number", r.doc.number); put("taxDate", r.doc.taxDate.toInt()); put("total", Money.format(r.doc.total, "CZK", decimalComma))
                    put("notes", JsonArray(r.notes.map(::JsonPrimitive))); put("skip", r.skip)
                }
            }))
        }.toString()
    }
    /** Pole záznamů received_docs pro vybrané řádky náhledu. */
    fun receivedImportBuild(filesJson: String, selected: Array<Int>): String =
        JsonArray(receivedImport(filesJson).first.filterIndexed { i, r -> i in selected && r.skip == null }.map { m.encode("received_docs", it.doc) }).toString()

    /** Možnosti výdajů u daně z příjmů: [[hodnota, popis]]. */
    fun taxExpenseOptions(): String = JsonArray(TaxExpenses.OPTIONS.map { (v, l) -> JsonArray(listOf(JsonPrimitive(v), JsonPrimitive(l))) }).toString()

    fun warranties(): String = todayDate().let { today ->
        JsonArray(Warranties.list(m.all("transaction_items"), fin.transactions, today).map { w ->
            buildJsonObject {
                put("name", w.item.name); put("tx", uid(w.tx.id)); put("amount", w.item.amount)
                put("until", w.until.toEpochDay()); put("left", Warranties.left(w, today))
                put("state", if (w.soon) "soon" else if (w.active) "active" else "expired")
            }
        }).toString()
    }

    fun warrantyUntil(timestamp: Double, months: Int): Int = Warranties.until(timestamp.toLong(), months).toEpochDay().toInt()

    fun warrantyLength(months: Int): String = Warranties.length(months)

    /** Komu patřil poslední příjem se stejným názvem (uid osoby). */
    fun guessPayer(title: String, accountUid: String): String? =
        uid(Repayments.guessPayer(title, id("accounts", accountUid) ?: -1, fin.transactions)?.takeIf { fin.personById[it] != null })

    /** Splátky z příjmů k dluhům osoby: JSON pole [uid splátky, uid dluhu]. */
    fun repaymentPairs(personUid: String): String {
        val pid = id("persons", personUid) ?: return "[]"
        return JsonArray(Repayments.match(fin.debtItems.filter { it.personId == pid }).map { (r, d) ->
            JsonArray(listOf(JsonPrimitive(uid(r.id)), JsonPrimitive(uid(d.id))))
        }).toString()
    }

    /** Výraz části položky počítané z ceny („/ 5“, „50 %“, „cena / 2“). */
    fun partExpr(part: String, price: String): String = Repayments.partExpr(part, price)

}

@JsExport
class JsOcc(
    val planUid: String, val original: Int, val date: Int, val windowEnd: Int, val amount: Double?, val amountError: String?,
    val skipped: Boolean, val confirmedTxUid: String?, val status: String, val statusLabel: String,
    val exceptionUid: String?, val movedTo: Int?, val exceptionAmount: Double?,
)

@JsExport
class JsBudget(val categoryUid: String, val currency: String, val limit: Double, val spent: Double, val projected: Double)

@JsExport
class JsGoal(
    val goalUid: String, val current: Double, val remaining: Double, val ratio: Double, val perMonthNeeded: Double?,
    val pacePerMonth: Double?, val etaDay: Int?, val state: String, val stateLabel: String,
)

@JsExport
class JsPlanAmount(val amount: Double?, val error: String?)

@JsExport
class JsDay(val day: Int, val total: Double?, val ratio: Double?, val accountUids: Array<String>, val balances: Array<Double>)

@JsExport
class JsEvent(val day: Int, val planUid: String, val title: String, val sign: Int, val amount: Double, val currency: String)

@JsExport
class JsForecast(val days: Array<Int>, val values: Array<Double>, val lowDay: Int?, val lowValue: Double?, val events: Array<JsEvent>, val dailySpending: Double,
                 val added: Array<JsEvent>)

/** Změna scénáře výhledu; [kind] = EXPENSE / INCOME / DROP, [recurrence] = NONE / WEEKLY / MONTHLY / YEARLY. */
@JsExport
class JsScenario(val kind: String, val title: String, val amount: Double, val from: Int, val until: Int?, val recurrence: String, val planUid: String?) {
    internal fun toChange(planId: Long?) = ScenarioChange(ScenarioKind.valueOf(kind), from.toLong(), title, amount.toLong(), Recurrence.valueOf(recurrence), until?.toLong(), planId)

    fun period(): String = toChange(null).period()
}

@JsExport
class JsRefOption(val token: String, val label: String, val group: String)

@JsExport
class JsFlowNode(val id: String, val label: String, val color: Int, val column: Int, val value: Double, val x: Double, val y: Double, val w: Double, val h: Double)

@JsExport
class JsFlowLink(val from: String, val to: String, val value: Double, val color: Int, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val w: Double)

@JsExport
class JsFlow(val nodes: Array<JsFlowNode>, val links: Array<JsFlowLink>, val columns: Int, val income: Double, val expense: Double, val labelW: Double)

@JsExport
class JsPricePoint(val txUid: String, val name: String, val day: Int, val shop: String, val price: Double, val currency: String, val unit: String?,
                   val quantity: Double?, val itemUnit: String?, val lineAmount: Double)

@JsExport
class JsProduct(val key: String, val name: String, val count: Int, val last: JsPricePoint, val min: Double, val max: Double, val shops: Array<String>)

@JsExport
class JsShopPrice(val shop: String, val last: JsPricePoint, val min: Double, val avg: Double, val count: Int)

@JsExport
class JsRecurring(val key: String, val title: String, val kind: String, val accountUid: String, val categoryUid: String?, val recurrence: String,
                  val interval: Int, val amount: Double, val amountVaries: Boolean, val count: Int, val lastDay: Int, val nextDay: Int,
                  val periodLabel: String, val txUids: Array<String>)
