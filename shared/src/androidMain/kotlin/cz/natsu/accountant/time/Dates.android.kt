package cz.natsu.accountant.time

import java.time.Instant
import java.time.ZoneId

actual typealias LocalDate = java.time.LocalDate
actual typealias YearMonth = java.time.YearMonth
actual typealias DayOfWeek = java.time.DayOfWeek

actual fun localDate(year: Int, month: Int, day: Int): LocalDate = java.time.LocalDate.of(year, month, day)
actual fun dateOfEpochDay(epochDay: Long): LocalDate = java.time.LocalDate.ofEpochDay(epochDay)
actual fun todayDate(): LocalDate = java.time.LocalDate.now()
actual fun dateOfMillis(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
actual fun startOfDayMillis(d: LocalDate): Long = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
actual fun nowMillis(): Long = System.currentTimeMillis()

actual val LocalDate.year: Int get() = getYear()
actual val LocalDate.monthValue: Int get() = getMonthValue()
actual val LocalDate.dayOfMonth: Int get() = getDayOfMonth()
actual val LocalDate.dayOfWeek: DayOfWeek get() = getDayOfWeek()
actual fun LocalDate.toEpochDay(): Long = toEpochDay()
actual fun LocalDate.lengthOfMonth(): Int = lengthOfMonth()
actual fun LocalDate.lengthOfYear(): Int = lengthOfYear()
actual fun LocalDate.plusDays(n: Long): LocalDate = plusDays(n)
actual fun LocalDate.minusDays(n: Long): LocalDate = minusDays(n)
actual fun LocalDate.plusWeeks(n: Long): LocalDate = plusWeeks(n)
actual fun LocalDate.plusMonths(n: Long): LocalDate = plusMonths(n)
actual fun LocalDate.minusMonths(n: Long): LocalDate = minusMonths(n)
actual fun LocalDate.plusYears(n: Long): LocalDate = plusYears(n)
actual fun LocalDate.withDayOfMonth(day: Int): LocalDate = withDayOfMonth(day)
actual fun LocalDate.withDayOfYear(day: Int): LocalDate = withDayOfYear(day)
actual fun LocalDate.isBefore(o: LocalDate): Boolean = isBefore(o as java.time.chrono.ChronoLocalDate)
actual fun LocalDate.isAfter(o: LocalDate): Boolean = isAfter(o as java.time.chrono.ChronoLocalDate)
actual operator fun LocalDate.compareTo(o: LocalDate): Int = compareTo(o as java.time.chrono.ChronoLocalDate)

actual fun yearMonth(year: Int, month: Int): YearMonth = java.time.YearMonth.of(year, month)
actual fun yearMonthOf(d: LocalDate): YearMonth = java.time.YearMonth.from(d)
actual val YearMonth.year: Int get() = getYear()
actual val YearMonth.monthValue: Int get() = getMonthValue()
actual fun YearMonth.lengthOfMonth(): Int = lengthOfMonth()
actual fun YearMonth.atDay(day: Int): LocalDate = atDay(day)
actual fun YearMonth.plusMonths(n: Long): YearMonth = plusMonths(n)
actual fun YearMonth.minusMonths(n: Long): YearMonth = minusMonths(n)
