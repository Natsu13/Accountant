package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.math.roundToLong

/**
 * Podíl osoby na plánu (sdílené předplatné): za každý potvrzený termín jí vznikne dluh „dluží mně“.
 * [amount] = pevná částka v haléřích měny účtu plánu, nebo [percent] z zaplacené částky.
 */
data class PlanShare(val alias: String, val amount: Long? = null, val percent: Double? = null) {
    fun of(paid: Long): Long = amount ?: ((percent ?: 0.0) * paid / 100).roundToLong()
}

/** Uložení podílů ve sloupci [PlannedPayment.shares]: řádky „alias 12345“ nebo „alias 33.3%“. */
object PlanShares {
    fun parse(text: String): List<PlanShare> = text.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2 || parts[0].isBlank()) return@mapNotNull null
        val v = parts[1].trim()
        if (v.endsWith("%")) v.dropLast(1).trim().replace(',', '.').toDoubleOrNull()?.let { PlanShare(parts[0], percent = it) }
        else v.toLongOrNull()?.let { PlanShare(parts[0], amount = it) }
    }

    fun format(list: List<PlanShare>): String = list.joinToString("\n") { s ->
        "${s.alias} " + (s.amount?.toString() ?: (s.percent!!.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } + "%"))
    }

    /** Značka dluhu vzniklého z termínu – podle ní se dluh nevytvoří dvakrát. Alias plánu je stejný na všech zařízeních. */
    fun source(plan: PlannedPayment, occurrenceDate: Long) = "plan:${plan.alias}:$occurrenceDate"
}

/** Přehled pravidelných výdajů (předplatné, nájem…) přepočtený na měsíc a rok. */
object Subscriptions {
    data class Row(
        val plan: PlannedPayment,
        /** Částka jednoho termínu (měna účtu). */
        val amount: Long,
        val monthly: Long,
        val yearly: Long,
        /** Cena termínu před rokem, pokud se od té doby změnila. */
        val yearAgo: Long?,
        /** Kolik z toho měsíčně platí ostatní (podíly). */
        val othersMonthly: Long,
    ) {
        val myMonthly get() = monthly - othersMonthly
    }

    /** Kolik termínů připadá na rok. */
    fun perYear(rec: Recurrence, interval: Int): Double {
        val i = interval.coerceAtLeast(1)
        return when (rec) {
            Recurrence.DAILY -> 365.0 / i
            Recurrence.WEEKLY -> 365.0 / 7 / i
            Recurrence.MONTHLY -> 12.0 / i
            Recurrence.YEARLY -> 1.0 / i
            Recurrence.NONE -> 0.0
        }
    }

    /**
     * Aktivní opakované výdaje seřazené od nejdražšího (měsíčně). [amountOf] = aktuální částka termínu
     * (u vzorce nebo cizí měny ji spočítá volající), výchozí je uložená částka.
     */
    fun rows(fin: FinanceState, today: LocalDate = todayDate(), amountOf: (PlannedPayment) -> Long = { it.amount }): List<Row> {
        val day = today.toEpochDay()
        val changes = fin.priceChanges.groupBy { it.plannedId }
        return fin.planned
            .filter { it.active && it.kind == TxKind.EXPENSE && it.recurrence != Recurrence.NONE }
            .filter { it.endType != EndType.DATE || (it.endDate ?: Long.MAX_VALUE) >= day }
            .map { p ->
                val amount = amountOf(p)
                val n = perYear(p.recurrence, p.interval)
                val yearAgo = changes[p.id].orEmpty()
                    .filter { it.effectiveFrom in (day - 365)..day && it.oldAmount != null }
                    .minByOrNull { it.effectiveFrom }?.oldAmount?.takeIf { it != amount }
                val others = PlanShares.parse(p.shares).sumOf { it.of(amount) }.coerceAtMost(amount)
                Row(p, amount, (amount * n / 12).roundToLong(), (amount * n).roundToLong(), yearAgo, (others * n / 12).roundToLong())
            }
            .sortedByDescending { it.monthly }
    }
}
