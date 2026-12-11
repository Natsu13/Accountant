package cz.natsu.accountant.time

/** Proleptický gregoriánský kalendář jako java.time (výpočet podle epoch day). */
actual class LocalDate internal constructor(val y: Int, val m: Int, val d: Int) {
    override fun equals(other: Any?) = other is LocalDate && other.y == y && other.m == m && other.d == d
    override fun hashCode() = (y * 13 + m) * 32 + d
    override fun toString() = "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}

private fun isLeap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
private fun lengthOf(y: Int, m: Int) = when (m) { 2 -> if (isLeap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }

// Howard Hinnant: days_from_civil / civil_from_days
private fun toEpoch(y0: Int, m: Int, d: Int): Long {
    val y = (if (m <= 2) y0 - 1 else y0).toLong()
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}
private fun fromEpoch(z0: Long): LocalDate {
    val z = z0 + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val y = (yoe + era * 400 + (if (m <= 2) 1 else 0)).toInt()
    return LocalDate(y, m, d)
}

actual fun localDate(year: Int, month: Int, day: Int): LocalDate {
    require(month in 1..12 && day in 1..lengthOf(year, month)) { "Invalid date $year-$month-$day" }
    return LocalDate(year, month, day)
}
actual fun dateOfEpochDay(epochDay: Long): LocalDate = fromEpoch(epochDay)
actual fun todayDate(): LocalDate = jsToday()
internal expect fun jsToday(): LocalDate

actual val LocalDate.yearNum: Int get() = y
actual val LocalDate.monthNum: Int get() = m
actual val LocalDate.dayNum: Int get() = d
actual val LocalDate.epochDays: Long get() = toEpoch(y, m, d)
actual val LocalDate.isoDow: Int get() = (((epochDays + 3) % 7 + 7) % 7).toInt() + 1
actual val LocalDate.monthLength: Int get() = lengthOf(y, m)
actual fun LocalDate.addDays(n: Long): LocalDate = fromEpoch(epochDays + n)
actual fun LocalDate.addMonths(n: Long): LocalDate {
    val total = y.toLong() * 12 + (m - 1) + n
    val ny = total.floorDiv(12L).toInt()
    val nm = total.mod(12L).toInt() + 1
    return LocalDate(ny, nm, minOf(d, lengthOf(ny, nm)))
}
