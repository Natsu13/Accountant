package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Přiznání k dani z příjmů fyzických osob (EPO, DPFDP7) a přehled OSVČ pro ČSSZ (OSVC2026) za jeden rok.
 * Příjmy a výdaje z podnikání jsou z [TaxReport], zbytek vyplní uživatel ([form]); hodnoty jsou v [InvoiceSupplier.taxData].
 * Všechny částky jsou v celých Kč. Čísla řádků a kódy polí odpovídají popisu struktury DPFDP7 a zadání ČSSZ za rok 2026.
 */
class TaxReturn(val supplier: InvoiceSupplier, private val income: TaxReport.Income, data: String, val year: Int = YEAR) {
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
        }))
        add(Group("Zaměstnání", buildList {
            add(Field("zamPrijem", "Hrubé příjmy ze zaměstnání", money, "z potvrzení od všech zaměstnavatelů"))
            if (kc("zamPrijem") > 0) {
                add(Field("zamZalohy", "Sražené zálohy na daň", money, "po slevách"))
                add(Field("zamBonusy", "Vyplacené daňové bonusy", money))
                add(Field("zamVz", "Vyměřovací základ pro sociální pojištění", money, "jen když by se zaměstnání a podnikání dohromady dostaly nad ${money(MAX_BASE)}"))
            }
        }))
        add(Group("Odečty od základu daně", buildList {
            add(Field("dary", "Dary", money))
            add(Field("uroky", "Úroky z úvěru na bydlení", money))
            if (kc("uroky") > 0) {
                add(Field("urokyMesice", "Počet měsíců placení úroků", Type.NUMBER))
                add(Field("urokyStare", "Bydlení pořízené před rokem 2021", Type.BOOL, "limit 300 000 Kč místo 150 000 Kč"))
            }
            add(Field("penzijni", "Penzijní spoření", money, "částka k odečtení z potvrzení"))
            add(Field("zivotni", "Životní pojištění", money))
            add(Field("dip", "Dlouhodobý investiční produkt", money))
            add(Field("pece", "Pojištění dlouhodobé péče", money))
            add(Field("ztrata", "Daňová ztráta z minulých let", money))
        }))
        add(Group("Slevy na dani", buildList {
            add(Field("manzel", "Manžel/ka – počet měsíců", Type.NUMBER, "vlastní příjem nejvýš 68 000 Kč a péče o dítě do 3 let"))
            if (months("manzel") > 0) {
                add(Field("manzelJmeno", "Jméno manžela/ky")); add(Field("manzelPrijmeni", "Příjmení manžela/ky")); add(Field("manzelRc", "Rodné číslo manžela/ky"))
                add(Field("manzelZtp", "Má průkaz ZTP/P", Type.BOOL))
            }
            add(Field("inv12", "Invalidita 1. nebo 2. stupně – měsíce", Type.NUMBER))
            add(Field("inv3", "Invalidita 3. stupně – měsíce", Type.NUMBER))
            add(Field("ztp", "Průkaz ZTP/P – měsíce", Type.NUMBER))
        }, "Základní sleva ${money(CREDIT)} se započítá sama."))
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
    private val appIncome = round(income.income)
    val business: Long = amount(get("prijmyRucne")) ?: appIncome
    private val appExpenses: Long = if (percent > 0) ceil(business.coerceIn(0, TaxExpenses.INCOME_CAP / 100) * percent, 100) else round(income.expenses)
    val expenses: Long = amount(get("vydajeRucne")) ?: appExpenses
    /** ř. 113 přílohy č. 1 a ř. 20 přehledu */
    val profit: Long = business - expenses

    // ---- daň z příjmů ----

    private val job = kc("zamPrijem")
    private val sumOther = profit                                       // ř. 41
    private val base = job + sumOther.coerceAtLeast(0)                  // ř. 42
    private val lossUsed = kc("ztrata").coerceAtMost(sumOther.coerceAtLeast(0))
    private val interest = kc("uroky")
    private val pension = kc("penzijni") + kc("zivotni") + kc("dip") + kc("pece")
    private val deductions = kc("dary") + interest + pension            // ř. 54
    private val reduced = (base - lossUsed - deductions).coerceAtLeast(0) // ř. 55
    private val rounded = reduced / 100 * 100                           // ř. 56
    /** ř. 58 v haléřích */
    private val taxMinor = minOf(rounded, RATE_LIMIT) * 15 + (rounded - RATE_LIMIT).coerceAtLeast(0) * 23
    private val tax = ceil(taxMinor, 100)                               // ř. 60
    private val taxExact: String = taxMinor.let { "${it / 100}.${(it % 100).toString().padStart(2, '0')}" }

    private val spouseZtp = on("manzelZtp")
    private val spouse = months("manzel") * 2_070L * if (spouseZtp) 2 else 1
    private val inv12 = months("inv12") * 210L
    private val inv3 = months("inv3") * 420L
    private val ztp = months("ztp") * 1_345L
    private val credits = CREDIT + spouse + inv12 + inv3 + ztp          // ř. 70
    private val afterCredits = (tax - credits).coerceAtLeast(0)         // ř. 71

    private data class Child(val name: String, val surname: String, val rc: String, val order: Int, val months: Int, val ztp: Boolean) {
        val amount get() = months * (when (order) { 1 -> 1_267L; 2 -> 1_860L; 3 -> 2_320L; else -> 0L }) * if (ztp) 2 else 1
    }
    private val children = (1..CHILDREN).filter { get("d${it}prijmeni").isNotBlank() }.map { i ->
        Child(get("d${i}jmeno").trim(), get("d${i}prijmeni").trim(), digits(get("d${i}rc")), get("d${i}poradi").toIntOrNull() ?: 1, months("d${i}mesice"), on("d${i}ztp"))
    }
    private val childCredit = children.sumOf { it.amount }              // ř. 72
    private val childUsed = minOf(childCredit, afterCredits)            // ř. 73
    private val taxAfter = afterCredits - childUsed                     // ř. 74, 75
    private val bonusRight = job + business >= BONUS_INCOME
    private val bonus = (childCredit - childUsed).takeIf { it >= 100 && bonusRight } ?: 0 // ř. 76
    private val due = (taxAfter - bonus).coerceAtLeast(0)               // ř. 77
    private val bonusDue = (bonus - taxAfter).coerceAtLeast(0)          // ř. 77a
    /** ř. 91: kladné = doplatek, záporné = přeplatek */
    val taxToPay: Long = due - bonusDue - kc("zamZalohy") - kc("zalohyDan") + kc("zamBonusy")

    // ---- pojistné ----

    private val profitS = profit.coerceAtLeast(0)
    private val both = main > 0 && side > 0
    /** Účast na důchodovém pojištění z vedlejší činnosti: zisk (jeho poměrná část) aspoň v rozhodné výši, nebo přihláška. */
    private val sideInsured = side > 0 && (profitS * side >= (DECISIVE - DECISIVE_MONTH * (12 - side)) * all || on("prihlaska"))
    private val minMain = if (on("zacatek")) MIN_MAIN_NEW else MIN_MAIN
    private val calcMain = if (main > 0) ceil(profitS * main * 55, all * 100L) else 0             // ř. 25
    private val calcSide = if (sideInsured) ceil(profitS * side * 55, all * 100L) else 0
    private val partMain = minMain * main                                                         // ř. 26
    private val partSide = if (sideInsured) MIN_SIDE * side else 0
    private val assessment: Long = when {                                                         // ř. 27, 28
        both -> maxOf(calcMain + calcSide, partMain + partSide, partMain + calcSide)
        main > 0 -> maxOf(calcMain, partMain)
        else -> maxOf(calcSide, partSide)
    }.coerceAtMost(MAX_BASE)
    private val jobBase = kc("zamVz")
    private val ownBase = if (assessment + jobBase <= MAX_BASE) assessment else (MAX_BASE - jobBase).coerceAtLeast(0) // ř. 31
    private val insurance = ceil(ownBase * 292, 1000)                                             // ř. 32
    /** ř. 34: kladné = doplatek, záporné = přeplatek */
    val socialToPay: Long = insurance - kc("zalohySoc")
    private val nextKind = get("pristi").ifEmpty { if (main > 0 && monthKinds.last { it != '-' } == 'H') "H" else "V" }
    private val nextNew = nextKind == "H" && on("zacatek")
    /** Z vedlejší činnosti bez povinné účasti se zálohy neplatí. */
    private val nextPays = nextKind == "H" || sideInsured
    private val nextBase = if (!nextPays || all == 0) 0 else ceil(profitS * 55, all * 100L)
        .coerceIn(when { nextKind == "V" -> NEXT_MIN_SIDE; nextNew -> NEXT_MIN_NEW; else -> NEXT_MIN_MAIN }, NEXT_MAX)
    val nextAdvance: Long = if (on("pristiPausal")) 0 else ceil(nextBase * 292, 1000)

    // ---- kontroly ----

    private fun common(): List<String> = buildList {
        if (percent == TaxExpenses.FLAT_TAX) add("Máš nastavenou paušální daň, při ní se přiznání ani přehled obvykle nepodává. Když ho podat musíš, změň uplatňování výdajů v nastavení.")
        if (year != YEAR) add("Soubory umím zatím jen za rok $YEAR.")
        if (get("jmeno").isBlank() || get("prijmeni").isBlank()) add("Chybí jméno nebo příjmení.")
        if (birth(get("rc")) == null) add("Rodné číslo chybí nebo není platné.")
        if (get("cp").isBlank() || get("obec").isBlank() || digits(get("psc")).length != 5) add("Doplň adresu: číslo popisné, obec a PSČ.")
        if (all == 0) add("Vyber aspoň jeden měsíc, kdy jsi podnikal(a).")
        if (income.missing.isNotEmpty() && amount(get("prijmyRucne")) == null) add("Chybí kurz ${income.missing.joinToString(", ")}, příjmy by nebyly úplné.")
        form().flatMap { it.fields }.filter { it.type == Type.MONEY && get(it.key).isNotBlank() && amount(get(it.key)) == null }.forEach { add("${it.label}: „${get(it.key)}“ není částka.") }
    }

    /** Co brání vytvoření přiznání. */
    val taxProblems: List<String> by lazy {
        common() + buildList {
            if (TaxOffices.taxAuthority(get("fu")) == null) add("Vyber finanční úřad.")
            if (digits(get("nace")).length !in 4..6) add("Doplň kód hlavní činnosti.")
            if (pension > PENSION_LIMIT) add("Penzijní spoření, životní pojištění, investiční produkt a dlouhodobá péče jdou odečíst dohromady nejvýš do ${money(PENSION_LIMIT)}.")
            if (interest > 0) {
                val m = months("urokyMesice")
                if (m == 0) add("Doplň počet měsíců placení úroků.")
                else (if (on("urokyStare")) 300_000L else 150_000L).let { l -> if (interest > l * m / 12) add("Úroky jdou odečíst nejvýš do ${money(l * m / 12)}.") }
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
        common() + buildList {
            if (TaxOffices.socialOffices.none { it.first == get("ossz") }) add("Vyber správu sociálního zabezpečení.")
            if (digits(get("vs")).length !in 8..10) add("Doplň variabilní symbol pro ČSSZ.")
            if (side > 0 && REASONS.none { on(it.first) }) add("Označ, proč je činnost vedlejší.")
            if (socialToPay < 0 && get("preplatek") == "U" && account() == null) add("Doplň číslo účtu pro vrácení přeplatku.")
        }
    }

    val taxNotes: List<String> by lazy {
        buildList {
            add("Formulář finanční správy zatím počítá s roky 2024 a 2025. Přiznání za rok $year půjde načíst, až ho pro něj otevřou. Zkontroluj, jestli mezitím nevyšla novější verze aplikace.")
            if (percent == TaxExpenses.ACTUAL) add("Při skutečných výdajích doplň ve formuláři tabulku majetku a dluhů (příloha č. 1, oddíl D), aplikace ji nevede.")
            if (childCredit > childUsed && bonus == 0L && !bonusRight) add("Daňový bonus na děti nevychází, příjmy nedosáhly ${money(BONUS_INCOME)}.")
            if (sumOther < 0) add("Podnikání je ve ztrátě ${money(-sumOther)}, jde ji odečíst v dalších letech.")
            if (kc("ztrata") > lossUsed) add("Ze ztráty minulých let se využilo jen ${money(lossUsed)}.")
            if (listOf("zamPrijem", "dary", "uroky", "penzijni", "zivotni", "dip", "pece").any { kc(it) > 0 } || children.isNotEmpty()) add("K přiznání přilož potvrzení, ze kterých jsi částky opsal(a).")
            if (income.paidProformas > 0) add("Uhrazené zálohové faktury (${income.paidProformas}) v příjmech nejsou, zkontroluj je.")
            add("Neumí: příjmy ze zahraničí, z nájmu, z prodeje majetku a kapitálu, spolupracující osoby a účetnictví. Když je máš, doplň je ve formuláři.")
        }
    }
    val socialNotes: List<String> by lazy {
        buildList {
            if (side > 0 && !sideInsured) add("Z vedlejší činnosti se za rok $year pojistné neplatí, zisk nedosáhl rozhodné částky.")
            add("Neumí: měsíce s nemocenskou nebo mateřskou a slevu pro pracující důchodce. Když se tě týkají, vyplň přehled na ePortálu ČSSZ.")
            add("Přehled pro zdravotní pojišťovnu je potřeba podat zvlášť.")
        }
    }

    // ---- přehled výpočtu ----

    fun taxSection(): TaxReport.Section = TaxReport.Section("Daň z příjmů $year", listOfNotNull(
        row("Příjmy z podnikání", business), row(if (percent > 0) "Výdaje $percent %" else "Výdaje", expenses),
        row("Příjmy ze zaměstnání", job).takeIf { job > 0 }, row("Základ daně", base, "ř. 42"),
        row("Ztráta z minulých let", -lossUsed).takeIf { lossUsed > 0 }, row("Odečty", -deductions, "ř. 54").takeIf { deductions > 0 },
        row("Zaokrouhlený základ", rounded, "ř. 56"), row("Daň", tax, "ř. 60"), row("Slevy na dani", -minOf(credits, tax), "nárok ${money(credits)}"),
        row("Sleva na děti", -childUsed, "ř. 73").takeIf { childCredit > 0 }, row("Daňový bonus", bonus, "ř. 76").takeIf { bonus > 0 },
        row("Zaplacené zálohy", -(kc("zamZalohy") + kc("zalohyDan"))).takeIf { kc("zamZalohy") + kc("zalohyDan") > 0 },
        row("Vyplacené bonusy", kc("zamBonusy")).takeIf { kc("zamBonusy") > 0 }, result(taxToPay, "ř. 91"),
    ), taxNotes)

    fun socialSection(): TaxReport.Section = TaxReport.Section("Pojistné ČSSZ $year", listOfNotNull(
        row("Zisk z podnikání", profit, "ř. 20"), TaxReport.Row("Měsíce", listOfNotNull("hlavní $main".takeIf { main > 0 }, "vedlejší $side".takeIf { side > 0 }).joinToString(", ")),
        row("Vyměřovací základ", ownBase, "ř. 31"), row("Pojistné 29,2 %", insurance, "ř. 32"),
        row("Zaplacené zálohy", -kc("zalohySoc")).takeIf { kc("zalohySoc") > 0 }, result(socialToPay, "ř. 34"),
        row("Nová měsíční záloha", nextAdvance, "od měsíce, kdy přehled podáš"),
    ), socialNotes)

    private fun row(label: String, v: Long, note: String = "") = TaxReport.Row(label, money(v), note)
    private fun result(v: Long, note: String) = TaxReport.Row(if (v < 0) "Přeplatek" else "Doplatek", money(kotlin.math.abs(v)), note, strong = true)

    // ---- soubory ----

    val taxFileName get() = "dan-z-prijmu-$year.xml"
    val socialFileName get() = "prehled-cssz-$year.xml"

    /** Přiznání pro EPO (Načtení ze souboru) nebo datovou schránku. */
    fun taxXml(): String {
        check(taxProblems.isEmpty()) { taxProblems.first() }
        val rc = digits(get("rc"))
        val claimed = children.filter { it.order > 0 }
        fun sum(order: Int, ztp: Boolean) = claimed.filter { it.order == order && it.ztp == ztp }.sumOf { it.months }.toLong()
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Pisemnost nazevSW=\"Accountant\">\n<DPFDP7 verzePis=\"01.01\">\n")
            tag("VetaD", "dokument" to "DP7", "k_uladis" to "DPF", "rok" to "$year", "dap_typ" to "B", "c_ufo_cil" to TaxOffices.taxAuthority(get("fu")),
                "pln_moc" to "N", "audit" to "N", "zdobd_od" to "01.01.$year", "zdobd_do" to "31.12.$year",
                "da_slezap" to taxExact, "da_celod13" to n(tax), "kc_dztrata" to nz((-sumOther).coerceAtLeast(0)),
                "kc_op15_1a" to n(CREDIT), "m_vyzmanzl" to nz(if (spouseZtp) 0 else months("manzel").toLong()), "kc_op15_1c" to nz(if (spouseZtp) 0 else spouse),
                "m_manz" to nz(if (spouseZtp) months("manzel").toLong() else 0), "kc_manztpp" to nz(if (spouseZtp) spouse else 0),
                "m_cinvduch" to nz(months("inv12").toLong()), "kc_op15_1d" to nz(inv12), "m_invduch" to nz(months("inv3").toLong()), "kc_op15_1e1" to nz(inv3),
                "m_ztpp" to nz(months("ztp").toLong()), "kc_op15_1e2" to nz(ztp),
                "manz_jmeno" to get("manzelJmeno").takeIf { spouse > 0 }, "manz_prijmeni" to get("manzelPrijmeni").takeIf { spouse > 0 }, "manz_r_cislo" to digits(get("manzelRc")).takeIf { spouse > 0 },
                "uhrn_slevy35ba" to n(credits), "da_slevy35ba" to n(afterCredits),
                "m_deti" to nz(sum(1, false)), "m_detiztpp" to nz(sum(1, true)), "m_deti2" to nz(sum(2, false)), "m_detiztpp2" to nz(sum(2, true)),
                "m_deti3" to nz(sum(3, false)), "m_detiztpp3" to nz(sum(3, true)),
                "kc_dazvyhod" to nz(childCredit), "kc_slevy35c" to nz(childUsed), "da_slevy35c" to n(taxAfter), "kc_dan_celk" to n(taxAfter),
                "kc_danbonus" to nz(bonus), "kc_dan_po_db" to n(due), "kc_db_po_odpd" to nz(bonusDue),
                "kc_zalzavc" to nz(kc("zamZalohy")), "kc_zalpred" to nz(kc("zalohyDan")), "kc_vyplbonus" to nz(kc("zamBonusy")), "kc_zbyvpred" to n(taxToPay))
            tag("VetaP", "rod_c" to rc, "dic" to rc, "prijmeni" to get("prijmeni").cut(36), "jmeno" to get("jmeno").cut(30), "titul" to get("titul").cut(10),
                "ulice" to get("ulice").cut(38), "c_pop" to digits(get("cp")).cut(6), "c_orient" to get("co").cut(4), "psc" to digits(get("psc")), "naz_obce" to get("obec").cut(48),
                "k_stat" to "CZ", "c_pracufo" to get("fu"), "c_telef" to phone(14), "email" to get("email").cut(255))
            tag("VetaO", "kc_prij6" to nz(job), "kc_zd6p" to nz(job), "kc_zd6" to nz(job), "kc_zd7" to n(sumOther), "kc_uhrn" to n(sumOther), "kc_zakldan23" to n(base),
                "kc_ztrata2" to nz(lossUsed), "kc_zakldan" to n(base - lossUsed))
            tag("VetaS", "kc_op15_8" to nz(kc("dary")), "kc_op28_5" to nz(interest), "m_uroky" to nz(if (interest > 0) months("urokyMesice").toLong() else 0),
                "kc_op15_12" to nz(kc("penzijni")), "kc_op15_13" to nz(kc("zivotni")), "kc_op15_inpr" to nz(kc("dip")), "kc_op15_pece" to nz(kc("pece")),
                "kc_odcelk" to n(deductions), "kc_zdsniz" to n(reduced), "kc_zdzaokr" to n(rounded), "da_dan16" to taxExact)
            children.forEach { c ->
                val key = when (c.order) { 2 -> "2"; 3 -> "3"; else -> "" }.let { (if (c.ztp) "vyzdite_ztpp" else "vyzdite_pocmes") + it }
                tag("VetaA", "vyzdite_prijmeni" to c.surname.cut(36), "vyzdite_jmeno" to c.name.cut(36), "vyzdite_r_cislo" to c.rc, key to (if (c.order > 0) c.months else 0).toString())
            }
            tag("VetaB", "priloha1" to "1", "priloh_celk" to "1")
            tag("VetaT", "kc_prij7" to n(business), "kc_vyd7" to n(expenses), "kc_hosp_rozd" to n(profit), "kc_zd7p" to n(profit),
                "vyd7proc" to if (percent > 0) "A" else "N", "uc_soust" to if (percent > 0) null else "1", "c_nace" to digits(get("nace")), "m_podnik" to "$all",
                "pr_sazba" to if (percent > 0) "$percent" else null, "pr_prij7" to n(business), "pr_vyd7" to n(expenses), "celk_pr_prij7" to n(business), "celk_pr_vyd7" to n(expenses))
            append("</DPFDP7>\n</Pisemnost>\n")
        }
    }

    /** Přehled OSVČ pro ČSSZ (ePortál nebo datová schránka); [today] = den vyplnění. */
    fun socialXml(today: String): String {
        check(socialProblems.isEmpty()) { socialProblems.first() }
        fun months(tag: String, kind: Char, count: Int, extra: String = "") = if (count == 0) "" else
            "<$tag>" + (1..12).joinToString("") { "<m$it>${if (count < 12 && monthKinds[it - 1] == kind) "A" else ""}</m$it>" } + "<m13>${if (count == 12) "A" else ""}</m13>$extra</$tag>\n"
        val refund = socialToPay < 0 && get("preplatek") == "U"
        val acc = if (refund) account() else null
        val insured = main > 0 || sideInsured
        val split = both
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<OSVC xmlns=\"http://schemas.cssz.cz/OSVC2026\" version=\"1.0\">\n")
            tag("VENDOR", "productName" to "Accountant")
            append("<prehledosvc"); attrs("for" to "prehledosvc", "dep" to get("ossz"), "vsdp" to digits(get("vs")), "rok" to "$year", "typ" to "N"); append(">\n<client>\n")
            tag("name", "sur" to get("prijmeni").cut(50), "fir" to get("jmeno").cut(50), "tit" to get("titul").cut(50))
            tag("birth", "bno" to digits(get("rc")), "den" to birth(get("rc"))!!)
            tag("adr", "str" to get("ulice").cut(50), "num" to (digits(get("cp")) + get("co").trim().let { if (it.isEmpty()) "" else "/$it" }).cut(12), "pnu" to digits(get("psc")), "cit" to get("obec").cut(50), "cnt" to "CZ")
            el("email", get("email").cut(250)); el("tel", phone(33)); el("druc", if (split) "S" else if (main > 0) "H" else "V")
            append(months("hlavc", 'H', main))
            append(months("vedc", 'V', side, REASONS.filter { on(it.first) }.joinToString("") { "<${it.first}>A</${it.first}>" }))
            if (on("zacatek") && main > 0) el("vzpm", "A")
            append("</client>\n<pvv pri=\"$profit\">\n")
            fun hv(name: String, h: String?, v: String?) = append("<$name h=\"${h.orEmpty()}\" v=\"${v.orEmpty()}\"/>\n")
            fun m(c: Int) = if (c > 0) "$c" else null
            hv("mesc", m(main), m(side)); hv("mesv", m(main), m(side))
            el("mesp", cents(profitS, 1, all))
            hv("rdza", if (split) cents(profitS, main, all) else null, if (split) cents(profitS, side, all) else null)
            hv("vvz", if (main > 0) "$calcMain" else null, if (side > 0) "$calcSide" else null)
            hv("dvz", if (split) "$partMain" else null, if (split) "$partSide" else null)
            el("mvz", "$assessment"); el("uvz", "$assessment"); if (jobBase > 0) el("vzza", "$jobBase")
            el("vzsu", "${assessment + jobBase}"); el("vzsvc", "$ownBase"); el("poj", "$insurance"); el("slev", "0"); el("pojposlev", "$insurance")
            el("zal", "${kc("zalohySoc")}"); el("ned", "$socialToPay")
            append("</pvv>\n")
            if (side > 0 && on("prihlaska")) el("prihldp", "A")
            tag("zal", "ved" to nextKind, "pau" to if (on("pristiPausal")) "A" else null, "vzpm" to if (nextNew) "A" else null, "vz" to "$nextBase", "dp" to "$nextAdvance",
                "np" to "${if (insured) sickness() else 0}")
            append("<pre"); if (refund) attrs("vra" to "${-socialToPay}", "kam" to "U"); append(">")
            if (socialToPay < 0 && !refund) append("<rok>A</rok>")
            append("<bs"); if (acc != null) attrs("pu" to acc.first, "cu" to acc.second, "kb" to acc.third); append("/><adr/></pre>\n")
            append("<prizn><pov>A</pov><elektr>A</elektr><por>N</por></prizn>\n<spo><name/><adr/></spo>\n")
            tag("dat", "dre" to today)
            append("</prehledosvc>\n</OSVC>\n")
        }
    }

    /** ř. 37: měsíční pojistné na dobrovolné nemocenské pojištění. */
    private fun sickness(): Long = if (all < 4) 0 else (if (assessment > ownBase) ceil(ceil(assessment, all.toLong()) * 27, 1000) else ceil(assessment * 27, all * 1000L)).coerceIn(270, 5_289)

    /** Předčíslí, číslo účtu a kód banky. */
    private fun account(): Triple<String, String, String>? = Regex("^(?:(\\d{1,6})-)?(\\d{2,10})/(\\d{4})$").find(get("ucet").replace(" ", ""))
        ?.let { Triple(it.groupValues[1], it.groupValues[2].padStart(5, '0'), it.groupValues[3]) }

    private fun phone(max: Int) = get("tel").filter { it.isDigit() || it == '+' }.cut(max)
    private fun n(v: Long) = v.toString()
    private fun nz(v: Long) = if (v == 0L) null else v.toString()
    private fun String.cut(max: Int) = trim().take(max).trim()

    private fun StringBuilder.attrs(vararg a: Pair<String, String?>) = a.forEach { (k, v) -> if (!v.isNullOrEmpty()) append(" $k=\"${Isdoc.esc(v)}\"") }
    private fun StringBuilder.tag(name: String, vararg a: Pair<String, String?>) { append("<$name"); attrs(*a); append("/>\n") }
    private fun StringBuilder.el(name: String, v: String) { if (v.isNotEmpty()) append("<$name>${Isdoc.esc(v)}</$name>\n") }

    companion object {
        /** Rok, pro který jsou tu sazby a formuláře. */
        const val YEAR = 2026
        private const val CHILDREN = 6
        private const val CREDIT = 30_840L
        private const val PENSION_LIMIT = 48_000L
        /** 36násobek průměrné mzdy 48 967 Kč, nad ním je daň 23 % */
        private const val RATE_LIMIT = 1_762_812L
        /** šestinásobek minimální mzdy 22 400 Kč */
        private const val BONUS_INCOME = 134_400L

        // ČSSZ: Zadání pro programátory a Rozhodné částky 2026
        private const val MAX_BASE = 2_350_416L
        private const val MIN_MAIN = 17_139L
        private const val MIN_MAIN_NEW = 12_242L
        private const val MIN_SIDE = 5_387L
        private const val DECISIVE = 117_521L
        private const val DECISIVE_MONTH = 9_794L
        private const val NEXT_MIN_MAIN = 18_083L
        private const val NEXT_MIN_NEW = 12_916L
        private const val NEXT_MIN_SIDE = 5_683L
        private const val NEXT_MAX = 206_652L

        /** Důvody vedlejší činnosti v pořadí, jak jdou za sebou ve schématu. */
        private val REASONS = listOf("zam" to "zaměstnání", "duchod" to "důchod", "pdite" to "rodičovská, péče o dítě do 4 let", "ppm" to "mateřská nebo nemocenská",
            "pece" to "péče o závislou osobu", "ndite" to "studium")
        private val MONTHS = listOf("Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec")
        /** Údaje, které platí každý rok; ostatní se ukládají zvlášť pro každý rok („2026.dary“). */
        private val PERMANENT = setOf("jmeno", "prijmeni", "titul", "rc", "ulice", "cp", "co", "psc", "obec", "tel", "email", "fu", "nace", "ossz", "vs", "ucet")

        private fun storeKey(key: String, year: Int) = if (key in PERMANENT) key else "$year.$key"
        private fun read(data: String): Map<String, String> = try {
            if (data.isBlank()) emptyMap() else (Json.parseToJsonElement(data) as JsonObject).mapValues { it.value.jsonPrimitive.content }
        } catch (e: Exception) { emptyMap() }

        /** Nová hodnota [InvoiceSupplier.taxData] po změně jednoho pole. */
        fun set(data: String, year: Int, key: String, value: String): String =
            JsonObject((read(data) + (storeKey(key, year) to value)).entries.sortedBy { it.key }.associate { it.key to JsonPrimitive(it.value) }).toString()

        private fun digits(s: String) = s.filter { it in '0'..'9' }
        /** Zaokrouhlení nahoru u nezáporných čísel. */
        private fun ceil(a: Long, b: Long): Long = (a + b - 1) / b
        /** Haléře na celé Kč. */
        private fun round(minor: Long): Long = if (minor >= 0) (minor + 50) / 100 else -((-minor + 50) / 100)
        /** Podíl na dvě desetinná místa. */
        private fun cents(v: Long, times: Int, by: Int): String = ((v * times * 200 + by) / (2L * by)).let { c -> if (c % 100 == 0L) "${c / 100}" else "${c / 100}.${(c % 100).toString().padStart(2, '0')}" }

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

        private fun money(v: Long) = (if (v < 0) "−" else "") + kotlin.math.abs(v).toString().reversed().chunked(3).joinToString("\u00A0").reversed() + "\u00A0Kč"
    }
}
