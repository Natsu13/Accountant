package cz.natsu.accountant.data

import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlin.math.abs

/**
 * Přiznání k DPH (DPHDP3) a kontrolní hlášení (DPHKH1) pro EPO za jedno období. Čísla jsou z [TaxReport], jméno, adresa a úřad z [TaxReturn] ([data] = [InvoiceSupplier.taxData]).
 * Vzorce a šablony souborů jsou v [TaxYear] ([rules]).
 * Umí plátce i identifikovanou osobu, jen fyzické osoby. Neumí krácený odpočet, opravy nedobytných pohledávek a dodatečná podání.
 */
class VatReturn(private val supplier: InvoiceSupplier, private val report: TaxReport, data: String, val year: Int, val index: Int, private val rules: TaxYear = TaxYear(TaxRules.YEAR)) {
    private val person = TaxReturn(supplier, TaxReport.Income(0, 0, 0, 0, 0, emptySet()), data, year)
    private val v = report.vat(year, index)
    private val x = report.deduction(year, index)
    private val payer = supplier.vatPayer
    private val dic = ReceivedDocs.cleanDic(supplier.dic)

    /** Vyplněná hodnota pole z [fields]. */
    operator fun get(key: String): String = person[key]

    // ---- faktury bez daně: kam patří, ví jen uživatel ----

    private fun key(d: TaxReport.VatDoc) = "dph.${d.invoice.number}"
    private fun codeKey(d: TaxReport.VatDoc) = "dphkod.${d.invoice.number}"
    private fun zero(line: String) = v.zero.filter { get(key(it)) == line }

    fun fields(): List<TaxReturn.Field> = v.zero.flatMap { d ->
        val name = "Faktura ${d.invoice.number} bez daně"
        listOf(TaxReturn.Field(key(d), name, TaxReturn.Type.CHOICE, options = ZERO)) +
            if (get(key(d)) == REVERSE) listOf(TaxReturn.Field(codeKey(d), "$name – předmět", TaxReturn.Type.CHOICE, options = ReceivedDocs.codes(ReceivedDocs.REVERSE))) else emptyList()
    } + rules.fields.filter { it.vat }.map { it.field(own(it.name)) }
    val fieldsTitle: String get() = if (rules.fields.any { it.vat }) "Doplň k přiznání" else "Faktury bez daně"
    /** Vlastní pole roku má hodnotu pro každé období zvlášť. */
    private fun own(name: String) = "$name.${if (quarter) "q" else ""}${index + 1}"
    private val quarter = report.periods == 4

    // ---- řádky přiznání v celých Kč ----

    /** Řádek přiznání ve větě [part]. */
    private class Line(val no: Int, val label: String, val part: Int, val taxed: Boolean, val base: Long, val vat: Long)

    private fun line(no: Int, label: String, part: Int, taxed: Boolean, base: Long, vat: Long = 0) =
        Line(no, label, part, taxed, TaxReturn.round(base), TaxReturn.round(vat))
    private fun foreign(l: List<ReceivedDoc>, no: Int, label: String) = listOf(
        line(no, "$label 21 %", 1, true, l.sumOf { it.base21 }, l.sumOf { it.vat21 }),
        line(no + 1, "$label 12 %", 1, true, l.sumOf { it.base12 }, l.sumOf { it.vat12 }))

    private val lines: List<Line> = run {
        fun out(rate: Int) = v.rows.firstOrNull { it.rate == rate }
        val (goods, services) = x.a2.partition { it.vatCode == ReceivedDocs.GOODS }
        val (euServices, otherServices) = services.partition { ReceivedDocs.euDic(it.dic) != null }
        val output = listOf(line(1, "Prodej 21 %", 1, true, out(21)?.base ?: 0, out(21)?.vat ?: 0), line(2, "Prodej 12 %", 1, true, out(12)?.base ?: 0, out(12)?.vat ?: 0)) +
            foreign(goods, 3, "Zboží z EU") + foreign(euServices, 5, "Služby z EU") + foreign(x.imports, 7, "Dovoz zboží") +
            foreign(x.b1, 10, "Přenesená daň") + foreign(otherServices, 12, "Ostatní z ciziny")
        fun sold(line: String) = zero(line).sumOf { it.base }
        val free = listOf(line(20, "Zboží do EU", 2, false, sold("20")), line(21, "Služby do EU", 2, false, sold("21")), line(22, "Vývoz", 2, false, sold("22")),
            line(25, "Přenesená daň, dodavatel", 2, false, sold(REVERSE)), line(26, "Ostatní s nárokem na odpočet", 2, false, sold("26")))
        val home = x.b2 + x.b3
        val own = x.a2 + x.imports + x.b1
        fun input(l: List<ReceivedDoc>, no: Int, label: String, b: (ReceivedDoc) -> Long, t: (ReceivedDoc) -> Long) =
            line(no, label, 4, true, l.sumOf { ReceivedDocs.part(b(it), it.percent) }, l.sumOf { ReceivedDocs.part(t(it), it.percent) })
        val deduct = if (!payer) emptyList() else listOf(
            input(home, 40, "Odpočet z nákupů 21 %", { it.base21 }, { it.vat21 }), input(home, 41, "Odpočet z nákupů 12 %", { it.base12 }, { it.vat12 }),
            input(own, 43, "Odpočet daně přiznané za dodavatele 21 %", { it.base21 }, { it.vat21 }), input(own, 44, "Odpočet daně přiznané za dodavatele 12 %", { it.base12 }, { it.vat12 }))
        (output + free + deduct).filter { it.base != 0L || it.vat != 0L }
    }
    private val lists: Map<String, List<Map<String, TaxValue>>> by lazy {
        fun sale(d: TaxReport.VatDoc): Map<String, TaxValue> {
            fun s(rate: Int, f: (TaxReport.VatRow) -> Long) = d.rows.filter { it.rate == rate }.sumOf(f)
            return item(d.invoice.number, d.invoice.taxDate, "CZ", d.dic.drop(2), get(codeKey(d)), 100, s(21) { it.base }, s(21) { it.vat }, s(12) { it.base }, s(12) { it.vat }, d.base)
        }
        /** U nákupů s odpočtem ([share]) se částky krátí podílem pro podnikání. */
        fun buy(d: ReceivedDoc, share: Boolean, eu: Boolean = false): Map<String, TaxValue> {
            fun p(v: Long) = if (share) ReceivedDocs.part(v, d.percent) else v
            val id = if (eu) ReceivedDocs.euDic(d.dic) else "CZ" to ReceivedDocs.cleanDic(d.dic).drop(2)
            return item(d.number, d.taxDate, id?.first.orEmpty(), id?.second.orEmpty(), ReceivedDocs.cleanCode(d), d.percent, p(d.base21), p(d.vat21), p(d.base12), p(d.vat12), p(d.base21) + p(d.base12))
        }
        mapOf("a1" to zero(REVERSE).map(::sale), "a2" to x.a2.map { buy(it, false, true) }, "a4" to v.a4.map(::sale), "a5" to v.a5.map(::sale),
            "b1" to x.b1.map { buy(it, false) }, "b2" to x.b2.map { buy(it, true) }, "b3" to x.b3.map { buy(it, true) })
    }
    private fun item(number: String, date: Long, state: String, dic: String, code: String, share: Int, b21: Long, v21: Long, b12: Long, v12: Long, base: Long) = mapOf("cislo" to TaxValue.of(number), "datum" to TaxValue.of(day(date)),
        "stat" to TaxValue.of(state), "dic" to TaxValue.of(dic), "kod" to TaxValue.of(code), "podil" to TaxValue.of(share.toLong()), "zaklad21" to TaxValue.minor(b21), "dan21" to TaxValue.minor(v21),
        "zaklad12" to TaxValue.minor(b12), "dan12" to TaxValue.minor(v12), "zaklad" to TaxValue.minor(base))

    /** Údaje pro vzorce a šablony ([TaxRules.VAT_INPUTS]). */
    private fun scope(today: String = ""): TaxScope {
        val vars = HashMap<String, TaxValue>()
        listOf("jmeno", "prijmeni", "titul", "ulice", "cp", "co", "psc", "obec", "email", "fu", "nace").forEach { vars[it] = TaxValue.of(person[it]) }
        vars["telefon"] = TaxValue.of(person["tel"].filter { it.isDigit() || it == '+' }); vars["fuKraj"] = TaxValue.of(TaxOffices.taxAuthority(person["fu"]).orEmpty())
        vars["rok"] = TaxValue.of(year.toLong()); vars["dnes"] = TaxValue.of(today); vars["dic"] = TaxValue.of(dic.drop(2)); vars["platce"] = TaxValue.of(payer)
        vars["mesic"] = TaxValue.of(if (quarter) "" else "${index + 1}"); vars["ctvrt"] = TaxValue.of(if (quarter) "${index + 1}" else "")
        listOf(1, 2, 4).forEach { p -> vars["cast$p"] = TaxValue.of(lines.any { it.part == p }) }
        // Řádek, na kterém nic není, je prázdný a do souboru se nedostane
        TaxRules.VAT_INPUTS.filter { it.name.startsWith("r") && it.name.getOrNull(1)?.isDigit() == true }.forEach { vars[it.name] = TaxValue.of("") }
        lines.forEach { l -> vars["r${l.no}zaklad"] = TaxValue.of(l.base); if (l.taxed) vars["r${l.no}dan"] = TaxValue.of(l.vat) }
        rules.fields.filter { it.vat }.forEach { vars[it.name] = TaxReturn.value(it.type, get(own(it.name))) }
        return TaxScope(vars, lists, rules.formulas(true))
    }
    private val scope by lazy { scope() }
    private val broken = LinkedHashSet<String>()
    private fun kcv(name: String): Long = try { scope[name].num.dSetScale(0, Rounding.HALF_UP).dLongExact() } catch (e: TaxFormulaError) { broken += e.message!!; 0 }

    /** kladné = k zaplacení, záporné = nadměrný odpočet */
    val toPay: Long get() = kcv("vysledekDph")

    /** Je co uvést v kontrolním hlášení; prázdné se nepodává. */
    val hasControl: Boolean = payer && (v.a4.isNotEmpty() || v.a5.isNotEmpty() || zero(REVERSE).isNotEmpty() || x.a2.isNotEmpty() || x.b1.isNotEmpty() || x.b2.isNotEmpty() || x.b3.isNotEmpty())
    /** Je co ukázat: plátce vždy, ostatní jen s daní z ciziny. */
    val needed: Boolean = payer || kcv("danVystup") != 0L

    // ---- kontroly ----

    private fun custom(file: String) = buildList {
        if (file in rules.closed) add("Soubor za rok $year ještě není připravený.")
        rules.checks.filter { it.file == file }.forEach { c -> try { if (scope.eval(c.formula).yes) add(c.text) } catch (e: TaxFormulaError) { add("Chyba v pravidlech pro rok $year: ${e.message}") } }
    }
    val problems: List<String> by lazy { custom("dph") + common }
    private val common: List<String> by lazy {
        TaxRules.VAT_STEPS.forEach { kcv(it.name) }
        buildList {
            broken.forEach { add("Chyba v pravidlech pro rok $year: $it") }
            if (year < 2024) add("Soubory umím od roku 2024, dřív platily jiné sazby.")
            if (!Regex("CZ\\d{9,10}").matches(dic)) add("Doplň svoje DIČ v nastavení fakturace. Soubory umím jen pro fyzickou osobu (CZ a 9 nebo 10 číslic).")
            if (person["jmeno"].isBlank() || person["prijmeni"].isBlank()) add("Doplň jméno a příjmení v Přiznání a pojištění.")
            if (TaxOffices.taxAuthority(person["fu"]) == null) add("Vyber finanční úřad v Přiznání a pojištění.")
            if (v.missing.isNotEmpty()) add("Chybí kurz ${v.missing.joinToString(", ")}, částky by nebyly úplné.")
            v.rows.filter { it.rate != 21 && it.rate != 12 }.forEach { add("Sazbu ${it.rate} % do přiznání dát neumím, zkontroluj faktury.") }
            v.zero.filter { d -> ZERO.drop(1).none { it.first == get(key(d)) } }.forEach { add("Faktura ${it.invoice.number}: vyber, proč je bez daně.") }
            if (zero("50").isNotEmpty()) add("Osvobozené plnění bez nároku na odpočet může odpočet krátit, to neumím. Přiznání vyplň v EPO ručně.")
            x.a2.filter { it.vatCode == ReceivedDocs.GOODS && ReceivedDocs.euDic(it.dic) == null }.forEach { add("Doklad ${it.number}: u zboží z EU doplň DIČ dodavatele.") }
            if (!payer && x.b1.isNotEmpty()) add("Tuzemská přenesená daň se týká jen plátců, oprav druh u dokladu ${x.b1.first().number}.")
        }
    }
    val controlProblems: List<String> by lazy {
        custom("kh") + common + buildList {
            zero(REVERSE).forEach { d ->
                if (!ReceivedDocs.czechDic(d.dic)) add("Faktura ${d.invoice.number}: u přenesené daně musí mít odběratel české DIČ.")
                if (ReceivedDocs.SUBJECTS.none { it.first == get(codeKey(d)) }) add("Faktura ${d.invoice.number}: vyber předmět plnění.")
            }
            x.b1.forEach { d ->
                if (!ReceivedDocs.czechDic(d.dic)) add("Doklad ${d.number}: doplň české DIČ dodavatele.")
                if (ReceivedDocs.cleanCode(d).isEmpty()) add("Doklad ${d.number}: vyber předmět plnění.")
            }
            v.a4.filter { !ReceivedDocs.czechDic(it.dic) }.forEach { add("Faktura ${it.invoice.number}: DIČ odběratele není platné.") }
            x.b3.filter { abs(it.total) > TaxReport.CONTROL_LIMIT }.forEach { add("Doklad ${it.number} je nad 10 000 Kč, doplň české DIČ dodavatele.") }
            if ((v.a4.map { it.dic } + zero(REVERSE).map { it.dic } + (x.b1 + x.b2).map { ReceivedDocs.cleanDic(it.dic) }).any { it == dic }) add("Některý doklad má jako protistranu tvoje vlastní DIČ.")
        }
    }

    // ---- přehled ----

    fun section(): TaxReport.Section = TaxReport.Section("Přiznání k DPH", lines.map { l ->
        TaxReport.Row("ř. ${l.no} ${l.label}", if (!l.taxed) TaxReturn.money(l.base) else "${TaxReturn.money(l.base)} + ${TaxReturn.money(l.vat)}")
    } + TaxReport.Row(if (toPay < 0) "Nadměrný odpočet (ř. 65)" else "K zaplacení (ř. 64)", TaxReturn.money(abs(toPay)), strong = true) + rules.extras.filter { it.vat && it.show == "dph" }.map { TaxReport.Row(it.label, TaxReturn.money(kcv(it.name))) }, buildList {
        add("Podává se do 25. dne po skončení období, i když je nulové." .takeIf { payer } ?: "Identifikovaná osoba podává přiznání do 25. dne po měsíci, ve kterém jí vznikla daň.")
        if (zero("20").isNotEmpty() || zero("21").isNotEmpty()) add("Za dodání do EU podej i souhrnné hlášení, to aplikace neumí.")
        add("Neumí: krácený odpočet, opravy nedobytných pohledávek, prodej na dálku do EU a dodatečné přiznání. Nákup majetku doplň do ř. 47.")
    })

    fun controlSection(): TaxReport.Section {
        fun docs(l: List<ReceivedDoc>, share: Boolean) = l.sumOf { d -> (d.base21 + d.base12).let { if (share) ReceivedDocs.part(it, d.percent) else it } }
        fun row(name: String, count: Int, base: Long) = TaxReport.Row(name, TaxReturn.money(TaxReturn.round(base)), "dokladů: $count").takeIf { count > 0 }
        val reverse = zero(REVERSE)
        return TaxReport.Section("Kontrolní hlášení", listOfNotNull(
            row("A.1 Přenesená daň, dodavatel", reverse.size, reverse.sumOf { it.base }), row("A.2 Nákupy z ciziny", x.a2.size, docs(x.a2, false)),
            row("A.4 Prodej nad 10 000 Kč", v.a4.size, v.a4.sumOf { it.base }), row("A.5 Ostatní prodej", v.a5.size, v.a5.sumOf { it.base }),
            row("B.1 Přenesená daň, odběratel", x.b1.size, docs(x.b1, false)), row("B.2 Nákupy nad 10 000 Kč", x.b2.size, docs(x.b2, true)), row("B.3 Ostatní nákupy", x.b3.size, docs(x.b3, true)),
        ), if (hasControl) listOf("Základy daně podle oddílů. Podává se do 25. dne po skončení období.") else listOf("Za tohle období není co vykázat, hlášení se nepodává."))
    }

    // ---- soubory ----

    private val suffix = if (quarter) "$year-q${index + 1}" else "$year-${(index + 1).toString().padStart(2, '0')}"
    val fileName get() = "dph-priznani-$suffix.xml"
    val controlFileName get() = "dph-kontrolni-hlaseni-$suffix.xml"

    private fun day(d: Long) = dateOfEpochDay(d).let { "${it.dayOfMonth.toString().padStart(2, '0')}.${it.monthValue.toString().padStart(2, '0')}.${it.year}" }

    /** Řádné přiznání k DPH; [today] = den vyhotovení (epoch day). */
    fun xml(today: Long): String {
        check(problems.isEmpty()) { problems.first() }
        return TaxTemplate.render(rules.template("dph"), scope(day(today)))
    }

    /** Řádné kontrolní hlášení; [today] = den vyhotovení (epoch day). */
    fun controlXml(today: Long): String {
        check(controlProblems.isEmpty()) { controlProblems.first() }
        check(hasControl) { "Za tohle období není co vykázat." }
        return TaxTemplate.render(rules.template("kh"), scope(day(today)))
    }

    /** Soubor bez kontrol, pro náhled v editoru. */
    internal fun render(id: String, today: Long) = TaxTemplate.render(rules.template(id), scope(day(today)))
    internal fun test(formula: String) = scope.eval(formula)
    /** Hodnoty všech vzorců pro editor: název → výsledek nebo chyba. */
    internal fun results(): Map<String, Result<TaxValue>> = rules.formulas(true).keys.associateWith { k -> try { Result.success(scope[k]) } catch (e: TaxFormulaError) { Result.failure(e) } }

    companion object {
        private const val REVERSE = "25"
        /** Důvody nulové daně; hodnota = řádek přiznání. */
        private val ZERO = listOf("" to "Vyber", "21" to "Služba do EU (ř. 21)", "20" to "Zboží do EU (ř. 20)", "22" to "Vývoz mimo EU (ř. 22)", REVERSE to "Přenesená daň v Česku (ř. 25)",
            "26" to "Jiné s nárokem na odpočet (ř. 26)", "50" to "Osvobozené bez nároku na odpočet (ř. 50)", "0" to "Není předmětem daně, nikam nepatří")
    }
}
