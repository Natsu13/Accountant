package cz.natsu.accountant.calc

/** Seznam ISO 4217 a počet desetinných míst (Android: java.util.Currency, web: tabulka z JDK). */
internal expect object CurrencyData {
    val codes: Set<String>
    /** null = neznámá měna nebo bez desetinných míst určených (-1). */
    fun fractionDigits(code: String): Int?
}
