package cz.natsu.accountant.money

import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.num.*

/** Částky se ukládají jako Long v nejmenší jednotce měny (haléře, centy; u JPY celé jeny). */
object Money {
    fun toMinor(amount: Decimal, currency: String): Long {
        val fd = Currencies.fractionDigits(currency)
        return amount.dSetScale(fd, Rounding.HALF_UP).dMovePointRight(fd).dLongExact()
    }

    fun fromMinor(minor: Long, currency: String): Decimal =
        decimal(minor, Currencies.fractionDigits(currency))

    fun format(minor: Long, currency: String, decimalComma: Boolean = true): String =
        formatAmount(fromMinor(minor, currency), currency, decimalComma)

    /** 1 234,50 Kč · bez měny až 6 desetinných míst bez koncových nul. */
    fun formatAmount(amount: Decimal, currency: String?, decimalComma: Boolean = true): String {
        val scaled = if (currency != null) {
            amount.dSetScale(Currencies.fractionDigits(currency), Rounding.HALF_UP)
        } else {
            amount.dRoundSig(15).dSetScale(6, Rounding.HALF_UP).dStripZeros()
                .let { if (it.dScale() < 0) it.dSetScale(0, Rounding.HALF_UP) else it }
        }
        val plain = scaled.dAbs().dPlain()
        val intPart = plain.substringBefore('.')
        val frac = plain.substringAfter('.', "")
        val grouped = intPart.reversed().chunked(3).joinToString(" ").reversed()
        val sb = StringBuilder()
        if (scaled.dSignum() < 0) sb.append('-')
        sb.append(grouped)
        if (frac.isNotEmpty()) sb.append(if (decimalComma) ',' else '.').append(frac)
        if (currency != null) sb.append(' ').append(Currencies.symbol(currency))
        return sb.toString()
    }

    /** Hodnotu pro předvyplnění pole: bez seskupení, s desetinným oddělovačem podle nastavení. */
    fun toInput(minor: Long, currency: String, decimalComma: Boolean): String {
        val s = fromMinor(minor, currency).dStripZeros().let { if (it.dScale() < 0) it.dSetScale(0, Rounding.HALF_UP) else it }
            .dPlain()
        return if (decimalComma) s.replace('.', ',') else s
    }
}
