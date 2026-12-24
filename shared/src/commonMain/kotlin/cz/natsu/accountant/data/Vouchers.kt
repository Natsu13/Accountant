package cz.natsu.accountant.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*
import kotlinx.serialization.Serializable

/**
 * Poukaz, dárková nebo věrnostní karta. [remaining] / [initial] = hodnota (null = karta bez hodnoty), [expires] = poslední den
 * platnosti (epoch day), [code] = číslo karty, [format] = druh čárového kódu ([Barcodes]).
 */
@Serializable
@Entity(tableName = "vouchers")
data class Voucher(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val currency: String,
    val initial: Long? = null,
    val remaining: Long? = null,
    val expires: Long? = null,
    val code: String = "",
    val format: String = "",
    val color: Int,
    /** Klíč z katalogu ikon, null = [Vouchers.DEFAULT_ICON]. */
    val icon: String? = null,
    val note: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
)

object Vouchers {
    /** Kolik dní před koncem platnosti upozornit. */
    const val SOON_DAYS = 14
    const val DEFAULT_ICON = "redeem"
    fun left(v: Voucher, today: LocalDate): Long? = v.expires?.let { it - today.toEpochDay() }
    fun usedUp(v: Voucher) = v.remaining == 0L
    fun expired(v: Voucher, today: LocalDate) = (left(v, today) ?: 0) < 0
    fun soon(v: Voucher, today: LocalDate) = !v.archived && !usedUp(v) && (left(v, today) ?: Long.MAX_VALUE) in 0..SOON_DAYS
    fun active(v: Voucher, today: LocalDate) = !v.archived && !usedUp(v) && !expired(v, today)

    /** Použitelné napřed podle konce platnosti, věrnostní karty podle názvu, neplatné na konec. */
    fun sort(l: List<Voucher>, today: LocalDate): List<Voucher> =
        l.sortedWith(compareBy({ !active(it, today) }, { it.expires ?: Long.MAX_VALUE }, { it.name.lowercase() }))

    fun value(v: Voucher, comma: Boolean): String? = v.remaining?.let { r ->
        Money.format(r, v.currency, comma) + if (v.initial != null && v.initial != r) " z ${Money.format(v.initial, v.currency, comma)}" else ""
    }
    fun validity(v: Voucher, today: LocalDate): String? = when {
        v.archived -> "Archivováno"
        usedUp(v) -> "Vyčerpáno"
        else -> left(v, today)?.let { d ->
            val date = Loans.date(v.expires!!)
            when {
                d < 0 -> "Propadlo $date"
                d == 0L -> "Platí jen dnes"
                d == 1L -> "Platí do zítřka"
                d <= SOON_DAYS -> "Platí do $date, ještě $d ${if (d < 5) "dny" else "dní"}"
                else -> "Platí do $date"
            }
        }
    }
    /** Bílé nebo černé písmo na barvě karty. */
    fun darkText(color: Int): Boolean = ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000 > 150
}

/** Čárové kódy karet. Kreslí se z posloupnosti proužků; QR a ostatní 2D kódy kreslí knihovna v aplikaci a na webu. */
object Barcodes {
    /** (kód ZXing, název); první je výchozí. */
    val FORMATS = listOf("CODE_128" to "Čárový kód (Code 128)", "EAN_13" to "EAN-13", "EAN_8" to "EAN-8", "QR_CODE" to "QR kód",
        "CODE_39" to "Code 39", "ITF" to "ITF", "CODABAR" to "Codabar", "AZTEC" to "Aztec", "PDF_417" to "PDF417", "DATA_MATRIX" to "Data Matrix")
    fun label(f: String) = FORMATS.firstOrNull { it.first == f }?.second ?: f

    private fun checkDigit(d: String): Int = (10 - d.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum() % 10) % 10
    private fun validEan(s: String, len: Int) = s.length == len && s.all { it in '0'..'9' } && checkDigit(s.dropLast(1)) == s.last() - '0'

    /** Nejpravděpodobnější druh podle opsaného čísla. */
    fun guess(code: String): String {
        val s = code.trim()
        return when { validEan(s, 13) -> "EAN_13"; validEan(s, 8) -> "EAN_8"; s.isNotEmpty() && s.all { it.code in 32..126 } && s.length <= 40 -> "CODE_128"; else -> "QR_CODE" }
    }

    /** Proužky ('1' = černý) bez okrajů; null = tenhle druh tu neumíme nebo kód nemá správný tvar. */
    fun bars(format: String, code: String): String? = when (format) {
        "CODE_128" -> code128(code)
        "EAN_13" -> if (validEan(code, 13)) ean13(code) else null
        "EAN_8" -> if (validEan(code, 8)) "101" + code.take(4).map { L[it - '0'] }.joinToString("") + "01010" + code.drop(4).map { r(it) }.joinToString("") + "101" else null
        else -> null
    }

    private val L = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
    private val PARITY = listOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")
    private fun r(c: Char) = L[c - '0'].map { if (it == '1') '0' else '1' }.joinToString("")
    private fun ean13(s: String): String {
        val p = PARITY[s[0] - '0']
        return "101" + (0..5).joinToString("") { i -> if (p[i] == 'L') L[s[i + 1] - '0'] else r(s[i + 1]).reversed() } +
            "01010" + s.drop(7).map { r(it) }.joinToString("") + "101"
    }

    /** Šířky proužků symbolů 0–105 (černá, bílá, …) a na konci STOP. */
    private val C128 = ("212222 222122 222221 121223 121322 131222 122213 122312 132212 221213 221312 231212 112232 122132 122231 113222 123122 123221 " +
        "223211 221132 221231 213212 223112 312131 311222 321122 321221 312212 322112 322211 212123 212321 232121 111323 131123 131321 112313 132113 " +
        "132311 211313 231113 231311 112133 112331 132131 113123 113321 133121 313121 211331 231131 213113 213311 213131 311123 311321 331121 312113 " +
        "312311 332111 314111 221411 431111 111224 111422 121124 121421 141122 141221 112214 112412 122114 122411 142112 142211 241211 221114 413111 " +
        "241112 134111 111242 121142 121241 114212 124112 124211 411212 421112 421211 212141 214121 412121 111143 111341 131141 114113 114311 411113 " +
        "411311 113141 114131 311141 411131 211412 211214 211232 2331112").split(' ')

    private fun code128(s: String): String? {
        if (s.isEmpty() || s.any { it.code !in 32..126 }) return null
        // samé číslice po dvojicích (sada C), jinak sada B
        val pairs = s.length >= 4 && s.length % 2 == 0 && s.all { it in '0'..'9' }
        val v = if (pairs) listOf(105) + s.chunked(2).map { it.toInt() } else listOf(104) + s.map { it.code - 32 }
        val check = (v[0] + v.drop(1).mapIndexed { i, x -> (i + 1) * x }.sum()) % 103
        return (v + check + 106).joinToString("") { x -> C128[x].mapIndexed { i, w -> (if (i % 2 == 0) "1" else "0").repeat(w - '0') }.joinToString("") }
    }
}
