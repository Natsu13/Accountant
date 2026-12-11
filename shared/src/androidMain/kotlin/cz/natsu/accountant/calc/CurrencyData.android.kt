package cz.natsu.accountant.calc

import java.util.Currency

internal actual object CurrencyData {
    actual val codes: Set<String> by lazy { Currency.getAvailableCurrencies().map { it.currencyCode }.toSet() }
    actual fun fractionDigits(code: String): Int? =
        runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrNull()?.takeIf { it >= 0 }
}
