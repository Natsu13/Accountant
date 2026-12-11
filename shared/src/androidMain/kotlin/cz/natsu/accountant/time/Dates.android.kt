package cz.natsu.accountant.time

actual typealias LocalDate = java.time.LocalDate

actual fun localDate(year: Int, month: Int, day: Int): LocalDate = java.time.LocalDate.of(year, month, day)
actual fun dateOfEpochDay(epochDay: Long): LocalDate = java.time.LocalDate.ofEpochDay(epochDay)
actual fun todayDate(): LocalDate = java.time.LocalDate.now()
actual val LocalDate.yearNum: Int get() = year
actual val LocalDate.monthNum: Int get() = monthValue
actual val LocalDate.dayNum: Int get() = dayOfMonth
actual val LocalDate.isoDow: Int get() = dayOfWeek.value
actual val LocalDate.epochDays: Long get() = toEpochDay()
actual val LocalDate.monthLength: Int get() = lengthOfMonth()
actual fun LocalDate.addDays(n: Long): LocalDate = plusDays(n)
actual fun LocalDate.addMonths(n: Long): LocalDate = plusMonths(n)
