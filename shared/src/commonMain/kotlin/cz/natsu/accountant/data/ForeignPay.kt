package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.dateOfMillis
import cz.natsu.accountant.time.toEpochDay
import kotlin.math.abs

/** Původní částka platby v cizí měně (nejmenší jednotky). */
data class ForeignAmount(val amount: Long, val currency: String)

/**
 * Porovnání kurzu, který dala banka, s kurzem ČNB ze dne platby. [foreign] = cizí měna, [money] = částka v [currency].
 * [cost] = kolik si banka vzala navíc (záporné = vyšlo to líp než ČNB); null = chybí kurz.
 */
data class PayRate(val foreign: ForeignAmount, val money: Long, val currency: String, val estimate: Boolean, val cnb: Long?, val cost: Long?) {
    val percent: Double? get() = if (cost == null || cnb == null || cnb == 0L) null else cost * 100.0 / cnb
}

/** Součet za víc plateb v jedné měně. [base] = totéž kurzem ČNB. */
data class PayRateTotal(val cost: Long, val base: Long, val count: Int, val estimates: Int, val missing: Int)

/** Skutečný kurz plateb v cizí měně. Zůstatky počítají dál jen s částkou pohybu v měně účtu. */
object ForeignPay {
    private val STATEMENT = Regex("""(-?\d[\d\s\u00a0]*(?:[.,]\d+)?)\s*([A-Z]{3})\s+kurz""")

    /** „50 USD“ → 50 USD; bez měny, v měně účtu nebo nesrozumitelné = null. Kurz není potřeba. */
    fun ofExpression(expression: String, accountCurrency: String, ctx: CalcContext): ForeignAmount? {
        val v = runCatching { Calc.evaluateExpression(expression, ctx.copy(defaultCurrency = accountCurrency)) }.getOrNull() ?: return null
        val cur = v.currency?.takeIf { it != accountCurrency } ?: return null
        return runCatching { ForeignAmount(Money.toMinor(v.amount, cur), cur) }.getOrNull()?.takeIf { it.amount > 0 }
    }

    /** Cizí měna plánu, jehož částka sleduje kurz („50 USD“). */
    fun ofPlan(p: PlannedPayment, accountCurrency: String, decimalComma: Boolean): ForeignAmount? =
        if (!p.followsRate) null else ofExpression(p.expression, accountCurrency, CalcContext(NoRates, decimalComma, accountCurrency) { null })

    /** Řádek výpisu „20,00 USD kurz: 22,462 CZK/USD“. */
    fun ofStatement(text: String?): ForeignAmount? {
        val m = text?.let { STATEMENT.find(it) } ?: return null
        val code = m.groupValues[2].takeIf { Currencies.isKnownCode(it) } ?: return null
        val n = m.groupValues[1].filterNot { it.isWhitespace() || it == '\u00a0' }.replace(',', '.').removePrefix("-")
        return runCatching { ForeignAmount(Money.toMinor(decimal(n), code), code) }.getOrNull()?.takeIf { it.amount > 0 }
    }

    fun of(t: Transaction): ForeignAmount? = t.foreignCurrency?.let { c -> t.foreignAmount?.takeIf { it > 0 }?.let { ForeignAmount(it, c) } }

    /** Položky pohybu přepočtené z částky [from] na skutečně strženou [to]; dohromady dají zase přesně celek, dluhy lidí se změní stejným poměrem. */
    fun rescale(items: List<TransactionItem>, from: Long, to: Long): List<TransactionItem> {
        if (items.isEmpty() || from <= 0 || from == to) return items
        fun part(v: Long) = kotlin.math.round(v.toDouble() * to / from).toLong()
        val out = items.map { it.copy(amount = part(it.amount), expression = "", personAmount = it.personAmount?.let(::part)) }.toMutableList()
        val rest = part(items.sumOf { it.amount }) - out.sumOf { it.amount }
        val big = out.indices.maxBy { out[it].amount }
        out[big] = out[big].copy(amount = out[big].amount + rest)
        return out
    }

    /** [income] = peníze přišly (banka si bere tím, že připíše míň). [rates] = kurzy ČNB ze dne platby. */
    fun rate(foreign: ForeignAmount, money: Long, currency: String, income: Boolean, estimate: Boolean, rates: RateProvider): PayRate? {
        if (foreign.amount <= 0 || money <= 0 || foreign.currency == currency) return null
        val cnb = Trips.toCur(foreign.amount, foreign.currency, currency, rates)
        return PayRate(foreign, money, currency, estimate, cnb, cnb?.let { if (income) it - money else money - it })
    }

    /** Pohyb v cizí měně, nebo převod mezi účty v různých měnách (směna, výběr); jinak null. */
    fun rate(t: Transaction, fin: FinanceState, rates: RateProvider): PayRate? {
        val cur = fin.accountById[t.accountId]?.currency ?: return null
        if (t.kind == TxKind.TRANSFER) {
            val to = t.toAccountId?.let { fin.accountById[it] }?.currency ?: return null
            val got = t.toAmount ?: return null
            return if (to == "CZK") rate(ForeignAmount(t.amount, cur), got, to, true, false, rates)
            else rate(ForeignAmount(got, to), t.amount, cur, false, false, rates)
        }
        return of(t)?.let { rate(it, t.amount, cur, t.kind == TxKind.INCOME, t.foreignEstimate, rates) }
    }

    private fun one(code: String, money: Double, foreign: Double, currency: String, dc: Boolean): String {
        val u = Currencies.rateUnit(code, true)
        return "$u $code = ${InvoiceFx.rateText(money / foreign * u, dc)} ${Currencies.symbol(currency)}"
    }

    /** Text k pohybu: původní částka s kurzem a pod ní srovnání s ČNB. */
    fun lines(r: PayRate, dc: Boolean): List<String> {
        val f = Money.fromMinor(r.foreign.amount, r.foreign.currency).dPlain().toDouble()
        fun major(v: Long) = Money.fromMinor(v, r.currency).dPlain().toDouble()
        val head = Money.format(r.foreign.amount, r.foreign.currency, dc) + " · " + one(r.foreign.currency, major(r.money), f, r.currency, dc)
        if (r.estimate) return listOf(head, "Odhad podle ČNB – banka nejspíš strhne trochu jinou částku")
        val cnb = r.cnb ?: return listOf(head, "Kurz ČNB z toho dne chybí")
        val cost = r.cost!!
        val pct = percent(r.percent ?: 0.0, dc)
        return listOf(head, "ČNB: " + one(r.foreign.currency, major(cnb), f, r.currency, dc) + " · " + when {
            cost == 0L || abs(r.percent ?: 0.0) < 0.05 -> "přesně podle ČNB"
            cost > 0 -> "přepočet stál navíc ${Money.format(cost, r.currency, dc)} ($pct)"
            else -> "o ${Money.format(-cost, r.currency, dc)} líp než ČNB ($pct)"
        })
    }

    private fun percent(p: Double, dc: Boolean): String {
        val t = kotlin.math.round(abs(p) * 10).toLong()
        return "${t / 10}${if (dc) "," else "."}${t % 10} %"
    }

    /** Dny, ke kterým jsou potřeba kurzy ČNB pro [total]. */
    fun days(txs: List<Transaction>, fin: FinanceState): Set<Long> =
        txs.filter { rate(it, fin, NoRates) != null }.mapTo(HashSet()) { dateOfMillis(it.timestamp).toEpochDay() }

    /** Součet v měně [currency]; odhady se nezapočítají (kurz banky ještě není známý). [ratesAt] = kurzy pro den. */
    fun total(txs: List<Transaction>, fin: FinanceState, currency: String, ratesAt: (Long) -> RateProvider): PayRateTotal {
        var cost = 0L; var base = 0L; var n = 0; var est = 0; var missing = 0
        for (t in txs) {
            val rates = ratesAt(dateOfMillis(t.timestamp).toEpochDay())
            val r = rate(t, fin, rates) ?: continue
            if (r.estimate) { est++; continue }
            val c = r.cost?.let { Trips.toCur(it, r.currency, currency, rates) }
            val b = r.cnb?.let { Trips.toCur(it, r.currency, currency, rates) }
            if (c == null || b == null) { missing++; continue }
            cost += c; base += b; n++
        }
        return PayRateTotal(cost, base, n, est, missing)
    }

    /** „Přepočet stál navíc 312,50 Kč (2,4 %) · 5 plateb“; null = není co ukázat. */
    fun totalText(t: PayRateTotal, currency: String, dc: Boolean): String? {
        fun pays(n: Int) = "$n " + when (n) { 1 -> "platba"; in 2..4 -> "platby"; else -> "plateb" }
        if (t.count + t.estimates + t.missing == 0) return null
        val pct = percent(if (t.base == 0L) 0.0 else t.cost * 100.0 / t.base, dc)
        return listOfNotNull(
            when {
                t.count == 0 -> null
                t.cost > 0 -> "Přepočet měn stál navíc ${Money.format(t.cost, currency, dc)} ($pct) · ${pays(t.count)}"
                t.cost < 0 -> "Přepočet měn vyšel o ${Money.format(-t.cost, currency, dc)} líp než ČNB ($pct) · ${pays(t.count)}"
                else -> "Přepočet měn přesně podle ČNB · ${pays(t.count)}"
            },
            if (t.estimates > 0) "jen odhad: ${pays(t.estimates)}" else null,
            if (t.missing > 0) "bez kurzu ČNB: ${pays(t.missing)}" else null,
        ).joinToString(" · ")
    }
}
