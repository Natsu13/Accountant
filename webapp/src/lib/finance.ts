// Data trezoru jako objekty aplikace (sloupce viz app/.../data/Entities.kt) + výpočty z FinanceState.
import type { Rec, Vault } from './vault.svelte'
import { Dec } from './decimal'
import { fromMinor, toMinor } from './money'
import { convert, NO_RATES, type CalcContext, type Rates, type Value, evaluateExpression } from './calc'
import { dayOfMs, msOfDay, today as todayFn, plusMonths, lengthOfMonth, type Day } from './dates'

export type TxKind = 'EXPENSE' | 'INCOME' | 'TRANSFER' | 'ADJUSTMENT'
export const TX_KIND_LABEL: Record<TxKind, string> = { EXPENSE: 'Výdaj', INCOME: 'Příjem', TRANSFER: 'Převod', ADJUSTMENT: 'Oprava zůstatku' }

type F = Record<string, unknown>
export const str = (f: F, k: string): string | null => (f[k] == null ? null : String(f[k]))
export const num = (f: F, k: string): number | null => (f[k] == null || f[k] === '' ? null : Number(f[k]))
export const bool = (f: F, k: string, d = false): boolean => (f[k] == null ? d : f[k] === true || f[k] === 1 || f[k] === '1' || f[k] === 'true')

export interface AccountType { uid: string; name: string; icon: string; sortOrder: number }
export interface Account {
  uid: string; alias: string; name: string; typeId: string | null; currency: string; color: number; icon: string | null
  initialBalance: number; inOverview: boolean; archived: boolean; sortOrder: number; groupName: string; note: string; f: F
}
export interface Category { uid: string; name: string; parentId: string | null; color: number; kind: 'EXPENSE' | 'INCOME'; sortOrder: number; budget: number | null; budgetCurrency: string | null }
export interface Tx {
  uid: string; alias: string; kind: TxKind; accountId: string | null; toAccountId: string | null; amount: number; toAmount: number | null
  categoryId: string | null; timestamp: number; title: string; note: string; expression: string; plannedId: string | null
  receiptImage: string | null; attachments: string[]; tags: string; f: F
}
export interface TxItem { uid: string; transactionId: string; name: string; amount: number; categoryId: string | null; expression: string; sortOrder: number; receiptBox: string | null; quantity: number | null; unit: string | null; f: F }
export interface Person { uid: string; name: string; alias: string; color: number; f: F }
export interface DebtItem { uid: string; personId: string | null; title: string; amount: number; currency: string; direction: 'OWED_TO_ME' | 'I_OWE'; tags: string; f: F }
export interface Planned { uid: string; alias: string; title: string; kind: TxKind; accountId: string | null; amount: number; useFormula: boolean; expression: string; tags: string; categoryId: string | null; f: F }
export interface Note { uid: string; title: string; content: string; pinned: boolean; f: F }
export interface Widget { uid: string; type: string; width: number; height: number; sortOrder: number; config: Record<string, string> }

const byOrder = <T extends { sortOrder: number; name?: string }>(a: T, b: T) => a.sortOrder - b.sortOrder || (a.name ?? '').localeCompare(b.name ?? '', 'cs')

export function parseTags(s: string): string[] {
  const seen = new Set<string>(), out: string[] = []
  for (const raw of s.split(/[,\n;]/)) {
    const t = raw.trim().replace(/^#/, '').trim()
    if (t && !seen.has(t.toLowerCase())) { seen.add(t.toLowerCase()); out.push(t) }
  }
  return out
}
export const joinTags = (tags: string[]) => parseTags(tags.join(',')).join(',')
export const hasTag = (s: string, tag: string) => parseTags(s).some((t) => t.toLowerCase() === tag.toLowerCase())

/** „Fio – běžný účet“ → „fio_bezny_ucet“ (Aliases.slug). */
export function slug(name: string): string {
  const s = name.normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 24).replace(/_+$/, '')
  return s || 'x'
}
export function uniqueAlias(base: string, taken: Set<string>) {
  if (!taken.has(base)) return base
  let i = 2
  while (taken.has(`${base}_${i}`)) i++
  return `${base}_${i}`
}
export const isValidAlias = (a: string) => /^[\p{L}\p{N}_]+$/u.test(a)
export const sameAlias = (a: string, b: string) => a.toLowerCase() === b.toLowerCase() || slug(a) === slug(b)

export class Finance {
  types: AccountType[]; accounts: Account[]; categories: Category[]; txs: Tx[]; items: TxItem[]
  persons: Person[]; debts: DebtItem[]; planned: Planned[]; notes: Note[]; widgets: Widget[]
  accountById = new Map<string, Account>(); categoryById = new Map<string, Category>(); typeById = new Map<string, AccountType>()
  personById = new Map<string, Person>(); itemsByTx = new Map<string, TxItem[]>()
  balances = new Map<string, number>()

  constructor(v: Vault) {
    const all = (c: string) => v.all(c)
    this.types = all('account_types').map((r) => ({ uid: r.uid, name: str(r.fields, 'name') ?? '?', icon: str(r.fields, 'icon') ?? 'other', sortOrder: num(r.fields, 'sortOrder') ?? 0 })).sort(byOrder)
    this.accounts = all('accounts').map(readAccount).sort(byOrder)
    this.categories = all('categories').map((r) => {
      const f = r.fields
      return { uid: r.uid, name: str(f, 'name') ?? '?', parentId: str(f, 'parentId'), color: num(f, 'color') ?? 0xff9e9e9e,
        kind: str(f, 'kind') === 'INCOME' ? 'INCOME' : 'EXPENSE', sortOrder: num(f, 'sortOrder') ?? 0, budget: num(f, 'budget'), budgetCurrency: str(f, 'budgetCurrency') } as Category
    }).sort(byOrder)
    this.txs = all('transactions').map(readTx).sort((a, b) => b.timestamp - a.timestamp)
    this.items = all('transaction_items').map((r) => {
      const f = r.fields
      return { uid: r.uid, transactionId: str(f, 'transactionId') ?? '', name: str(f, 'name') ?? '', amount: num(f, 'amount') ?? 0, categoryId: str(f, 'categoryId'),
        expression: str(f, 'expression') ?? '', sortOrder: num(f, 'sortOrder') ?? 0, receiptBox: str(f, 'receiptBox'), quantity: num(f, 'quantity'), unit: str(f, 'unit'), f }
    })
    this.persons = all('persons').map((r) => ({ uid: r.uid, name: str(r.fields, 'name') ?? '?', alias: str(r.fields, 'alias') ?? '', color: num(r.fields, 'color') ?? 0xff607d8b, f: r.fields }))
    this.debts = all('debt_items').map((r) => ({ uid: r.uid, personId: str(r.fields, 'personId'), title: str(r.fields, 'title') ?? '', amount: num(r.fields, 'amount') ?? 0,
      currency: str(r.fields, 'currency') ?? 'CZK', direction: str(r.fields, 'direction') === 'I_OWE' ? 'I_OWE' : 'OWED_TO_ME', tags: str(r.fields, 'tags') ?? '', f: r.fields } as DebtItem))
    this.planned = all('planned').map((r) => ({ uid: r.uid, alias: str(r.fields, 'alias') ?? '', title: str(r.fields, 'title') ?? '', kind: (str(r.fields, 'kind') ?? 'EXPENSE') as TxKind,
      accountId: str(r.fields, 'accountId'), amount: num(r.fields, 'amount') ?? 0, useFormula: bool(r.fields, 'useFormula'), expression: str(r.fields, 'expression') ?? '',
      tags: str(r.fields, 'tags') ?? '', categoryId: str(r.fields, 'categoryId'), f: r.fields }))
    this.notes = all('notes').map((r) => ({ uid: r.uid, title: str(r.fields, 'title') ?? '', content: str(r.fields, 'content') ?? '', pinned: bool(r.fields, 'pinned'), f: r.fields }))
    this.widgets = all('dashboard_widgets').map((r) => {
      let config: Record<string, string> = {}
      try { const c = r.fields.config; config = typeof c === 'string' ? JSON.parse(c) : (c as Record<string, string>) ?? {} } catch { /* prázdné */ }
      return { uid: r.uid, type: str(r.fields, 'type') ?? 'TOTAL', width: num(r.fields, 'width') ?? 4, height: num(r.fields, 'height') ?? 1, sortOrder: num(r.fields, 'sortOrder') ?? 0, config }
    }).sort((a, b) => a.sortOrder - b.sortOrder || a.uid.localeCompare(b.uid))

    for (const a of this.accounts) this.accountById.set(a.uid, a)
    for (const c of this.categories) this.categoryById.set(c.uid, c)
    for (const t of this.types) this.typeById.set(t.uid, t)
    for (const p of this.persons) this.personById.set(p.uid, p)
    for (const i of this.items) { const l = this.itemsByTx.get(i.transactionId); if (l) l.push(i); else this.itemsByTx.set(i.transactionId, [i]) }
    for (const l of this.itemsByTx.values()) l.sort((a, b) => a.sortOrder - b.sortOrder)

    // Balances.compute
    for (const a of this.accounts) this.balances.set(a.uid, a.initialBalance)
    const add = (id: string | null, d: number) => { if (id != null && this.balances.has(id)) this.balances.set(id, this.balances.get(id)! + d) }
    for (const t of this.txs) {
      if (t.kind === 'EXPENSE') add(t.accountId, -t.amount)
      else if (t.kind === 'INCOME' || t.kind === 'ADJUSTMENT') add(t.accountId, t.amount)
      else { add(t.accountId, -t.amount); add(t.toAccountId, t.toAmount ?? t.amount) }
    }
  }

  balance = (uid: string) => this.balances.get(uid) ?? 0
  currencyOf = (t: Tx) => (t.accountId && this.accountById.get(t.accountId)?.currency) || 'CZK'

  categoryLabel(c: Category | undefined | null): string {
    if (!c) return ''
    const p = c.parentId ? this.categoryById.get(c.parentId) : undefined
    return p ? `${p.name} › ${c.name}` : c.name
  }

  /** Kategorie jako strom: rodič, pod ním jeho podkategorie. */
  categoryTree(kind: 'EXPENSE' | 'INCOME'): Category[] {
    const all = this.categories.filter((c) => c.kind === kind)
    const roots = all.filter((c) => c.parentId == null || this.categoryById.get(c.parentId)?.kind !== kind)
    return roots.flatMap((r) => [r, ...all.filter((c) => c.parentId === r.uid)])
  }

  /** Všechna ID (účty, pohyby, lidé, plány) — aliasy jsou společné. */
  allAliases(): Set<string> {
    return new Set([...this.accounts.map((a) => a.alias), ...this.txs.map((t) => t.alias), ...this.persons.map((p) => p.alias), ...this.planned.map((p) => p.alias)])
  }

  /** Všechny použité štítky, nejčastější první (Tags.all). */
  allTags(): string[] {
    const groups = new Map<string, string[]>()
    for (const s of [...this.txs.map((t) => t.tags), ...this.debts.map((d) => d.tags), ...this.planned.map((p) => p.tags)])
      for (const t of parseTags(s)) { const k = t.toLowerCase(); const g = groups.get(k); if (g) g.push(t); else groups.set(k, [t]) }
    return [...groups.entries()].sort((a, b) => b[1].length - a[1].length || a[0].localeCompare(b[0])).map((e) => e[1][0])
  }

  /** Hodnota pro @id (FinanceState.resolveRef). */
  resolveRef(alias: string, rates: Rates, defaultCurrency: string, allowFormula = true): Value | null {
    if (alias.startsWith('$')) return this.resolveGroup(alias, rates, defaultCurrency)
    const a = this.accounts.find((x) => sameAlias(x.alias, alias))
    if (a) return { amount: fromMinor(this.balance(a.uid), a.currency), currency: a.currency }
    const t = this.txs.find((x) => sameAlias(x.alias, alias))
    if (t) { const c = this.currencyOf(t); return { amount: fromMinor(t.amount, c), currency: c } }
    const p = this.planned.find((x) => sameAlias(x.alias, alias))
    if (p) {
      const c = (p.accountId && this.accountById.get(p.accountId)?.currency) || defaultCurrency
      if (!p.useFormula) return { amount: fromMinor(p.amount, c), currency: c }
      if (!allowFormula) return null
      // TODO(plány): datum nejbližšího termínu podle rozvrhu; zatím dnešek
      for (const comma of [true, false]) {
        try {
          const v = evaluateExpression(p.expression, { rates, decimalComma: comma, defaultCurrency, refs: (x) => this.resolveRef(x, rates, defaultCurrency, false) })
          if (v) return v.currency == null ? { ...v, currency: c } : v
        } catch { /* zkusit druhý oddělovač */ }
      }
      return null
    }
    const person = this.persons.find((x) => sameAlias(x.alias, alias))
    if (person) {
      let sum = Dec.ZERO
      for (const d of this.debts) if (d.personId === person.uid) {
        const v = convert(fromMinor(d.amount, d.currency), d.currency, defaultCurrency, rates)
        sum = d.direction === 'OWED_TO_ME' ? sum.add(v) : sum.sub(v)
      }
      return { amount: sum, currency: defaultCurrency }
    }
    return null
  }

  /** `$`, `$vse`, `$eur`, `$skupina`, `$prijmy`, `$vydaje` (NoteRefs.resolveGroup). */
  resolveGroup(key: string, rates: Rates, defaultCurrency: string, today: Day = todayFn()): Value | null {
    const raw = key.replace(/^\$/, '')
    const k = raw.trim() ? slug(raw) : ''
    const active = this.accounts.filter((a) => !a.archived)
    const overview = active.filter((a) => a.inOverview)
    const sum = (list: Account[], cur: string): Value => {
      let s = Dec.ZERO
      for (const a of list) s = s.add(convert(fromMinor(this.balance(a.uid), a.currency), a.currency, cur, rates))
      return { amount: s, currency: cur }
    }
    const flow = (kind: TxKind): Value => {
      const ids = new Set(overview.map((a) => a.uid))
      const from = msOfDay({ y: today.y, m: today.m, d: 1 }), to = msOfDay(plusMonths({ y: today.y, m: today.m, d: 1 }, 1))
      let s = Dec.ZERO
      for (const t of this.txs) if (t.kind === kind && t.accountId && ids.has(t.accountId) && t.timestamp >= from && t.timestamp < to) {
        const c = this.currencyOf(t)
        s = s.add(convert(fromMinor(t.amount, c), c, defaultCurrency, rates))
      }
      return { amount: s, currency: defaultCurrency }
    }
    if (k === '' || k === 'prehled') return sum(overview, defaultCurrency)
    if (k === 'vse') return sum(active, defaultCurrency)
    if (k === 'prijmy') return flow('INCOME')
    if (k === 'vydaje') return flow('EXPENSE')
    const byCur = active.filter((a) => a.currency.toLowerCase() === k)
    if (k.length === 3 && byCur.length) return sum(byCur, byCur[0].currency)
    const byGroup = active.filter((a) => (a.groupName.trim() && slug(a.groupName) === k) || (a.typeId && slug(this.typeById.get(a.typeId)?.name ?? '') === k))
    return byGroup.length ? sum(byGroup, defaultCurrency) : null
  }

  /** Návrh podobného ID pro chybovou hlášku. */
  refHint(alias: string): string | null {
    if (alias.startsWith('$')) return null
    const s = slug(alias)
    const all = [...this.allAliases()].filter(Boolean)
    const hit = all.find((a) => slug(a).startsWith(s) || s.startsWith(slug(a)))
    return hit ? `@${hit}` : null
  }

  calcContext(rates: Rates, settings: Settings): CalcContext {
    return { rates, decimalComma: settings.decimalComma, defaultCurrency: settings.defaultCurrency,
      refs: (a) => this.resolveRef(a, rates, settings.defaultCurrency), refHint: (a) => this.refHint(a) }
  }

  /** Součet účtů v měně [currency]; měny bez kurzu vrátí v missing. */
  total(list: Account[], currency: string, rates: Rates): { sum: number; missing: string[] } {
    let s = Dec.ZERO
    const missing = new Set<string>()
    for (const a of list) {
      try { s = s.add(convert(fromMinor(this.balance(a.uid), a.currency), a.currency, currency, rates)) } catch { missing.add(a.currency) }
    }
    return { sum: toMinor(s, currency), missing: [...missing] }
  }
}

function readAccount(r: Rec): Account {
  const f = r.fields
  return { uid: r.uid, alias: str(f, 'alias') ?? '', name: str(f, 'name') ?? '?', typeId: str(f, 'typeId'), currency: str(f, 'currency') ?? 'CZK',
    color: num(f, 'color') ?? 0xff607d8b, icon: str(f, 'icon'), initialBalance: num(f, 'initialBalance') ?? 0, inOverview: bool(f, 'inOverview', true),
    archived: bool(f, 'archived'), sortOrder: num(f, 'sortOrder') ?? 0, groupName: str(f, 'groupName') ?? '', note: str(f, 'note') ?? '', f }
}

function readTx(r: Rec): Tx {
  const f = r.fields
  return { uid: r.uid, alias: str(f, 'alias') ?? '', kind: (str(f, 'kind') ?? 'EXPENSE') as TxKind, accountId: str(f, 'accountId'), toAccountId: str(f, 'toAccountId'),
    amount: num(f, 'amount') ?? 0, toAmount: num(f, 'toAmount'), categoryId: str(f, 'categoryId'), timestamp: num(f, 'timestamp') ?? 0,
    title: str(f, 'title') ?? '', note: str(f, 'note') ?? '', expression: str(f, 'expression') ?? '', plannedId: str(f, 'plannedId'),
    receiptImage: str(f, 'receiptImage'), attachments: (str(f, 'attachments') ?? '').split('\n').filter((x) => x.trim()), tags: str(f, 'tags') ?? '', f }
}

// ---------- sdílená nastavení (SharedSync: záznam „shared“, hodnoty jako text) ----------

export const SETTINGS_UID = '00000000-0000-4000-8000-000000000001'
export interface Settings { defaultCurrency: string; decimalComma: boolean; budgetStartDay: number; accountGroup: string; accountSort: string; ratesPer100: boolean; raw: Record<string, string> }

export function readSettings(v: Vault): Settings {
  const raw = (v.get('shared', SETTINGS_UID)?.fields ?? {}) as Record<string, string>
  const mode = raw.decimalMode ?? 'SYSTEM'
  return {
    defaultCurrency: raw.defaultCurrency || 'CZK',
    decimalComma: mode === 'COMMA' || (mode !== 'DOT' && (0.5).toLocaleString().includes(',')),
    budgetStartDay: Number(raw.budgetStartDay ?? 1) || 1,
    accountGroup: raw.accountGroup ?? 'TYPE', accountSort: raw.accountSort ?? 'CUSTOM', ratesPer100: raw.ratesPer100 === 'true', raw,
  }
}

// ---------- období (data/Dashboard.kt Period) ----------

export type Period = 'THIS_MONTH' | 'LAST_MONTH' | 'LAST_30' | 'THIS_YEAR' | 'ALL'
export const PERIOD_LABEL: Record<Period, string> = { THIS_MONTH: 'Tento měsíc', LAST_MONTH: 'Minulý měsíc', LAST_30: 'Posledních 30 dní', THIS_YEAR: 'Tento rok', ALL: 'Celé období' }
/** [od, do) v ms */
export function periodRange(p: Period, t: Day = todayFn()): [number, number] {
  const start = (d: Day) => msOfDay(d)
  switch (p) {
    case 'THIS_MONTH': return [start({ y: t.y, m: t.m, d: 1 }), start(plusMonths({ y: t.y, m: t.m, d: 1 }, 1))]
    case 'LAST_MONTH': { const l = plusMonths({ y: t.y, m: t.m, d: 1 }, -1); return [start(l), start({ y: t.y, m: t.m, d: 1 })] }
    case 'LAST_30': return [start(dayOfMs(msOfDay(t) - 29 * 86400000)), start(dayOfMs(msOfDay(t) + 36 * 3600000))]
    case 'THIS_YEAR': return [start({ y: t.y, m: 1, d: 1 }), start({ y: t.y + 1, m: 1, d: 1 })]
    default: return [-8e15, 8e15]
  }
}
export { NO_RATES, lengthOfMonth }
