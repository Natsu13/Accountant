package cz.natsu.accountant.time

/**
 * Datum bez času. Na Androidu přímo java.time.LocalDate (aplikace se nemění), na webu vlastní třída.
 * Rozšíření mají stejná jména a chování jako metody java.time, takže sdílený kód vypadá jako dřív;
 * na Androidu se volají přímo metody java.time.
 */
expect class LocalDate
expect class YearMonth
expect enum class DayOfWeek { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY }

expect fun localDate(year: Int, month: Int, day: Int): LocalDate
expect fun dateOfEpochDay(epochDay: Long): LocalDate
/** Dnešek v místním čase zařízení. */
expect fun todayDate(): LocalDate
/** Den, do kterého v místním čase spadá okamžik [ms]. */
expect fun dateOfMillis(ms: Long): LocalDate
/** Začátek dne v místním čase (ms od epochy). */
expect fun startOfDayMillis(d: LocalDate): Long
expect fun nowMillis(): Long

expect val LocalDate.year: Int
expect val LocalDate.monthValue: Int
expect val LocalDate.dayOfMonth: Int
expect val LocalDate.dayOfWeek: DayOfWeek
expect fun LocalDate.toEpochDay(): Long
expect fun LocalDate.lengthOfMonth(): Int
expect fun LocalDate.lengthOfYear(): Int
expect fun LocalDate.plusDays(n: Long): LocalDate
expect fun LocalDate.minusDays(n: Long): LocalDate
expect fun LocalDate.plusWeeks(n: Long): LocalDate
/** Den se zkrátí na konec měsíce (31. 1. + 1 měsíc = 28./29. 2.). */
expect fun LocalDate.plusMonths(n: Long): LocalDate
expect fun LocalDate.minusMonths(n: Long): LocalDate
expect fun LocalDate.plusYears(n: Long): LocalDate
expect fun LocalDate.withDayOfMonth(day: Int): LocalDate
expect fun LocalDate.withDayOfYear(day: Int): LocalDate
expect fun LocalDate.isBefore(o: LocalDate): Boolean
expect fun LocalDate.isAfter(o: LocalDate): Boolean
expect operator fun LocalDate.compareTo(o: LocalDate): Int

expect fun yearMonth(year: Int, month: Int): YearMonth
expect fun yearMonthOf(d: LocalDate): YearMonth
expect val YearMonth.year: Int
expect val YearMonth.monthValue: Int
expect fun YearMonth.lengthOfMonth(): Int
expect fun YearMonth.atDay(day: Int): LocalDate
expect fun YearMonth.plusMonths(n: Long): YearMonth
expect fun YearMonth.minusMonths(n: Long): YearMonth

/** Rozsah dnů včetně obou konců (ClosedRange<LocalDate> nejde napsat společně pro obě platformy). */
data class DateRange(val start: LocalDate, val endInclusive: LocalDate) {
    operator fun contains(d: LocalDate): Boolean = d >= start && d <= endInclusive
}

/** Starší jména používaná kalkulačkou a svátky. */
val LocalDate.yearNum: Int get() = year
val LocalDate.monthNum: Int get() = monthValue
val LocalDate.dayNum: Int get() = dayOfMonth
/** 1 = pondělí … 7 = neděle */
val LocalDate.isoDow: Int get() = dayOfWeek.ordinal + 1
val LocalDate.epochDays: Long get() = toEpochDay()
val LocalDate.monthLength: Int get() = lengthOfMonth()
fun LocalDate.addDays(n: Long): LocalDate = plusDays(n)
fun LocalDate.addMonths(n: Long): LocalDate = plusMonths(n)
fun LocalDate.dateCmp(o: LocalDate): Int = compareTo(o)
fun monthLengthOf(year: Int, month: Int): Int = yearMonth(year, month).lengthOfMonth()
fun maxOf(a: LocalDate, b: LocalDate): LocalDate = if (a >= b) a else b
fun minOf(a: LocalDate, b: LocalDate): LocalDate = if (a <= b) a else b
