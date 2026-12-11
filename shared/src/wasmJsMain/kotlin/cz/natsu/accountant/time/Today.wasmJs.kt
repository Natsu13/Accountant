package cz.natsu.accountant.time

private fun jsYmd(): Int = js("(() => { const d = new Date(); return d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate() })()")

internal actual fun jsToday(): LocalDate {
    val v = jsYmd()
    return localDate(v / 10000, v / 100 % 100, v % 100)
}
