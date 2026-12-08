package cz.natsu.accountant.money

import cz.natsu.accountant.calc.Currencies
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Částky se ukládají jako Long v nejmenší jednotce měny (haléře, centy; u JPY celé jeny). */
object Money {
    fun toMinor(amount: BigDecimal, currency: String): Long {
        val fd = Currencies.fractionDigits(currency)
        return amount.setScale(fd, RoundingMode.HALF_UP).movePointRight(fd).longValueExact()
    }

    fun fromMinor(minor: Long, currency: String): BigDecimal =
        BigDecimal.valueOf(minor, Currencies.fractionDigits(currency))

    fun format(minor: Long, currency: String, decimalComma: Boolean = true): String =
        formatAmount(fromMinor(minor, currency), currency, decimalComma)

    /** 1 234,50 Kč · bez měny až 6 desetinných míst bez koncových nul. */
    fun formatAmount(amount: BigDecimal, currency: String?, decimalComma: Boolean = true): String {
        val scaled = if (currency != null) {
            amount.setScale(Currencies.fractionDigits(currency), RoundingMode.HALF_UP)
        } else {
            amount.round(MathContext(15)).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
                .let { if (it.scale() < 0) it.setScale(0) else it }
        }
        val plain = scaled.abs().toPlainString()
        val intPart = plain.substringBefore('.')
        val frac = plain.substringAfter('.', "")
        val grouped = intPart.reversed().chunked(3).joinToString(" ").reversed()
        val sb = StringBuilder()
        if (scaled.signum() < 0) sb.append('-')
        sb.append(grouped)
        if (frac.isNotEmpty()) sb.append(if (decimalComma) ',' else '.').append(frac)
        if (currency != null) sb.append(' ').append(Currencies.symbol(currency))
        return sb.toString()
    }

    /** Hodnotu pro předvyplnění pole: bez seskupení, s desetinným oddělovačem podle nastavení. */
    fun toInput(minor: Long, currency: String, decimalComma: Boolean): String {
        val s = fromMinor(minor, currency).stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }
            .toPlainString()
        return if (decimalComma) s.replace('.', ',') else s
    }
}
