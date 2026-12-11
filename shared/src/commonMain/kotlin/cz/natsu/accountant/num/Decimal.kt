package cz.natsu.accountant.num

/**
 * Desetinné číslo pro výpočty s penězi. Na Androidu je to přímo java.math.BigDecimal (aplikace se nemění),
 * na webu ionspin bignum. Funkce mají předponu `d`, aby se nepletly s metodami platformních tříd.
 * Přesnost „64“ = MathContext.DECIMAL64 (16 platných číslic, HALF_EVEN).
 */
expect class Decimal

enum class Rounding { HALF_UP, FLOOR, CEILING }

expect fun decimal(text: String): Decimal
expect fun decimal(v: Long): Decimal
/** unscaled × 10^-scale (BigDecimal.valueOf(unscaled, scale)). */
expect fun decimal(unscaled: Long, scale: Int): Decimal
/** Double na 16 platných číslic (BigDecimal(d, DECIMAL64)). */
expect fun decimalOf64(d: Double): Decimal

expect fun Decimal.dPlus(o: Decimal): Decimal
expect fun Decimal.dMinus(o: Decimal): Decimal
expect fun Decimal.dTimes64(o: Decimal): Decimal
expect fun Decimal.dDiv64(o: Decimal): Decimal
expect fun Decimal.dPow64(n: Int): Decimal
expect fun Decimal.dNeg(): Decimal
expect fun Decimal.dAbs(): Decimal
expect fun Decimal.dSignum(): Int
expect fun Decimal.dCmp(o: Decimal): Int
expect fun Decimal.dSetScale(digits: Int, mode: Rounding): Decimal
/** Zaokrouhlení na [digits] platných číslic HALF_UP (round(MathContext(digits))). */
expect fun Decimal.dRoundSig(digits: Int): Decimal
expect fun Decimal.dStripZeros(): Decimal
expect fun Decimal.dScale(): Int
expect fun Decimal.dMovePointRight(n: Int): Decimal
/** Celé číslo, jinak ArithmeticException (longValueExact). */
expect fun Decimal.dLongExact(): Long
expect fun Decimal.dIntExactOrNull(): Int?
expect fun Decimal.dToInt(): Int
expect fun Decimal.dToDouble(): Double
expect fun Decimal.dPlain(): String

val DECIMAL_ZERO: Decimal get() = decimal(0L)
val DECIMAL_ONE: Decimal get() = decimal(1L)

/** Přesná hodnota doublu (jako new BigDecimal(double)). */
expect fun decimalExact(d: Double): Decimal
