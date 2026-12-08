package cz.natsu.accountant.notify

import cz.natsu.accountant.AppContainer
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.rates.RateTable
import cz.natsu.accountant.settings.AppSettings
import cz.natsu.accountant.ui.screens.formulaAmount
import java.time.LocalDate
import java.time.ZoneId

/** Den, kdy je termín splatný (u rozmezí jeho konec). */
fun Occurrence.dueDay(): LocalDate = if (planned.windowDays > 0) windowEnd else date

/**
 * Částka k zapsání. U částky v cizí měně (např. 50 USD) se přepočte kurzem ze dne splatnosti,
 * když [dueRate] a termín už proběhl, jinak aktuálním kurzem. Vrací i použitý lístek (do poznámky).
 */
suspend fun confirmAmount(
    c: AppContainer, o: Occurrence, fin: FinanceState, s: AppSettings, dueRate: Boolean, today: LocalDate = LocalDate.now(),
): Pair<Long?, RateTable?> {
    if (!o.planned.followsRate || o.exception?.amount != null) return o.amount to null
    val table = (if (dueRate && o.dueDay() < today) c.rates.ratesOn(o.dueDay()) else null) ?: c.rates.table.value
    val rates = table ?: c.rates.provider
    val ctx = CalcContext(rates, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, rates, s.defaultCurrency) }
    return formulaAmount(o.planned, o.original, fin, ctx).first to table
}

/** Poznámka k potvrzení cizí měny: „50 USD (kurz ČNB 3. 12. 2026)“. */
fun rateNote(o: Occurrence, table: RateTable?): String =
    if (!o.planned.followsRate) "" else o.planned.expression +
        (table?.let { " (kurz ČNB ${it.date.dayOfMonth}. ${it.date.monthValue}. ${it.date.year})" } ?: "")

/**
 * Automaticky potvrdí splatné termíny plánů se zapnutým „Automaticky potvrzovat“.
 * Jen termíny od zapnutí volby, aby se nezapsala stará historie. Vrací zapsané termíny s částkou.
 */
suspend fun autoConfirmDue(c: AppContainer, fin: FinanceState, s: AppSettings, today: LocalDate = LocalDate.now()): List<Pair<Occurrence, Long>> {
    val plans = fin.planned.filter { it.active && it.autoConfirmFrom != null }
    if (plans.isEmpty()) return emptyList()
    val ctxNow = CalcContext(c.rates.provider, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, c.rates.provider, s.defaultCurrency) }
    val occ = Occurrences.build(plans, fin.plannedExceptions, fin.transactions, today.minusDays(120), today, fin.priceChanges, fin.planned) { p, d ->
        formulaAmount(p, d, fin, ctxNow)
    }
    val done = mutableListOf<Pair<Occurrence, Long>>()
    for (o in occ) {
        val due = o.dueDay()
        if (o.confirmedTx != null || o.skipped || due > today || due.toEpochDay() < o.planned.autoConfirmFrom!!) continue
        val (amount, table) = confirmAmount(c, o, fin, s, o.planned.dueDateRate, today)
        if (amount == null || amount <= 0) continue
        val cur = fin.accountById[o.planned.accountId]?.currency ?: "CZK"
        // Zapíše se na den splatnosti v poledne
        val ts = due.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        c.finance.confirmOccurrence(
            o, amount, ts, Money.toInput(amount, cur, s.decimalComma),
            listOf(rateNote(o, table), "potvrzeno automaticky").filter { it.isNotBlank() }.joinToString(" · "),
        )
        done += o to amount
    }
    return done
}
