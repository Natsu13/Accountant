package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/**
 * Vývoj majetku (čisté jmění) v čase: součet všech účtů a k tomu zůstatky dluhů s lidmi
 * („dluží mně“ plus, „dlužím já“ mínus) a bez zbývajících dluhů z půjček ([Loans]). Cizí měny přepočtené dnešním kurzem.
 */
object NetWorth {
    /** Stav ke konci dne [day] (epochDay) v nejmenší jednotce cílové měny. */
    data class Point(val day: Long, val accounts: Long, val debts: Long) {
        val total get() = accounts + debts
    }

    private fun toCur(minor: Long, from: String, to: String, rates: RateProvider): Long =
        if (from == to) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to)
        } catch (e: CalcException) { 0L }

    /** Den prvního záznamu (pohyb nebo dluh); null = zatím nic. */
    fun firstDay(fin: FinanceState): Long? =
        (fin.transactions.map { it.timestamp } + fin.debtItems.map { it.timestamp }).minOrNull()?.let { dateOfMillis(it).toEpochDay() }

    /**
     * Řada nejvýš [maxPoints] bodů od [from] do [to] (epochDay, včetně). Krok se zvětší, aby bodů nebylo moc;
     * poslední bod je vždy [to]. [accountIds] null = všechny účty.
     */
    fun series(
        fin: FinanceState, from: Long, to: Long, currency: String, rates: RateProvider,
        withDebts: Boolean = true, accountIds: Set<Long>? = null, maxPoints: Int = 120,
    ): List<Point> {
        if (to < from) return emptyList()
        val accs = fin.accounts.filter { accountIds == null || it.id in accountIds }
        val curOf = accs.associate { it.id to it.currency }
        // Změny po dnech: (den, účty, dluhy)
        val acc = HashMap<Long, Long>()
        val debt = HashMap<Long, Long>()
        val baseAcc = accs.sumOf { toCur(it.initialBalance, it.currency, currency, rates) }
        for (t in fin.transactions) {
            val d = dateOfMillis(t.timestamp).toEpochDay()
            for (id in setOfNotNull(t.accountId, t.toAccountId)) {
                val cur = curOf[id] ?: continue
                val e = Ledger.effect(t, id) ?: continue
                acc[d] = (acc[d] ?: 0) + toCur(e, cur, currency, rates)
            }
        }
        if (withDebts) for (i in fin.debtItems) {
            val v = toCur(i.amount, i.currency, currency, rates)
            val d = dateOfMillis(i.timestamp).toEpochDay()
            debt[d] = (debt[d] ?: 0) + if (i.direction == DebtDirection.OWED_TO_ME) v else -v
        }
        // Vše před začátkem rovnou do výchozího stavu
        var a = baseAcc
        var b = 0L
        acc.forEach { (d, v) -> if (d < from) a += v }
        debt.forEach { (d, v) -> if (d < from) b += v }
        val step = maxOf(1L, (to - from + maxPoints - 1) / maxPoints)
        val loans = if (withDebts) Loans.debtAt(fin.loans, fin.loanEvents) else { _ -> emptyList() }
        val out = ArrayList<Point>()
        var day = from
        var last = from - 1
        while (true) {
            val until = minOf(day, to)
            for (x in (last + 1)..until) { a += acc[x] ?: 0; b += debt[x] ?: 0 }
            last = until
            out += Point(until, a, b - loans(until).sumOf { (c, v) -> toCur(v, c, currency, rates) })
            if (until >= to) break
            day += step
        }
        return out
    }
}
