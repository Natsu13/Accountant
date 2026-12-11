package cz.natsu.accountant.calc

import java.util.Currency

object Currencies {
    /** Symboly psané jedním znakem. */
    val symbols: Map<Char, String> = mapOf('€' to "EUR", '$' to "USD", '¥' to "JPY", '£' to "GBP")

    /** Slovní zkratky (porovnává se malými písmeny). */
    private val aliases: Map<String, String> = mapOf(
        "kč" to "CZK", "kc" to "CZK", "czk" to "CZK",
        "eur" to "EUR", "euro" to "EUR", "eura" to "EUR",
        "usd" to "USD", "jpy" to "JPY", "jen" to "JPY", "jenů" to "JPY",
        "gbp" to "GBP", "pln" to "PLN", "zł" to "PLN", "chf" to "CHF",
    )

    private val iso: Set<String> by lazy {
        Currency.getAvailableCurrencies().map { it.currencyCode }.toSet()
    }

    /** Nejčastější měny pro výběr v aplikaci. */
    val common = listOf("CZK", "EUR", "USD", "GBP", "JPY", "PLN", "CHF")

    fun isKnownCode(code: String): Boolean = code in iso

    /** Zkratky, které jsou zároveň běžná česká slova („jen“ = jenom) – v textu se za měnu nepočítají. */
    private val ambiguous = setOf("jen", "jenů")

    /**
     * Zmiňuje text cizí měnu (EUR, 50 €, 100 JPY…)? Pro poznámky a výpočty: pak má smysl
     * nabízet stažení kurzů. `$` se nepočítá – v poznámkách je to součet účtů ($vse).
     */
    fun mentionsForeign(text: String): Boolean {
        if (text.any { it == '€' || it == '¥' || it == '£' }) return true
        return text.split(Regex("[^\\p{L}]+")).any { w ->
            w.isNotEmpty() && w.lowercase() !in ambiguous && resolve(w).let { it != null && it != "CZK" }
        }
    }

    /** Slovo → ISO kód měny, nebo null. Kód musí být velkými písmeny (např. JPY), zkratky v libovolné velikosti. */
    fun resolve(word: String): String? {
        if (word.length == 3 && word.all { it in 'A'..'Z' } && word in iso) return word
        return aliases[word.lowercase()]
    }

    /** Měny, jejichž kurz ČNB (a banky) uvádí za 100, resp. 1000 jednotek. */
    private val rateUnits = mapOf("JPY" to 100, "HUF" to 100, "ISK" to 100, "INR" to 100, "KRW" to 100, "PHP" to 100, "IDR" to 1000)

    /** Za kolik jednotek ukazovat kurz: 1, nebo zvyklost ČNB (100 JPY), když je zapnutá. */
    fun rateUnit(code: String, conventional: Boolean): Int = if (conventional) rateUnits[code] ?: 1 else 1

    fun fractionDigits(code: String): Int =
        runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrNull()?.takeIf { it >= 0 } ?: 2

    fun symbol(code: String): String = when (code) {
        "CZK" -> "Kč"
        "EUR" -> "€"
        "USD" -> "$"
        "GBP" -> "£"
        "JPY" -> "¥"
        "PLN" -> "zł"
        else -> code
    }
}
