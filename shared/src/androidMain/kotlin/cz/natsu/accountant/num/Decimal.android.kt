package cz.natsu.accountant.num

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

actual typealias Decimal = BigDecimal

private val MC = MathContext.DECIMAL64

actual fun decimal(text: String): Decimal = BigDecimal(text)
actual fun decimal(v: Long): Decimal = BigDecimal.valueOf(v)
actual fun decimal(unscaled: Long, scale: Int): Decimal = BigDecimal.valueOf(unscaled, scale)
actual fun decimalOf64(d: Double): Decimal = BigDecimal(d, MC)

actual fun Decimal.dPlus(o: Decimal): Decimal = add(o)
actual fun Decimal.dMinus(o: Decimal): Decimal = subtract(o)
actual fun Decimal.dTimes64(o: Decimal): Decimal = multiply(o, MC)
actual fun Decimal.dDiv64(o: Decimal): Decimal = divide(o, MC)
actual fun Decimal.dPow64(n: Int): Decimal = pow(n, MC)
actual fun Decimal.dNeg(): Decimal = negate()
actual fun Decimal.dAbs(): Decimal = abs()
actual fun Decimal.dSignum(): Int = signum()
actual fun Decimal.dCmp(o: Decimal): Int = compareTo(o)
actual fun Decimal.dSetScale(digits: Int, mode: Rounding): Decimal = setScale(digits, when (mode) {
    Rounding.HALF_UP -> RoundingMode.HALF_UP
    Rounding.FLOOR -> RoundingMode.FLOOR
    Rounding.CEILING -> RoundingMode.CEILING
})
actual fun Decimal.dRoundSig(digits: Int): Decimal = round(MathContext(digits))
actual fun Decimal.dStripZeros(): Decimal = stripTrailingZeros()
actual fun Decimal.dScale(): Int = scale()
actual fun Decimal.dMovePointRight(n: Int): Decimal = movePointRight(n)
actual fun Decimal.dLongExact(): Long = longValueExact()
actual fun Decimal.dIntExactOrNull(): Int? = runCatching { intValueExact() }.getOrNull()
actual fun Decimal.dToInt(): Int = toInt()
actual fun Decimal.dToDouble(): Double = toDouble()
actual fun Decimal.dPlain(): String = toPlainString()

actual fun decimalExact(d: Double): Decimal = BigDecimal(d)
