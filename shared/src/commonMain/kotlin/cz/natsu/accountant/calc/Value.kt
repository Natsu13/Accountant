package cz.natsu.accountant.calc

import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.LocalDate

/** Výsledek výpočtu: číslo, případně s měnou (ISO kód). */
data class Value(val amount: Decimal, val currency: String? = null)

/** Chyba výpočtu; [pos]..[end] = místo v řádku, kde chyba je (pokud jde určit). */
class CalcException(message: String, val pos: Int? = null, val end: Int? = null) : Exception(message)


/** Zdroj kurzů: kolik CZK stojí 1 jednotka měny. */
fun interface RateProvider {
    fun czkPerUnit(code: String): Decimal?
}

/** Bez kurzů – zná jen CZK. */
val NoRates = RateProvider { code -> if (code == "CZK") DECIMAL_ONE else null }

fun convert(amount: Decimal, from: String, to: String, rates: RateProvider): Decimal {
    if (from == to) return amount
    val f = rates.czkPerUnit(from) ?: throw CalcException("Chybí kurz pro $from – stáhni kurzy (Sync)")
    val t = rates.czkPerUnit(to) ?: throw CalcException("Chybí kurz pro $to – stáhni kurzy (Sync)")
    return amount.dTimes64(f).dDiv64(t)
}

/** Nastavení a okolí výpočtu. [refs] vrací hodnotu pro `@id` (účet, pohyb…). */
data class CalcContext(
    val rates: RateProvider = NoRates,
    val decimalComma: Boolean = true,
    /** Měna, ve které se bere číslo bez měny, když se sčítá s částkou v měně (250 + 1 EUR = 250 Kč + 1 EUR). */
    val defaultCurrency: String? = null,
    /** Datum pro funkce pracovni_dny(), den(), mesic()… (null = dnes). */
    val date: LocalDate? = null,
    /** Návrh podobných ID k neznámému (do chybové hlášky). */
    val refHint: (String) -> String? = { null },
    /** „50 - 20 %“ = 40 (sleva z částky vlevo); jinak je 20 % prostě 0,2. */
    val relativePercent: Boolean = false,
    val refs: (String) -> Value? = { null },
)
