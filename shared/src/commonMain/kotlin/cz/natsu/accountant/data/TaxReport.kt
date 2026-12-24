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
 * Podklad pro daně z faktur, přijatých dokladů a označených pohybů: příjmy a výdaje za rok, DPH na výstupu i odpočet a rozpis pro kontrolní hlášení.
 * Všechno v Kč. Daň z příjmů a pojistné počítá [TaxReturn].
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
    received: List<ReceivedDoc> = emptyList(),
) {
    /** Řádek přehledu; klepnutím se otevře faktura [invoiceId] nebo přijatý doklad [docId]. */
    data class Row(val label: String, val value: String, val note: String = "", val strong: Boolean = false, val invoiceId: Long? = null, val docId: Long? = null)
    data class Section(val title: String, val rows: List<Row>, val notes: List<String> = emptyList())

    data class Income(
        val invoiced: Long, val other: Long, val taggedExpenses: Long, val expenses: Long,
        /** Uhrazené zálohové faktury, které se nepočítají. */
        val paidProformas: Int,
        val missing: Set<String>,
        /** Část [taggedExpenses] z uhrazených přijatých dokladů. */
        val documents: Long = 0,
        /** Platby se štítkem, které vypadají jako úhrada nespárovaného dokladu. */
        val doubled: Int = 0,
    ) {
        val income get() = invoiced + other
        val base get() = income - expenses
    }

    data class VatRow(val rate: Int, val base: Long, val vat: Long)
    data class VatDoc(val invoice: Invoice, val dic: String, val rows: List<VatRow>, val total: Long) {
        val base get() = rows.sumOf { it.base }
        val vat get() = rows.sumOf { it.vat }
    }
    /** Odpočet za období. [own] = daň, kterou přiznávám za dodavatele, [b2] jmenovitě, [b3] souhrnně. */
    data class Deduction(val b1: List<ReceivedDoc>, val a2: List<ReceivedDoc>, val b2: List<ReceivedDoc>, val b3: List<ReceivedDoc>, val own: Long, val total: Long, val imports: List<ReceivedDoc> = emptyList())
    data class Vat(val rows: List<VatRow>, val a4: List<VatDoc>, val a5: List<VatDoc>, val zero: List<VatDoc>, val missing: Set<String>)

    private val mine = invoices.filter { isMine(it) && it.status == InvoiceStatus.ISSUED }
    private val byId = mine.associateBy { it.id }
    private val docs = received.filter { it.supplierId == null || it.supplierId == supplier.id }
    private val linkedTx = (invoices.mapNotNull { it.paymentTxId } + received.mapNotNull { it.transactionId }).toSet()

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
        fun taggedList(kind: TxKind) = fin.transactions.filter {
            it.kind == kind && it.id !in linkedTx && supplier.taxTag.isNotBlank() && Tags.has(it.tags, supplier.taxTag) && dateOfMillis(it.timestamp).year == year
        }
        fun tagged(kind: TxKind) = taggedList(kind).sumOf { t -> czk(t.amount, fin.currencyOf(t)) ?: 0L.also { missing += fin.currencyOf(t) } }
        val other = tagged(TxKind.INCOME)
        val paid = docs.filter { d -> ReceivedDocs.paidDay(d, fin)?.let(::yearOf) == year }
        val documents = paid.sumOf { ReceivedDocs.expense(it, supplier.vatPayer) }
        val taggedExpenses = tagged(TxKind.EXPENSE) + documents
        val loose = taggedList(TxKind.EXPENSE)
        val doubled = paid.count { d -> d.transactionId == null && loose.any { t -> kotlin.math.abs(t.amount - d.total) <= 100 && fin.currencyOf(t) == "CZK" && kotlin.math.abs(ReceivedDocs.payDay(t) - d.paidDate!!) <= 10 } }
        val total = invoiced + other
        val expenses = when (supplier.taxExpenses) {
            TaxExpenses.ACTUAL -> taggedExpenses
            TaxExpenses.FLAT_TAX -> 0L
            else -> total.coerceIn(0, TaxExpenses.INCOME_CAP) * supplier.taxExpenses / 100
        }
        val proformas = mine.count { it.kind == InvoiceKind.PROFORMA && it.paidDate?.let(::yearOf) == year }
        return Income(invoiced, other, taggedExpenses, expenses, proformas, missing, documents, doubled)
    }

    /** Obrat z faktur podle DUZP v kalendářním roce (kvůli registraci k DPH). */
    fun turnover(year: Int): Long = mine.filter { it.kind != InvoiceKind.PROFORMA && yearOf(it.taxDate) == year }
        .sumOf { czk(InvoiceMath.totals(items(it.id), it.vatMode).base, it) ?: 0L }

    /** Počet období DPH v roce (12 měsíců nebo 4 čtvrtletí). */
    val periods: Int get() = 12 / months
    private val months get() = if (supplier.vatPayer && supplier.vatMonths == 3) 3 else 1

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

    /** Odpočet DPH a daň přiznaná za dodavatele (přenesená povinnost, plnění z EU a ciziny). */
    fun deduction(year: Int, index: Int): Deduction {
        val l = docs.filter { it.vat != 0L && yearOf(it.vatDay) == year && periodOf(it.vatDay) == index }.sortedBy { it.taxDate }
        val domestic = if (supplier.vatPayer) l.filter { it.kind == ReceivedDocs.DOMESTIC } else emptyList()
        val (b2, b3) = domestic.partition { ReceivedDocs.czechDic(it.dic) && kotlin.math.abs(it.total) > CONTROL_LIMIT }
        // dovoz zboží do kontrolního hlášení nepatří
        val (imports, a2) = l.filter { it.kind == ReceivedDocs.FOREIGN }.partition { it.vatCode == ReceivedDocs.IMPORT }
        return Deduction(l.filter { it.kind == ReceivedDocs.REVERSE }, a2, b2, b3,
            l.filter { it.selfAssessed }.sumOf { it.vat }, l.sumOf { ReceivedDocs.deduction(it, supplier.vatPayer) }, imports)
    }

    private fun money(v: Long) = Money.format(v, "CZK", decimalComma)
    private fun day(d: Long) = dateOfEpochDay(d).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
    private fun missingNote(m: Set<String>) = if (m.isEmpty()) emptyList() else listOf("Chybí kurz: ${m.joinToString(", ")} – tyhle částky v součtu nejsou.")

    private fun expenseNote(tag: String) = "uhrazené přijaté doklady" + if (tag.isEmpty()) "" else " a pohyby se štítkem #$tag"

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
                    if (actual) expenseNote(tag) else "nejvýš ${money(TaxExpenses.INCOME_CAP / 100 * supplier.taxExpenses)}"))
                add(Row("Dílčí základ daně", money(r.base), "příjmy − výdaje", strong = true))
                if (!actual && r.taggedExpenses > 0) add(Row("Pro srovnání skutečné výdaje", money(r.taggedExpenses), expenseNote(tag)))
            }
        }
        val notes = buildList {
            if (flatTax) add("Paušální daň: hlídej, aby příjmy nepřekročily limit svého pásma (nejvýš ${money(TaxExpenses.INCOME_CAP)}).")
            else add("Daň, slevy a pojistné spočítá přiznání a přehled pro ČSSZ.")
            if (r.documents != 0L) add("Z přijatých dokladů je to ${money(r.documents)}" + if (supplier.vatPayer) ", po odpočtu DPH." else ".")
            if (actual && supplier.vatPayer && r.taggedExpenses > r.documents) add("Pohyby bez přijatého dokladu se počítají včetně DPH.")
            if (r.doubled > 0) add("U ${r.doubled} přijatých dokladů je i stejná platba se štítkem #$tag. Spáruj je, ať se výdaj nepočítá dvakrát.")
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
        val x = deduction(year, index)
        if (!supplier.vatPayer && v.rows.isEmpty() && v.zero.isEmpty() && x.own == 0L) return emptyList()
        fun rateText(rows: List<VatRow>) = rows.joinToString(", ") { "${it.rate} %" }
        fun doc(d: VatDoc, text: String) = Row(d.invoice.number, text, listOf(client(d.invoice)?.name.orEmpty(), d.dic, day(d.invoice.taxDate), rateText(d.rows))
            .filter(String::isNotBlank).joinToString(" · "), invoiceId = d.invoice.id)
        fun pair(base: Long, vat: Long) = "${money(base)} + ${money(vat)}"
        fun part(r: ReceivedDoc, v: Long) = ReceivedDocs.part(v, r.percent)
        fun received(r: ReceivedDoc, base: Long, vat: Long) = Row(r.number, pair(base, vat),
            listOf(r.partner, r.dic, day(r.taxDate), if (r.percent < 100) "poměr ${r.percent} %" else "").filter(String::isNotBlank).joinToString(" · "), docId = r.id)
        val output = v.rows.sumOf { it.vat }
        val result = output + x.own - x.total
        return buildList {
            add(Section("DPH za ${periodLabel(year, index).replaceFirstChar { it.lowercase() }}", listOfNotNull(
                Row("Daň na výstupu", money(output)), Row("Daň přiznaná za dodavatele", money(x.own), "přenesená daň a nákupy z EU a ciziny").takeIf { x.own != 0L },
                Row("Odpočet", money(-x.total), "z přijatých dokladů").takeIf { supplier.vatPayer },
                Row(if (result < 0) "Nadměrný odpočet" else "K zaplacení", money(kotlin.math.abs(result)), strong = true),
            ), listOf(if (supplier.vatPayer) "V přiznání se částky zaokrouhlují na celé koruny, výsledek se může o pár korun lišit."
                else "Nejsi plátce: daň z nákupů z EU a ciziny přiznáváš jako identifikovaná osoba, odpočet nemáš.")))
            add(Section("DPH na výstupu", v.rows.flatMap { r -> listOf(Row("Základ ${r.rate} %", money(r.base)), Row("Daň ${r.rate} %", money(r.vat))) } +
                Row("Daň celkem", money(v.rows.sumOf { it.vat }), strong = true),
                missingNote(v.missing)))
            add(Section("Kontrolní hlášení – A.4", v.a4.map { doc(it, pair(it.base, it.vat)) }.ifEmpty { listOf(Row("Žádný doklad", "")) },
                listOf("Doklady nad 10 000 Kč včetně daně pro odběratele s českým DIČ (základ + daň).")))
            add(Section("Kontrolní hlášení – A.5", listOf(Row("Souhrn (${v.a5.size})", pair(v.a5.sumOf { it.base }, v.a5.sumOf { it.vat }), strong = true)) +
                v.a5.map { doc(it, pair(it.base, it.vat)) }, listOf("Ostatní zdaněné doklady, uvádí se jen součet.")))
            if (x.a2.isNotEmpty()) add(Section("Kontrolní hlášení – A.2", x.a2.map { received(it, it.base21 + it.base12, it.vat) },
                listOf("Nákupy, u kterých daň přiznáváš ty.")))
            if (x.imports.isNotEmpty()) add(Section("Dovoz zboží", x.imports.map { received(it, it.base21 + it.base12, it.vat) }, listOf("Jen do přiznání, v kontrolním hlášení není.")))
            if (x.b1.isNotEmpty()) add(Section("Kontrolní hlášení – B.1", x.b1.map { received(it, it.base21 + it.base12, it.vat) },
                listOf("Tuzemská přenesená daň. Předmět plnění se vybírá u dokladu.")))
            if (supplier.vatPayer) {
                add(Section("Kontrolní hlášení – B.2", x.b2.map { received(it, part(it, it.base21 + it.base12), part(it, it.vat)) }.ifEmpty { listOf(Row("Žádný doklad", "")) },
                    listOf("Přijaté doklady nad 10 000 Kč včetně daně s českým DIČ, u kterých uplatňuješ odpočet." + if (x.b2.any { it.percent < 100 }) " U poměrného odpočtu zaškrtni „použit poměr“." else "")))
                add(Section("Kontrolní hlášení – B.3", listOf(Row("Souhrn (${x.b3.size})", pair(x.b3.sumOf { part(it, it.base21 + it.base12) }, x.b3.sumOf { part(it, it.vat) }), strong = true)) +
                    x.b3.map { received(it, part(it, it.base21 + it.base12), part(it, it.vat)) },
                    listOf("Ostatní doklady s odpočtem, uvádí se jen součet.") + if (x.b3.any { kotlin.math.abs(it.total) > CONTROL_LIMIT }) listOf("Některý doklad je nad 10 000 Kč a chybí mu české DIČ, patří do B.2.") else emptyList()))
            }
            if (v.zero.isNotEmpty()) add(Section("Bez daně (0 %)", v.zero.map { doc(it, money(it.base)) },
                listOf("Kam která faktura patří, vyber níž u souborů pro finanční úřad.")))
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
