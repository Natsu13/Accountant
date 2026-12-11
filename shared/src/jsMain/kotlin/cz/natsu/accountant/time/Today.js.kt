package cz.natsu.accountant.time

internal actual fun jsToday(): LocalDate {
    val d: dynamic = js("new Date()")
    return localDate(d.getFullYear() as Int, (d.getMonth() as Int) + 1, d.getDate() as Int)
}
