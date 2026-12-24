package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import cz.natsu.accountant.num.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Přiznání k dani z příjmů fyzických osob (EPO, DPFDP7), přehled OSVČ pro ČSSZ (OSVC2026) a podklad přehledu pro zdravotní pojišťovnu za jeden rok.
 * Příjmy a výdaje z podnikání jsou z [TaxReport], zbytek vyplní uživatel ([form]); hodnoty jsou v [InvoiceSupplier.taxData].
 * Částky, vzorce výpočtu a šablony souborů jsou v [TaxYear] ([rules]), tady se jen připraví údaje, zkontrolují a ukážou.
 */
class TaxReturn(val supplier: InvoiceSupplier, private val income: TaxReport.Income, data: String, val year: Int = YEAR, private val rules: TaxYear = TaxYear(year)) {
    enum class Type { TEXT, NUMBER, MONEY, BOOL, CHOICE }
    data class Field(val key: String, val label: String, val type: Type = Type.TEXT, val hint: String = "", val options: List<Pair<String, String>> = emptyList())
    data class Group(val title: String, val fields: List<Field>, val note: String = "")

    private val values: Map<String, String> = read(data)

    /** Hodnota pole; nevyplněné jméno a adresa se předvyplní z dodavatele. */
    operator fun get(key: String): String = values[storeKey(key, year)] ?: defaults[key].orEmpty()
    private fun on(key: String) = get(key) == "1"
    private fun kc(key: String): Long = amount(get(key)) ?: 0
    private fun months(key: String): Int = get(key).trim().toIntOrNull()?.coerceIn(0, 12) ?: 0

    private val defaults: Map<String, String> by lazy {
        val name = supplier.name.trim().split(Regex("\\s+")).filter { !it.endsWith(".") }
        val street = Regex("^(.*?)\\s*(\\d+)(?:/(\\w+))?$").find(supplier.street.trim())
        mapOf(
            "jmeno" to name.dropLast(1).joinToString(" "), "prijmeni" to name.lastOrNull().orEmpty(),
            "ulice" to (street?.groupValues?.get(1) ?: supplier.street), "cp" to street?.groupValues?.get(2).orEmpty(), "co" to street?.groupValues?.get(3).orEmpty(),
            "psc" to supplier.zip, "obec" to supplier.city, "tel" to supplier.phone, "email" to supplier.email, "cinnost" to "H",
            "rc" to supplier.dic.filter(Char::isDigit).takeIf { supplier.dic.uppercase().startsWith("CZ") && birth(it) != null }.orEmpty(),
        ) + (1..CHILDREN).associate { "d${it}poradi" to minOf(it, 3).toString() }
    }

    // ---- formulář ----

    fun form(): List<Group> = buildList {
        val money = Type.MONEY
        add(Group("O tobě", listOf(
            Field("jmeno", "Jméno"), Field("prijmeni", "Příjmení"), Field("titul", "Titul"),
            Field("rc", "Rodné číslo", hint = "bez lomítka i s ním"), Field("ulice", "Ulice trvalého pobytu"),
            Field("cp", "Číslo popisné", Type.NUMBER), Field("co", "Číslo orientační"), Field("psc", "PSČ", Type.NUMBER), Field("obec", "Obec"),
            Field("tel", "Telefon"), Field("email", "E-mail"),
            Field("fu", "Finanční úřad – územní pracoviště", Type.CHOICE, options = listOf("" to "Vyber") + TaxOffices.taxOffices),
            Field("nace", "Kód hlavní činnosti (CZ-NACE)", Type.NUMBER, "najdeš ho ve své registraci k dani nebo v ARES, například 620100"),
            Field("ossz", "Správa sociálního zabezpečení", Type.CHOICE, options = listOf("" to "Vyber") + TaxOffices.socialOffices),
            Field("vs", "Variabilní symbol pro ČSSZ", Type.NUMBER, "ten, pod kterým platíš zálohy na důchodové pojištění"),
            Field("zp", "Zdravotní pojišťovna", Type.CHOICE, options = listOf("" to "Vyber") + INSURERS),
        ), "Uloží se k tvým údajům pro fakturaci a při synchronizaci se šifruje."))
        add(Group("Podnikání v roce $year", buildList {
            add(Field("cinnost", "Činnost", Type.CHOICE, options = listOf("H" to "Hlavní, celý rok", "V" to "Vedlejší, celý rok", "M" to "Různě po měsících")))
            if (get("cinnost") == "M") MONTHS.forEachIndexed { i, m ->
                add(Field("m${i + 1}", m, Type.CHOICE, options = listOf("" to "Nepodnikal(a) jsem", "H" to "Hlavní", "V" to "Vedlejší")))
            }
            if (side > 0) addAll(REASONS.map { (k, l) -> Field(k, "Vedlejší, protože: $l", Type.BOOL) })
            if (side > 0) add(Field("prihlaska", "Přihlásit se k důchodovému pojištění dobrovolně", Type.BOOL, "platí se pak i při nízkém zisku a nejde vzít zpět"))
            if (main > 0) add(Field("zacatek", "Začínající podnikatel (nižší minimum)", Type.BOOL,
                "hlavní činnost zahájená v posledních 3 letech, když jsi 20 let předtím nepodnikal(a)"))
            add(Field("prijmyRucne", "Příjmy – jiná částka", money, "prázdné = ${money(appIncome)} z aplikace"))
            add(Field("vydajeRucne", "Výdaje – jiná částka", money, "prázdné = ${money(appExpenses)}"))
            add(Field("zalohyDan", "Zaplacené zálohy na daň", money))
            add(Field("zalohySoc", "Zaplacené zálohy na důchodové pojištění", money, "za měsíce roku $year, bez nemocenského a doplatků"))
            add(Field("zalohyZp", "Zaplacené zálohy na zdravotní pojištění", money, "za měsíce roku $year, bez doplatků"))
            add(Field("zpMesice", "Měsíce u téhle zdravotní pojišťovny", Type.NUMBER, "prázdné = $all, vyplň jen při změně pojišťovny během roku"))
            add(Field("zpMinimum", "Měsíce s minimem u zdravotního pojištění", Type.NUMBER,
                "prázdné = ${minOf(main, healthMonths)}; nepočítej celé měsíce, kdy jsi měl(a) aspoň minimální mzdu v zaměstnání, platil za tebe stát (student, důchodce, rodičovská), " +
                    "bral(a) jsi nemocenskou jako OSVČ, měl(a) průkaz ZTP nebo celodenně pečoval(a) o dítě do 7 let"))
        }))
        add(Group("Zaměstnání", buildList {
            add(Field("zamPrijem", "Hrubé příjmy ze zaměstnání", money, "z potvrzení od všech zaměstnavatelů"))
            if (kc("zamPrijem") > 0) {
                add(Field("zamZalohy", "Sražené zálohy na daň", money, "po slevách"))
                add(Field("zamBonusy", "Vyplacené daňové bonusy", money))
                add(Field("zamVz", "Vyměřovací základ pro sociální pojištění", money, "jen když by se zaměstnání a podnikání dohromady dostaly nad ${money(kcv("maxSoc"))}"))
            }
        }))
        add(Group("Odečty od základu daně", buildList {
            add(Field("dary", "Dary", money))
            add(Field("uroky", "Úroky z úvěru na bydlení", money))
            if (kc("uroky") > 0) {
                add(Field("urokyMesice", "Počet měsíců placení úroků", Type.NUMBER))
                add(Field("urokyStare", "Bydlení pořízené před rokem 2021", Type.BOOL, "limit ${money(kcv("limitUrokyStare"))} místo ${money(kcv("limitUroky"))}"))
            }
            add(Field("penzijni", "Penzijní spoření", money, "částka k odečtení z potvrzení"))
            add(Field("zivotni", "Životní pojištění", money))
            add(Field("dip", "Dlouhodobý investiční produkt", money))
            add(Field("pece", "Pojištění dlouhodobé péče", money))
            add(Field("ztrata", "Daňová ztráta z minulých let", money))
        }))
        add(Group("Slevy na dani", buildList {
            add(Field("manzel", "Manžel/ka – počet měsíců", Type.NUMBER, "vlastní příjem nejvýš ${money(kcv("prijemManzel"))} a péče o dítě do 3 let"))
            if (months("manzel") > 0) {
                add(Field("manzelJmeno", "Jméno manžela/ky")); add(Field("manzelPrijmeni", "Příjmení manžela/ky")); add(Field("manzelRc", "Rodné číslo manžela/ky"))
                add(Field("manzelZtp", "Má průkaz ZTP/P", Type.BOOL))
            }
            add(Field("inv12", "Invalidita 1. nebo 2. stupně – měsíce", Type.NUMBER))
            add(Field("inv3", "Invalidita 3. stupně – měsíce", Type.NUMBER))
            add(Field("ztp", "Průkaz ZTP/P – měsíce", Type.NUMBER))
        }, "Základní sleva ${money(kcv("kcPoplatnik"))} se započítá sama."))
        add(Group("Děti", buildList {
            for (i in 1..CHILDREN) {
                if (i > 1 && get("d${i - 1}prijmeni").isBlank()) break
                add(Field("d${i}jmeno", "$i. jméno")); add(Field("d${i}prijmeni", "$i. příjmení"))
                if (get("d${i}prijmeni").isBlank()) continue
                add(Field("d${i}rc", "$i. rodné číslo"))
                add(Field("d${i}poradi", "$i. uplatnit jako", Type.CHOICE, options = listOf("1" to "První dítě", "2" to "Druhé dítě", "3" to "Třetí a další", "0" to "Neuplatňuji")))
                add(Field("d${i}mesice", "$i. počet měsíců", Type.NUMBER)); add(Field("d${i}ztp", "$i. má průkaz ZTP/P", Type.BOOL))
            }
        }))
        add(Group("Rok ${year + 1} a přeplatek", listOf(
            Field("pristi", "Činnost v roce ${year + 1}", Type.CHOICE, options = listOf("" to "Stejná jako teď", "H" to "Hlavní", "V" to "Vedlejší")),
            Field("pristiPausal", "Budu v paušální dani", Type.BOOL),
            Field("preplatek", "Přeplatek na pojištění", Type.CHOICE, options = listOf("" to "Použít na další zálohy", "U" to "Vrátit na účet")),
        ) + if (get("preplatek") == "U") listOf(Field("ucet", "Číslo účtu", hint = "například 123456789/0800")) else emptyList()))
        rules.fields.filter { !it.vat }.let { l -> if (l.isNotEmpty()) add(Group("Další údaje pro rok $year", l.map { it.field() })) }
    }

    // ---- podnikání ----

    private val monthKinds: String = when (get("cinnost")) {
        "V" -> "V".repeat(12)
        "M" -> (1..12).joinToString("") { get("m$it").ifEmpty { "-" } }
        else -> "H".repeat(12)
    }
    val main: Int = monthKinds.count { it == 'H' }
    val side: Int = monthKinds.count { it == 'V' }
    private val all get() = main + side
    private val percent = supplier.taxExpenses

    private class Child(val name: String, val surname: String, val rc: String, val order: Int, val months: Int, val ztp: Boolean)
    private val children = (1..CHILDREN).filter { get("d${it}prijmeni").isNotBlank() }.map { i ->
        Child(get("d${i}jmeno").trim(), get("d${i}prijmeni").trim(), digits(get("d${i}rc")), get("d${i}poradi").toIntOrNull() ?: 1, months("d${i}mesice"), on("d${i}ztp"))
    }
    private val nextKind = get("pristi").ifEmpty { if (main > 0 && monthKinds.last { it != '-' } == 'H') "H" else "V" }

    private fun count(key: String, default: Int, max: Int) = (get(key).trim().toIntOrNull() ?: default).coerceIn(0, max)
    /** ř. 5: měsíce podnikání u téhle pojišťovny. */
    private val healthMonths: Int = count("zpMesice", all, all)
    /** ř. 6: měsíce, kdy platí minimální vyměřovací základ. */
    private val healthMin: Int = count("zpMinimum", minOf(main, healthMonths), healthMonths)

    // ---- výpočet ----

    /** Údaje pro vzorce a šablony ([TaxRules.INPUTS]). */
    private val inputs: Map<String, TaxValue> by lazy {
        fun num(v: Int) = TaxValue.of(v.toLong())
        val m = HashMap<String, TaxValue>()
        fun put(k: String, v: TaxValue) { m[k] = v }
        listOf("jmeno", "prijmeni", "titul", "rc", "ulice", "cp", "co", "psc", "obec", "email", "fu", "nace", "ossz", "vs", "zp", "manzelJmeno", "manzelPrijmeni", "manzelRc", "preplatek").forEach { put(it, TaxValue.of(get(it))) }
        MONEY.forEach { k -> put(k, amount(get(k))?.let { TaxValue.of(it) } ?: TaxValue.of("")) }
        // jednotka bývala i u důvodu „péče o závislou osobu“, který měl stejný klíč
        if (get("pece") == "1") put("pece", TaxValue.of(""))
        listOf("manzel", "inv12", "inv3", "ztp", "urokyMesice").forEach { put(it, num(months(it))) }
        (listOf("zacatek", "prihlaska", "urokyStare", "manzelZtp", "pristiPausal") + REASONS.map { it.first }).forEach { put(it, TaxValue.of(on(it))) }
        put("rok", num(year)); put("dnes", TaxValue.of("")); put("narozeni", TaxValue.of(birth(get("rc")).orEmpty()))
        put("telefon", TaxValue.of(get("tel").filter { it.isDigit() || it == '+' })); put("fuKraj", TaxValue.of(TaxOffices.taxAuthority(get("fu")).orEmpty()))
        put("procento", num(percent.coerceAtLeast(0))); put("prijmyApp", TaxValue.of(round(income.income))); put("vydajeApp", TaxValue.of(round(income.expenses)))
        put("hlavni", num(main)); put("vedlejsi", num(side)); put("mesiceZp", num(healthMonths)); put("mesiceMinimum", num(healthMin)); put("dalsiCinnost", TaxValue.of(nextKind))
        for ((k, c, n) in listOf(Triple("hl", 'H', main), Triple("ve", 'V', side))) for (i in 1..13)
            put("$k$i", TaxValue.of(if (if (i == 13) n == 12 else n < 12 && monthKinds[i - 1] == c) "A" else ""))
        account().let { a -> put("ucetPred", TaxValue.of(a?.first.orEmpty())); put("ucetCislo", TaxValue.of(a?.second.orEmpty())); put("ucetBanka", TaxValue.of(a?.third.orEmpty())) }
        rules.fields.filter { !it.vat }.forEach { put(it.name, value(it.type, get(it.name))) }
        m
    }
    private fun scope(today: String = "") = TaxScope(inputs + ("dnes" to TaxValue.of(today)), mapOf("deti" to children.map { c ->
        mapOf("dJmeno" to TaxValue.of(c.name), "dPrijmeni" to TaxValue.of(c.surname), "dRc" to TaxValue.of(c.rc), "dPoradi" to TaxValue.of(c.order.toLong()), "dMesice" to TaxValue.of(c.months.toLong()), "dZtp" to TaxValue.of(c.ztp))
    }), rules.formulas(false))
    private val scope by lazy { scope() }

    /** Chyby ve vzorcích roku; nesmí shodit obrazovku, jen zablokují soubory. */
    private val broken = LinkedHashSet<String>()
    /** Výsledek vzorce v celých Kč ([TaxRules.STEPS]). */
    private fun kcv(name: String): Long = try { scope[name].num.dSetScale(0, Rounding.HALF_UP).dLongExact() } catch (e: TaxFormulaError) { broken += e.message!!; 0 }
    private fun yes(name: String): Boolean = try { scope[name].yes } catch (e: TaxFormulaError) { broken += e.message!!; false }
    /** Výsledek vzorce v haléřích. */
    private fun minor(name: String): Long = try { scope[name].num.dMovePointRight(2).dSetScale(0, Rounding.HALF_UP).dLongExact() } catch (e: TaxFormulaError) { broken += e.message!!; 0 }

    private val appIncome = round(income.income)
    private val appExpenses: Long get() = kcv("vydajeAuto")
    val business: Long get() = kcv("prijmy")
    val expenses: Long get() = kcv("vydaje")
    /** ř. 113 přílohy č. 1 a ř. 20 přehledu */
    val profit: Long get() = kcv("zisk")
    /** ř. 91: kladné = doplatek, záporné = přeplatek */
    val taxToPay: Long get() = kcv("doplatekDan")
    /** ř. 34: kladné = doplatek, záporné = přeplatek */
    val socialToPay: Long get() = kcv("doplatekSoc")
    val nextAdvance: Long get() = kcv("dalsiZaloha")
    val healthInsurance: Long get() = kcv("pojistneZp")
    /** kladné = doplatek, záporné = přeplatek */
    val healthToPay: Long get() = kcv("doplatekZp")
    /** Kdo nemá povinné minimum (vedlejší činnost, platí za něj stát), od roku 2026 zálohy neplatí. */
    val healthAdvance: Long get() = kcv("dalsiZalohaZp")

    // ---- kontroly ----

    private fun common(file: String): List<String> = buildList {
        if (file in rules.closed) add("Soubor za rok $year ještě není připravený.")
        rules.checks.filter { it.file == file }.forEach { c -> try { if (scope.eval(c.formula).yes) add(c.text) } catch (e: TaxFormulaError) { add("Chyba v pravidlech pro rok $year: ${e.message}") } }
        if (percent == TaxExpenses.FLAT_TAX) add("Máš nastavenou paušální daň, při ní se přiznání ani přehled obvykle nepodává. Když ho podat musíš, změň uplatňování výdajů v nastavení.")
        // Projde celý výpočet, aby se chyby ve vzorcích našly všechny
        TaxRules.values(false).forEach { d -> try { scope[d.name].text } catch (e: TaxFormulaError) { broken += e.message!! } }
        broken.forEach { add("Chyba v pravidlech pro rok $year: $it") }
        if (get("jmeno").isBlank() || get("prijmeni").isBlank()) add("Chybí jméno nebo příjmení.")
        if (birth(get("rc")) == null) add("Rodné číslo chybí nebo není platné.")
        if (get("cp").isBlank() || get("obec").isBlank() || digits(get("psc")).length != 5) add("Doplň adresu: číslo popisné, obec a PSČ.")
        if (all == 0) add("Vyber aspoň jeden měsíc, kdy jsi podnikal(a).")
        if (income.missing.isNotEmpty() && amount(get("prijmyRucne")) == null) add("Chybí kurz ${income.missing.joinToString(", ")}, příjmy by nebyly úplné.")
        form().flatMap { it.fields }.filter { it.type == Type.MONEY && get(it.key).isNotBlank() && amount(get(it.key)) == null }.forEach { add("${it.label}: „${get(it.key)}“ není částka.") }
    }

    /** Co brání vytvoření přiznání. */
    val taxProblems: List<String> by lazy {
        val interest = kcv("uroky"); val base = kcv("zakladDane")
        common("dpf") + buildList {
            if (TaxOffices.taxAuthority(get("fu")) == null) add("Vyber finanční úřad.")
            if (digits(get("nace")).length !in 4..6) add("Doplň kód hlavní činnosti.")
            if (kcv("penze") > kcv("limitPenze")) add("Penzijní spoření, životní pojištění, investiční produkt a dlouhodobá péče jdou odečíst dohromady nejvýš do ${money(kcv("limitPenze"))}.")
            if (interest > 0) {
                val m = months("urokyMesice")
                if (m == 0) add("Doplň počet měsíců placení úroků.")
                else kcv(if (on("urokyStare")) "limitUrokyStare" else "limitUroky").let { l -> if (interest > l * m / 12) add("Úroky jdou odečíst nejvýš do ${money(l * m / 12)}.") }
            }
            if (kc("dary") > 0) {
                if (kc("dary") > base * 30 / 100) add("Dary jdou odečíst nejvýš do 30 % základu daně, tedy ${money(base * 30 / 100)}.")
                if (kc("dary") < 1_000 && kc("dary") * 50 <= base) add("Dary musí být aspoň 1 000 Kč nebo přes 2 % základu daně.")
            }
            if (months("manzel") > 0 && (get("manzelPrijmeni").isBlank() || get("manzelJmeno").isBlank() || birth(get("manzelRc")) == null)) add("Doplň jméno a platné rodné číslo manžela/ky.")
            children.forEach { c -> if (c.name.isBlank() || birth(c.rc) == null) add("Dítě ${c.surname}: doplň jméno a platné rodné číslo.") }
            children.filter { it.order > 0 }.forEach { c -> if (c.months == 0) add("Dítě ${c.surname}: doplň počet měsíců.") }
        }
    }
    val socialProblems: List<String> by lazy {
        common("cssz") + buildList {
            if (TaxOffices.socialOffices.none { it.first == get("ossz") }) add("Vyber správu sociálního zabezpečení.")
            if (digits(get("vs")).length !in 8..10) add("Doplň variabilní symbol pro ČSSZ.")
            if (side > 0 && REASONS.none { on(it.first) }) add("Označ, proč je činnost vedlejší.")
            if (socialToPay < 0 && get("preplatek") == "U" && account() == null) add("Doplň číslo účtu pro vrácení přeplatku.")
        }
    }

    val healthProblems: List<String> by lazy {
        common("zp") + buildList {
            if (INSURERS.none { it.first == get("zp") }) add("Vyber zdravotní pojišťovnu.")
            listOf("zpMesice" to all, "zpMinimum" to healthMonths).forEach { (k, max) ->
                val v = get(k).trim()
                if (v.isNotEmpty() && v.toIntOrNull()?.let { it in 0..max } != true) add("${if (k == "zpMesice") "Měsíce u zdravotní pojišťovny" else "Měsíce s minimem"}: zadej číslo 0 až $max.")
            }
        }
    }

    val taxNotes: List<String> by lazy {
        buildList {
            val childCredit = kcv("slevaDeti"); val childUsed = kcv("slevaDetiPouzita"); val lossUsed = kcv("ztrataPouzita")
            (rules.note.ifEmpty { TaxRules.TAX_NOTE.takeIf { year == YEAR } })?.let { add(it) }
            if (percent == TaxExpenses.ACTUAL) add("Při skutečných výdajích doplň ve formuláři tabulku majetku a dluhů (příloha č. 1, oddíl D), aplikace ji nevede.")
            if (childCredit > childUsed && kcv("bonus") == 0L && !yes("bonusNarok")) add("Daňový bonus na děti nevychází, příjmy nedosáhly ${money(kcv("bonusPrijem"))}.")
            if (profit < 0) add("Podnikání je ve ztrátě ${money(-profit)}, jde ji odečíst v dalších letech.")
            if (kc("ztrata") > lossUsed) add("Ze ztráty minulých let se využilo jen ${money(lossUsed)}.")
            if (listOf("zamPrijem", "dary", "uroky", "penzijni", "zivotni", "dip", "pece").any { kc(it) > 0 } || children.isNotEmpty()) add("K přiznání přilož potvrzení, ze kterých jsi částky opsal(a).")
            if (income.paidProformas > 0) add("Uhrazené zálohové faktury (${income.paidProformas}) v příjmech nejsou, zkontroluj je.")
            add("Neumí: příjmy ze zahraničí, z nájmu, z prodeje majetku a kapitálu, spolupracující osoby a účetnictví. Když je máš, doplň je ve formuláři.")
        }
    }
    val socialNotes: List<String> by lazy {
        buildList {
            if (side > 0 && !yes("vedlejsiUcast")) add("Z vedlejší činnosti se za rok $year pojistné neplatí, zisk nedosáhl rozhodné částky.")
            add("Neumí: měsíce s nemocenskou nebo mateřskou a slevu pro pracující důchodce. Když se tě týkají, vyplň přehled na ePortálu ČSSZ.")
        }
    }
    val healthNotes: List<String> by lazy {
        buildList {
            add("Zdravotní pojišťovny nemají společný soubor pro načtení. Částky opiš do formuláře v portálu své pojišťovny, přehled se podává jen elektronicky.")
            if (healthMonths < all) add("Zbylé měsíce patří do přehledu pro druhou pojišťovnu.")
            if (healthToPay in -199L..-1L) add("Přeplatek do 200 Kč pojišťovna nevrací, použije ho na další zálohy.")
            if (healthToPay > 0) add("Doplatek je splatný do 8 dnů od podání přehledu.")
            if (nextKind != "H" && !on("pristiPausal")) add("Zálohy v roce ${year + 1} neplatíš jen v měsících, kdy pro tebe neplatí minimum. Pojistné pak doplatíš po podání přehledu.")
            if (nextKind == "H") add("Nejnižší záloha v roce ${year + 1} je ${money(kcv("minZalohaZp"))}. Když pro tebe minimum neplatí, zálohy platit nemusíš.")
        }
    }

    // ---- přehled výpočtu ----

    fun taxSection(): TaxReport.Section = TaxReport.Section("Daň z příjmů $year", listOf("zamPrijem", "ztrataPouzita", "odecty", "slevaDeti", "bonus").associateWith { kcv(it) }.let { v -> listOfNotNull(
        row("Příjmy z podnikání", business), row(if (percent > 0) "Výdaje $percent %" else "Výdaje", expenses),
        row("Příjmy ze zaměstnání", v["zamPrijem"]!!).takeIf { v["zamPrijem"] != 0L }, row("Základ daně", kcv("zakladDane"), "ř. 42"),
        row("Ztráta z minulých let", -v["ztrataPouzita"]!!).takeIf { v["ztrataPouzita"] != 0L }, row("Odečty", -v["odecty"]!!, "ř. 54").takeIf { v["odecty"] != 0L },
        row("Zaokrouhlený základ", kcv("zaokrouhleny"), "ř. 56"), row("Daň", kcv("dan"), "ř. 60"), row("Slevy na dani", -minOf(kcv("slevy"), kcv("dan")), "nárok ${money(kcv("slevy"))}"),
        row("Sleva na děti", -kcv("slevaDetiPouzita"), "ř. 73").takeIf { v["slevaDeti"] != 0L }, row("Daňový bonus", v["bonus"]!!, "ř. 76").takeIf { v["bonus"] != 0L },
        row("Zaplacené zálohy", -(kc("zamZalohy") + kc("zalohyDan"))).takeIf { kc("zamZalohy") + kc("zalohyDan") > 0 },
        row("Vyplacené bonusy", kc("zamBonusy")).takeIf { kc("zamBonusy") > 0 }, result(taxToPay, "ř. 91"),
    ) } + extra("dpf"), taxNotes)

    fun socialSection(): TaxReport.Section = TaxReport.Section("Pojistné ČSSZ $year", listOfNotNull(
        row("Zisk z podnikání", profit, "ř. 20"), TaxReport.Row("Měsíce", listOfNotNull("hlavní $main".takeIf { main > 0 }, "vedlejší $side".takeIf { side > 0 }).joinToString(", ")),
        row("Vyměřovací základ", kcv("vlastni"), "ř. 31"), row("Pojistné ${rate("sazbaSoc")}", kcv("pojistne"), "ř. 32"),
        row("Zaplacené zálohy", -kc("zalohySoc")).takeIf { kc("zalohySoc") > 0 }, result(socialToPay, "ř. 34"),
        row("Nová měsíční záloha", nextAdvance, "od měsíce, kdy přehled podáš"),
    ) + extra("cssz"), socialNotes)

    fun healthSection(): TaxReport.Section = TaxReport.Section("Zdravotní pojištění $year", listOfNotNull(
        row("Daňový základ", profit, "ř. 3, zisk z podnikání"), TaxReport.Row("Měsíce podnikání", "$all", "ř. 4"),
        TaxReport.Row("Z toho u téhle pojišťovny", "$healthMonths", "ř. 5"), TaxReport.Row("Měsíce s minimem", "$healthMin", "ř. 6"),
        TaxReport.Row("Polovina daňového základu", exact(minor("zpVlastni"))), TaxReport.Row("Minimální vyměřovací základ", exact(minor("zpMinimalni"))),
        TaxReport.Row("Vyměřovací základ", exact(minor("zpZaklad")), "vyšší z obou částek"), row("Pojistné ${rate("sazbaZp")}", healthInsurance),
        row("Zaplacené zálohy", -kc("zalohyZp")).takeIf { kc("zalohyZp") > 0 }, result(healthToPay, ""),
        row("Nová měsíční záloha", healthAdvance, "od měsíce, kdy přehled podáš"),
    ) + extra("zp"), healthNotes)

    /** Vlastní vzorce roku, které se mají ukázat ve výpočtu [section]. */
    private fun extra(section: String) = rules.extras.filter { it.show == section && !it.vat }.map { TaxReport.Row(it.label, exact(minor(it.name))) }
    /** Sazba jako „29,2 %“. */
    private fun rate(name: String): String = try { scope[name].num.dMovePointRight(2).dStripZeros().dPlain().replace('.', ',') + " %" } catch (e: TaxFormulaError) { "" }

    private fun row(label: String, v: Long, note: String = "") = TaxReport.Row(label, money(v), note)
    private fun result(v: Long, note: String) = TaxReport.Row(if (v < 0) "Přeplatek" else "Doplatek", money(kotlin.math.abs(v)), note, strong = true)

    // ---- soubory ----

    val taxFileName get() = "dan-z-prijmu-$year.xml"
    val socialFileName get() = "prehled-cssz-$year.xml"
    val healthFileName get() = "prehled-zdravotni-$year.txt"

    /** Podklad k opsání do formuláře pojišťovny. */
    fun healthText(): String {
        check(healthProblems.isEmpty()) { healthProblems.first() }
        return TaxReport.text("Přehled OSVČ za rok $year – ${INSURERS.first { it.first == get("zp") }.second}\n${get("jmeno")} ${get("prijmeni")}, číslo pojištěnce ${digits(get("rc"))}", listOf(healthSection()))
    }

    /** Přiznání pro EPO (Načtení ze souboru) nebo datovou schránku. */
    fun taxXml(): String { check(taxProblems.isEmpty()) { taxProblems.first() }; return TaxTemplate.render(rules.template("dpf"), scope) }

    /** Přehled OSVČ pro ČSSZ (ePortál nebo datová schránka); [today] = den vyplnění. */
    fun socialXml(today: String): String { check(socialProblems.isEmpty()) { socialProblems.first() }; return TaxTemplate.render(rules.template("cssz"), scope(today)) }

    /** Soubory navíc, které rok přidává. */
    val extraFiles: List<TaxYear.ExtraFile> get() = rules.files
    fun extraProblems(f: TaxYear.ExtraFile): List<String> = common(f.id)
    fun extraSection(f: TaxYear.ExtraFile) = TaxReport.Section("${f.label} $year", extra(f.id))
    fun extraName(f: TaxYear.ExtraFile) = f.fileName.replace("{rok}", "$year").ifBlank { "${f.id}-$year.xml" }
    fun extraText(f: TaxYear.ExtraFile, today: String): String { extraProblems(f).firstOrNull()?.let { error(it) }; return TaxTemplate.render(f.template, scope(today)) }

    /** Soubor bez kontrol, pro náhled v editoru. */
    internal fun render(id: String, today: String) = TaxTemplate.render(rules.files.firstOrNull { it.id == id }?.template ?: rules.template(id), scope(today))
    internal fun test(formula: String) = scope.eval(formula)
    /** Hodnoty všech vzorců pro editor: název → výsledek nebo chyba. */
    internal fun results(): Map<String, Result<TaxValue>> = rules.formulas(false).keys.associateWith { k -> try { Result.success(scope[k]) } catch (e: TaxFormulaError) { Result.failure(e) } }

    /** Předčíslí, číslo účtu a kód banky. */
    private fun account(): Triple<String, String, String>? = Regex("^(?:(\\d{1,6})-)?(\\d{2,10})/(\\d{4})$").find(get("ucet").replace(" ", ""))
        ?.let { Triple(it.groupValues[1], it.groupValues[2].padStart(5, '0'), it.groupValues[3]) }

    companion object {
        /** Rok, pro který jsou tu sazby a formuláře. */
        const val YEAR = TaxRules.YEAR
        private const val CHILDREN = 6
        private val INSURERS = listOf("111" to "111 – VZP", "201" to "201 – Vojenská (VoZP)", "205" to "205 – Česká průmyslová (ČPZP)", "207" to "207 – Oborová (OZP)",
            "209" to "209 – Zaměstnanecká Škoda (ZPŠ)", "211" to "211 – Ministerstva vnitra (ZP MV)", "213" to "213 – Revírní bratrská (RBP)")

        /** Důvody vedlejší činnosti v pořadí, jak jdou za sebou ve schématu. */
        private val REASONS = listOf("zam" to "zaměstnání", "duchod" to "důchod", "pdite" to "rodičovská, péče o dítě do 4 let", "ppm" to "mateřská nebo nemocenská",
            "peceOsoba" to "péče o závislou osobu", "ndite" to "studium")
        private val MONTHS = listOf("Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec")
        /** Údaje, které platí každý rok; ostatní se ukládají zvlášť pro každý rok („2026.dary“). */
        private val PERMANENT = setOf("jmeno", "prijmeni", "titul", "rc", "ulice", "cp", "co", "psc", "obec", "tel", "email", "fu", "nace", "ossz", "vs", "ucet", "zp")

        private fun storeKey(key: String, year: Int) = if (key in PERMANENT) key else "$year.$key"
        private fun read(data: String): Map<String, String> = try {
            if (data.isBlank()) emptyMap() else (Json.parseToJsonElement(data) as JsonObject).mapValues { it.value.jsonPrimitive.content }
        } catch (e: Exception) { emptyMap() }

        fun value(data: String, year: Int, key: String): String = read(data)[storeKey(key, year)].orEmpty()
        /** Nová hodnota [InvoiceSupplier.taxData] po změně jednoho pole. */
        fun set(data: String, year: Int, key: String, value: String): String =
            JsonObject((read(data) + (storeKey(key, year) to value)).entries.sortedBy { it.key }.associate { it.key to JsonPrimitive(it.value) }).toString()

        internal fun digits(s: String) = s.filter { it in '0'..'9' }
        /** Haléře na celé Kč. */
        internal fun round(minor: Long): Long = if (minor >= 0) (minor + 50) / 100 else -((-minor + 50) / 100)
        private val MONEY = listOf("prijmyRucne", "vydajeRucne", "zalohyDan", "zalohySoc", "zalohyZp", "zamPrijem", "zamZalohy", "zamBonusy", "zamVz", "dary", "uroky", "penzijni", "zivotni", "dip", "pece", "ztrata")
        /** Hodnota vlastního pole roku pro vzorce. */
        internal fun value(type: Type, s: String): TaxValue = when (type) {
            Type.BOOL -> TaxValue.of(s == "1")
            Type.MONEY -> amount(s)?.let { TaxValue.of(it) } ?: TaxValue.of("")
            Type.NUMBER -> TaxValue.parse(s)?.let { TaxValue.Num(it) } ?: TaxValue.of("")
            else -> TaxValue.of(s)
        }

        /** Částka v celých Kč z textu („12 500“, „12500,50 Kč“); null = prázdné nebo nesmysl. */
        fun amount(s: String): Long? {
            val m = Regex("^(\\d{1,12})(?:[.,](\\d{1,2}))?$").find(s.filterNot { it.isWhitespace() || it == '\u00A0' }.removeSuffix("Kč")) ?: return null
            return m.groupValues[1].toLong() + if (m.groupValues[2].padEnd(2, '0').toInt() >= 50) 1 else 0
        }

        /** Datum narození (RRRR-MM-DD) z rodného čísla; null = číslo není platné. */
        fun birth(rc: String): String? {
            val d = digits(rc)
            if (d.length != 9 && d.length != 10) return null
            val yy = d.take(2).toInt()
            if (d.length == 10 && d.toLong() % 11 != 0L && !(d.take(9).toLong() % 11 == 10L && d.last() == '0')) return null
            if (d.length == 9 && yy > 53) return null
            val y = if (d.length == 9 || yy >= 54) 1900 + yy else 2000 + yy
            val m = d.substring(2, 4).toInt().let { if (it > 50) it - 50 else it }.let { if (it > 20 && y >= 2004) it - 20 else it }
            val day = d.substring(4, 6).toInt()
            val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
            if (m !in 1..12 || day !in 1..when (m) { 2 -> if (leap) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }) return null
            return "$y-${m.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
        }

        /** Haléře jako částka, haléře jen když nejsou nulové. */
        private fun exact(minor: Long) = if (minor % 100 == 0L) money(minor / 100) else money(minor / 100).replace("\u00A0Kč", ",${(minor % 100).toString().padStart(2, '0')}\u00A0Kč")
        internal fun money(v: Long) = (if (v < 0) "−" else "") + kotlin.math.abs(v).toString().reversed().chunked(3).joinToString("\u00A0").reversed() + "\u00A0Kč"
    }
}

internal fun String.cut(max: Int) = trim().take(max).trim()
