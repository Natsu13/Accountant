package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*

object DebtMath {
    /** Součet položek dluhu v [currency] (dluhy kladně, splátky záporně) + měny bez kurzu. */
    fun sum(items: List<DebtItem>, currency: String, rates: RateProvider): Pair<Long, List<String>> {
        var sum = DECIMAL_ZERO
        val missing = mutableSetOf<String>()
        for (d in items) {
            try {
                sum = sum.dPlus(convert(Money.fromMinor(d.amount, d.currency), d.currency, currency, rates))
            } catch (e: CalcException) {
                missing += d.currency
            }
        }
        return Money.toMinor(sum, currency) to missing.toList()
    }
}
