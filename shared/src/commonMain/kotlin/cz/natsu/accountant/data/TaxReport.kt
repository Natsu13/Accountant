package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/** Jak dodavatel uplatňuje výdaje u daně z příjmů ([InvoiceSupplier.taxExpenses]). */
object TaxExpenses {
    const val ACTUAL = 0
    /** Paušální daň: přiznání se obvykle nepodává, hlídají se jen příjmy. */
    const val FLAT_TAX = -1
    /** Výdaje procentem jdou uplatnit nejvýš z příjmů 2 000 000 Kč (§ 7 odst. 7 ZDP). */
    const val INCOME_CAP = 200_000_000L

    val OPTIONS: List<Pair<Int, String>> = listOf(
        80 to "80 % – řemeslo, zemědělství", 60 to "60 % – ostatní živnosti", 40 to "40 % – svobodná povolání, autorské příjmy",
        30 to "30 % – pronájem obchodního majetku", ACTUAL to "Skutečné výdaje", FLAT_TAX to "Paušální daň",
    )
    const val DEFAULT_TAG = "podnikání"
}

/**
 * Podklad pro daně z faktur a označených pohybů: příjmy a výdaje za rok, DPH na výstupu a rozpis pro kontrolní hlášení.
 * Všechno v Kč. Není to daňové přiznání – daň, slevy, pojistné ani odpočet DPH z přijatých dokladů se nepočítají.
 */
class TaxReport(
    private val supplier: InvoiceSupplier,
    invoices: List<Invoice>,
    isMine: (Invoice) -> Boolean,
    private val items: (Long) -> List<InvoiceItem>,
    private val client: (Invoice) -> InvoiceParty?,
    private val fin: FinanceState,
    private val rates: RateProvider,
    private val decimalComma: Boolean,
) {
    /** Řádek přehledu; [invoiceId] = klepnutím se otevře faktura. */
    data class Row(val label: String, val value: String, val note: String = "", val strong: Boolean = false, val invoiceId: Long? = null)
    data class Section(val title: String, val rows: List<Row>, val notes: List<String> = emptyList())

    data class Income(
        val invoiced: Long, val other: Long, val taggedExpenses: Long, val expenses: Long,
        /** Uhrazené zálohové faktury, které se nepočítají. */
        val paidProformas: Int,
        val missing: Set<String>,
    ) {
        val income get() = invoiced + other
        val base get() = income - expenses
    }

    data class VatRow(val rate: Int, val base: Long, val vat: Long)
    data class VatDoc(val invoice: Invoice, val dic: String, val rows: List<VatRow>, val total: Long) {
        val base get() = rows.sumOf { it.base }
        val vat get() = rows.sumOf { it.vat }
    }
    data class Vat(val rows: List<VatRow>, val a4: List<VatDoc>, val a5: List<VatDoc>, val zero: List<VatDoc>, val missing: Set<String>)

    private val mine = invoices.filter { isMine(it) && it.status == InvoiceStatus.ISSUED }
    private val byId = mine.associateBy { it.id }
    private val linkedTx = invoices.mapNotNull { it.paymentTxId }.toSet()

    private fun czk(minor: Long, currency: String): Long? = if (currency == "CZK") minor else try {
        Money.toMinor(convert(Money.fromMinor(minor, currency), currency, "CZK", rates), "CZK")
    } catch (e: CalcException) { null }

    /** Částka faktury v Kč: kurzem na faktuře, jinak dnešním kurzem. */
    private fun czk(minor: Long, inv: Invoice): Long? = if (InvoiceFx.applies(inv)) InvoiceFx.czk(minor, inv) else czk(minor, inv.currency)

    private fun yearOf(day: Long) = dateOfEpochDay(day).year

    /** Den, kdy se doklad projeví v příjmech (daňová evidence = podle úhrady); null = neprojeví. */
    private fun incomeDay(inv: Invoice): Long? = when (inv.kind) {
        InvoiceKind.INVOICE -> inv.paidDate
        InvoiceKind.PROFORMA -> null
        InvoiceKind.CREDIT_NOTE -> {
            val own = inv.paidDate ?: inv.issueDate
            val original = inv.relatedInvoiceId?.let { byId[it] }
            // dobropis k neuhrazené faktuře příjem nesnižuje, žádný nebyl
            if (original == null) own else original.paidDate?.let { maxOf(it, own) }
        }
    }

    fun income(year: Int): Income {
        val missing = LinkedHashSet<String>()
        val invoiced = mine.filter { i -> incomeDay(i)?.let(::yearOf) == year }.sumOf { i ->
            czk(InvoiceMath.totals(items(i.id), i.vatMode).base, i) ?: 0L.also { missing += i.currency }
        }
        fun tagged(kind: TxKind) = fin.transactions.filter {
            it.kind == kind && it.id !in linkedTx && supplier.taxTag.isNotBlank() && Tags.has(it.tags, supplier.taxTag) && dateOfMillis(it.timestamp).year == year
        }.sumOf { t -> czk(t.amount, fin.currencyOf(t)) ?: 0L.also { missing += fin.currencyOf(t) } }
        val other = tagged(TxKind.INCOME)
        val taggedExpenses = tagged(TxKind.EXPENSE)
        val total = invoiced + other
        val expenses = when (supplier.taxExpenses) {
            TaxExpenses.ACTUAL -> taggedExpenses
            TaxExpenses.FLAT_TAX -> 0L
            else -> total.coerceIn(0, TaxExpenses.INCOME_CAP) * supplier.taxExpenses / 100
        }
        val proformas = mine.count { it.kind == InvoiceKind.PROFORMA && it.paidDate?.let(::yearOf) == year }
        return Income(invoiced, other, taggedExpenses, expenses, proformas, missing)
    }

    /** Obrat z faktur podle DUZP v kalendářním roce (kvůli registraci k DPH). */
    fun turnover(year: Int): Long = mine.filter { it.kind != InvoiceKind.PROFORMA && yearOf(it.taxDate) == year }
        .sumOf { czk(InvoiceMath.totals(items(it.id), it.vatMode).base, it) ?: 0L }

    /** Počet období DPH v roce (12 měsíců nebo 4 čtvrtletí). */
    val periods: Int get() = 12 / months
    private val months get() = if (supplier.vatMonths == 3) 3 else 1

    fun periodLabel(year: Int, index: Int): String = if (months == 3) "${index + 1}. čtvrtletí $year" else "${MONTHS[index]} $year"

    /** Období, do kterého patří den. */
    fun periodOf(day: Long): Int = (dateOfEpochDay(day).monthValue - 1) / months

    fun vat(year: Int, index: Int): Vat {
        val missing = LinkedHashSet<String>()
        val docs = mine.filter { it.kind != InvoiceKind.PROFORMA && it.vatMode != VatMode.NONE && yearOf(it.taxDate) == year && periodOf(it.taxDate) == index }
            .sortedBy { it.taxDate }
            .mapNotNull { i ->
                // dorovnání haléřů z importu není zdanitelné plnění
                val t = InvoiceMath.totals(items(i.id).filter { it.vatRate != 0 || it.name != InvoiceImport.ROUNDING }, i.vatMode)
                val rows = t.vatRows.map { r ->
                    val base = czk(r.base, i); val vat = czk(r.vat, i)
                    if (base == null || vat == null) { missing += i.currency; return@mapNotNull null }
                    VatRow(r.rate, base, vat)
                }
                VatDoc(i, client(i)?.dic.orEmpty().replace(" ", "").uppercase(), rows, rows.sumOf { it.base + it.vat })
            }
        // plnění bez daně (osvobozené, do EU, přenesená povinnost) patří jinam podle druhu, který aplikace nezná
        val taxed = docs.map { d -> d.copy(rows = d.rows.filter { it.rate > 0 }) }.filter { it.rows.isNotEmpty() }
        val zero = docs.map { d -> d.copy(rows = d.rows.filter { it.rate == 0 }) }.filter { it.rows.isNotEmpty() }
        val rows = taxed.flatMap { it.rows }.groupBy { it.rate }.entries.sortedByDescending { it.key }
            .map { (rate, l) -> VatRow(rate, l.sumOf { it.base }, l.sumOf { it.vat }) }
        val (a4, a5) = taxed.partition { it.dic.startsWith("CZ") && kotlin.math.abs(it.total) > CONTROL_LIMIT }
        return Vat(rows, a4, a5, zero, missing)
    }

    private fun money(v: Long) = Money.format(v, "CZK", decimalComma)
    private fun day(d: Long) = dateOfEpochDay(d).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
    private fun missingNote(m: Set<String>) = if (m.isEmpty()) emptyList() else listOf("Chybí kurz: ${m.joinToString(", ")} – tyhle částky v součtu nejsou.")

    fun incomeSections(year: Int): List<Section> {
        val r = income(year)
        val actual = supplier.taxExpenses == TaxExpenses.ACTUAL
        val flatTax = supplier.taxExpenses == TaxExpenses.FLAT_TAX
        val tag = supplier.taxTag.trim()
        val rows = buildList {
            add(Row("Uhrazené faktury", money(r.invoiced), if (supplier.vatPayer) "bez DPH, podle data úhrady" else "podle data úhrady"))
            if (tag.isNotEmpty()) add(Row("Další příjmy", money(r.other), "pohyby se štítkem #$tag bez faktury"))
            add(Row("Příjmy celkem", money(r.income), strong = true))
            if (!flatTax) {
                add(Row(if (actual) "Skutečné výdaje" else "Výdaje ${supplier.taxExpenses} %", money(r.expenses),
                    if (actual) "pohyby se štítkem #$tag" else "nejvýš ${money(TaxExpenses.INCOME_CAP / 100 * supplier.taxExpenses)}"))
                add(Row("Dílčí základ daně", money(r.base), "příjmy − výdaje", strong = true))
                if (!actual && r.taggedExpenses > 0) add(Row("Pro srovnání skutečné výdaje", money(r.taggedExpenses), "pohyby se štítkem #$tag"))
            }
        }
        val notes = buildList {
            if (flatTax) add("Paušální daň: hlídej, aby příjmy nepřekročily limit svého pásma (nejvýš ${money(TaxExpenses.INCOME_CAP)}).")
            else add("Daň, slevy ani pojistné se nepočítají, závisí i na jiných příjmech.")
            if (actual && tag.isEmpty()) add("Vyplň štítek pro podnikání v nastavení fakturace, jinak se výdaje nenajdou.")
            if (actual && supplier.vatPayer) add("Výdaje jsou včetně DPH, aplikace zatím neeviduje daň na přijatých dokladech.")
            if (r.paidProformas > 0) add("Uhrazené zálohové faktury (${r.paidProformas}) se nepočítají, počítá se až konečná faktura.")
            addAll(missingNote(r.missing))
        }
        val turnover = turnover(year)
        return listOf(Section("Daň z příjmů $year", rows, notes)) + if (supplier.vatPayer) emptyList() else listOf(
            Section("Obrat pro DPH $year", listOf(
                Row("Obrat z faktur", money(turnover), "podle data plnění", strong = true),
                Row(if (turnover > LIMIT_NEXT_YEAR) "Nad limitem" else "Zbývá do limitu", money(kotlin.math.abs(LIMIT_NEXT_YEAR - turnover)),
                    "limit ${money(LIMIT_NEXT_YEAR)}"),
            ), listOf("Nad ${money(LIMIT_NEXT_YEAR)} se staneš plátcem od ledna, nad ${money(LIMIT_NEXT_DAY)} hned další den.")))
    }

    /** DPH za období; prázdné, když dodavatel není plátce a žádný doklad s DPH v období není. */
    fun vatSections(year: Int, index: Int): List<Section> {
        val v = vat(year, index)
        if (!supplier.vatPayer && v.rows.isEmpty() && v.zero.isEmpty()) return emptyList()
        fun rateText(rows: List<VatRow>) = rows.joinToString(", ") { "${it.rate} %" }
        fun doc(d: VatDoc, text: String) = Row(d.invoice.number, text, listOf(client(d.invoice)?.name.orEmpty(), d.dic, day(d.invoice.taxDate), rateText(d.rows))
            .filter(String::isNotBlank).joinToString(" · "), invoiceId = d.invoice.id)
        fun pair(base: Long, vat: Long) = "${money(base)} + ${money(vat)}"
        return buildList {
            add(Section("DPH na výstupu", v.rows.flatMap { r -> listOf(Row("Základ ${r.rate} %", money(r.base)), Row("Daň ${r.rate} %", money(r.vat))) } +
                Row("Daň celkem", money(v.rows.sumOf { it.vat }), strong = true),
                listOf("Odpočet z přijatých dokladů aplikace neeviduje, odečti si ho zvlášť.") + missingNote(v.missing)))
            add(Section("Kontrolní hlášení – A.4", v.a4.map { doc(it, pair(it.base, it.vat)) }.ifEmpty { listOf(Row("Žádný doklad", "")) },
                listOf("Doklady nad 10 000 Kč včetně daně pro odběratele s českým DIČ (základ + daň).")))
            add(Section("Kontrolní hlášení – A.5", listOf(Row("Souhrn (${v.a5.size})", pair(v.a5.sumOf { it.base }, v.a5.sumOf { it.vat }), strong = true)) +
                v.a5.map { doc(it, pair(it.base, it.vat)) }, listOf("Ostatní zdaněné doklady, uvádí se jen součet.")))
            if (v.zero.isNotEmpty()) add(Section("Bez daně (0 %)", v.zero.map { doc(it, money(it.base)) },
                listOf("Zkontroluj, kam patří: osvobozené plnění, dodání do EU (souhrnné hlášení) nebo přenesená daňová povinnost.")))
        }
    }

    companion object {
        /** Do A.4 jdou doklady nad 10 000 Kč včetně daně. */
        const val CONTROL_LIMIT = 1_000_000L
        /** Obrat za kalendářní rok (od 2025): nad první limit plátcem od 1. ledna, nad druhý hned další den. */
        const val LIMIT_NEXT_YEAR = 200_000_000L
        const val LIMIT_NEXT_DAY = 253_650_000L
        private val MONTHS = listOf("Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec")

        /** Přehled jako prostý text (sdílení, stažení). */
        fun text(title: String, sections: List<Section>): String = buildString {
            appendLine(title)
            for (s in sections) {
                appendLine(); appendLine(s.title)
                s.rows.forEach { r -> appendLine("  " + r.label + (if (r.value.isEmpty()) "" else ": " + r.value) + (if (r.note.isEmpty()) "" else " (${r.note})")) }
                s.notes.forEach { appendLine("  * $it") }
            }
        }
    }
}
