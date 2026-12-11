package cz.natsu.accountant.web

import kotlinx.coroutines.await
import kotlin.js.Promise

// Tenká vrstva nad JS: fetch, úložiště prohlížeče, čas a data.

private fun u8New(n: Int): JsAny = js("new Uint8Array(n)")
private fun u8Len(a: JsAny): Int = js("a.length")
private fun u8Get(a: JsAny, i: Int): Byte = js("(a[i] << 24) >> 24")
private fun u8Set(a: JsAny, i: Int, v: Byte): Unit = js("{ a[i] = v & 255; }")
fun ByteArray.toU8(): JsAny = u8New(size).also { a -> for (i in indices) u8Set(a, i, this[i]) }
fun JsAny.u8Bytes(): ByteArray = ByteArray(u8Len(this)) { u8Get(this, it) }

private fun newObj(): JsAny = js("({})")
private fun setProp(o: JsAny, k: String, v: String): Unit = js("{ o[k] = v; }")
private fun fetchJs(url: String, method: String, headers: JsAny, body: JsAny?): Promise<JsAny> =
    js("fetch(url, { method: method, headers: headers, body: body === null ? undefined : body, cache: 'no-store' })")
private fun status(r: JsAny): Int = js("r.status")
private fun bodyBytes(r: JsAny): Promise<JsAny> = js("r.arrayBuffer().then(function(b) { return new Uint8Array(b); })")
private fun strJs(s: String): JsAny = js("s")

class HttpResponse(val status: Int, val body: ByteArray)

/** HTTP požadavek přes fetch; tělo je text (JSON) nebo bajty. */
suspend fun httpRequest(url: String, method: String, headers: Map<String, String>, text: String? = null, bytes: ByteArray? = null): HttpResponse {
    val h = newObj()
    for ((k, v) in headers) setProp(h, k, v)
    val body: JsAny? = text?.let { strJs(it) } ?: bytes?.toU8()
    val r = fetchJs(url, method, h, body).await<JsAny>()
    return HttpResponse(status(r), bodyBytes(r).await<JsAny>().u8Bytes())
}

private fun ssGet(k: String): String? = js("sessionStorage.getItem(k)")
private fun ssSet(k: String, v: String): Unit = js("{ sessionStorage.setItem(k, v); }")
private fun ssDel(k: String): Unit = js("{ sessionStorage.removeItem(k); }")
private fun lsGet(k: String): String? = js("localStorage.getItem(k)")
private fun lsSet(k: String, v: String): Unit = js("{ localStorage.setItem(k, v); }")

/** sessionStorage: smaže se se zavřením karty. */
object TabStorage {
    operator fun get(k: String): String? = ssGet(k)
    operator fun set(k: String, v: String?) { if (v == null) ssDel(k) else ssSet(k, v) }
}

/** localStorage: jen nepodstatné věci (poslední server a e-mail). */
object LocalStorage {
    operator fun get(k: String): String? = lsGet(k)
    operator fun set(k: String, v: String) = lsSet(k, v)
}

private fun nowJs(): Double = js("Date.now()")
fun nowMs(): Long = nowJs().toLong()

fun origin(): String = js("window.location.origin")

private fun dateParts(t: Double): JsAny = js("(function(){ var d = new Date(t); return [d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getMinutes()]; })()")
private fun partAt(a: JsAny, i: Int): Int = js("a[i]")
private fun makeDate(y: Int, m: Int, d: Int, h: Int, min: Int): Double = js("new Date(y, m - 1, d, h, min).getTime()")

class LocalDateTime(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int)

fun localParts(ms: Long): LocalDateTime {
    val a = dateParts(ms.toDouble())
    return LocalDateTime(partAt(a, 0), partAt(a, 1), partAt(a, 2), partAt(a, 3), partAt(a, 4))
}

fun localMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long = makeDate(year, month, day, hour, minute).toLong()

fun formatDate(ms: Long): String = localParts(ms).let { "${it.day}. ${it.month}. ${it.year}" }

fun formatDateTime(ms: Long): String = localParts(ms).let {
    "${it.day}. ${it.month}. ${it.year} ${it.hour}:${it.minute.toString().padStart(2, '0')}"
}

/** „31.12.2026“ / „31. 12. 2026“ → (rok, měsíc, den), jinak null. */
fun parseDate(text: String): Triple<Int, Int, Int>? {
    val p = text.split('.').map { it.trim() }.filter { it.isNotEmpty() }
    if (p.size != 3) return null
    val d = p[0].toIntOrNull() ?: return null
    val m = p[1].toIntOrNull() ?: return null
    val y = p[2].toIntOrNull() ?: return null
    if (m !in 1..12 || d !in 1..31 || y < 1900) return null
    return Triple(y, m, d)
}

// ---------- dny od epochy (LocalDate.toEpochDay v aplikaci) ----------

/** (rok, měsíc, den) → počet dní od 1. 1. 1970 (proleptický gregoriánský kalendář). */
fun epochDay(y: Int, m: Int, d: Int): Long {
    val yy = if (m <= 2) y - 1 else y
    val era = (if (yy >= 0) yy else yy - 399) / 400
    val yoe = yy - era * 400
    val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097L + doe - 719468
}

fun fromEpochDay(days: Long): Triple<Int, Int, Int> {
    val z = days + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val y = (yoe + era * 400 + (if (m <= 2) 1 else 0)).toInt()
    return Triple(y, m, d)
}

fun formatEpochDay(days: Long): String = fromEpochDay(days).let { (y, m, d) -> "$d. $m. $y" }

fun todayEpochDay(): Long = localParts(nowMs()).let { epochDay(it.year, it.month, it.day) }
