// Příklady vygenerované z aplikace (app/src/test/.../CalcVectorsTest.kt → docs/calc-vectors.json).
import { describe, expect, it } from 'vitest'
import v from '../../docs/calc-vectors.json'
import { Dec } from '../src/lib/decimal'
import { CalcError, evaluateAmount, evaluateDocument, evaluateExpression, type CalcContext } from '../src/lib/calc'
import { formatAmount, formatMoney, toInput } from '../src/lib/money'

const RATES: Record<string, string> = { CZK: '1', EUR: '25.125', USD: '23.4', JPY: '0.1534', GBP: '29.9' }
const REFS: Record<string, [string, string]> = { bezny: ['12345.67', 'CZK'], eurucet: ['150.5', 'EUR'], $vse: ['98765.4', 'CZK'] }
const ctx = (comma: boolean): CalcContext => ({
  rates: (c) => (RATES[c] ? Dec.parse(RATES[c]) : null), decimalComma: comma, defaultCurrency: 'CZK', date: { y: 2026, m: 12, d: 11 },
  refs: (a) => (REFS[a] ? { amount: Dec.parse(REFS[a][0]), currency: REFS[a][1] } : null),
})

describe('kalkulačka = aplikace', () => {
  for (const c of v.expressions as any[]) {
    it(`${c.comma ? ',' : '.'} ${JSON.stringify(c.expr)}`, () => {
      let value: string | null = null, error: string | null = null
      try {
        const r = evaluateExpression(c.expr, ctx(c.comma))
        value = r ? formatAmount(r.amount, r.currency, c.comma) : null
      } catch (e) { if (e instanceof CalcError) error = e.message; else throw e }
      if ('error' in c) expect(error).toBe(c.error)
      else expect(value).toBe(c.value)
      const a = evaluateAmount(c.expr, 'CZK', ctx(c.comma))
      expect(a.minor).toBe(c.amountCzk)
      expect(a.error).toBe(c.amountError)
      expect(evaluateAmount(c.expr, 'EUR', ctx(c.comma)).minor).toBe(c.amountEur)
    })
  }
  it('dokument', () => {
    const lines = evaluateDocument(v.document.text, ctx(true)).map((l) => l.map((s) => ({
      name: s.name, value: s.value ? formatAmount(s.value.amount, s.value.currency, true) : null, error: s.error,
    })))
    expect(lines).toEqual(v.document.lines)
  })
  it('formát', () => {
    for (const f of v.format) {
      expect(formatMoney(f.minor, f.currency)).toBe(f.text)
      expect(toInput(f.minor, f.currency)).toBe(f.input)
    }
  })
})
