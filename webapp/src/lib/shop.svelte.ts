// Rozdělaný nákup na webu (nákupní kalkulačka). Počítá sdílený modul (ShoppingCalc), stav zůstává jen v tomhle prohlížeči, šifrovaně.
import { app } from './state.svelte'
import { toJs } from './calc'
import { SHOPPING_UID } from './merge'
import { fieldsOf } from './records'
import { ShoppingCalc } from './shared'
import { scopeAccounts } from '../components/ScopePicker.svelte'

export interface Fixed { percent: number | null; amount: number | null; currency: string }
export interface Discount { kind: 'PERCENT' | 'AMOUNT' | 'PIECES'; value: number; currency: string }
export interface Limit { kind: 'NONE' | 'AMOUNT' | 'PERCENT' | 'DAILY'; value: number; currency: string; warn: number }
export interface Item {
  id: number; name: string; expression: string; currency: string; withVat: boolean; rate: number; quantity: number; code: string
  shares: Record<string, number>; fixed: Record<string, Fixed>; unit: 'KS' | 'KG' | 'G100' | 'L'; step: number; discount: Discount | null
}
export interface ShopState {
  cart: { currency: string; country: string; items: Item[]; draft: Item; showDefault: boolean; discount: Discount | null; people: { key: number; name: string }[] }
  account: string; persons: Record<string, string>; vouchers: string[]; data: { limit: Limit }
}
export interface Person { key: number; name: string; uid: string | null; color: number | null; share: number; fixed: string | null; part: string; total: number; totalText: string }
export interface Line { id: number; name: string; amount: string; alt: string | null; detail: string; discount: string | null; over: boolean; split: string | null; code: string }
export interface ShopView {
  foreign: boolean; payLabel: string; pay: string; payAlt: string | null; over: boolean; left: string; leftAlt: string | null; balance: string; percent: string; part: number; next: number
  limit?: string; limitState?: 'OK' | 'NEAR' | 'OVER'; missing: string; flag: string; rates: [number, string][]; rateText: string
  bad: boolean; info: string; valid: boolean; draftText: string | null; priceMinor: number | null; priceCurrency: string; unsaved: boolean; quantity: string; units: [Item['unit'], string, string][]
  discount: string | null; cartDiscount: string | null; ratio: string | null; known?: string; people: Person[]; lines: Line[]; rows: [string, string, string][]
  vouchers: { uid: string; name: string; value: string; on: boolean; ok: boolean; use: string | null }[]
  saved: string | null; problem: string | null; canSave: boolean; costText: string | null
  list: { id: number; name: string; done: boolean; quantity: string }[]; estimate: string | null
}

const NAME = 'shopping'
class Shop {
  private json = $state<string | null>(null)
  private owner: unknown = null
  loaded = $state(false)

  calc = $derived.by(() => new ShoppingCalc(app.fin!.model, app.settings!.raw.vatRates ?? '', toJs(app.ctx!), app.settings!.defaultCurrency))
  /** Null = není žádný účet, ze kterého by se platilo. */
  state = $derived(this.json ? (JSON.parse(this.json) as ShopState) : null)
  list = $derived(JSON.stringify(fieldsOf('shared', SHOPPING_UID)))
  private daily = $derived.by((): [string[], boolean, number] => {
    const s = app.settings!, scope = s.raw.dailyAccounts || 'overview'
    return [scopeAccounts(app.fin!, scope).map((a) => a.uid), !scope.startsWith('uids:'), Number(s.raw.dailyReserve ?? 0) || 0]
  })
  view = $derived(this.json ? (JSON.parse(this.calc.view(this.json, this.list, ...this.daily)) as ShopView) : null)

  /** Načte rozdělaný nákup; po odemknutí nebo přihlášení jiného účtu znovu. */
  async open() {
    const v = app.vault!
    if (this.owner !== v) {
      this.loaded = false
      const saved = await v.loadLocal(NAME)
      if (app.vault !== v) return
      this.owner = v; this.json = saved
    }
    // účet mohl mezitím zmizet nebo teprve vzniknout
    this.json = this.calc.load(this.json) ?? null
    this.loaded = true
  }
  private save(json: string) { this.json = json; app.vault!.saveLocal(NAME, json) }
  act(type: string, arg = '') {
    if (!this.json) return
    const [state, list] = this.calc.act(this.json, this.list, type, arg)
    this.save(state!)
    if (list && list !== this.list) app.vault!.put('shared', SHOPPING_UID, JSON.parse(list))
  }
  /** Přímá změna pole, které s ničím dalším nesouvisí. */
  patch(f: (s: ShopState) => void) {
    if (!this.json) return
    const s = JSON.parse(this.json) as ShopState
    f(s); this.save(JSON.stringify(s))
  }
  draft(f: Partial<Item>) { this.patch((s) => Object.assign(s.cart.draft, f)) }
  limitPreview = (l: Limit) => this.calc.limitPreview(this.json!, JSON.stringify(l), ...this.daily) ?? null
  rateOf = (gross: number, net: number) => this.calc.rateOf(this.json!, gross, net) ?? null
  bank = () => JSON.parse(this.calc.bankPayment(this.json!) ?? 'null') as { uid: string; text: string } | null
  record = (debtors: Record<string, string>, bank: string | null) => JSON.parse(this.calc.record(this.json!, JSON.stringify(debtors), bank) ?? 'null') as {
    amount: number; expression: string; foreignAmount: number | null; foreignCurrency: string | null; foreignEstimate: number; note: string; items: Record<string, unknown>[]; vouchers: [string, number][]
  } | null
  qr = (key: number, title: string) => JSON.parse(this.calc.shareQr(this.json!, key, title) ?? 'null') as { text: string; amount: string; account: string } | null
}
export const shop = new Shop()
