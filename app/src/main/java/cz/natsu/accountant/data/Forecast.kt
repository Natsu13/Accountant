package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** S čím výhled počítá kromě plánovaných pohybů. */
enum class SpendingMode(val label: String, val short: String) {
    NONE("Jen plánované platby a příjmy", "jen plány"),
    AVERAGE("+ běžná útrata (průměr 3 měsíců)", "+ průměrná útrata"),
    BUDGET("+ běžná útrata podle rozpočtů", "+ rozpočty"),
}

object Forecast {
    private fun day(ts: Long) = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun toCur(minor: Long, from: String, to: String, rates: RateProvider): Long? =
        if (from == to) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to)
        } catch (e: CalcException) { null }

    /**
     * Průměrná denní běžná útrata (výdaje, které nejsou potvrzením plánu) z účtů [accountIds]
     * za posledních [days] dní před [today], v nejmenší jednotce [currency].
     */
    fun averageDaily(fin: FinanceState, accountIds: Set<Long>, today: LocalDate, currency: String, rates: RateProvider, days: Int = 90): Long {
        val from = today.minusDays(days.toLong())
        val sum = fin.transactions.filter {
            it.kind == TxKind.EXPENSE && it.plannedId == null && it.accountId in accountIds && day(it.timestamp).let { d -> d >= from && d < today }
        }.sumOf { toCur(it.amount, fin.currencyOf(it), currency, rates) ?: 0L }
        return sum / days
    }

    /**
     * Útrata podle rozpočtů na den [d]: v běžícím období zbytek rozpočtů rozložený do zbývajících dní,
     * v dalších obdobích celý rozpočet rozložený do dní období.
     */
    fun budgetDaily(fin: FinanceState, today: LocalDate, currency: String, rates: RateProvider, startDay: Int): (LocalDate) -> Long {
        val current = Budgets.monthOf(today, startDay)
        val status = Budgets.compute(fin, current, rates, startDay, today)
        if (status.isEmpty()) return { 0L }
        val limit = status.sumOf { toCur(it.limit, it.currency, currency, rates) ?: 0L }
        val remaining = status.sumOf { toCur((it.limit - it.spent).coerceAtLeast(0), it.currency, currency, rates) ?: 0L }
        val curRange = Budgets.period(current, startDay)
        val daysLeft = (curRange.endInclusive.toEpochDay() - today.toEpochDay()).coerceAtLeast(1)
        val cache = HashMap<YearMonth, Long>()
        return { d ->
            if (d in curRange) remaining / daysLeft
            else {
                val ym = Budgets.monthOf(d, startDay)
                cache.getOrPut(ym) {
                    val r = Budgets.period(ym, startDay)
                    limit / (r.endInclusive.toEpochDay() - r.start.toEpochDay() + 1)
                }
            }
        }
    }

    /** Odečte běžnou útratu od zítřka dál (kumulativně; dnešek už je v pohybech). [base] = zůstatky po dnech jen z plánů. */
    fun withSpending(base: List<Pair<LocalDate, Long>>, today: LocalDate, perDay: (LocalDate) -> Long): List<Pair<LocalDate, Long>> {
        var spent = 0L
        return base.map { (d, v) ->
            if (d > today) spent += perDay(d)
            d to v - spent
        }
    }

    data class Low(val date: LocalDate, val value: Long)

    /** Nejnižší bod od [today] (při shodě ten dřívější). */
    fun lowest(series: List<Pair<LocalDate, Long>>, today: LocalDate): Low? =
        series.filter { it.first >= today }.minByOrNull { it.second }?.let { Low(it.first, it.second) }
}
