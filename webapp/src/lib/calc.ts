// Kalkulačka částek — věrný převod calc/*.kt z aplikace (stejná gramatika, funkce i chybové hlášky).
import { Dec } from './decimal'
import { SYMBOLS, resolveCurrency, toMinor, formatMoney } from './money'
import { type Day, today as todayFn, lengthOfMonth, plusMonths, workingDays } from './dates'

export interface Value { amount: Dec; currency: string | null }
export class CalcError extends Error { constructor(msg: string, public pos?: number, public end?: number) { super(msg) } }

/** Kolik CZK stojí 1 jednotka měny. */
export type Rates = (code: string) => Dec | null
export const NO_RATES: Rates = (c) => (c === 'CZK' ? Dec.ONE : null)

export function convert(amount: Dec, from: string, to: string, rates: Rates): Dec {
  if (from === to) return amount
  const f = rates(from); if (!f) throw new CalcError(`Chybí kurz pro ${from} – stáhni kurzy (Sync)`)
  const t = rates(to); if (!t) throw new CalcError(`Chybí kurz pro ${to} – stáhni kurzy (Sync)`)
  return amount.mul(f).div(t)
}

export interface CalcContext {
  rates: Rates
  decimalComma: boolean
  defaultCurrency: string | null
  date?: Day | null
  refHint?: (alias: string) => string | null
  refs: (alias: string) => Value | null
}

// ---------- lexer ----------

type T = 'NUM' | 'IDENT' | 'REF' | 'SYM' | 'CUR' | 'EOF'
interface Token { type: T; text: string; pos: number; end: number; number?: Dec }

const isLetter = (c: string | undefined) => !!c && /\p{L}/u.test(c)
const isDigit = (c: string | undefined) => !!c && c >= '0' && c <= '9'
const isIdentChar = (c: string | undefined) => !!c && (/[\p{L}\p{N}]/u.test(c) || c === '_')
const isWhite = (c: string) => /\s/.test(c)

function lex(src: string, comma: boolean): Token[] {
  const isSep = (c: string | undefined) => c === '.' || (comma && c === ',')
  const isGroupSpace = (c: string | undefined) => c === ' ' || c === ' ' || c === ' '
  const out: Token[] = []
  const n = src.length
  let i = 0
  const isGroupRef = (i: number) => {
    const next = src[i + 1]
    if (next && (isLetter(next) || next === '_')) return true
    const prev = out[out.length - 1]
    if (prev && (prev.type === 'NUM' || prev.type === 'IDENT' || prev.type === 'REF' || prev.type === 'CUR' ||
      (prev.type === 'SYM' && (prev.text === ')' || prev.text === '%')))) return false
    let j = i + 1
    while (j < n && src[j] === ' ') j++
    const after = src[j]
    return !(after && (isDigit(after) || isSep(after)))
  }
  while (i < n) {
    const c = src[i]
    if (c === '#') break
    if (isWhite(c)) { i++; continue }
    if (isDigit(c) || (isSep(c) && isDigit(src[i + 1]))) {
      const start = i
      let sb = ''
      while (i < n && isDigit(src[i])) sb += src[i++]
      while (sb && i + 3 < n && isGroupSpace(src[i]) && isDigit(src[i + 1]) && isDigit(src[i + 2]) && isDigit(src[i + 3]) &&
        (i + 4 >= n || !isDigit(src[i + 4]))) { sb += src.slice(i + 1, i + 4); i += 4 }
      if (i < n && isSep(src[i]) && isDigit(src[i + 1])) { sb += '.'; i++; while (i < n && isDigit(src[i])) sb += src[i++] }
      out.push({ type: 'NUM', text: src.slice(start, i), pos: start, end: i, number: Dec.parse(sb.startsWith('.') ? '0' + sb : sb) })
    } else if (c === '@') {
      const start = i++
      while (i < n && isIdentChar(src[i])) i++
      if (i === start + 1) throw new CalcError('Za @ chybí ID', start, start + 1)
      out.push({ type: 'REF', text: src.slice(start + 1, i), pos: start, end: i })
    } else if (isLetter(c) || c === '_') {
      const start = i
      while (i < n && isIdentChar(src[i])) i++
      out.push({ type: 'IDENT', text: src.slice(start, i), pos: start, end: i })
    } else if (c === '$' && isGroupRef(i)) {
      const start = i++
      while (i < n && isIdentChar(src[i])) i++
      out.push({ type: 'REF', text: src.slice(start, i), pos: start, end: i })
    } else if (SYMBOLS[c]) {
      out.push({ type: 'CUR', text: SYMBOLS[c], pos: i, end: i + 1 }); i++
    } else if (c === '-' && src[i + 1] === '>') {
      out.push({ type: 'SYM', text: '->', pos: i, end: i + 2 }); i += 2
    } else {
      const sym = '+-*/^%()=;,'.includes(c) ? c : c === '×' || c === '·' ? '*' : c === '÷' || c === ':' ? '/' : c === '−' || c === '–' ? '-' : null
      if (!sym) throw new CalcError(`Neznámý znak '${c}'`, i, i + 1)
      out.push({ type: 'SYM', text: sym, pos: i, end: i + 1 }); i++
    }
  }
  out.push({ type: 'EOF', text: '', pos: n, end: n })
  return out
}

// ---------- parser ----------

type Node =
  | { k: 'num'; v: Dec }
  | { k: 'var'; name: string; pos: number; end: number }
  | { k: 'ref'; alias: string; pos: number; end: number }
  | { k: 'cur'; e: Node; currency: string }
  | { k: 'pct'; e: Node }
  | { k: 'neg'; e: Node }
  | { k: 'bin'; op: string; l: Node; r: Node }
  | { k: 'call'; name: string; args: Node[]; pos: number; end: number }

const CONVERSION_WORDS = new Set(['in', 'to', 'na'])

class Parser {
  private p = 0
  constructor(private t: Token[], private isVariable: (s: string) => boolean) {}
  private peek(o = 0) { return this.t[Math.min(this.p + o, this.t.length - 1)] }
  private next() { const x = this.t[this.p]; if (this.p < this.t.length - 1) this.p++; return x }
  private isSym(s: string, o = 0) { const x = this.peek(o); return x.type === 'SYM' && x.text === s }
  atEnd() { return this.peek().type === 'EOF' }
  private unexpected(msg?: string) {
    const x = this.peek()
    return new CalcError(msg ?? (x.type === 'EOF' ? 'Neúplný výraz' : `Nečekané '${x.text}'`), x.pos, x.end)
  }
  private expect(s: string) { if (!this.isSym(s)) throw this.unexpected(this.atEnd() ? `Chybí '${s}'` : undefined); this.next() }

  parseStatement(): { name: string | null; expr: Node } {
    if (this.peek().type === 'IDENT' && this.isSym('=', 1)) { const name = this.next().text; this.next(); return { name, expr: this.parseExpr() } }
    return { name: null, expr: this.parseExpr() }
  }
  endStatement(): boolean {
    if (this.atEnd()) return false
    if (this.isSym(';')) { this.next(); return !this.atEnd() }
    throw this.unexpected()
  }
  skipStatement(): boolean {
    let depth = 0
    while (!this.atEnd()) {
      const x = this.next()
      if (x.type === 'SYM') { if (x.text === '(') depth++; else if (x.text === ')') depth--; else if (x.text === ';' && depth <= 0) return !this.atEnd() }
    }
    return false
  }
  parseExpr(): Node {
    let e = this.parseAdd()
    for (;;) {
      const x = this.peek()
      const conv = this.isSym('->') || (x.type === 'IDENT' && CONVERSION_WORDS.has(x.text.toLowerCase()) && !this.isVariable(x.text))
      if (!conv) break
      this.next()
      const cur = this.currencyHere()
      if (!cur) throw new CalcError('Za převodem čekám měnu', this.peek().pos, this.peek().end)
      e = { k: 'cur', e, currency: cur }
    }
    return e
  }
  private parseAdd(): Node {
    let e = this.parseMul()
    while (this.isSym('+') || this.isSym('-')) { const op = this.next().text; e = { k: 'bin', op, l: e, r: this.parseMul() } }
    return e
  }
  private parseMul(): Node {
    let e = this.parseUnary()
    while (this.isSym('*') || this.isSym('/')) { const op = this.next().text; e = { k: 'bin', op, l: e, r: this.parseUnary() } }
    return e
  }
  private parseUnary(): Node {
    if (this.isSym('-')) { this.next(); return { k: 'neg', e: this.parseUnary() } }
    if (this.isSym('+')) { this.next(); return this.parseUnary() }
    return this.parsePower()
  }
  private parsePower(): Node {
    const base = this.parsePostfix()
    if (this.isSym('^')) { this.next(); return { k: 'bin', op: '^', l: base, r: this.parseUnary() } }
    return base
  }
  private parsePostfix(): Node {
    let e = this.parsePrimary()
    for (;;) {
      if (this.isSym('%')) { this.next(); e = { k: 'pct', e }; continue }
      const cur = this.currencyHere()
      if (!cur) break
      e = { k: 'cur', e, currency: cur }
    }
    return e
  }
  private currencyHere(): string | null {
    const x = this.peek()
    if (x.type === 'CUR') { this.next(); return x.text }
    if (x.type === 'IDENT' && !this.isVariable(x.text) && !this.isSym('(', 1)) {
      const c = resolveCurrency(x.text)
      if (c) this.next()
      return c
    }
    return null
  }
  private parsePrimary(): Node {
    const x = this.peek()
    if (x.type === 'NUM') { this.next(); return { k: 'num', v: x.number! } }
    if (x.type === 'CUR') { this.next(); return { k: 'cur', e: this.parsePrimary(), currency: x.text } }
    if (x.type === 'REF') { this.next(); return { k: 'ref', alias: x.text, pos: x.pos, end: x.end } }
    if (x.type === 'IDENT') {
      this.next()
      if (this.isSym('(')) {
        this.next()
        const args: Node[] = []
        if (!this.isSym(')')) {
          args.push(this.parseExpr())
          while (this.isSym(';') || this.isSym(',')) { this.next(); args.push(this.parseExpr()) }
        }
        this.expect(')')
        return { k: 'call', name: x.text, args, pos: x.pos, end: x.end }
      }
      return { k: 'var', name: x.text, pos: x.pos, end: x.end }
    }
    if (this.isSym('(')) { this.next(); const e = this.parseExpr(); this.expect(')'); return e }
    throw this.unexpected()
  }
}

// ---------- vyhodnocení ----------

const HUNDRED = Dec.of(100)

class Evaluator {
  constructor(private ctx: CalcContext, readonly vars = new Map<string, Value>()) {}

  eval(n: Node): Value {
    switch (n.k) {
      case 'num': return { amount: n.v, currency: null }
      case 'var': { const v = this.vars.get(n.name); if (!v) throw new CalcError(`Neznámá proměnná '${n.name}'`, n.pos, n.end); return v }
      case 'ref': {
        const v = this.ctx.refs(n.alias)
        if (v) return v
        const h = this.ctx.refHint?.(n.alias)
        const hint = h ? ` – myslíš ${h}?` : ''
        throw new CalcError(n.alias.startsWith('$') ? `Neznámý součet účtů '${n.alias}'${hint}` : `Neznámé ID '@${n.alias}'${hint}`, n.pos, n.end)
      }
      case 'cur': {
        const v = this.eval(n.e)
        return v.currency == null ? { amount: v.amount, currency: n.currency } : { amount: convert(v.amount, v.currency, n.currency, this.ctx.rates), currency: n.currency }
      }
      case 'pct': { const v = this.eval(n.e); return { ...v, amount: v.amount.div(HUNDRED) } }
      case 'neg': { const v = this.eval(n.e); return { ...v, amount: v.amount.neg() } }
      case 'bin': return this.binary(n.op, this.eval(n.l), this.eval(n.r))
      case 'call': {
        const args = n.args.map((a) => this.eval(a))
        try { return this.call(n.name, args) } catch (e) {
          if (e instanceof CalcError && e.pos == null) throw new CalcError(e.message, n.pos, n.end)
          throw e
        }
      }
    }
  }

  private inCurrencyOf(v: Value, target: string | null) {
    return target == null || v.currency == null || v.currency === target ? v.amount : convert(v.amount, v.currency, target, this.ctx.rates)
  }
  private promote(v: Value, o: Value): Value {
    return v.currency == null && o.currency != null && this.ctx.defaultCurrency != null ? { ...v, currency: this.ctx.defaultCurrency } : v
  }

  private binary(op: string, l: Value, r: Value): Value {
    switch (op) {
      case '+': case '-': {
        const pl = this.promote(l, r), pr = this.promote(r, l)
        const cur = pl.currency ?? pr.currency
        const b = this.inCurrencyOf(pr, pl.currency)
        return { amount: op === '+' ? pl.amount.add(b) : pl.amount.sub(b), currency: cur }
      }
      case '*':
        if (l.currency && r.currency) throw new CalcError('Nelze násobit dvě částky s měnou')
        return { amount: l.amount.mul(r.amount), currency: l.currency ?? r.currency }
      case '/':
        if (r.amount.isZero()) throw new CalcError('Dělení nulou')
        if (l.currency && r.currency) return { amount: l.amount.div(this.inCurrencyOf(r, l.currency)), currency: null }
        if (r.currency) throw new CalcError('Nelze dělit číslo částkou s měnou')
        return { amount: l.amount.div(r.amount), currency: l.currency }
      case '^': {
        if (l.currency || r.currency) throw new CalcError('Mocnina nejde s měnou')
        if (r.amount.isInteger() && Math.abs(r.amount.toNumber()) <= 999) {
          const e = r.amount.toNumber()
          if (e < 0 && l.amount.isZero()) throw new CalcError('Dělení nulou')
          return { amount: l.amount.pow(e), currency: null }
        }
        const d = Math.pow(l.amount.toNumber(), r.amount.toNumber())
        if (!Number.isFinite(d)) throw new CalcError('Mocninu nejde spočítat')
        return { amount: Dec.parse(d.toPrecision(16)), currency: null }
      }
    }
    throw new CalcError(`Neznámá operace '${op}'`)
  }

  private call(name: string, args: Value[]): Value {
    const need = (a: number, b: number) => { if (args.length < a || args.length > b) throw new CalcError(`Funkce ${name}: špatný počet argumentů`) }
    const day = this.ctx.date ?? todayFn()
    const num = (x: number): Value => ({ amount: Dec.of(x), currency: null })
    switch (name.toLowerCase()) {
      case 'round': case 'zaokrouhli': need(1, 2); return { ...args[0], amount: args[0].amount.setScale(args[1]?.amount.toInt() ?? 0) }
      case 'floor': need(1, 1); return { ...args[0], amount: args[0].amount.setScale(0, 'floor') }
      case 'ceil': need(1, 1); return { ...args[0], amount: args[0].amount.setScale(0, 'ceiling') }
      case 'abs': need(1, 1); return { ...args[0], amount: args[0].amount.abs() }
      case 'min': case 'max': {
        if (!args.length) throw new CalcError(`Funkce ${name}: chybí argumenty`)
        const cur = args.find((a) => a.currency)?.currency ?? null
        const vals = args.map((a) => this.inCurrencyOf(a, cur))
        const pick = vals.reduce((a, b) => ((name.toLowerCase() === 'min' ? b.cmp(a) < 0 : b.cmp(a) > 0) ? b : a))
        return { amount: pick, currency: cur }
      }
      case 'pracovni_dny': case 'pracovnidny': {
        let y = day.y, m = day.m
        if (args.length === 1) { const t = plusMonths({ y, m, d: 1 }, -args[0].amount.toInt()); y = t.y; m = t.m }
        else if (args.length === 2) { y = args[0].amount.toInt(); m = args[1].amount.toInt() }
        else if (args.length > 2) throw new CalcError('pracovni_dny(), pracovni_dny(n) nebo pracovni_dny(rok; měsíc)')
        return num(workingDays(y, m))
      }
      case 'dny_v_mesici': need(0, 0); return num(lengthOfMonth(day.y, day.m))
      case 'den': need(0, 0); return num(day.d)
      case 'mesic': need(0, 0); return num(day.m)
      case 'rok': need(0, 0); return num(day.y)
    }
    throw new CalcError(`Neznámá funkce '${name}'`)
  }
}

export interface StatementResult { name: string | null; value: Value | null; error: string | null; errorPos?: number; errorEnd?: number }

/** Poznámka řádek po řádku; proměnné platí pro další řádky. */
export function evaluateDocument(text: string, ctx: CalcContext): StatementResult[][] {
  const ev = new Evaluator(ctx)
  return text.split('\n').map((line) => {
    let tokens: Token[]
    try { tokens = lex(line, ctx.decimalComma) } catch (e) {
      const c = e as CalcError
      return [{ name: null, value: null, error: c.message, errorPos: c.pos, errorEnd: c.end }]
    }
    if (tokens.length === 1) return []
    const parser = new Parser(tokens, (s) => ev.vars.has(s))
    const res: StatementResult[] = []
    for (;;) {
      try {
        const st = parser.parseStatement()
        const more = parser.endStatement()
        const v = ev.eval(st.expr)
        if (st.name) ev.vars.set(st.name, v)
        res.push({ name: st.name, value: v, error: null })
        if (!more) break
      } catch (e) {
        if (!(e instanceof CalcError)) throw e
        res.push({ name: null, value: null, error: e.message, errorPos: e.pos, errorEnd: e.end })
        if (!parser.skipStatement()) break
      }
    }
    return res
  })
}

/** Jeden výraz (pole pro částku). Prázdný = null. */
export function evaluateExpression(text: string, ctx: CalcContext): Value | null {
  const tokens = lex(text, ctx.decimalComma)
  if (tokens.length === 1) return null
  const parser = new Parser(tokens, () => false)
  const e = parser.parseExpr()
  if (!parser.atEnd()) throw new CalcError('Výraz má navíc text')
  return new Evaluator(ctx).eval(e)
}

export interface AmountEval { minor: number | null; text: string | null; error: string | null }

/** Pole pro částku (ui/AmountField.kt evaluateAmount). */
export function evaluateAmount(expr: string, currency: string, base: CalcContext): AmountEval {
  if (!expr.trim()) return { minor: null, text: null, error: null }
  const ctx = { ...base, defaultCurrency: currency }
  try {
    const v = evaluateExpression(expr, ctx)
    if (!v) return { minor: null, text: null, error: null }
    const amount = v.currency == null || v.currency === currency ? v.amount : convert(v.amount, v.currency, currency, ctx.rates)
    const minor = toMinor(amount, currency)
    return { minor, text: formatMoney(minor, currency, ctx.decimalComma), error: null }
  } catch (e) {
    if (e instanceof CalcError) return { minor: null, text: null, error: e.message }
    if (e instanceof RangeError) return { minor: null, text: null, error: 'Číslo je příliš velké' }
    throw e
  }
}
