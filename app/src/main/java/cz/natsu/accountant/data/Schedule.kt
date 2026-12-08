package cz.natsu.accountant.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

object CzechHolidays {
    private val fixed = setOf(
        1 to 1, 5 to 1, 5 to 8, 7 to 5, 7 to 6, 9 to 28, 10 to 28, 11 to 17, 12 to 24, 12 to 25, 12 to 26,
    )

    /** Velikonoční neděle (anonymní gregoriánský algoritmus). */
    fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(year, month, day)
    }

    private val names = mapOf(
        (1 to 1) to "Den obnovy samostatného českého státu, Nový rok",
        (5 to 1) to "Svátek práce",
        (5 to 8) to "Den vítězství",
        (7 to 5) to "Den slovanských věrozvěstů Cyrila a Metoděje",
        (7 to 6) to "Den upálení mistra Jana Husa",
        (9 to 28) to "Den české státnosti",
        (10 to 28) to "Den vzniku samostatného československého státu",
        (11 to 17) to "Den boje za svobodu a demokracii",
        (12 to 24) to "Štědrý den",
        (12 to 25) to "1. svátek vánoční",
        (12 to 26) to "2. svátek vánoční",
    )

    /** Název státního svátku, nebo null. */
    fun name(d: LocalDate): String? {
        names[d.monthValue to d.dayOfMonth]?.let { return it }
        val easter = easterSunday(d.year)
        if (d == easter.plusDays(1)) return "Velikonoční pondělí"
        if (d.year >= 2016 && d == easter.minusDays(2)) return "Velký pátek"
        return null
    }

    fun isHoliday(d: LocalDate): Boolean = name(d) != null

    fun isWorkingDay(d: LocalDate) =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && !isHoliday(d)

    fun workingDays(month: YearMonth): Int = (1..month.lengthOfMonth()).count { isWorkingDay(month.atDay(it)) }

    /** Posun na pracovní den: sobota → pátek, neděle → pondělí; pak dál ve stejném směru přes svátky. */
    fun adjustToWorkday(d: LocalDate): LocalDate {
        if (isWorkingDay(d)) return d
        val step = if (d.dayOfWeek == DayOfWeek.SATURDAY) -1L else 1L
        var x = d.plusDays(step)
        while (!isWorkingDay(x)) x = x.plusDays(step)
        return x
    }
}

object Schedule {
    private const val MAX_ITER = 20_000

    /** Původní data výskytů v intervalu [from, to] (včetně), bez výjimek. */
    fun dates(p: PlannedPayment, from: LocalDate, to: LocalDate): List<LocalDate> {
        val start = LocalDate.ofEpochDay(p.startDate)
        val out = mutableListOf<LocalDate>()
        val step = p.interval.coerceAtLeast(1).toLong()
        var n = 0L
        while (n < MAX_ITER) {
            val d = when (p.recurrence) {
                Recurrence.NONE -> if (n == 0L) start else break
                Recurrence.DAILY -> start.plusDays(n * step)
                Recurrence.WEEKLY -> start.plusWeeks(n * step)
                Recurrence.MONTHLY -> start.plusMonths(n * step)
                Recurrence.YEARLY -> start.plusYears(n * step)
            }
            if (d > to) break
            if (p.endType == EndType.COUNT && n >= (p.endCount ?: 1)) break
            if (p.endType == EndType.DATE && p.endDate != null && d.toEpochDay() > p.endDate) break
            if (d >= from) out += d
            n++
        }
        return out
    }

    /** Popis pravidla česky, např. „každý měsíc, 10.–15.“. */
    /**
     * Odpojí navázaný plán od zdroje (zdroj se maže): dostane vlastní opakování podle zdroje
     * a začne prvním termínem zdroje od [today] (nebo od svého „platí od“), posunutým o followDays.
     */
    fun detach(follower: PlannedPayment, src: PlannedPayment, today: LocalDate): PlannedPayment {
        val from = maxOf(LocalDate.ofEpochDay(follower.startDate), today.minusDays(follower.followDays.toLong()))
        val first = dates(src, from, from.plusYears(5)).firstOrNull()
        return follower.copy(
            followsPlanId = null, followDays = 0,
            startDate = (first ?: from).plusDays(follower.followDays.toLong()).toEpochDay(),
            recurrence = if (first == null) Recurrence.NONE else src.recurrence, interval = src.interval,
            windowDays = src.windowDays, workdayOnly = src.workdayOnly && follower.followDays == 0,
            active = follower.active && first != null,
        )
    }

    fun describe(p: PlannedPayment): String {
        val start = LocalDate.ofEpochDay(p.startDate)
        val window = if (p.windowDays > 0) " (rozmezí ${p.windowDays + 1} dní)" else ""
        val base = when (p.recurrence) {
            Recurrence.NONE -> "jednorázově ${start.dayOfMonth}. ${start.monthValue}. ${start.year}"
            Recurrence.DAILY -> if (p.interval <= 1) "každý den" else "každých ${p.interval} dní"
            Recurrence.WEEKLY -> (if (p.interval <= 1) "každý týden" else "každé ${p.interval}. týden") +
                ", ${czDay(start.dayOfWeek)}"
            Recurrence.MONTHLY -> (if (p.interval <= 1) "každý měsíc" else "každý ${p.interval}. měsíc") +
                ", ${start.dayOfMonth}." + if (p.windowDays > 0) "–${start.plusDays(p.windowDays.toLong()).dayOfMonth}." else ""
            Recurrence.YEARLY -> "každý rok ${start.dayOfMonth}. ${start.monthValue}."
        }
        val end = when (p.endType) {
            EndType.NEVER -> ""
            EndType.DATE -> p.endDate?.let { LocalDate.ofEpochDay(it) }?.let { ", do ${it.dayOfMonth}. ${it.monthValue}. ${it.year}" } ?: ""
            EndType.COUNT -> ", ${p.endCount ?: 1}×"
        }
        return base + (if (p.recurrence == Recurrence.MONTHLY) "" else window) + end +
            if (p.workdayOnly) ", jen pracovní den" else ""
    }

    private fun czDay(d: DayOfWeek) = when (d) {
        DayOfWeek.MONDAY -> "pondělí"
        DayOfWeek.TUESDAY -> "úterý"
        DayOfWeek.WEDNESDAY -> "středa"
        DayOfWeek.THURSDAY -> "čtvrtek"
        DayOfWeek.FRIDAY -> "pátek"
        DayOfWeek.SATURDAY -> "sobota"
        DayOfWeek.SUNDAY -> "neděle"
    }
}

enum class OccStatus(val label: String) {
    PENDING("Čeká"), DUE("Čeká na potvrzení"), OVERDUE("Zpožděno"), CONFIRMED("Potvrzeno"), SKIPPED("Zrušeno")
}

/**
 * Jeden výskyt plánovaného pohybu. [original] = datum podle pravidla (klíč výjimky i potvrzení),
 * [date]..[windowEnd] = kdy se čeká (po posunutí).
 */
data class Occurrence(
    val planned: PlannedPayment,
    val original: LocalDate,
    val date: LocalDate,
    val windowEnd: LocalDate,
    val amount: Long?,
    val amountError: String?,
    val skipped: Boolean,
    val confirmedTx: Transaction?,
    val exception: PlannedException?,
) {
    val key get() = "${planned.id}:${original.toEpochDay()}"

    /** Týká se některého z účtů [ids] (u převodu i cílový účet). */
    fun touches(ids: Collection<Long>) = planned.accountId in ids || (planned.isTransfer && planned.toAccountId in ids)

    /** Vliv na součet účtů [ids]: +1 příjem, −1 výdaj; převod uvnitř = 0, ven −1, dovnitř +1. */
    fun signIn(ids: Collection<Long>): Int = when {
        planned.isTransfer -> (if (planned.toAccountId in ids) 1 else 0) - (if (planned.accountId in ids) 1 else 0)
        planned.kind == TxKind.INCOME -> 1
        else -> -1
    }

    fun status(today: LocalDate): OccStatus = when {
        confirmedTx != null -> OccStatus.CONFIRMED
        skipped -> OccStatus.SKIPPED
        windowEnd < today -> OccStatus.OVERDUE
        date <= today -> OccStatus.DUE
        else -> OccStatus.PENDING
    }

    /** Čeká na akci uživatele (je po termínu nebo v rozmezí). */
    fun needsAction(today: LocalDate) = status(today).let { it == OccStatus.DUE || it == OccStatus.OVERDUE }
}

object Occurrences {
    /**
     * Výskyty, jejichž čekací období [date, windowEnd] zasahuje do [from, to].
     * [amountFor] spočítá částku výskytu (vzorec) – vrací (částka, chyba).
     */
    fun build(
        plans: List<PlannedPayment>,
        exceptions: List<PlannedException>,
        txs: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        priceChanges: List<PlannedPriceChange> = emptyList(),
        /** Plány, podle kterých se řídí navázané plány ([PlannedPayment.followsPlanId]). */
        linkSource: List<PlannedPayment> = plans,
        amountFor: (PlannedPayment, LocalDate) -> Pair<Long?, String?>,
    ): List<Occurrence> {
        val sources = linkSource.associateBy { it.id }
        val changesByPlan = priceChanges.groupBy { it.plannedId }
        val exByKey = exceptions.associateBy { it.plannedId to it.occurrenceDate }
        val confirmed = txs.filter { it.plannedId != null && it.occurrenceDate != null }
            .associateBy { it.plannedId!! to it.occurrenceDate!! }
        val out = mutableListOf<Occurrence>()
        for (p in plans) {
            if (!p.active) continue
            val src = p.followsPlanId?.let { sources[it] }?.takeIf { it.followsPlanId == null }
            // vypnutá výplata = ani navázané převody neběží
            if (src != null && !src.active) continue
            val window = src?.windowDays ?: p.windowDays
            // Rezerva kvůli posunutým výskytům a rozmezí.
            val origs = if (src == null) Schedule.dates(p, from.minusDays(window + 400L), to.plusDays(400))
            else Schedule.dates(src, from.minusDays(window + p.followDays + 400L), to.plusDays(400)).filter { o ->
                o.toEpochDay() >= p.startDate && (p.endType != EndType.DATE || p.endDate == null || o.toEpochDay() <= p.endDate)
            }
            for (orig in origs) {
                val key = p.id to orig.toEpochDay()
                val ex = exByKey[key]
                // navázaný plán: den výskytu zdroje (i s jeho posunem) + followDays; vynechaný zdroj = vynechat i tohle
                val srcEx = src?.let { exByKey[it.id to orig.toEpochDay()] }
                val date = ex?.movedTo?.let { LocalDate.ofEpochDay(it) }
                    ?: if (src != null) (srcEx?.movedTo?.let { LocalDate.ofEpochDay(it) }
                        ?: if (src.workdayOnly) CzechHolidays.adjustToWorkday(orig) else orig).plusDays(p.followDays.toLong())
                    else if (p.workdayOnly) CzechHolidays.adjustToWorkday(orig) else orig
                val end = date.plusDays(window.toLong())
                if (end < from || date > to) continue
                // Pozastavené termíny vynechat (potvrzené zůstanou v historii)
                if (confirmed[key] == null && (p.isPausedOn(orig.toEpochDay()) || src?.isPausedOn(orig.toEpochDay()) == true)) continue
                val (amount, err) = when {
                    ex?.amount != null -> ex.amount to null
                    p.useFormula || p.followsRate -> amountFor(p, orig)
                    else -> PriceHistory.amountOn(p, changesByPlan[p.id].orEmpty(), orig.toEpochDay()) to null
                }
                val skip = ex?.skip == true || (srcEx?.skip == true && ex?.movedTo == null && confirmed[key] == null)
                out += Occurrence(p, orig, date, end, amount, err, skip, confirmed[key], ex)
            }
        }
        return out.sortedWith(compareBy({ it.date }, { it.planned.title }))
    }
}

/** Projekce zůstatků do budoucna. */
object Projection {
    /**
     * Den, kdy se výskyt započítá. Opatrně: výdaj hned na začátku rozmezí, příjem až na konci.
     * Optimisticky obráceně. Zpožděné výdaje se počítají dnes; zpožděné příjmy jen optimisticky.
     * null = nezapočítat.
     */
    fun effectiveDay(o: Occurrence, today: LocalDate, optimistic: Boolean): LocalDate? {
        if (o.confirmedTx != null || o.skipped || o.amount == null) return null
        // převod se řídí jako příjem: navázaný na výplatu přijde nejpozději s ní
        val income = o.planned.kind == TxKind.INCOME || o.planned.isTransfer
        val day = if (income == optimistic) o.date else o.windowEnd
        if (day >= today) return day
        return if (income && !optimistic) null else today
    }

    /** Změny zůstatku po dnech a účtech z nepotvrzených výskytů. */
    fun deltas(occ: List<Occurrence>, today: LocalDate, optimistic: Boolean): Map<LocalDate, Map<Long, Long>> {
        val out = HashMap<LocalDate, HashMap<Long, Long>>()
        for (o in occ) {
            val day = effectiveDay(o, today, optimistic) ?: continue
            val m = out.getOrPut(day) { HashMap() }
            val p = o.planned
            if (p.isTransfer) {
                m[p.accountId] = (m[p.accountId] ?: 0L) - o.amount!!
                m[p.toAccountId!!] = (m[p.toAccountId] ?: 0L) + o.amount
                continue
            }
            val sign = if (p.kind == TxKind.INCOME) 1 else -1
            m[p.accountId] = (m[p.accountId] ?: 0L) + sign * o.amount!!
        }
        return out
    }
}
