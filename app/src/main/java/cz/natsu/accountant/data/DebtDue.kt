package cz.natsu.accountant.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Splatnost dluhů: které dluhy mají očekávanou splátku, kolik z nich zbývá a jestli jsou po splatnosti. */
object DebtDue {
    enum class State { UPCOMING, TODAY, OVERDUE }

    /** Otevřený dluh s očekávanou splátkou. [days] = dní do splatnosti (záporné = po splatnosti). */
    data class Entry(val item: DebtItem, val remaining: Long, val due: LocalDate, val state: State, val days: Long)

    /** Kolik z dluhu zbývá: částka minus splátky přiřazené k této položce (ve stejné měně). */
    fun remaining(item: DebtItem, all: List<DebtItem>): Long =
        item.amount + all.filter { it.relatedItemId == item.id && it.isRepayment && it.currency == item.currency }.sumOf { it.amount }

    fun stateOf(due: LocalDate, today: LocalDate): State = when {
        due.isBefore(today) -> State.OVERDUE
        due == today -> State.TODAY
        else -> State.UPCOMING
    }

    /** Info o splatnosti jedné položky, nebo null (bez data, splátka, zaplaceno nebo splaceno). */
    fun entry(item: DebtItem, all: List<DebtItem>, today: LocalDate = LocalDate.now()): Entry? {
        val dueDay = item.dueDate ?: return null
        if (item.isRepayment || item.paid) return null
        val left = remaining(item, all)
        if (left <= 0) return null
        val due = LocalDate.ofEpochDay(dueDay)
        return Entry(item, left, due, stateOf(due, today), ChronoUnit.DAYS.between(today, due))
    }

    /** Otevřené dluhy s očekávanou splátkou, nejdřív ty po splatnosti / nejbližší. */
    fun entries(items: List<DebtItem>, all: List<DebtItem> = items, today: LocalDate = LocalDate.now()): List<Entry> =
        items.mapNotNull { entry(it, all, today) }.sortedBy { it.due }

    /** Popisek pro seznam: „po splatnosti 3 dny“, „splatné dnes“, „splatné za 5 dní (12. 12.)“. */
    fun label(e: Entry): String = when (e.state) {
        State.OVERDUE -> "po splatnosti ${days(-e.days)}"
        State.TODAY -> "splatné dnes"
        State.UPCOMING -> if (e.days == 1L) "splatné zítra" else "splatné za ${days(e.days)} (${e.due.dayOfMonth}. ${e.due.monthValue}.)"
    }

    private fun days(n: Long) = "$n " + when {
        n == 1L -> "den"
        n in 2..4 -> "dny"
        else -> "dní"
    }
}
