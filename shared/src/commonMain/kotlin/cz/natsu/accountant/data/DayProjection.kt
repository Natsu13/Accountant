package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.DECIMAL_ZERO
import cz.natsu.accountant.num.Decimal
import cz.natsu.accountant.num.dPlus
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.time.*

/** Zůstatky účtů ke konci dne: skutečné pohyby do toho dne + (od dneška) nepotvrzené plány. */
class DayBalances(val byAccount: Map<Long, Long>, val total: Long?, val ratio: Float?)

object DayProjection {
    /** Zůstatky ke konci každého z [days]; [total] ve [defaultCurrency], [ratio] 0 = červená, 1 = zelená (nejhorší z hranic). */
    fun project(
        fin: FinanceState, accounts: List<Account>, occ: List<Occurrence>, days: List<LocalDate>,
        today: LocalDate, optimistic: Boolean, defaultCurrency: String, totalRed: Long?, totalGreen: Long?, rates: RateProvider,
    ): Map<LocalDate, DayBalances> {
        val deltas = Projection.deltas(occ, today, optimistic)
        val txByDay = fin.transactions.groupBy { dateOfMillis(it.timestamp) }
        val sortedTxDays = txByDay.keys.sortedBy { it.toEpochDay() }
        val out = HashMap<LocalDate, DayBalances>()
        for (day in days) {
            val txs = sortedTxDays.takeWhile { it <= day }.flatMap { txByDay.getValue(it) }
            val bal = Balances.compute(accounts, txs).toMutableMap()
            if (day >= today) {
                for ((d, m) in deltas) if (d <= day) for ((acc, v) in m) bal[acc]?.let { bal[acc] = it + v }
            }
            var total: Decimal? = DECIMAL_ZERO
            for (a in accounts) {
                total = try {
                    total?.dPlus(convert(Money.fromMinor(bal[a.id] ?: 0, a.currency), a.currency, defaultCurrency, rates))
                } catch (e: CalcException) {
                    null
                }
            }
            val totalMinor = total?.let { Money.toMinor(it, defaultCurrency) }
            val ratios = buildList {
                if (totalMinor != null) ratio(totalMinor, totalRed, totalGreen)?.let { add(it) }
                for (a in accounts) ratio(bal[a.id] ?: 0, a.redBelow, a.greenAbove)?.let { add(it) }
            }
            out[day] = DayBalances(bal, totalMinor, ratios.minOrNull())
        }
        return out
    }

    fun ratio(v: Long, red: Long?, green: Long?): Float? {
        if (red == null || green == null || green <= red) return null
        return ((v - red).toFloat() / (green - red)).coerceIn(0f, 1f)
    }

    /** 12 345 → „12,3k“, 1 234 567 → „1,2M“ (z nejmenší jednotky měny). */
    fun compact(minor: Long, currency: String, decimalComma: Boolean): String {
        val v = Money.fromMinor(minor, currency).dPlain().toDouble()
        val a = kotlin.math.abs(v)
        fun f(x: Double, dec: Int): String {
            val p = if (dec == 1) 10.0 else 1.0
            val r = kotlin.math.round(x * p) / p
            val s = if (dec == 1) { val t = r.toString(); if ('.' in t) t else "$t.0" } else r.toLong().toString()
            return s
        }
        val s = when {
            a >= 1_000_000 -> f(v / 1_000_000, 1) + "M"
            a >= 10_000 -> f(v / 1_000, 0) + "k"
            a >= 1_000 -> f(v / 1_000, 1) + "k"
            else -> f(v, 0)
        }
        return if (decimalComma) s.replace('.', ',') else s
    }
}

/** Výhled: zůstatky po dnech (ve výchozí měně), nejnižší bod a plánované pohyby, které ho tvoří. */
class ForecastResult(
    val series: List<Pair<LocalDate, Long>>,
    val low: Forecast.Low?,
    /** Plánované pohyby v horizontu s dnem, kdy se započítají. */
    val events: List<Pair<LocalDate, Occurrence>>,
    /** Běžná útrata za den (pro popisek), v nejmenší jednotce. */
    val dailySpending: Long,
    /** Pohyby přidané scénářem „co když“. */
    val added: List<ScenarioEvent> = emptyList(),
)

object ForecastRun {
    /** [occ] = výskyty od roku zpět do posledního dne horizontu. */
    fun compute(
        fin: FinanceState, accounts: List<Account>, occAll: List<Occurrence>, today: LocalDate, days: Int, mode: SpendingMode,
        currency: String, rates: RateProvider, budgetStartDay: Int,
        scenario: List<ScenarioChange> = emptyList(),
    ): ForecastResult {
        val ids = accounts.map { it.id }.toSet()
        val dates = (0..days).map { today.plusDays(it.toLong()) }
        val occ = Scenario.drop(occAll, scenario).filter { it.touches(ids) }
        val proj = DayProjection.project(fin, accounts, occ, dates, today, false, currency, null, null, rates)
        val base = dates.mapNotNull { d -> proj[d]?.total?.let { d to it } }
        val avg = if (mode == SpendingMode.AVERAGE) Forecast.averageDaily(fin, ids, today, currency, rates) else 0L
        val perDay: (LocalDate) -> Long = when (mode) {
            SpendingMode.NONE -> { _ -> 0L }
            SpendingMode.AVERAGE -> { _ -> avg }
            SpendingMode.BUDGET -> Forecast.budgetDaily(fin, today, currency, rates, budgetStartDay)
        }
        val added = Scenario.events(scenario, today, dates.last())
        val series = Scenario.apply(Forecast.withSpending(base, today, perDay), added)
        val events = occ.filter { it.signIn(ids) != 0 }
            .mapNotNull { o -> Projection.effectiveDay(o, today, false)?.takeIf { it <= dates.last() }?.let { it to o } }
            .sortedBy { it.first.toEpochDay() }
        return ForecastResult(series, Forecast.lowest(series, today), events, perDay(today.plusDays(1)), added)
    }
}
