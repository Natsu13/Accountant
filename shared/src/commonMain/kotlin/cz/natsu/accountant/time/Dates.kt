package cz.natsu.accountant.time

/**
 * Datum bez času. Na Androidu přímo java.time.LocalDate (aplikace se nemění), na webu vlastní třída.
 * Funkce mají jména, která java.time nepoužívá, aby se nepletly s jejími metodami.
 */
expect class LocalDate

expect fun localDate(year: Int, month: Int, day: Int): LocalDate
expect fun dateOfEpochDay(epochDay: Long): LocalDate
/** Dnešek v místním čase zařízení. */
expect fun todayDate(): LocalDate

expect val LocalDate.yearNum: Int
expect val LocalDate.monthNum: Int
expect val LocalDate.dayNum: Int
/** 1 = pondělí … 7 = neděle */
expect val LocalDate.isoDow: Int
expect val LocalDate.epochDays: Long
expect val LocalDate.monthLength: Int
expect fun LocalDate.addDays(n: Long): LocalDate
/** Jako LocalDate.plusMonths: den se zkrátí na konec měsíce. */
expect fun LocalDate.addMonths(n: Long): LocalDate

fun LocalDate.dateCmp(o: LocalDate): Int = epochDays.compareTo(o.epochDays)
fun monthLengthOf(year: Int, month: Int): Int = localDate(year, month, 1).monthLength
