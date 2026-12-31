import { describe, expect, it } from 'vitest'
import { JsCalcContext, ShoppingCalc, SW, WebModel } from '../src/lib/shared'

const rec = (c: string, u: string, f: object) => ({ c, u, f })
const supplier = (vatPayer: number) => rec('invoice_suppliers', 's', { name: 'Já', color: 0, vatPayer, isDefault: 1, createdAt: 1 })
const price = (u: string, f: object) => rec('price_items', u, { name: u, price: 12100, currency: 'CZK', withVat: 1, vatRate: 21, color: 0, archived: 0, createdAt: 1, ...f })
const rates = (c: string) => (c === 'EUR' ? '25' : null)
const ctx = () => new JsCalcContext(rates, true, 'CZK', () => null, () => null, 0, 0, 0)

describe('ceník', () => {
  const rows = (vat: number, picks: [string, number][], mode: string | null = null, cur = 'CZK') => JSON.parse(new WebModel(JSON.stringify([
    supplier(vat), price('a', {}), price('b', { price: 10000, withVat: 0, unit: 'hod' }), price('e', { price: 1000, currency: 'EUR', vatRate: 0 }), price('x', { currency: 'USD' }),
  ])).priceRows(JSON.stringify(picks), null, mode, cur, rates))

  it('způsob cen podle ceníku a plátcovství', () => {
    expect(rows(1, [['a', 2]])).toMatchObject({ vatMode: 'WITH_VAT', items: [{ quantity: 2, unitPrice: 12100, vatRate: 21 }] })
    expect(rows(1, [['b', 1.5]])).toMatchObject({ vatMode: 'WITHOUT_VAT', items: [{ quantity: 1.5, unit: 'hod', unitPrice: 10000 }] })
    expect(rows(1, [['a', 1], ['b', 1]]).items.map((i: any) => i.unitPrice)).toEqual([12100, 12100])
    expect(rows(1, [['a', 1]], 'WITHOUT_VAT').items[0].unitPrice).toBe(10000)
    expect(rows(0, [['a', 1]])).toMatchObject({ vatMode: 'NONE', items: [{ unitPrice: 12100, vatRate: 0 }] })
  })
  it('jiná měna se přepočte, bez kurzu se ohlásí', () => {
    expect(rows(1, [['e', 1]]).items[0].unitPrice).toBe(25000)
    expect(rows(1, [['x', 1]])).toMatchObject({ missing: 'USD', items: [] })
  })
})

describe('nákupní kalkulačka na webu', () => {
  const m = new WebModel(JSON.stringify([
    rec('account_types', 'typ', { key: 'x', name: 'Běžný', color: 0, fields: '[]', builtIn: 0, sortOrder: 0 }),
    rec('accounts', 'acc', { alias: 'a', name: 'Účet', typeId: 'typ', currency: 'CZK', initialBalance: 100000, color: 0, archived: 0, inOverview: 1, sortOrder: 0, createdAt: 1 }),
    rec('persons', 'eva', { alias: 'eva', name: 'Eva', color: 5, createdAt: 1 }),
    rec('vouchers', 'v', { name: 'Dárek', currency: 'CZK', initial: 3000, remaining: 3000, color: 0, createdAt: 1 }),
  ]))
  const c = new ShoppingCalc(m, '', ctx(), 'CZK')
  const view = (s: string, l = '{}') => JSON.parse(c.view(s, l, ['acc'], true, 0).replace(/[\u00a0\u202f]/g, ' '))
  const patch = (s: string, f: (x: any) => void) => { const x = JSON.parse(s); f(x); return JSON.stringify(x) }

  it('od ceny po zápis na účet', () => {
    let l = SW.shoppingAdd('{}', 'Mléko 2')
    const id = JSON.parse(SW.shoppingList(l, true))[0].id
    let s = c.load(null)!
    s = c.act(s, l, 'start', String(id))[0]!
    s = patch(s, (x) => (x.cart.draft.expression = '50 - 20 %'))
    expect(view(s, l)).toMatchObject({ valid: true, draftText: '80,00 Kč', quantity: '2', unsaved: true })
    s = c.act(s, l, 'personUid', 'eva')[0]!
    const done = c.act(s, l, 'commit', ''); s = done[0]!; l = done[1]!
    expect(JSON.parse(SW.shoppingList(l, true))[0].done).toBe(true)
    let v = view(s, l)
    expect(v.lines).toHaveLength(1)
    expect(v.left).toBe('920,00 Kč')
    expect(v.people.map((p: any) => [p.uid, p.total])).toEqual([[null, 4000], ['eva', 4000]])
    s = patch(s, (x) => (x.vouchers = ['v']))
    const r = JSON.parse(c.record(s, '{"1":"eva"}', null)!)
    expect(r.amount).toBe(5000)
    expect(r.vouchers).toEqual([['v', 0]])
    expect(r.items.reduce((a: number, i: any) => a + i.amount, 0)).toBe(5000)
    expect(r.items[0]).toMatchObject({ name: 'Mléko', quantity: 2, amount: 8000, personId: 'eva', personAmount: 4000 })
    // vymazání vrátí věc na seznam, uložení ne
    expect(JSON.parse(SW.shoppingList(c.act(s, l, 'clear', '')[1]!, true))[0].done).toBe(false)
    const saved = c.act(s, l, 'saved', '')
    expect(saved[1] ?? null).toBeNull()
    v = view(saved[0]!, l)
    expect([v.lines.length, v.people.length]).toEqual([0, 1])
    // příště se nabídne poslední cena
    expect(view(patch(saved[0]!, (x) => (x.cart.draft.name = 'mleko'))).known).toContain('40,00 Kč')
  })
  it('cizí měna a limit', () => {
    let s = c.act(c.load(null)!, '{}', 'currency', 'EUR')[0]!
    s = patch(s, (x) => { x.cart.draft.expression = '20'; x.data.limit = { kind: 'AMOUNT', value: 1500, currency: 'EUR', warn: 80 } })
    expect(view(s)).toMatchObject({ limitState: 'OVER', foreign: true })
    s = c.act(s, '{}', 'commit', '')[0]!
    expect(JSON.parse(c.record(s, '{}', null)!)).toMatchObject({ amount: 50000, foreignAmount: 2000, foreignCurrency: 'EUR', foreignEstimate: 1 })
    expect(c.act(s, '{}', 'country', 'DE')[0]).toContain('"country":"DE"')
  })
})
