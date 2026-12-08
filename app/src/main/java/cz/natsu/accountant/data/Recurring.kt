package cz.natsu.accountant.data

import cz.natsu.accountant.bank.BankImport
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Návrh plánované platby nalezený v historii pohybů. */
data class RecurringCandidate(
    /** Stabilní klíč skupiny (účet, druh, název) – pro „skrýt“. */
    val key: String,
    val title: String,
    val kind: TxKind,
    val accountId: Long,
    val categoryId: Long?,
    val recurrence: Recurrence,
    val interval: Int,
    /** Typická částka (medián posledních tří). */
    val amount: Long,
    /** Částky se liší o víc než 10 %. */
    val amountVaries: Boolean,
    val dates: List<LocalDate>,
    /** Nejbližší další termín (dnes nebo později). */
    val next: LocalDate,
    val txIds: List<Long>,
) {
    val count get() = dates.size
    val last get() = dates.last()
    val periodLabel: String get() = when {
        recurrence == Recurrence.WEEKLY && interval == 1 -> "každý týden"
        recurrence == Recurrence.WEEKLY -> "každé $interval týdny"
        recurrence == Recurrence.MONTHLY && interval == 1 -> "každý měsíc"
        recurrence == Recurrence.MONTHLY && interval == 3 -> "čtvrtletně"
        recurrence == Recurrence.MONTHLY && interval == 6 -> "pololetně"
        recurrence == Recurrence.MONTHLY -> "každé $interval měsíce"
        else -> "každý rok"
    }
}

object Recurring {
    private class Shape(val rec: Recurrence, val interval: Int, val days: IntRange, val minCount: Int)

    private val SHAPES = listOf(
        Shape(Recurrence.WEEKLY, 1, 6..8, 4),
        Shape(Recurrence.WEEKLY, 2, 13..15, 3),
        Shape(Recurrence.MONTHLY, 1, 26..35, 3),
        Shape(Recurrence.MONTHLY, 2, 56..66, 3),
        Shape(Recurrence.MONTHLY, 3, 85..97, 3),
        Shape(Recurrence.MONTHLY, 6, 170..195, 2),
        Shape(Recurrence.YEARLY, 1, 350..380, 2),
    )

    private fun day(ts: Long) = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    fun step(d: LocalDate, rec: Recurrence, interval: Int): LocalDate = when (rec) {
        Recurrence.DAILY -> d.plusDays(interval.toLong())
        Recurrence.WEEKLY -> d.plusWeeks(interval.toLong())
        Recurrence.MONTHLY -> d.plusMonths(interval.toLong())
        Recurrence.YEARLY -> d.plusYears(interval.toLong())
        Recurrence.NONE -> d
    }

    fun groupKey(accountId: Long, kind: TxKind, title: String) = "$accountId:${kind.name}:${BankImport.key(title)}"

    /**
     * Najde pravidelné příjmy a výdaje bez plánu: stejný účet, druh a začátek názvu, pravidelný rozestup
     * a poslední výskyt nedávno. Vynechá skupiny, které už pokrývá aktivní plán, a klíče v [dismissed].
     */
    fun detect(fin: FinanceState, today: LocalDate = LocalDate.now(), dismissed: Set<String> = emptySet()): List<RecurringCandidate> {
        val from = today.minusDays(800)
        val groups = fin.transactions
            .filter { (it.kind == TxKind.EXPENSE || it.kind == TxKind.INCOME) && it.plannedId == null && it.amount > 0 }
            .filter { BankImport.key(it.title).isNotBlank() && day(it.timestamp) >= from }
            .groupBy { groupKey(it.accountId, it.kind, it.title) }
        val plans = fin.planned.filter { it.active && it.recurrence != Recurrence.NONE }

        return groups.mapNotNull { (key, txs) ->
            if (key in dismissed) return@mapNotNull null
            val sorted = txs.sortedBy { it.timestamp }.distinctBy { day(it.timestamp) }
            if (sorted.size < 2) return@mapNotNull null
            val dates = sorted.map { day(it.timestamp) }
            val gaps = dates.zipWithNext { a, b -> (b.toEpochDay() - a.toEpochDay()).toInt() }
            val median = gaps.sorted()[gaps.size / 2]
            val shape = SHAPES.firstOrNull { median in it.days } ?: return@mapNotNull null
            if (dates.size < shape.minCount) return@mapNotNull null
            val tol = maxOf(4, median / 5)
            if (gaps.count { abs(it - median) <= tol } * 4 < gaps.size * 3) return@mapNotNull null
            // ještě běží: poslední výskyt nejvýš o půl periody později, než měl přijít další
            if (today.toEpochDay() - dates.last().toEpochDay() > median * 3 / 2) return@mapNotNull null

            val recent = sorted.takeLast(3).map { it.amount }
            val amount = recent.sorted()[recent.size / 2]
            val varies = recent.any { abs(it - amount) * 10 > amount }
            val first = sorted.first()
            val kind = first.kind
            val accountId = first.accountId
            val k = BankImport.key(first.title)
            val covered = plans.any { p ->
                p.accountId == accountId && p.kind == kind &&
                    (BankImport.key(p.title) == k || (p.recurrence == shape.rec && abs(p.amount - amount) * 10 <= amount))
            }
            if (covered) return@mapNotNull null

            var next = step(dates.last(), shape.rec, shape.interval)
            while (next < today) next = step(next, shape.rec, shape.interval)
            RecurringCandidate(
                key = key, title = sorted.last().title, kind = kind, accountId = accountId,
                categoryId = sorted.mapNotNull { it.categoryId }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
                recurrence = shape.rec, interval = shape.interval, amount = amount, amountVaries = varies,
                dates = dates, next = next, txIds = sorted.map { it.id },
            )
        }.sortedWith(compareByDescending<RecurringCandidate> { it.count }.thenByDescending { it.amount })
    }
}
