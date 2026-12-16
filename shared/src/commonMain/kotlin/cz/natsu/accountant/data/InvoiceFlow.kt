package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json

/** Stav faktury pro seznam a filtry (z [Invoice.status], úhrady a splatnosti). */
enum class InvoiceState(val label: String) {
    DRAFT("Koncept"), UNPAID("Neuhrazená"), OVERDUE("Po splatnosti"), PAID("Uhrazená"), CANCELLED("Stornovaná")
}

/** Životní cyklus faktury: koncept → vystavení → úhrada / storno, dobropis, kopie. */
object InvoiceFlow {
    private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun state(inv: Invoice, today: Long): InvoiceState = when {
        inv.status == InvoiceStatus.DRAFT -> InvoiceState.DRAFT
        inv.status == InvoiceStatus.CANCELLED -> InvoiceState.CANCELLED
        inv.paidDate != null -> InvoiceState.PAID
        inv.dueDate < today -> InvoiceState.OVERDUE
        else -> InvoiceState.UNPAID
    }

    fun dueDays(supplier: InvoiceSupplier, client: InvoiceClient?): Int = client?.dueDays ?: supplier.dueDays

    /** Nový koncept s výchozími hodnotami dodavatele (a odběratele). */
    fun draft(
        supplier: InvoiceSupplier, client: InvoiceClient?, series: InvoiceSeries?, today: Long,
        kind: InvoiceKind = series?.kind ?: InvoiceKind.INVOICE,
    ) = Invoice(
        kind = kind, supplierId = supplier.id, seriesId = series?.id, clientId = client?.id,
        issueDate = today, taxDate = today, dueDate = today + dueDays(supplier, client),
        currency = supplier.currency, vatMode = if (supplier.vatPayer) VatMode.WITHOUT_VAT else VatMode.NONE,
        bankAccountId = supplier.defaultAccountId,
    )

    /** Výchozí řada pro druh dokladu: označená jako výchozí, jinak první toho druhu. */
    fun defaultSeries(all: List<InvoiceSeries>, supplierId: Long, kind: InvoiceKind): InvoiceSeries? =
        all.filter { it.supplierId == supplierId && it.kind == kind }.let { l -> l.firstOrNull { it.isDefault } ?: l.firstOrNull() }

    /** Co brání vystavení (prázdné = jde vystavit). */
    fun problems(
        inv: Invoice, items: List<InvoiceItem>, client: InvoiceClient?, series: InvoiceSeries?,
        existingNumbers: Collection<String> = emptyList(),
    ): List<String> = buildList {
        if (inv.number.isNotBlank() && inv.number.trim() in existingNumbers) add("Číslo ${inv.number.trim()} už v řadě existuje")
        if (client == null) add("Vyber odběratele")
        if (series == null) add("Vyber číselnou řadu")
        if (items.isEmpty()) add("Přidej aspoň jednu položku")
        if (items.any { it.name.isBlank() }) add("Každá položka musí mít název")
        if (inv.dueDate < inv.issueDate) add("Splatnost je před datem vystavení")
        if (inv.kind != InvoiceKind.CREDIT_NOTE && InvoiceMath.totals(items, inv.vatMode).total < 0) add("Celková částka je záporná")
    }

    /**
     * Vystavení: přidělí číslo z řady (podle data vystavení), variabilní symbol (když není vyplněný)
     * a zmrazí údaje dodavatele a odběratele.
     */
    fun issue(inv: Invoice, supplier: InvoiceSupplier, client: InvoiceClient, series: InvoiceSeries, existingNumbers: Collection<String>): Invoice {
        val number = inv.number.trim().ifBlank { nextNumber(inv, series, existingNumbers) }
        return inv.copy(
            status = InvoiceStatus.ISSUED, number = number, seriesId = series.id, kind = series.kind,
            variableSymbol = inv.variableSymbol.ifBlank { InvoiceNumbering.variableSymbol(number) },
            supplierSnapshot = JSON.encodeToString(InvoiceParty.serializer(), InvoiceParty.of(supplier)),
            clientSnapshot = JSON.encodeToString(InvoiceParty.serializer(), InvoiceParty.of(client)),
        )
    }

    /** Číslo, které faktura dostane z řady při vystavení (podle data vystavení). */
    fun nextNumber(inv: Invoice, series: InvoiceSeries, existingNumbers: Collection<String>): String {
        val d = dateOfEpochDay(inv.issueDate)
        return InvoiceNumbering.next(series.format, existingNumbers, d.year, d.monthValue)
    }

    /** Text QR platby (SPAYD), nebo null: jen u převodu, kladné částky a neuhrazené vystavené faktury s IBAN. */
    fun qrText(inv: Invoice, total: Long, pay: PaymentAccounts.Info?, supplierName: String, state: InvoiceState): String? =
        if (inv.paymentMethod == PaymentMethod.TRANSFER && pay != null && pay.iban.isNotBlank() && total > 0 &&
            state != InvoiceState.PAID && state != InvoiceState.CANCELLED && inv.status != InvoiceStatus.DRAFT)
            Spayd.build(pay.iban, pay.swift, total, inv.currency, inv.variableSymbol.ifBlank { inv.number }, inv.dueDate,
                "Faktura ${inv.number}".trim(), supplierName)
        else null

    /** Zmrazené údaje strany z vystavené faktury; u konceptu null. */
    fun party(snapshot: String): InvoiceParty? =
        snapshot.takeIf { it.isNotBlank() }?.let { runCatching { JSON.decodeFromString(InvoiceParty.serializer(), it) }.getOrNull() }

    /** Koncept dobropisu k vystavené faktuře: stejné položky se zápornou cenou. */
    fun creditNote(original: Invoice, items: List<InvoiceItem>, series: InvoiceSeries?, today: Long): Pair<Invoice, List<InvoiceItem>> =
        original.copy(
            id = 0, kind = InvoiceKind.CREDIT_NOTE, status = InvoiceStatus.DRAFT, seriesId = series?.id, number = "",
            issueDate = today, taxDate = today, dueDate = today + (original.dueDate - original.issueDate).coerceAtLeast(0),
            variableSymbol = "", relatedInvoiceId = original.id, paidDate = null, supplierSnapshot = "", clientSnapshot = "",
            publicId = "", publicKey = "", publicExpires = null, paymentTxId = null, reminderDate = null,
            repeatMonths = 0, repeatNext = null, repeatUntil = null, repeatIssue = false, repeatPlannedId = null, plannedId = null, occurrenceDate = null,
            introText = (if (original.vatMode == VatMode.NONE) "Opravný doklad" else "Opravný daňový doklad") + " k faktuře ${original.number}", createdAt = nowMillis(),
        ) to items.map { it.copy(id = 0, invoiceId = 0, unitPrice = -it.unitPrice) }

    /** Koncept jako kopie jiné faktury s novými daty. */
    fun duplicate(original: Invoice, items: List<InvoiceItem>, today: Long): Pair<Invoice, List<InvoiceItem>> =
        original.copy(
            id = 0, status = InvoiceStatus.DRAFT, number = "", issueDate = today, taxDate = today,
            dueDate = today + (original.dueDate - original.issueDate).coerceAtLeast(0), variableSymbol = "", relatedInvoiceId = null,
            paidDate = null, supplierSnapshot = "", clientSnapshot = "", createdAt = nowMillis(),
            publicId = "", publicKey = "", publicExpires = null, paymentTxId = null, reminderDate = null,
            repeatMonths = 0, repeatNext = null, repeatUntil = null, repeatIssue = false, repeatPlannedId = null, plannedId = null, occurrenceDate = null,
            exchangeRate = null,
        ) to items.map { it.copy(id = 0, invoiceId = 0) }
}

/**
 * QR Platba (SPAYD 1.0, standard České bankovní asociace). Hodnoty nesmí obsahovat „*“
 * (oddělovač), proto se nahradí; zpráva max. 60 znaků, jméno příjemce 35.
 */
object Spayd {
    private const val FROM = "áčďéěíňóřšťúůýžäëöüľĺŕôÁČĎÉĚÍŇÓŘŠŤÚŮÝŽÄËÖÜĽĹŔÔ"
    private const val TO = "acdeeinorstuuyzaeoullroACDEEINORSTUUYZAEOULLRO"

    /** Bez diakritiky a jen ASCII: bankovní aplikace pak QR čtou spolehlivě. */
    fun ascii(s: String) = s.map { c -> FROM.indexOf(c).let { if (it >= 0) TO[it] else c } }
        .filter { it.code in 32..126 }.joinToString("")

    private fun clean(s: String, max: Int) = ascii(s.replace("*", "").replace("\n", " ")).trim().take(max)

    fun build(
        iban: String, swift: String = "", amountMinor: Long, currency: String, variableSymbol: String = "",
        dueDate: Long? = null, message: String = "", recipient: String = "",
    ): String = buildList {
        add("SPD"); add("1.0")
        add("ACC:" + iban.replace(" ", "").uppercase() + if (swift.isNotBlank()) "+" + swift.trim().uppercase() else "")
        if (amountMinor > 0) add("AM:" + Money.fromMinor(amountMinor, currency).dSetScale(2, Rounding.HALF_UP).dPlain())
        add("CC:" + currency.uppercase())
        variableSymbol.filter(Char::isDigit).take(10).takeIf { it.isNotEmpty() }?.let { add("X-VS:$it") }
        dueDate?.let { d ->
            val x = dateOfEpochDay(d)
            add("DT:" + x.year.toString().padStart(4, '0') + x.monthValue.toString().padStart(2, '0') + x.dayOfMonth.toString().padStart(2, '0'))
        }
        clean(message, 60).takeIf { it.isNotEmpty() }?.let { add("MSG:$it") }
        clean(recipient, 35).takeIf { it.isNotEmpty() }?.let { add("RN:$it") }
    }.joinToString("*")

    private val LABELS = mapOf(
        "ACC" to "Účet", "AM" to "Částka", "CC" to "Měna", "X-VS" to "Variabilní symbol", "X-SS" to "Specifický symbol",
        "X-KS" to "Konstantní symbol", "DT" to "Splatnost", "MSG" to "Zpráva", "RN" to "Příjemce", "RF" to "Reference",
    )

    /** Rozloží text QR platby na čitelné dvojice (popis, hodnota); null, když to není QR platba. */
    fun parse(text: String): List<Pair<String, String>>? {
        val parts = text.split('*')
        if (parts.size < 3 || parts[0] != "SPD") return null
        return parts.drop(2).filter { ':' in it }.map { p ->
            val key = p.substringBefore(':'); val v = p.substringAfter(':')
            val value = when (key) {
                "ACC" -> v.substringBefore('+').chunked(4).joinToString(" ") + v.substringAfter('+', "").let { if (it.isEmpty()) "" else " ($it)" }
                "DT" -> if (v.length == 8) "${v.substring(6).trimStart('0')}. ${v.substring(4, 6).trimStart('0')}. ${v.substring(0, 4)}" else v
                else -> v
            }
            (LABELS[key] ?: key) to value
        }
    }
}
