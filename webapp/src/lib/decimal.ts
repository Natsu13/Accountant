// Přesná desetinná čísla (BigInt + počet desetinných míst) místo BigDecimal z aplikace.
// Sčítání/násobení přesně, dělení na 34 platných číslic (aplikace DECIMAL64 = 16; na haléře vyjde stejně).
export class Dec {
  private constructor(readonly n: bigint, readonly s: number) {}

  static readonly ZERO = new Dec(0n, 0)
  static readonly ONE = new Dec(1n, 0)

  static of(n: bigint | number, s = 0): Dec {
    if (typeof n === 'number') {
      if (!Number.isInteger(n)) return Dec.parse(String(n))
      n = BigInt(n)
    }
    return new Dec(n, s)
  }
  static parse(text: string): Dec {
    const m = /^(-)?(\d*)(?:\.(\d*))?(?:e([+-]?\d+))?$/i.exec(text.trim())
    if (!m) throw new Error(`bad number ${text}`)
    const frac = m[3] ?? ''
    let n = BigInt((m[2] || '0') + frac), s = frac.length
    const e = Number(m[4] ?? 0)
    if (e > 0) { if (e > s) { n *= 10n ** BigInt(e - s); s = 0 } else s -= e } else s -= e
    return new Dec(m[1] ? -n : n, s)
  }
  /** Minor jednotky → částka (fromMinor). */
  static minor(minor: number, digits: number) { return new Dec(BigInt(minor), digits) }

  private align(o: Dec): [bigint, bigint, number] {
    if (this.s === o.s) return [this.n, o.n, this.s]
    if (this.s > o.s) return [this.n, o.n * 10n ** BigInt(this.s - o.s), this.s]
    return [this.n * 10n ** BigInt(o.s - this.s), o.n, o.s]
  }
  add(o: Dec) { const [a, b, s] = this.align(o); return new Dec(a + b, s) }
  sub(o: Dec) { const [a, b, s] = this.align(o); return new Dec(a - b, s) }
  mul(o: Dec) { return new Dec(this.n * o.n, this.s + o.s).trim(40) }
  neg() { return new Dec(-this.n, this.s) }
  abs() { return this.n < 0n ? this.neg() : this }
  sign() { return this.n > 0n ? 1 : this.n < 0n ? -1 : 0 }
  cmp(o: Dec) { const [a, b] = this.align(o); return a < b ? -1 : a > b ? 1 : 0 }
  isZero() { return this.n === 0n }

  div(o: Dec): Dec {
    if (o.n === 0n) throw new RangeError('division by zero')
    // výsledek s 34 platnými číslicemi
    const digits = (x: bigint) => (x < 0n ? -x : x).toString().length
    const extra = Math.max(0, 34 - digits(this.n) + digits(o.n))
    const num = this.n * 10n ** BigInt(extra)
    const q = Dec.roundDiv(num, o.n)
    return new Dec(q, this.s - o.s + extra).normalize()
  }

  pow(e: number): Dec {
    if (e < 0) return Dec.ONE.div(this.pow(-e))
    let r: Dec = Dec.ONE, b: Dec = this, k = e
    while (k > 0) { if (k & 1) r = r.mul(b); b = b.mul(b); k >>= 1 }
    return r
  }

  /** Zaokrouhlení HALF_UP / FLOOR / CEILING na [digits] desetinných míst. */
  setScale(digits: number, mode: 'half_up' | 'floor' | 'ceiling' = 'half_up'): Dec {
    if (digits >= this.s) return new Dec(this.n * 10n ** BigInt(digits - this.s), digits)
    const f = 10n ** BigInt(this.s - digits)
    let q = this.n / f
    const r = this.n % f
    if (r !== 0n) {
      if (mode === 'half_up') { if ((r < 0n ? -r : r) * 2n >= f) q += this.n < 0n ? -1n : 1n }
      else if (mode === 'floor') { if (this.n < 0n) q -= 1n }
      else if (this.n > 0n) q += 1n
    }
    return new Dec(q, digits)
  }

  /** Odstraní koncové nuly (scale může klesnout jen na 0). */
  normalize(): Dec {
    let n = this.n, s = this.s
    while (s > 0 && n % 10n === 0n) { n /= 10n; s-- }
    while (s < 0) { n *= 10n; s++ }
    return new Dec(n, s)
  }
  private trim(max: number) { return this.s > max ? this.setScale(max).normalize() : this }

  private static roundDiv(a: bigint, b: bigint): bigint {
    const neg = (a < 0n) !== (b < 0n)
    const aa = a < 0n ? -a : a, bb = b < 0n ? -b : b
    let q = aa / bb
    if ((aa % bb) * 2n >= bb) q += 1n
    return neg ? -q : q
  }

  toMinor(digits: number): number {
    const v = this.setScale(digits).n
    if (v > BigInt(Number.MAX_SAFE_INTEGER) || v < -BigInt(Number.MAX_SAFE_INTEGER)) throw new RangeError('Číslo je příliš velké')
    return Number(v)
  }
  toNumber() { return Number(this.toPlain()) }
  toInt() { return Number(this.setScale(0, this.n < 0n ? 'ceiling' : 'floor').n) }
  isInteger() { return this.normalize().s === 0 }

  /** Bez exponentu, např. „-1234.50“. */
  toPlain(): string {
    const neg = this.n < 0n
    let d = (neg ? -this.n : this.n).toString()
    if (this.s > 0) {
      d = d.padStart(this.s + 1, '0')
      d = d.slice(0, d.length - this.s) + '.' + d.slice(d.length - this.s)
    }
    return (neg ? '-' : '') + d
  }
  toString() { return this.toPlain() }
}
