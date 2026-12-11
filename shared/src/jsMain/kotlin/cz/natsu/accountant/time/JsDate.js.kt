package cz.natsu.accountant.time

internal actual fun jsYmd(ms: Double): Int {
    val d: dynamic = js("new Date(ms)")
    return (d.getFullYear() as Int) * 10000 + ((d.getMonth() as Int) + 1) * 100 + (d.getDate() as Int)
}
internal actual fun jsStartOfDay(y: Int, m: Int, d: Int): Double = js("new Date(y, m - 1, d).getTime()") as Double
internal actual fun jsNow(): Double = js("Date.now()") as Double
