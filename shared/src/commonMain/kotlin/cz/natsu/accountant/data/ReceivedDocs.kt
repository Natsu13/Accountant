package cz.natsu.accountant.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import cz.natsu.accountant.time.*
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Přijatý doklad (faktura nebo účtenka za podnikání). Částky jsou v haléřích a vždy v Kč, u cizí měny kurzem z dokladu.
 * [kind] viz [ReceivedDocs]; dny jsou epoch day.
 */
@Serializable
@Entity(tableName = "received_docs")
data class ReceivedDoc(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Které moje podnikání doklad uplatní ([InvoiceSupplier]). */
    val supplierId: Long? = null,
    @ColumnInfo(defaultValue = "0") val kind: Int = ReceivedDocs.DOMESTIC,
    val partner: String,
    val dic: String = "",
    val ico: String = "",
    /** Číslo dokladu dodavatele. */
    val number: String,
    /** Datum plnění (DUZP). */
    val taxDate: Long,
    /** Den, podle kterého se odpočet zařadí do období; null = [taxDate]. */
    val claimDate: Long? = null,
    /** Den úhrady; null = nezaplaceno. */
    val paidDate: Long? = null,
    /** Pohyb, kterým se zaplatilo; ten se pak do výdajů nepočítá podruhé. */
    val transactionId: Long? = null,
    val base21: Long = 0, val vat21: Long = 0,
    val base12: Long = 0, val vat12: Long = 0,
    /** Bez daně, u neplátce celá částka. */
    val base0: Long = 0,
    /** Kolik procent slouží podnikání. */
    @ColumnInfo(defaultValue = "100") val percent: Int = 100,
    val note: String = "",
    /** Pro přiznání k DPH: u přenesené daně kód předmětu plnění ([ReceivedDocs.SUBJECTS]), u ciziny [ReceivedDocs.GOODS] / [ReceivedDocs.IMPORT], prázdné = služba. */
    @ColumnInfo(defaultValue = "") val vatCode: String = "",
    val createdAt: Long = nowMillis(),
) {
    val base get() = base21 + base12 + base0
    val vat get() = vat21 + vat12
    /** Daň si přiznávám já, dodavatel ji neúčtuje. */
    val selfAssessed get() = kind == ReceivedDocs.REVERSE || kind == ReceivedDocs.FOREIGN
    /** Kolik se dodavateli platí. */
    val total get() = if (selfAssessed) base else base + vat
    /** Den, podle kterého se daň zařadí do období DPH. */
    val vatDay get() = if (selfAssessed) taxDate else claimDate ?: taxDate
}

object ReceivedDocs {
    const val DOMESTIC = 0
    const val REVERSE = 1
    const val FOREIGN = 2
    const val NO_DEDUCTION = 3

    val KINDS: List<Pair<Int, String>> = listOf(
        DOMESTIC to "Běžný doklad", REVERSE to "Přenesená daň (daň odvedu já)", FOREIGN to "Z EU nebo ciziny (daň přiznám já)", NO_DEDUCTION to "Bez odpočtu DPH",
    )

    const val GOODS = "Z"
    const val IMPORT = "D"
    val FOREIGN_KINDS: List<Pair<String, String>> = listOf("" to "Služba", GOODS to "Zboží z EU", IMPORT to "Zboží dovezené mimo EU")
    /** Kódy předmětu plnění pro kontrolní hlášení (číselník k_pred_pl, platné 12/2026). */
    val SUBJECTS: List<Pair<String, String>> = listOf(
        "4" to "Stavební a montážní práce", "4a" to "Poskytnutí pracovníků na stavební práce", "5" to "Odpad a šrot (příloha č. 5)", "13" to "Kovy", "14" to "Mobilní telefony",
        "15" to "Integrované obvody", "16" to "Notebooky a tablety", "17" to "Videoherní konzole", "12" to "Obiloviny a technické plodiny", "1" to "Zlato",
        "1a" to "Zprostředkování investičního zlata", "3" to "Nemovitost s daní", "3a" to "Nemovitost v nuceném prodeji", "6" to "Zboží původně jako záruka",
        "7" to "Zboží po postoupení výhrady vlastnictví", "11" to "Povolenky na emise", "18" to "Certifikáty elektřiny", "19" to "Elektřina obchodníkovi", "20" to "Plyn obchodníkovi",
        "21" to "Služby elektronických komunikací",
    ).map { (k, l) -> k to "$l ($k)" }
    /** Volby pro [ReceivedDoc.vatCode] podle druhu dokladu; prázdné = nevyplňuje se. */
    fun codes(kind: Int): List<Pair<String, String>> = when (kind) { REVERSE -> listOf("" to "Vyber") + SUBJECTS; FOREIGN -> FOREIGN_KINDS; else -> emptyList() }
    /** Kód, který k druhu dokladu patří; po změně druhu se starý zahodí. */
    fun cleanCode(d: ReceivedDoc): String = d.vatCode.takeIf { c -> codes(d.kind).any { it.first == c } }.orEmpty()

    /** Předpony DIČ států EU (a Severního Irska) kromě Česka. */
    private val EU = "AT BE BG CY DE DK EE EL ES FI FR HR HU IE IT LT LU LV MT NL PL PT RO SE SI SK XI".split(' ').toSet()
    /** Stát a číslo z DIČ dodavatele v EU; null = není z EU. */
    fun euDic(s: String): Pair<String, String>? = cleanDic(s).let { d -> (if (d.startsWith("GR")) "EL" else d.take(2)) to d.drop(2) }.takeIf { it.first in EU && it.second.isNotEmpty() }

    fun part(minor: Long, percent: Int): Long = (abs(minor) * percent + 50) / 100 * if (minor < 0) -1 else 1

    /** Daň ze základu. */
    fun vatOf(base: Long, rate: Int): Long = part(base, rate)

    /** Daň, kterou si z dokladu odečtu. */
    fun deduction(d: ReceivedDoc, payer: Boolean): Long = if (!payer || d.kind == NO_DEDUCTION) 0 else part(d.vat, d.percent)

    /** Výdaj pro daň z příjmů: s odpočtem bez DPH, jinak včetně. */
    fun expense(d: ReceivedDoc, payer: Boolean): Long = part(if (payer && d.kind != NO_DEDUCTION) d.base else d.base + d.vat, d.percent)

    fun cleanDic(s: String) = s.filterNot { it.isWhitespace() }.uppercase()
    fun czechDic(s: String) = Regex("CZ\\d{8,10}").matches(cleanDic(s))

    // ---- vstup ----

    /** Částka v haléřích z textu („1 234,50“, „-20“); prázdné = 0, null = nesmysl. */
    fun parse(s: String): Long? {
        val t = s.filterNot { it.isWhitespace() || it == '\u00A0' }.removeSuffix("Kč").replace('−', '-')
        if (t.isEmpty()) return 0
        val m = Regex("^(-?)(\\d{1,10})(?:[.,](\\d{1,2}))?$").find(t) ?: return null
        return (m.groupValues[2].toLong() * 100 + m.groupValues[3].padEnd(2, '0').toInt()) * if (m.groupValues[1].isEmpty()) 1 else -1
    }
    fun input(minor: Long): String = if (minor == 0L) "" else (if (minor < 0) "-" else "") + abs(minor) / 100 +
        (abs(minor) % 100).let { if (it == 0L) "" else "," + it.toString().padStart(2, '0') }

    /** [errors] brání uložení, [warnings] jen upozorní. */
    data class Check(val errors: List<String>, val warnings: List<String>)

    fun check(d: ReceivedDoc, payer: Boolean, others: List<ReceivedDoc>): Check {
        val errors = buildList {
            if (d.partner.isBlank()) add("Vyplň dodavatele.")
            if (d.number.isBlank()) add("Vyplň číslo dokladu.")
            if (d.base == 0L && d.vat == 0L) add("Vyplň částku.")
            if (d.percent !in 1..100) add("Podíl pro podnikání musí být 1 až 100 %.")
            if (d.vatDay < d.taxDate) add("Odpočet nejde uplatnit dřív, než proběhlo plnění.")
        }
        val warnings = buildList {
            val dic = cleanDic(d.dic)
            if (payer && d.kind == DOMESTIC && d.vat != 0L && abs(d.total) > TaxReport.CONTROL_LIMIT && !czechDic(dic)) add("Doklad nad 10 000 Kč patří do kontrolního hlášení jmenovitě, doplň české DIČ dodavatele.")
            if (d.kind == REVERSE && !czechDic(dic)) add("U přenesené daně doplň české DIČ dodavatele.")
            if (payer && d.kind == REVERSE && cleanCode(d).isEmpty()) add("Pro kontrolní hlášení vyber předmět plnění.")
            if (d.kind == FOREIGN && d.vatCode == GOODS && euDic(dic) == null) add("U zboží z EU doplň DIČ dodavatele i s kódem státu.")
            if (d.kind == FOREIGN && dic.startsWith("CZ")) add("Dodavatel má české DIČ, zkontroluj druh dokladu.")
            for ((rate, b, v) in listOf(Triple(21, d.base21, d.vat21), Triple(12, d.base12, d.vat12)))
                if (abs(vatOf(b, rate) - v) > 200) add("Daň $rate % nesedí k základu, zkontroluj ji.")
            if (payer && dateOfEpochDay(d.vatDay).year > dateOfEpochDay(d.taxDate).year + 2) add("Odpočet jde uplatnit nejpozději do konce druhého roku po roce plnění.")
            if (others.any { it.id != d.id && same(it, d) }) add("Doklad s tímhle číslem od stejného dodavatele už tu je.")
        }
        return Check(errors, warnings)
    }

    private fun norm(s: String) = s.filter(Char::isLetterOrDigit).lowercase()
    private fun same(a: ReceivedDoc, b: ReceivedDoc) = norm(a.number).isNotEmpty() && norm(a.number) == norm(b.number) &&
        (norm(a.partner) == norm(b.partner) || cleanDic(a.dic).let { it.isNotEmpty() && it == cleanDic(b.dic) } || a.ico.isNotBlank() && a.ico == b.ico)

    // ---- úhrada ----

    /** Pohyby, kterými mohl být doklad zaplacen: stejná částka, blízké datum a ještě nepatří jinému dokladu. Nejbližší první. */
    fun payments(d: ReceivedDoc, fin: FinanceState, others: List<ReceivedDoc>): List<Transaction> {
        val used = others.filter { it.id != d.id }.mapNotNull { it.transactionId }.toSet()
        val kind = if (d.total < 0) TxKind.INCOME else TxKind.EXPENSE
        // platba do ciziny projde jiným kurzem, než je na dokladu
        val slack = if (d.kind == FOREIGN) abs(d.total) / 20 else 100L
        if (d.total == 0L) return emptyList()
        return fin.transactions.filter {
            it.id !in used && it.kind == kind && fin.currencyOf(it) == "CZK" && abs(it.amount - abs(d.total)) <= slack && payDay(it) - d.taxDate in -60..180
        }.sortedBy { abs(payDay(it) - d.taxDate) }
    }
    fun payDay(t: Transaction): Long = dateOfMillis(t.timestamp).toEpochDay()

    /** Den úhrady; u spárovaného pohybu vždycky podle něj. */
    fun paidDay(d: ReceivedDoc, fin: FinanceState): Long? = d.transactionId?.let { id -> fin.transactions.firstOrNull { it.id == id } }?.let(::payDay) ?: d.paidDate

    // ---- import ----

    /** Doklad ze souboru; [skip] = proč nejde uložit. */
    data class Import(val doc: ReceivedDoc, val notes: List<String>, val skip: String?)

    /** Doklady z ISDOC, Peppol UBL nebo Fakturoid XML ([InvoiceImport.parse]) jako přijaté. */
    fun import(docs: List<InvoiceImport.Doc>, suppliers: List<InvoiceSupplier>, existing: List<ReceivedDoc>, fin: FinanceState): List<Import> {
        val known = existing.toMutableList()
        return docs.mapIndexed { index, s ->
            val inv = s.invoice
            val notes = ArrayList<String>()
            var skip = s.skip
            fun ico(v: String) = v.filter(Char::isDigit).trimStart('0')
            fun mine(p: InvoiceParty) = suppliers.firstOrNull { m -> ico(m.ico).let { it.isNotEmpty() && it == ico(p.ico) } || cleanDic(m.dic).let { it.isNotEmpty() && it == cleanDic(p.dic) } }
            val me = mine(s.client)
            if (mine(s.supplier) != null) skip = "Tohle je tvoje vydaná faktura"
            if (me == null) notes += "Doklad není vystavený na tvoje IČ nebo DIČ"
            if (inv.kind == InvoiceKind.PROFORMA) skip = "Zálohová faktura není daňový doklad"
            val supplier = me ?: suppliers.firstOrNull()
            val payer = supplier?.vatPayer == true
            fun czk(v: Long): Long = when {
                inv.currency == "CZK" -> v
                InvoiceFx.applies(inv) -> InvoiceFx.czk(v, inv)
                else -> { skip = "Chybí kurz ${inv.currency} na Kč"; 0 }
            }
            val t = InvoiceMath.totals(s.items, inv.vatMode)
            val rows = t.vatRows.associateBy { it.rate }
            if (rows.values.any { it.rate !in setOf(0, 12, 21) }) skip = "Neznámá sazba DPH"
            var d = ReceivedDoc(id = -1L - index, supplierId = supplier?.id, partner = s.supplier.name, dic = cleanDic(s.supplier.dic), ico = s.supplier.ico, number = inv.number,
                taxDate = inv.taxDate, paidDate = inv.paidDate.takeIf { s.paidKnown },
                base21 = czk(rows[21]?.base ?: 0), vat21 = czk(rows[21]?.vat ?: 0), base12 = czk(rows[12]?.base ?: 0), vat12 = czk(rows[12]?.vat ?: 0),
                base0 = czk(if (inv.vatMode == VatMode.NONE) t.total else rows[0]?.base ?: 0))
            val abroad = s.supplier.country.uppercase().let { it.isNotBlank() && it != "CZ" } || d.dic.length > 2 && d.dic.take(2).all { it in 'A'..'Z' } && !d.dic.startsWith("CZ")
            val reverse = inv.note.contains("daň odvede", ignoreCase = true)
            if (payer && d.vat == 0L && (abroad || reverse)) {
                d = d.copy(kind = if (abroad) FOREIGN else REVERSE, base21 = d.base0, vat21 = vatOf(d.base0, 21), base0 = 0)
                notes += "Daň přiznáš ty, počítám se sazbou 21 %"
            } else if (abroad && d.vat != 0L) { d = d.copy(kind = NO_DEDUCTION); notes += "Zahraniční daň si tady neodečteš" }
            notes += s.warnings.filterNot { "splatnost" in it }
            val c = check(d, payer, known)
            if (skip == null) skip = c.errors.firstOrNull()
            notes += c.warnings
            payments(d, fin, known).singleOrNull()?.let { p -> d = d.copy(transactionId = p.id, paidDate = payDay(p)); notes += "Spárováno s platbou „${p.title}“" }
            if (skip == null) known += d
            Import(d, notes, skip)
        }
    }
}
