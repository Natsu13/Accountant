package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Čerpání rozpočtu kategorie za měsíc. Částky jsou v nejmenší jednotce [currency]. */
data class BudgetStatus(
    val category: Category,
    val currency: String,
    val limit: Long,
    val spent: Long,
    /** Odhad útraty na konci měsíce při dosavadním tempu (jen pro běžící měsíc, jinak = [spent]). */
    val projected: Long,
) {
    val ratio: Double get() = if (limit <= 0) 0.0 else spent.toDouble() / limit
    val remaining: Long get() = limit - spent
}

object Budgets {
    /** Rozpočtové období pojmenované měsícem [month]: od [startDay]. dne tohoto měsíce do dne před [startDay]. dalšího. */
    fun period(month: YearMonth, startDay: Int): ClosedRange<LocalDate> {
        val next = month.plusMonths(1)
        val start = month.atDay(startDay.coerceAtMost(month.lengthOfMonth()))
        val end = next.atDay(startDay.coerceAtMost(next.lengthOfMonth())).minusDays(1)
        return start..end
    }

    /** Měsíc, jehož období obsahuje [day]. */
    fun monthOf(day: LocalDate, startDay: Int): YearMonth {
        val ym = YearMonth.from(day)
        return if (day >= period(ym, startDay).start) ym else ym.minusMonths(1)
    }

    /**
     * Rozpočty výdajových kategorií za období [month] (viz [period]). Do kategorie se počítají i výdaje podkategorií.
     * Pohyby v jiné měně se přepočtou kurzem; bez kurzu se vynechají.
     */
    fun compute(
        fin: FinanceState, month: YearMonth, rates: RateProvider, startDay: Int = 1, today: LocalDate = LocalDate.now(),
    ): List<BudgetStatus> {
        val budgeted = fin.categories.filter { it.kind == CategoryKind.EXPENSE && (it.budget ?: 0) > 0 }
        if (budgeted.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        val range = period(month, startDay)
        val inMonth = fin.transactions.filter {
            it.kind == TxKind.EXPENSE && it.categoryId != null &&
                Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() in range
        }
        val days = range.endInclusive.toEpochDay() - range.start.toEpochDay() + 1
        val dayIndex = today.toEpochDay() - range.start.toEpochDay() + 1
        val elapsed = if (today in range) dayIndex.toDouble() / days else 1.0
        return budgeted.map { c ->
            val cur = c.budgetCurrency ?: "CZK"
            var spent = 0L
            for (t in inMonth) {
                val tc = fin.categoryById[t.categoryId] ?: continue
                if (tc.id != c.id && tc.parentId != c.id) continue
                val from = fin.currencyOf(t)
                spent += if (from == cur) t.amount else try {
                    Money.toMinor(convert(Money.fromMinor(t.amount, from), from, cur, rates), cur)
                } catch (e: CalcException) {
                    continue
                }
            }
            // Odhad až od 10. dne – dřív je tempo podle pár nákupů moc rozkolísané
            val projected = if (elapsed < 1.0 && dayIndex >= 10) (spent / elapsed).toLong() else spent
            BudgetStatus(c, cur, c.budget!!, spent, projected)
        }.sortedByDescending { it.ratio }
    }
}
