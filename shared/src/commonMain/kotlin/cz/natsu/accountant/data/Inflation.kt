package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Osobní inflace: o kolik zdražil vlastní nákup proti předchozímu období. Bere výrobky z účtenek koupené
 * v obou obdobích a počítá, co by letošní nákup stál za dřívější (obvyklé) ceny. Oficiální čísla jsou z ČSÚ:
 * podíl průměrů posledních 12 a předchozích 12 měsíců, tedy stejně počítaná „míra inflace“.
 */
object Inflation {
    /** Otevřená data ČSÚ (CSV): roční indexy a klouzavé roční průměry po měsících. */
    const val YEARLY_URL = "https://data.csu.gov.cz/api/dotaz/v1/data/vybery/CEN0101ET01?format=CSV"
    const val ROLLING_URL = "https://data.csu.gov.cz/api/dotaz/v1/data/vybery/CEN0101ET05?format=CSV"
    /** Období „posledních 12 měsíců“, jinak je to kalendářní rok. */
    const val ROLLING = 0
    /** Méně společných výrobků = výsledek je jen orientační. */
    const val FEW = 10
    /** Větší rozdíl než trojnásobek je skoro jistě jiné balení nebo špatně přečtená účtenka. */
    private const val MAX_RATIO = 3.0

    /** Zdražení v procentech a měsíc, ke kterému platí (jen u klouzavého období). */
    data class Official(val total: Double, val food: Double?, val month: String?)

    /** Jeden výrobek; [before] a [now] = obvyklá cena za jednotku, [spent] = útrata v novějším období. */
    data class Item(val key: String, val name: String, val unit: String?, val before: Long, val now: Long, val spent: Long) {
        val pct get() = (now - before) * 100.0 / before
    }

    /**
     * [spent] = útrata za společné výrobky, [atOld] = totéž za dřívější ceny, [allSpent] = útrata za všechny položky,
     * [skipped] = výrobky vynechané kvůli příliš velkému skoku ceny. [items] od největšího zdražení.
     */
    data class Result(val period: Int, val spent: Long, val atOld: Long, val allSpent: Long, val skipped: Int, val items: List<Item>) {
        val pct: Double? get() = if (atOld > 0) (spent - atOld) * 100.0 / atOld else null
        val coverage: Int get() = if (allSpent > 0) (spent * 100.0 / allSpent).roundToInt() else 0
    }

    private fun median(l: List<Long>): Long = l.sorted().let { s ->
        if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Novější a starší období pro [period]. */
    private fun ranges(period: Int, today: LocalDate): Pair<LongRange, LongRange> {
        if (period != ROLLING) {
            fun year(y: Int) = localDate(y, 1, 1).toEpochDay()..localDate(y, 12, 31).toEpochDay()
            return year(period) to year(period - 1)
        }
        val mid = today.minusMonths(12).toEpochDay()
        return (mid + 1)..today.toEpochDay() to (today.minusMonths(24).toEpochDay() + 1)..mid
    }

    /** Období, která jde spočítat: posledních 12 měsíců a uzavřené roky, které mají s předchozím rokem společný výrobek. */
    fun periods(points: List<PricePoint>, currency: String, today: LocalDate = todayDate()): List<Int> {
        val own = points.filter { it.currency == currency }
        val years = own.map { it.date.year }.distinct().filter { it < today.year }.sortedDescending()
        return listOf(ROLLING) + years.filter { compute(own, currency, it, today).items.isNotEmpty() }
    }

    fun compute(points: List<PricePoint>, currency: String, period: Int = ROLLING, today: LocalDate = todayDate()): Result {
        val (now, before) = ranges(period, today)
        val own = points.filter { it.currency == currency && it.price > 0 }
        val recent = own.filter { it.date.toEpochDay() in now }
        fun key(p: PricePoint) = Prices.normalize(p.item.name) + "|" + (p.unit ?: "")
        val old = own.filter { it.date.toEpochDay() in before }.groupBy(::key)
        var skipped = 0
        val items = recent.groupBy(::key).mapNotNull { (k, l) ->
            if (k.startsWith("|")) return@mapNotNull null
            val a = median((old[k] ?: return@mapNotNull null).map { it.price })
            val b = median(l.map { it.price })
            if (b > a * MAX_RATIO || a > b * MAX_RATIO) { skipped++; return@mapNotNull null }
            Item(k.substringBefore('|'), Prices.products(l).first().name, l[0].unit, a, b, l.sumOf { it.lineAmount })
        }
        return Result(period, items.sumOf { it.spent }, items.sumOf { (it.spent * (it.before.toDouble() / it.now)).roundToLong() },
            recent.sumOf { it.lineAmount }, skipped, items.sortedWith(compareByDescending<Item> { it.pct }.thenBy { it.key }))
    }

    // ---------- ČSÚ ----------

    fun valid(csv: String) = csv.contains("\"Hodnota\"") && csv.contains("\"$TOTAL\"")

    private const val TOTAL = "Úhrn"
    private const val FOOD = "Potraviny a nealkoholické nápoje"

    /** Oddíl → (období → hodnota) v pořadí ze souboru; sloupce se hledají podle názvu. */
    private fun parse(csv: String): Map<String, Map<String, Double>> {
        val rows = csv.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }.map { l -> l.trim().removeSurrounding("\"").split("\",\"") }
        val head = rows.firstOrNull() ?: return emptyMap()
        val group = head.indexOfFirst { it.endsWith("Oddíl") }
        val sub = head.indexOfFirst { it.endsWith("Skupina a třída") }
        val value = head.indexOf("Hodnota")
        if (group < 0 || value < 1) return emptyMap()
        val out = mutableMapOf<String, MutableMap<String, Double>>()
        for (r in rows.drop(1)) {
            if (r.size != head.size || (sub >= 0 && r[sub].isNotEmpty())) continue
            out.getOrPut(r[group]) { mutableMapOf() }[r[value - 1]] = r[value].replace(',', '.').toDoubleOrNull() ?: continue
        }
        return out
    }

    /** Oficiální inflace za [period]; null = ČSÚ ji (ještě) nemá nebo se nestáhla. */
    fun official(yearlyCsv: String, rollingCsv: String, period: Int): Official? {
        fun round(v: Double) = (v * 10).roundToLong() / 10.0
        if (period == ROLLING) {
            val d = parse(rollingCsv)
            // „listopad 2026“ → pořadí měsíců nezávisle na řazení v souboru
            fun order(s: String): Int = (s.substringAfterLast(' ').toIntOrNull() ?: 0) * 12 + MonthlyReport.MONTHS.indexOf(s.substringBeforeLast(' ').lowercase())
            val last = d[TOTAL]?.keys?.maxByOrNull(::order) ?: return null
            return Official(round(d.getValue(TOTAL).getValue(last) - 100), d[FOOD]?.get(last)?.let { round(it - 100) }, last)
        }
        val d = parse(yearlyCsv)
        fun change(group: String): Double? {
            val a = d[group]?.get("${period - 1}") ?: return null
            return round(((d[group]?.get("$period") ?: return null) / a - 1) * 100)
        }
        return Official(change(TOTAL) ?: return null, change(FOOD), null)
    }

    // ---------- texty ----------

    fun percent(v: Double, decimalComma: Boolean): String {
        val t = (abs(v) * 10).roundToLong()
        val s = "${t / 10}${if (decimalComma) ',' else '.'}${t % 10} %"
        return if (t == 0L) s else (if (v > 0) "+" else "−") + s
    }

    fun title(period: Int) = if (period == ROLLING) "Posledních 12 měsíců" else "Rok $period"

    /** Věta pod hlavním číslem. */
    fun summary(r: Result, currency: String, decimalComma: Boolean): String {
        val diff = r.spent - r.atOld
        val old = if (r.period == ROLLING) "o rok dřív" else "v roce ${r.period - 1}"
        return "Nákup za ${Money.format(r.spent, currency, decimalComma)} by $old stál ${Money.format(r.atOld, currency, decimalComma)}, " +
            "takže " + when {
                diff > 0 -> "teď platíš o ${Money.format(diff, currency, decimalComma)} víc."
                diff < 0 -> "teď platíš o ${Money.format(-diff, currency, decimalComma)} míň."
                else -> "platíš stejně."
            }
    }

    fun prices(i: Item, currency: String, decimalComma: Boolean): String =
        "${Money.format(i.before, currency, decimalComma)} → ${Money.format(i.now, currency, decimalComma)}" + (i.unit?.let { " /$it" } ?: "")

    /** Řádky srovnání s ČSÚ (jen pro koruny). */
    fun officialRows(yearlyCsv: String, rollingCsv: String, period: Int, currency: String, decimalComma: Boolean): List<Pair<String, String>> {
        val o = (if (currency == "CZK") official(yearlyCsv, rollingCsv, period) else null) ?: return emptyList()
        val at = o.month?.let { " ($it)" } ?: ""
        return listOfNotNull("Inflace podle ČSÚ$at" to percent(o.total, decimalComma), o.food?.let { "Z toho potraviny a nápoje" to percent(it, decimalComma) })
    }

    /** Z čeho se počítalo a co chybí. */
    fun notes(r: Result): List<String> = listOfNotNull(
        "Porovnané výrobky: ${r.items.size}, tvoří ${r.coverage} % útraty za položky z účtenek.",
        if (r.items.size < FEW) "Společných výrobků je zatím málo, ber to jen orientačně." else null,
        if (r.skipped > 0) "Vynechané výrobky s podezřelým skokem ceny (jiné balení nebo špatně přečtená účtenka): ${r.skipped}." else null,
    )

    const val EMPTY = "Zatím není co porovnat. Je potřeba mít na účtenkách stejný výrobek z obou období."
}
