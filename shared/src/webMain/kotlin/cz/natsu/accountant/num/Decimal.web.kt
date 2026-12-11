package cz.natsu.accountant.num

import com.ionspin.kotlin.bignum.integer.BigInteger
import com.ionspin.kotlin.bignum.integer.Sign

/**
 * Webová obdoba java.math.BigDecimal: celé číslo (BigInteger) × 10^-scale se stejnými pravidly
 * pro scale a zaokrouhlení (MathContext.DECIMAL64 = 16 číslic HALF_EVEN). Shodu hlídají příklady z aplikace.
 */
actual class Decimal internal constructor(internal val u: BigInteger, internal val s: Int) {
    override fun equals(other: Any?) = other is Decimal && other.u == u && other.s == s
    override fun hashCode() = u.hashCode() * 31 + s
    override fun toString() = dPlain()
}

private val TEN = BigInteger.TEN
private fun pow10(n: Int): BigInteger = TEN.pow(n.toLong())
private fun digits(x: BigInteger): Int = if (x.isZero()) 1 else x.abs().toString().length

/** Dělení se zaokrouhlením. */
private fun divRound(a: BigInteger, b: BigInteger, mode: String): BigInteger {
    val q = a / b
    val r = a % b
    if (r.isZero()) return q
    val neg = (a.getSign() == Sign.NEGATIVE) != (b.getSign() == Sign.NEGATIVE)
    val one = if (neg) BigInteger.ONE.negate() else BigInteger.ONE
    return when (mode) {
        "FLOOR" -> if (neg) q + one else q
        "CEILING" -> if (!neg) q + one else q
        else -> {
            val twice = r.abs() * BigInteger.TWO
            val c = twice.compareTo(b.abs())
            when {
                c > 0 -> q + one
                c < 0 -> q
                mode == "HALF_UP" -> q + one
                else -> if ((q % BigInteger.TWO).isZero()) q else q + one // HALF_EVEN
            }
        }
    }
}

private fun Decimal.rescale(newScale: Int, mode: String): Decimal =
    if (newScale >= s) Decimal(u * pow10(newScale - s), newScale)
    else Decimal(divRound(u, pow10(s - newScale), mode), newScale)

/** Zaokrouhlení na [prec] platných číslic. */
private fun Decimal.roundPrec(prec: Int, mode: String): Decimal {
    var d = this
    val drop = digits(u) - prec
    if (drop > 0) {
        d = Decimal(divRound(u, pow10(drop), mode), s - drop)
        if (digits(d.u) > prec) d = Decimal(divRound(d.u, TEN, mode), d.s - 1)
    }
    return d
}

private fun Decimal.stripTo(preferred: Int): Decimal {
    var x = u
    var sc = s
    while (sc > preferred && !x.isZero() && (x % TEN).isZero()) { x /= TEN; sc-- }
    return Decimal(x, sc)
}

actual fun decimal(text: String): Decimal {
    val m = Regex("""^([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d+))?$""").find(text.trim()) ?: throw NumberFormatException(text)
    val (sign, int, frac, exp) = m.destructured
    if (int.isEmpty() && frac.isEmpty()) throw NumberFormatException(text)
    val u = BigInteger.parseString((int + frac).ifEmpty { "0" }, 10)
    return Decimal(if (sign == "-") u.negate() else u, frac.length - (exp.ifEmpty { "0" }.toInt()))
}
actual fun decimal(v: Long): Decimal = Decimal(BigInteger.fromLong(v), 0)
actual fun decimal(unscaled: Long, scale: Int): Decimal = Decimal(BigInteger.fromLong(unscaled), scale)
actual fun decimalOf64(d: Double): Decimal {
    if (d.isNaN() || d.isInfinite()) throw NumberFormatException("$d")
    return decimal(d.toString()).roundPrec(16, "HALF_EVEN")
}

private fun align(a: Decimal, b: Decimal): Triple<BigInteger, BigInteger, Int> = when {
    a.s == b.s -> Triple(a.u, b.u, a.s)
    a.s > b.s -> Triple(a.u, b.u * pow10(a.s - b.s), a.s)
    else -> Triple(a.u * pow10(b.s - a.s), b.u, b.s)
}

actual fun Decimal.dPlus(o: Decimal): Decimal = align(this, o).let { (a, b, sc) -> Decimal(a + b, sc) }
actual fun Decimal.dMinus(o: Decimal): Decimal = align(this, o).let { (a, b, sc) -> Decimal(a - b, sc) }
actual fun Decimal.dTimes64(o: Decimal): Decimal = Decimal(u * o.u, s + o.s).roundPrec(16, "HALF_EVEN")
actual fun Decimal.dDiv64(o: Decimal): Decimal {
    if (o.u.isZero()) throw ArithmeticException("Division by zero")
    val preferred = s - o.s
    if (u.isZero()) return Decimal(BigInteger.ZERO, preferred.coerceIn(-1000, 1000))
    // dost číslic navíc, pak zaokrouhlit na 16 a odstranit nuly až k preferované škále (jako Java)
    val extra = 16 + digits(o.u) - digits(u) + 3
    val shift = if (extra > 0) extra else 0
    val num = u * pow10(shift)
    val q = num / o.u
    val exact = (num % o.u).isZero()
    // ochranná („sticky“) číslice: když dělení nevyšlo, výsledek leží mezi q a q+1 → správné HALF_EVEN
    val signOne = if ((u.getSign() == Sign.NEGATIVE) != (o.u.getSign() == Sign.NEGATIVE)) BigInteger.ONE.negate() else BigInteger.ONE
    val sticky = if (exact) q else q * TEN + signOne
    val sc = s - o.s + shift + (if (exact) 0 else 1)
    return Decimal(sticky, sc).roundPrec(16, "HALF_EVEN").stripTo(preferred)
}
actual fun Decimal.dPow64(n: Int): Decimal {
    if (n == 0) return Decimal(BigInteger.ONE, 0)
    val e = kotlin.math.abs(n)
    val p = Decimal(u.pow(e.toLong()), s * e)
    return if (n > 0) p.roundPrec(16, "HALF_EVEN") else Decimal(BigInteger.ONE, 0).dDiv64(p)
}
actual fun Decimal.dNeg(): Decimal = Decimal(u.negate(), s)
actual fun Decimal.dAbs(): Decimal = Decimal(u.abs(), s)
actual fun Decimal.dSignum(): Int = when (u.getSign()) { Sign.POSITIVE -> 1; Sign.NEGATIVE -> -1; else -> 0 }
actual fun Decimal.dCmp(o: Decimal): Int = align(this, o).let { (a, b, _) -> a.compareTo(b) }
actual fun Decimal.dSetScale(digits: Int, mode: Rounding): Decimal = rescale(digits, mode.name)
actual fun Decimal.dRoundSig(digits: Int): Decimal = roundPrec(digits, "HALF_UP")
actual fun Decimal.dStripZeros(): Decimal = if (u.isZero()) Decimal(BigInteger.ZERO, 0) else stripTo(Int.MIN_VALUE)
actual fun Decimal.dScale(): Int = s
actual fun Decimal.dMovePointRight(n: Int): Decimal = Decimal(u, s - n).let { if (it.s < 0) it.rescale(0, "HALF_UP") else it }
actual fun Decimal.dLongExact(): Long {
    val d = if (s > 0) stripTo(0) else rescale(0, "HALF_UP")
    if (d.s != 0) throw ArithmeticException("Rounding necessary")
    if (d.u > BigInteger.fromLong(Long.MAX_VALUE) || d.u < BigInteger.fromLong(Long.MIN_VALUE)) throw ArithmeticException("Overflow")
    return d.u.longValue()
}
actual fun Decimal.dIntExactOrNull(): Int? = runCatching { dLongExact() }.getOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
actual fun Decimal.dToInt(): Int = (if (s >= 0) u / pow10(s) else u * pow10(-s)).longValue().toInt()
actual fun Decimal.dToDouble(): Double = dPlain().toDouble()
actual fun Decimal.dPlain(): String {
    if (s <= 0) return (u * pow10(-s)).toString()
    val neg = u.getSign() == Sign.NEGATIVE
    val d = u.abs().toString().padStart(s + 1, '0')
    return (if (neg) "-" else "") + d.substring(0, d.length - s) + "." + d.substring(d.length - s)
}

actual fun decimalExact(d: Double): Decimal {
    if (d.isNaN() || d.isInfinite()) throw NumberFormatException("$d")
    if (d == 0.0) return Decimal(BigInteger.ZERO, 0)
    val bits = d.toRawBits()
    val neg = bits < 0
    val exp = ((bits ushr 52) and 0x7FF).toInt()
    val frac = bits and 0xFFFFFFFFFFFFFL
    var m = if (exp == 0) frac else frac or (1L shl 52)
    var e = (if (exp == 0) 1 else exp) - 1075
    while (m != 0L && m and 1L == 0L && e < 0) { m = m shr 1; e++ }
    val mm = BigInteger.fromLong(if (neg) -m else m)
    return if (e >= 0) Decimal(mm * BigInteger.TWO.pow(e.toLong()), 0)
    else Decimal(mm * BigInteger.fromInt(5).pow((-e).toLong()), -e)
}
