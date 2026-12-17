package cz.natsu.accountant.data

import cz.natsu.accountant.num.*
import kotlin.math.max

/**
 * Sjednocení názvů položek z účtenek: přečtený název se nahradí už zapsaným, když
 * - ho uživatel dřív sám přejmenoval ([aliases]: normalizovaný název z účtenky → zapsaný název),
 * - nebo se od zapsaného liší jen velikostí písmen, diakritikou, interpunkcí,
 * - nebo je mu velmi podobný (chyby OCR) a má stejná čísla (1l ≠ 2l, 250g ≠ 500g).
 */
class ItemNameMatcher(known: List<String>, private val aliases: Map<String, String> = emptyMap()) {
    /** Normalizovaný název → nejčastější zápis (při shodě ten, který není celý velkými písmeny). */
    private val canonical: Map<String, String> = known.filter { it.isNotBlank() }
        .groupBy { Prices.normalize(it) }
        .filterKeys { it.isNotBlank() }
        .mapValues { (_, names) ->
            names.groupingBy { it.trim() }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { if (it.key == it.key.uppercase()) 1 else 0 })
                .first().key
        }

    fun match(raw: String): String? {
        val n = Prices.normalize(raw)
        if (n.length < 2) return null
        aliases[n]?.let { return canonical[Prices.normalize(it)] ?: it }
        canonical[n]?.let { return it }
        if (n.length < 4) return null
        val digits = ItemNames.digits(n)
        var best: String? = null
        var bestScore = 0.0
        for ((k, name) in canonical) {
            if (ItemNames.digits(k) != digits || kotlin.math.abs(k.length - n.length) > max(3, n.length / 4)) continue
            val score = ItemNames.similarity(n, k)
            if (score > bestScore) { bestScore = score; best = name }
        }
        return best.takeIf { bestScore >= ItemNames.THRESHOLD }
    }
}

object ItemNames {
    const val THRESHOLD = 0.8

    /** Čísla z údajů o balení („250g“, „1l“); číslice uvnitř slova („masl0“ = chyba OCR) se nepočítají. */
    fun digits(s: String) = s.split(' ').filter { it.firstOrNull()?.isDigit() == true }
        .mapNotNull { Regex("^\\d+").find(it)?.value }

    /** 1 − (Levenshteinova vzdálenost / délka delšího). */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return 1.0 - prev[b.length].toDouble() / max(a.length, b.length)
    }

    /** Množství pro zobrazení: „2“, „0,931 kg“. */
    fun formatQty(q: Double?, unit: String?, decimalComma: Boolean = true): String {
        if (q == null) return ""
        val num = if (q == kotlin.math.floor(q)) q.toLong().toString()
        else decimalExact(q).dSetScale(3, Rounding.HALF_UP).dStripZeros().dPlain()
            .let { if (decimalComma) it.replace('.', ',') else it }
        return if (unit.isNullOrBlank() || unit == "ks") num else "$num $unit"
    }

    private val QTY_INPUT = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(ks|kg|g|l|ml|bal|m)?\s*$""", RegexOption.IGNORE_CASE)

    /** „2“, „0,931 kg“, „1.5 l“ → množství a jednotka; prázdné = null; nesmysl = chyba (null v páru a false). */
    fun parseQty(text: String): Pair<Double?, String?>? {
        if (text.isBlank()) return null to null
        val m = QTY_INPUT.find(text) ?: return null
        val q = m.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val unit = m.groupValues[2].lowercase().ifBlank { null }?.takeIf { it != "ks" }
        return q to unit
    }
}
