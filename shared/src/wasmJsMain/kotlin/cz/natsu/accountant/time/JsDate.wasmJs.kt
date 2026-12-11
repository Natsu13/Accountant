package cz.natsu.accountant.time

internal actual fun jsYmd(ms: Double): Int =
    js("(() => { const d = new Date(ms); return d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate() })()")
internal actual fun jsStartOfDay(y: Int, m: Int, d: Int): Double = js("new Date(y, m - 1, d).getTime()")
internal actual fun jsNow(): Double = js("Date.now()")
