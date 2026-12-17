package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.math.abs

/** Ruční párování termínu plánu s už zapsaným pohybem (pohyb zapsaný dřív než potvrzení, ztracená vazba). */
object OccurrencePairing {
    /** Jak daleko od termínu (dny) hledat. */
    const val DAYS = 10

    /**
     * Kandidáti pro termín [o]: nenavázané pohyby stejného typu a účtu (u převodu i cílového) v okolí termínu.
     * Nejdřív se stejnou částkou, pak podle rozdílu částky a vzdálenosti od termínu.
     */
    fun candidates(o: Occurrence, transactions: List<Transaction>, days: Int = DAYS): List<Transaction> {
        val p = o.planned
        val from = o.date.minusDays(days.toLong())
        val to = o.windowEnd.plusDays(days.toLong())
        fun distance(t: Transaction): Long {
            val d = dateOfMillis(t.timestamp)
            return if (d < o.date) o.date.toEpochDay() - d.toEpochDay()
            else if (d > o.windowEnd) d.toEpochDay() - o.windowEnd.toEpochDay() else 0
        }
        return transactions.filter { t ->
            t.plannedId == null && t.kind == p.kind && t.accountId == p.accountId &&
                (!p.isTransfer || t.toAccountId == p.toAccountId) &&
                dateOfMillis(t.timestamp).let { it >= from && it <= to }
        }.sortedWith(
            compareBy<Transaction>({ if (o.amount != null && it.amount == o.amount) 0 else 1 },
                { o.amount?.let { a -> abs(it.amount - a) } ?: 0L }, { distance(it) }),
        )
    }
}
