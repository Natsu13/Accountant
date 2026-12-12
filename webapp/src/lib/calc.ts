// Kalkulačka částek — přímo calc/*.kt ze sdíleného modulu (stejný kód jako v aplikaci).
import { Dec } from './decimal'
import type { Day } from './dates'
import { K, JsCalcContext, JsValue } from './shared'

export interface Value { amount: Dec; currency: string | null }
export class CalcError extends Error { constructor(msg: string, public pos?: number, public end?: number) { super(msg) } }

/** Kolik CZK stojí 1 jednotka měny. */
export type Rates = (code: string) => Dec | null
export const NO_RATES: Rates = (c) => (c === 'CZK' ? Dec.ONE : null)

export function convert(amount: Dec, from: string, to: string, rates: Rates): Dec {
  if (from === to) return amount
  const r = K.convert(amount.toPlain(), from, to, jsRates(rates))
  if (r == null) throw new CalcError(`Chybí kurz pro ${rates(from) ? to : from} – stáhni kurzy (Sync)`)
  return Dec.parse(r)
}

export interface CalcContext {
  rates: Rates
  decimalComma: boolean
  defaultCurrency: string | null
  date?: Day | null
  refHint?: (alias: string) => string | null
  refs: (alias: string) => Value | null
}

const jsRates = (r: Rates) => (code: string) => r(code)?.toPlain() ?? null
const fromJs = (v: JsValue | null | undefined): Value | null => (v ? { amount: Dec.parse(v.amount), currency: v.currency ?? null } : null)

export function toJs(ctx: CalcContext): JsCalcContext {
  const d = ctx.date
  return new JsCalcContext(
    jsRates(ctx.rates), ctx.decimalComma, ctx.defaultCurrency,
    (alias) => { const v = ctx.refs(alias); return v ? new JsValue(v.amount.toPlain(), v.currency) : null },
    (alias) => ctx.refHint?.(alias) ?? null,
    d?.y ?? 0, d?.m ?? 0, d?.d ?? 0,
  )
}

export interface StatementResult { name: string | null; value: Value | null; error: string | null; errorPos?: number; errorEnd?: number }

/** Poznámka řádek po řádku; proměnné platí pro další řádky. */
export function evaluateDocument(text: string, ctx: CalcContext): StatementResult[][] {
  return K.evaluateDocument(text, toJs(ctx)).map((line) => line.map((st) => ({
    name: st.name ?? null, value: fromJs(st.value), error: st.error ?? null,
    errorPos: st.errorPos ?? undefined, errorEnd: st.errorEnd ?? undefined,
  })))
}

/** Jeden výraz (pole pro částku). Prázdný = null. Chyba → CalcError. */
export function evaluateExpression(text: string, ctx: CalcContext): Value | null {
  const r = K.evaluateExpression(text, toJs(ctx))
  if (r.error != null) throw new CalcError(r.error, r.errorPos ?? undefined, r.errorEnd ?? undefined)
  return fromJs(r.value)
}

export interface AmountEval { minor: number | null; text: string | null; error: string | null }

/** Pole pro částku (ui/AmountField.kt evaluateAmount). */
export function evaluateAmount(expr: string, currency: string, base: CalcContext): AmountEval {
  const r = K.evaluateAmount(expr, currency, toJs(base))
  return { minor: r.minor ?? null, text: r.text ?? null, error: r.error ?? null }
}
