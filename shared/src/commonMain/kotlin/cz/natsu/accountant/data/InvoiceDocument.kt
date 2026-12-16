package cz.natsu.accountant.data

import cz.natsu.accountant.num.*

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.dateOfEpochDay
import cz.natsu.accountant.time.dayOfMonth
import cz.natsu.accountant.time.monthValue
import cz.natsu.accountant.time.year

/** Data faktury pro šablonu (Mustache) a vykreslení HTML. Stejné v aplikaci i na webu. */
object InvoiceDocument {
    class Input(
        val invoice: Invoice,
        val items: List<InvoiceItem>,
        val supplier: InvoiceParty?,
        val client: InvoiceParty?,
        val payment: PaymentAccounts.Info?,
        /** Obrázek QR platby jako data URI, nebo prázdné. */
        val qrImage: String = "",
        val accentColor: String = InvoiceTemplates.DEFAULT_COLOR,
        /** Logo jako data URI, nebo prázdné. */
        val logo: String = "",
        val footer: String = "",
        val decimalComma: Boolean = true,
        val today: Long = invoice.issueDate,
    )

    fun day(d: Long): String = dateOfEpochDay(d).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }

    fun quantity(q: Double, decimalComma: Boolean = true): String {
        val s = if (q == kotlin.math.floor(q) && kotlin.math.abs(q) < 1e15) q.toLong().toString()
        else ((kotlin.math.round(q * 1000) / 1000.0).toString())
        return if (decimalComma) s.replace('.', ',') else s
    }

    fun title(inv: Invoice, vatPayer: Boolean): String = when (inv.kind) {
        InvoiceKind.INVOICE -> if (vatPayer && inv.vatMode != VatMode.NONE) "Faktura – daňový doklad" else "Faktura"
        InvoiceKind.PROFORMA -> "Zálohová faktura"
        InvoiceKind.CREDIT_NOTE -> if (vatPayer && inv.vatMode != VatMode.NONE) "Opravný daňový doklad" else "Dobropis"
    }

    private fun party(p: InvoiceParty?): Map<String, Any?>? = p?.let {
        mapOf(
            "name" to it.name, "street" to it.street,
            "city" to listOf(it.zip, it.city).filter(String::isNotBlank).joinToString(" "),
            "country" to it.country.takeIf { c -> c.isNotBlank() && c != "CZ" }.orEmpty(),
            "ico" to it.ico, "dic" to it.dic, "email" to it.email, "phone" to it.phone, "web" to it.web,
            "registryNote" to it.registryNote, "vatPayer" to it.vatPayer,
        )
    }

    fun view(i: Input): Map<String, Any?> {
        val inv = i.invoice
        val cur = inv.currency
        fun m(v: Long) = Money.format(v, cur, i.decimalComma)
        val vatPayer = i.supplier?.vatPayer == true
        val showVat = vatPayer && inv.vatMode != VatMode.NONE
        val t = InvoiceMath.totals(i.items, inv.vatMode)
        val state = InvoiceFlow.state(inv, i.today)
        return mapOf(
            "title" to title(inv, vatPayer),
            "number" to inv.number.ifBlank { "koncept" },
            "draft" to (inv.status == InvoiceStatus.DRAFT),
            "kind" to inv.kind.name.lowercase(),
            "color" to (i.accentColor.takeIf { InvoiceTemplates.isColor(it) } ?: InvoiceTemplates.DEFAULT_COLOR),
            "logo" to i.logo,
            "issueDate" to day(inv.issueDate),
            "taxDate" to if (showVat) day(inv.taxDate) else "",
            "dueDate" to day(inv.dueDate),
            "currency" to cur,
            "paymentMethod" to inv.paymentMethod.label,
            "transfer" to (inv.paymentMethod == PaymentMethod.TRANSFER),
            "variableSymbol" to inv.variableSymbol,
            "orderNumber" to inv.orderNumber,
            "introText" to inv.introText,
            "note" to inv.note,
            "footer" to i.footer,
            "supplier" to party(i.supplier),
            "client" to party(i.client),
            "bank" to i.payment?.let { mapOf("accountNumber" to it.accountNumber, "iban" to it.iban.replace(" ", "").chunked(4).joinToString(" "), "swift" to it.swift) },
            "vatPayer" to vatPayer,
            "showVat" to showVat,
            "pricesWithVat" to (inv.vatMode == VatMode.WITH_VAT),
            "items" to t.lines.map { l ->
                mapOf(
                    "name" to l.item.name, "quantity" to quantity(l.item.quantity, i.decimalComma), "unit" to l.item.unit,
                    "unitPrice" to m(l.item.unitPrice), "vatRate" to "${l.item.vatRate} %",
                    "base" to m(l.base), "vat" to m(l.vat), "total" to m(l.total),
                )
            },
            "vatRows" to if (showVat) t.vatRows.map { r ->
                mapOf("rate" to "${r.rate} %", "base" to m(r.base), "vat" to m(r.vat), "total" to m(r.total))
            } else emptyList<Any>(),
            "base" to m(t.base), "vat" to m(t.vat), "total" to m(t.total),
            "qr" to i.qrImage,
            "paid" to (state == InvoiceState.PAID),
            "paidDate" to inv.paidDate?.let(::day).orEmpty(),
            "cancelled" to (state == InvoiceState.CANCELLED),
            "overdue" to (state == InvoiceState.OVERDUE),
            "nonPayerNote" to if (vatPayer) "" else "Nejsem plátce DPH.",
            "exchange" to if (InvoiceFx.applies(inv)) {
                fun k(v: Long) = Money.format(InvoiceFx.czk(v, inv), "CZK", i.decimalComma)
                mapOf(
                    "rate" to InvoiceFx.rateText(inv.exchangeRate!!, i.decimalComma), "date" to day(inv.taxDate), "currency" to cur,
                    "total" to k(t.total), "vat" to if (showVat) k(t.vat) else "",
                    "vatRows" to if (showVat) t.vatRows.map { r -> mapOf("rate" to "${r.rate} %", "base" to k(r.base), "vat" to k(r.vat)) } else emptyList(),
                )
            } else null,
        )
    }

    fun html(template: String, input: Input): String = Mustache.render(template, view(input))
}

object InvoiceTemplates {
    const val DEFAULT_COLOR = "#1E6FD9"
    const val CUSTOM = "custom"

    /** Barvy na výběr v nastavení. */
    val COLORS = listOf("#1E6FD9", "#0F766E", "#15803D", "#B45309", "#B91C1C", "#7C3AED", "#DB2777", "#374151")

    fun isColor(s: String) = Regex("^#[0-9a-fA-F]{6}$").matches(s)

    class Builtin(val id: String, val name: String, val html: String)

    /** Nápověda k proměnným, přidá se na začátek stažené šablony. */
    const val HELP = """<!--
  Šablona faktury pro Accountant (Mustache).
  {{x}} vloží text, {{#x}}…{{/x}} zobrazí blok, když x existuje (u seznamu ho opakuje), {{^x}}…{{/x}} když neexistuje.

  title, number, draft, kind (invoice/proforma/credit_note), color, logo (obrázek, použij {{{logo}}} v src)
  issueDate, taxDate (jen plátce DPH), dueDate, currency, paymentMethod, transfer, variableSymbol, orderNumber
  introText, note, footer, nonPayerNote, paid, paidDate, cancelled, overdue
  supplier / client: name, street, city, country, ico, dic, email, phone, web, registryNote
  bank: accountNumber, iban, swift      qr (obrázek QR platby, použij {{{qr}}} v src)
  items: name, quantity, unit, unitPrice, vatRate, base, vat, total
  vatPayer, showVat, pricesWithVat, vatRows: rate, base, vat, total
  base, vat, total (součty)
  exchange (jen cizí měna s kurzem): rate, date, currency, total, vat, vatRows: rate, base, vat (vše v Kč)
-->
"""

    private const val CLASSIC = """<!DOCTYPE html>
<html lang="cs"><head><meta charset="utf-8"><title>{{title}} {{number}}</title>
<style>
@page { size: A4; margin: 14mm 14mm 16mm; }
* { box-sizing: border-box; }
body { font-family: "Helvetica Neue", Arial, sans-serif; font-size: 9.5pt; color: #222; margin: 0; line-height: 1.35; }
.head { display: flex; justify-content: space-between; align-items: flex-end; border-bottom: 3px solid {{color}}; padding-bottom: 10px; }
.head h1 { font-size: 19pt; margin: 0; color: {{color}}; font-weight: 600; }
.head .no { font-size: 12pt; margin-top: 2px; }
.logo { max-height: 56px; max-width: 200px; }
.parties { display: flex; gap: 28px; margin: 18px 0 14px; }
.party { flex: 1; }
.label { font-size: 7.5pt; text-transform: uppercase; letter-spacing: .08em; color: #888; margin: 0 0 3px; }
.party .name { font-weight: bold; font-size: 11pt; margin-bottom: 2px; }
.small { font-size: 8.5pt; color: #555; }
.meta { display: flex; gap: 12px; background: #f4f5f7; padding: 9px 12px; border-radius: 4px; }
.meta div { flex: 1; }
.meta b { display: block; font-size: 10pt; }
table { width: 100%; border-collapse: collapse; }
.items { margin-top: 16px; }
.items th { text-align: left; font-size: 7.5pt; text-transform: uppercase; color: #888; font-weight: normal; border-bottom: 1px solid #ccc; padding: 5px 4px; }
.items td { padding: 6px 4px; border-bottom: 1px solid #eee; vertical-align: top; }
.r { text-align: right !important; white-space: nowrap; }
.bottom { display: flex; justify-content: space-between; gap: 24px; margin-top: 16px; align-items: flex-start; }
.pay { flex: 1; }
.pay td { padding: 2px 8px 2px 0; }
.qr { text-align: center; }
.qr img { width: 30mm; height: 30mm; display: block; }
.sums { min-width: 70mm; }
.sums td { padding: 3px 4px; }
.total { background: {{color}}; color: #fff; padding: 9px 12px; border-radius: 4px; font-size: 13pt; font-weight: bold; display: flex; justify-content: space-between; gap: 16px; margin-top: 6px; }
.vat th { font-size: 7.5pt; color: #888; font-weight: normal; text-align: right; padding: 2px 4px; }
.vat th:first-child { text-align: left; }
.vat td { padding: 2px 4px; text-align: right; }
.vat td:first-child { text-align: left; }
.badge { display: inline-block; padding: 2px 8px; border-radius: 10px; font-size: 8pt; font-weight: bold; color: #fff; }
.text { margin-top: 12px; white-space: pre-line; }
.foot { margin-top: 26px; font-size: 8pt; color: #666; border-top: 1px solid #eee; padding-top: 8px; white-space: pre-line; }
</style></head><body>
<div class="head">
  <div>
    <h1>{{title}}</h1>
    <div class="no">č. <b>{{number}}</b>
      {{#paid}}<span class="badge" style="background:#15803D">Uhrazeno {{paidDate}}</span>{{/paid}}
      {{#cancelled}}<span class="badge" style="background:#6b7280">Stornováno</span>{{/cancelled}}
      {{#draft}}<span class="badge" style="background:#B45309">Koncept</span>{{/draft}}
    </div>
  </div>
  {{#logo}}<img class="logo" src="{{{logo}}}" alt="">{{/logo}}
</div>

<div class="parties">
  {{#supplier}}<div class="party">
    <p class="label">Dodavatel</p>
    <div class="name">{{name}}</div>
    {{#street}}<div>{{street}}</div>{{/street}}{{#city}}<div>{{city}}</div>{{/city}}{{#country}}<div>{{country}}</div>{{/country}}
    <div style="margin-top:4px">{{#ico}}IČ: {{ico}}{{/ico}}{{#dic}} &nbsp; DIČ: {{dic}}{{/dic}}</div>
    {{#registryNote}}<div class="small">{{registryNote}}</div>{{/registryNote}}
    <div class="small">{{#email}}{{email}} {{/email}}{{#phone}} · {{phone}}{{/phone}}{{#web}} · {{web}}{{/web}}</div>
  </div>{{/supplier}}
  {{#client}}<div class="party">
    <p class="label">Odběratel</p>
    <div class="name">{{name}}</div>
    {{#street}}<div>{{street}}</div>{{/street}}{{#city}}<div>{{city}}</div>{{/city}}{{#country}}<div>{{country}}</div>{{/country}}
    <div style="margin-top:4px">{{#ico}}IČ: {{ico}}{{/ico}}{{#dic}} &nbsp; DIČ: {{dic}}{{/dic}}</div>
  </div>{{/client}}
</div>

<div class="meta">
  <div><span class="label">Datum vystavení</span><b>{{issueDate}}</b></div>
  {{#taxDate}}<div><span class="label">Datum zdan. plnění</span><b>{{taxDate}}</b></div>{{/taxDate}}
  <div><span class="label">Datum splatnosti</span><b>{{dueDate}}</b></div>
  <div><span class="label">Způsob úhrady</span><b>{{paymentMethod}}</b></div>
  {{#orderNumber}}<div><span class="label">Objednávka</span><b>{{orderNumber}}</b></div>{{/orderNumber}}
</div>

{{#introText}}<div class="text">{{introText}}</div>{{/introText}}

<table class="items">
  <tr><th>Položka</th><th class="r">Množství</th><th class="r">Cena za j.</th>
    {{#showVat}}<th class="r">DPH</th><th class="r">Bez DPH</th><th class="r">S DPH</th>{{/showVat}}
    {{^showVat}}<th class="r">Celkem</th>{{/showVat}}</tr>
  {{#items}}<tr><td>{{name}}</td><td class="r">{{quantity}} {{unit}}</td><td class="r">{{unitPrice}}</td>
    {{#showVat}}<td class="r">{{vatRate}}</td><td class="r">{{base}}</td>{{/showVat}}<td class="r">{{total}}</td></tr>{{/items}}
</table>

<div class="bottom">
  <div class="pay">
    {{#transfer}}{{#bank}}<p class="label">Platební údaje</p>
    <table>
      <tr><td>Číslo účtu</td><td><b>{{accountNumber}}</b></td></tr>
      {{#iban}}<tr><td>IBAN</td><td>{{iban}}</td></tr>{{/iban}}
      {{#swift}}<tr><td>SWIFT</td><td>{{swift}}</td></tr>{{/swift}}
      {{#variableSymbol}}<tr><td>Var. symbol</td><td><b>{{variableSymbol}}</b></td></tr>{{/variableSymbol}}
    </table>{{/bank}}{{/transfer}}
    {{#qr}}<div class="qr" style="display:inline-block;margin-top:10px"><img src="{{{qr}}}" alt="QR platba"><div class="small">QR Platba</div></div>{{/qr}}
  </div>
  <div class="sums">
    {{#showVat}}<table class="vat">
      <tr><th>Sazba</th><th>Základ</th><th>DPH</th><th>Celkem</th></tr>
      {{#vatRows}}<tr><td>{{rate}}</td><td>{{base}}</td><td>{{vat}}</td><td>{{total}}</td></tr>{{/vatRows}}
    </table>
    <table><tr><td>Celkem bez DPH</td><td class="r">{{base}}</td></tr><tr><td>DPH</td><td class="r">{{vat}}</td></tr></table>{{/showVat}}
    <div class="total"><span>Celkem k úhradě</span><span>{{total}}</span></div>
    {{#nonPayerNote}}<div class="small" style="text-align:right;margin-top:4px">{{nonPayerNote}}</div>{{/nonPayerNote}}
    {{#exchange}}<div class="small" style="text-align:right;margin-top:4px">Kurz ČNB k {{date}}: 1 {{currency}} = {{rate}} CZK · celkem {{total}}
      {{#vat}}<br>{{#vatRows}}Základ {{rate}}: {{base}}, DPH {{vat}} · {{/vatRows}}DPH celkem {{vat}}{{/vat}}</div>{{/exchange}}
  </div>
</div>

{{#note}}<div class="text">{{note}}</div>{{/note}}
{{#footer}}<div class="foot">{{footer}}</div>{{/footer}}
</body></html>
"""

    private const val MODERN = """<!DOCTYPE html>
<html lang="cs"><head><meta charset="utf-8"><title>{{title}} {{number}}</title>
<style>
@page { size: A4; margin: 12mm 12mm 14mm; }
* { box-sizing: border-box; }
body { font-family: "Segoe UI", Roboto, Arial, sans-serif; font-size: 9.5pt; color: #1f2937; margin: 0; line-height: 1.4; }
.band { background: {{color}}; color: #fff; padding: 8mm 8mm 7mm; border-radius: 8px; display: flex; justify-content: space-between; align-items: flex-start; }
.band h1 { margin: 0; font-size: 24pt; font-weight: 300; letter-spacing: .02em; }
.band .no { font-size: 13pt; font-weight: 600; opacity: .95; }
.band .logo { max-height: 60px; max-width: 190px; background: #fff; padding: 6px; border-radius: 6px; }
.wrap { padding: 6mm 2mm 0; }
.grid { display: flex; gap: 20px; }
.grid > div { flex: 1; }
.label { font-size: 7.5pt; text-transform: uppercase; letter-spacing: .1em; color: {{color}}; font-weight: 600; margin: 0 0 4px; }
.name { font-size: 12pt; font-weight: 600; }
.muted { color: #6b7280; font-size: 8.5pt; }
.dates { display: flex; gap: 0; margin: 16px 0; border: 1px solid #e5e7eb; border-radius: 8px; overflow: hidden; }
.dates div { flex: 1; padding: 8px 12px; border-right: 1px solid #e5e7eb; }
.dates div:last-child { border-right: 0; }
.dates b { display: block; font-size: 10.5pt; }
table { width: 100%; border-collapse: collapse; }
.items th { font-size: 7.5pt; text-transform: uppercase; letter-spacing: .08em; color: #6b7280; text-align: left; padding: 6px; background: #f9fafb; }
.items td { padding: 8px 6px; border-bottom: 1px solid #f0f0f0; vertical-align: top; }
.r { text-align: right !important; white-space: nowrap; }
.end { display: flex; gap: 24px; margin-top: 18px; align-items: flex-start; }
.end .pay { flex: 1; display: flex; gap: 14px; align-items: flex-start; }
.qr img { width: 32mm; height: 32mm; display: block; border: 1px solid #e5e7eb; border-radius: 6px; padding: 2mm; }
.pay td { padding: 2px 10px 2px 0; }
.sums { min-width: 72mm; }
.sums td { padding: 3px 0; }
.big { border-top: 2px solid {{color}}; margin-top: 6px; padding-top: 8px; display: flex; justify-content: space-between; align-items: baseline; }
.big span:last-child { font-size: 17pt; font-weight: 700; color: {{color}}; }
.state { display: inline-block; margin-top: 6px; padding: 2px 10px; border-radius: 12px; background: rgba(255,255,255,.22); font-size: 8.5pt; font-weight: 600; }
.text { margin-top: 12px; white-space: pre-line; }
.foot { margin-top: 24px; color: #6b7280; font-size: 8pt; white-space: pre-line; }
</style></head><body>
<div class="band">
  <div>
    <h1>{{title}}</h1>
    <div class="no">{{number}}</div>
    {{#paid}}<div class="state">Uhrazeno {{paidDate}}</div>{{/paid}}{{#cancelled}}<div class="state">Stornováno</div>{{/cancelled}}{{#draft}}<div class="state">Koncept</div>{{/draft}}
  </div>
  {{#logo}}<img class="logo" src="{{{logo}}}" alt="">{{/logo}}
</div>
<div class="wrap">
  <div class="grid">
    {{#supplier}}<div><p class="label">Od</p><div class="name">{{name}}</div>
      <div>{{street}}</div><div>{{city}}</div>{{#country}}<div>{{country}}</div>{{/country}}
      <div>{{#ico}}IČ {{ico}}{{/ico}}{{#dic}} · DIČ {{dic}}{{/dic}}</div>
      {{#registryNote}}<div class="muted">{{registryNote}}</div>{{/registryNote}}
      <div class="muted">{{email}}{{#phone}} · {{phone}}{{/phone}}{{#web}} · {{web}}{{/web}}</div></div>{{/supplier}}
    {{#client}}<div><p class="label">Pro</p><div class="name">{{name}}</div>
      <div>{{street}}</div><div>{{city}}</div>{{#country}}<div>{{country}}</div>{{/country}}
      <div>{{#ico}}IČ {{ico}}{{/ico}}{{#dic}} · DIČ {{dic}}{{/dic}}</div></div>{{/client}}
  </div>

  <div class="dates">
    <div><span class="muted">Vystaveno</span><b>{{issueDate}}</b></div>
    {{#taxDate}}<div><span class="muted">DUZP</span><b>{{taxDate}}</b></div>{{/taxDate}}
    <div><span class="muted">Splatnost</span><b>{{dueDate}}</b></div>
    <div><span class="muted">Úhrada</span><b>{{paymentMethod}}</b></div>
    {{#variableSymbol}}<div><span class="muted">Var. symbol</span><b>{{variableSymbol}}</b></div>{{/variableSymbol}}
    {{#orderNumber}}<div><span class="muted">Objednávka</span><b>{{orderNumber}}</b></div>{{/orderNumber}}
  </div>

  {{#introText}}<div class="text">{{introText}}</div>{{/introText}}

  <table class="items">
    <tr><th>Popis</th><th class="r">Množství</th><th class="r">Cena za j.</th>{{#showVat}}<th class="r">DPH</th>{{/showVat}}<th class="r">Celkem</th></tr>
    {{#items}}<tr><td>{{name}}</td><td class="r">{{quantity}} {{unit}}</td><td class="r">{{unitPrice}}</td>{{#showVat}}<td class="r">{{vatRate}}</td>{{/showVat}}<td class="r">{{total}}</td></tr>{{/items}}
  </table>

  <div class="end">
    <div class="pay">
      {{#qr}}<div class="qr"><img src="{{{qr}}}" alt="QR platba"></div>{{/qr}}
      {{#transfer}}{{#bank}}<table>
        <tr><td class="muted">Účet</td><td><b>{{accountNumber}}</b></td></tr>
        {{#iban}}<tr><td class="muted">IBAN</td><td>{{iban}}</td></tr>{{/iban}}
        {{#swift}}<tr><td class="muted">SWIFT</td><td>{{swift}}</td></tr>{{/swift}}
      </table>{{/bank}}{{/transfer}}
    </div>
    <div class="sums">
      {{#showVat}}<table>
        {{#vatRows}}<tr><td class="muted">Základ {{rate}}</td><td class="r">{{base}}</td></tr><tr><td class="muted">DPH {{rate}}</td><td class="r">{{vat}}</td></tr>{{/vatRows}}
      </table>{{/showVat}}
      <div class="big"><span>K úhradě</span><span>{{total}}</span></div>
      {{#nonPayerNote}}<div class="muted" style="text-align:right">{{nonPayerNote}}</div>{{/nonPayerNote}}
      {{#exchange}}<div class="muted" style="text-align:right">Kurz ČNB k {{date}}: 1 {{currency}} = {{rate}} CZK · celkem {{total}}
        {{#vat}}<br>{{#vatRows}}Základ {{rate}}: {{base}}, DPH {{vat}} · {{/vatRows}}DPH celkem {{vat}}{{/vat}}</div>{{/exchange}}
    </div>
  </div>

  {{#note}}<div class="text">{{note}}</div>{{/note}}
  {{#footer}}<div class="foot">{{footer}}</div>{{/footer}}
</div>
</body></html>
"""

    val BUILTIN = listOf(Builtin("classic", "Klasická", CLASSIC), Builtin("modern", "Moderní", MODERN))

    fun builtin(id: String): Builtin = BUILTIN.firstOrNull { it.id == id } ?: BUILTIN.first()

    /** Šablona, kterou dodavatel používá: vlastní (když je platná), jinak vestavěná. */
    fun forSupplier(s: InvoiceSupplier?): String {
        if (s == null) return BUILTIN.first().html
        if (s.template == CUSTOM && s.customTemplate.isNotBlank() && Mustache.validate(s.customTemplate) == null) return s.customTemplate
        return builtin(s.template).html
    }

    /** Text ke stažení: šablona s nápovědou k proměnným na začátku. */
    /** Ukázková faktura pro náhled šablony ([qrImage] = text QR → data URI obrázku). */
    fun sampleInput(sup: InvoiceSupplier, decimalComma: Boolean, today: Long, qrImage: (String) -> String): InvoiceDocument.Input {
        val vat = if (sup.vatPayer) VatMode.WITHOUT_VAT else VatMode.NONE
        val inv = Invoice(id = -1, kind = InvoiceKind.INVOICE, status = InvoiceStatus.ISSUED, supplierId = sup.id, number = "20260001",
            issueDate = today, taxDate = today, dueDate = today + sup.dueDays, currency = sup.currency, vatMode = vat,
            variableSymbol = "20260001", orderNumber = "OBJ-42", introText = "Fakturujeme vám za vývoj a provoz webu.")
        val items = listOf(
            InvoiceItem(invoiceId = -1, name = "Vývoj webové aplikace", quantity = 12.0, unit = "h", unitPrice = 1200_00, vatRate = 21),
            InvoiceItem(invoiceId = -1, name = "Hosting na rok", quantity = 1.0, unit = "ks", unitPrice = 2400_00, vatRate = 21, sortOrder = 1),
        )
        val iban = CzechIban.fromAccount("19-2000145399/0800").orEmpty()
        val pay = PaymentAccounts.Info("19-2000145399/0800", iban, "")
        val total = InvoiceMath.totals(items, vat).total
        val qr = Spayd.build(iban, "", total, sup.currency, "20260001", inv.dueDate, "Faktura 20260001", sup.name)
        val supplier = InvoiceParty.of(sup).let { if (it.name.isBlank()) it.copy(name = "Tvoje jméno") else it }
        val client = InvoiceParty("Ukázkový odběratel s.r.o.", ico = "27082440", dic = "CZ27082440", street = "Jankovcova 1522/53",
            city = "Praha 7", zip = "170 00")
        return InvoiceDocument.Input(inv, items, supplier, client, pay, qrImage(qr), sup.accentColor, sup.logo, sup.footer, decimalComma, today)
    }

    fun download(html: String): String = if (html.contains("Šablona faktury pro Accountant")) html else HELP + html
}

/** Faktura v cizí měně přepočtená na Kč kurzem ČNB uloženým ve faktuře (k DUZP). */
object InvoiceFx {
    fun applies(inv: Invoice) = inv.currency != "CZK" && (inv.exchangeRate ?: 0.0) > 0.0

    fun czk(minor: Long, inv: Invoice): Long =
        Money.toMinor(Money.fromMinor(minor, inv.currency).dTimes64(decimalOf64(inv.exchangeRate!!)), "CZK")

    /** 25.125 → „25,125“, 0.06512 → „0,06512“ (aspoň 2 desetinná místa). */
    fun rateText(rate: Double, decimalComma: Boolean): String {
        val d = decimalOf64(rate).dRoundSig(6).dStripZeros().let { if (it.dScale() < 2) it.dSetScale(2, Rounding.HALF_UP) else it }
        return d.dPlain().let { if (decimalComma) it.replace('.', ',') else it }
    }
}
