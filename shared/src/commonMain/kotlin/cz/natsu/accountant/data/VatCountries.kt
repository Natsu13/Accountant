package cz.natsu.accountant.data

import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Sazby DPH země v setinách procenta (2100 = 21 %); první je základní. [net] = ceny se tam běžně píšou bez daně. */
@Serializable
data class VatCountry(val code: String, val name: String, val currency: String, val rates: List<Int>, val net: Boolean = false) {
    val own: Boolean get() = code.any { it !in 'A'..'Z' }
    /** Vlajka z kódu země (dva znaky „regional indicator“); vlastní země mají bílou. */
    val flag: String get() = if (own) "\uD83C\uDFF3\uFE0F" else code.map { charArrayOf(0xD83C.toChar(), (0xDDE6 + (it - 'A')).toChar()).concatToString() }.joinToString("")
}

/** Úpravy sazeb z nastavení: [rates] = přepsané sazby zemí, [added] = vlastní země, [loadedAt] = den posledního načtení z internetu. */
@Serializable
data class VatEdits(val rates: Map<String, List<Int>> = emptyMap(), val added: List<VatCountry> = emptyList(), val loadedAt: Long? = null) {
    fun encode(): String = if (this == VatEdits()) "" else json.encodeToString(serializer(), this)
    fun book() = VatBook(VatCountries.ALL.map { c -> rates[c.code]?.takeIf { it.isNotEmpty() }?.let { c.copy(rates = it) } ?: c } + added)

    /** Uloží sazby země; stejné jako výchozí se nezapisují. */
    fun with(c: VatCountry): VatEdits = when {
        c.own -> copy(added = if (added.any { it.code == c.code }) added.map { if (it.code == c.code) c else it } else added + c)
        VatCountries.ALL.any { it.code == c.code && it.rates == c.rates } -> copy(rates = rates - c.code)
        else -> copy(rates = rates + (c.code to c.rates))
    }
    fun without(code: String) = copy(rates = rates - code, added = added.filterNot { it.code == code })
    fun newCode() = "X" + ((added.mapNotNull { it.code.drop(1).toIntOrNull() }.maxOrNull() ?: 0) + 1)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(s: String): VatEdits = if (s.isBlank()) VatEdits() else runCatching { json.decodeFromString(serializer(), s) }.getOrDefault(VatEdits())
    }
}

/** Země a sazby po úpravách z nastavení. */
data class VatBook(val all: List<VatCountry>) {
    fun of(code: String): VatCountry? = all.firstOrNull { it.code == code }

    /** Země pro měnu: naposledy zvolená, jinak první se stejnou měnou (u eura Slovensko). Null = neznámá. */
    fun forCurrency(currency: String, remembered: String? = null): VatCountry? =
        remembered?.let(::of)?.takeIf { it.currency == currency } ?: all.firstOrNull { it.currency == currency }

    fun search(q: String): List<VatCountry> {
        fun n(s: String) = stripDiacritics(s).lowercase()
        val k = n(q.trim())
        return if (k.isEmpty()) all else all.filter { k in n(it.name) || n(it.code) == k || n(it.currency) == k }
    }
}

/** Sazby z volně dostupného seznamu ibericode/vat-rates (licence MIT; EU a Velká Británie). */
object VatSource {
    const val URL = "https://raw.githubusercontent.com/ibericode/vat-rates/master/vat-rates.json"
    const val NAME = "github.com/ibericode/vat-rates"

    /** Kód země → sazby platné v den [today], základní první. Vyhodí výjimku, když soubor nevypadá jako seznam sazeb. */
    fun parse(text: String, today: LocalDate): Map<String, List<Int>> {
        val out = Json.parseToJsonElement(text).jsonObject.getValue("items").jsonObject.mapNotNull { (code, periods) ->
            val now = periods.jsonArray.map { it.jsonObject }
                .map { it.getValue("effective_from").jsonPrimitive.content to it.getValue("rates").jsonObject }
                .filter { it.first <= today.toString() }.maxByOrNull { it.first }?.second ?: return@mapNotNull null
            // „parking“ je přechodná sazba pro pár druhů zboží, v obchodě se s ní nikdo nepotká
            val rates = now.filterKeys { it != "parking" }.mapValues { Shopping.parseRate(it.value.jsonPrimitive.content) }
            val main = rates["standard"] ?: return@mapNotNull null
            code to (listOf(main) + (rates - "standard").values.filterNotNull().sortedDescending()).distinct()
        }.toMap()
        require(out.size >= 20) { "Seznam sazeb je neúplný" }
        return out
    }

    /** Země, kde seznam uvádí jinou základní nebo novou sníženou sazbu. Když v něm sazba jen chybí (0 %), nic se nemění. */
    fun changes(book: VatBook, loaded: Map<String, List<Int>>): List<Pair<VatCountry, List<Int>>> = book.all.mapNotNull { c ->
        val n = loaded[c.code] ?: return@mapNotNull null
        if (n.first() == c.rates.first() && n.all { it in c.rates }) null else c to (n + if (0 in c.rates) listOf(0) else emptyList()).distinct()
    }
}

/** Sazby platné na konci roku 2026. Jde jen o předvolbu, v nastavení i u položky je jde přepsat. */
object VatCountries {
    private fun c(code: String, name: String, currency: String, vararg rates: Int) = VatCountry(code, name, currency, rates.toList())

    val ALL: List<VatCountry> = listOf(
        c("CZ", "Česko", "CZK", 2100, 1200, 0),
        c("SK", "Slovensko", "EUR", 2300, 1900, 500),
        c("DE", "Německo", "EUR", 1900, 700),
        c("AT", "Rakousko", "EUR", 2000, 1300, 1000, 490),
        c("PL", "Polsko", "PLN", 2300, 800, 500),
        c("BE", "Belgie", "EUR", 2100, 1200, 600),
        c("BG", "Bulharsko", "EUR", 2000, 900),
        c("CY", "Kypr", "EUR", 1900, 900, 500, 300),
        c("DK", "Dánsko", "DKK", 2500),
        c("EE", "Estonsko", "EUR", 2400, 1300, 900),
        c("FI", "Finsko", "EUR", 2550, 1350, 1000),
        c("FR", "Francie", "EUR", 2000, 1000, 550, 210),
        c("HR", "Chorvatsko", "EUR", 2500, 1300, 500),
        c("IE", "Irsko", "EUR", 2300, 1350, 900, 480, 0),
        c("IT", "Itálie", "EUR", 2200, 1000, 500, 400),
        c("LT", "Litva", "EUR", 2100, 1200, 500),
        c("LV", "Lotyšsko", "EUR", 2100, 1200, 500),
        c("LU", "Lucembursko", "EUR", 1700, 1400, 800, 300),
        c("HU", "Maďarsko", "HUF", 2700, 1800, 500),
        c("MT", "Malta", "EUR", 1800, 1200, 700, 500),
        c("NL", "Nizozemsko", "EUR", 2100, 900),
        c("PT", "Portugalsko", "EUR", 2300, 1300, 600),
        c("RO", "Rumunsko", "RON", 2100, 1100),
        c("GR", "Řecko", "EUR", 2400, 1300, 600),
        c("SI", "Slovinsko", "EUR", 2200, 950, 500),
        c("ES", "Španělsko", "EUR", 2100, 1000, 400),
        c("SE", "Švédsko", "SEK", 2500, 1200, 600),
        c("GB", "Velká Británie", "GBP", 2000, 500, 0),
        c("CH", "Švýcarsko", "CHF", 810, 380, 260),
        c("NO", "Norsko", "NOK", 2500, 1500, 1200),
        c("IS", "Island", "ISK", 2400, 1100),
        c("TR", "Turecko", "TRY", 2000, 1000, 100),
        c("JP", "Japonsko", "JPY", 1000, 800),
        c("TH", "Thajsko", "THB", 700),
        c("KR", "Jižní Korea", "KRW", 1000),
        c("AU", "Austrálie", "AUD", 1000, 0),
        c("NZ", "Nový Zéland", "NZD", 1500),
        // daň z prodeje je v každém státě a městě jiná
        VatCountry("US", "USA (daň podle státu)", "USD", listOf(0), net = true),
    )
    val DEFAULT = VatBook(ALL)
}
