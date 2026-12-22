// Plánované pohyby jako v aplikaci (FinanceRepository: savePlanned, deletePlanned, setException, confirmOccurrence).
import { app } from './state.svelte'
import { toJs } from './calc'
import type { JsOcc } from './shared'
import { del, fieldsOf, put, suggestAlias, type Fields } from './records'
import { isoDay, fromEpochDay } from './dates'
import { addShareDebts, afterTxSaved } from './repay'

export type Occ = JsOcc
export const RECURRENCE: Record<string, [string, string]> = {
  NONE: ['Jednorázově', ''], DAILY: ['Denně', 'dní'], WEEKLY: ['Týdně', 'týdnů'], MONTHLY: ['Měsíčně', 'měsíců'], YEARLY: ['Ročně', 'let'],
}
export const END_TYPE: Record<string, string> = { NEVER: 'Bez konce', DATE: 'Do data', COUNT: 'Počet opakování' }

/** Výskyty ve dnech [from, to] (epoch day). */
export function occurrences(from: number, to: number, planUid: string | null = null): Occ[] {
  return [...app.fin!.model.occurrences(from, to, toJs(app.ctx!), planUid)]
}

export const subItemsOf = (planUid: string) =>
  app.vault!.all('planned_sub_items').filter((r) => r.fields.plannedId === planUid)
    .sort((a, b) => Number(a.fields.sortOrder ?? 0) - Number(b.fields.sortOrder ?? 0))

const exceptionOf = (planUid: string, original: number) =>
  app.vault!.all('planned_exceptions').find((r) => r.fields.plannedId === planUid && Number(r.fields.occurrenceDate) === original)

/** Výjimka termínu; bez zrušení, posunu i částky se smaže. */
export function setException(o: Occ, patch: { skip?: boolean; movedTo?: number | null; amount?: number | null }) {
  const ex = exceptionOf(o.planUid, o.original)
  const f: Fields = { plannedId: o.planUid, occurrenceDate: o.original, skip: 0, movedTo: null, amount: null, ...(ex?.fields ?? {}) }
  if (patch.skip !== undefined) f.skip = patch.skip ? 1 : 0
  if (patch.movedTo !== undefined) f.movedTo = patch.movedTo
  if (patch.amount !== undefined) f.amount = patch.amount
  if (!Number(f.skip) && f.movedTo == null && f.amount == null) { if (ex) del('planned_exceptions', ex.uid) }
  else put('planned_exceptions', ex?.uid, f)
}

/** Původní částka z výrazu „50 USD“ (ForeignPay.ofExpression); null = je v měně účtu. */
export function foreignOf(expression: string, currency: string): { amount: number; currency: string } | null {
  const r = app.fin!.model.foreignOf(expression, currency, toJs(app.ctx!))
  return r ? { amount: Number(r[0]), currency: r[1] } : null
}

/** Zapíše skutečný pohyb k termínu (u výdaje i s rozpisem plánu). */
export function confirmOccurrence(o: Pick<Occ, 'planUid' | 'original'>, amount: number, timestamp: number, expression: string, extraNote = '', externalId: string | null = null,
  foreign: { amount: number; currency: string } | null = null, estimate = false) {
  const p = app.vault!.get('planned', o.planUid)!.fields
  // plán v cizí měně: i když je částka zadaná podle banky, zůstane u pohybu původní částka
  const cur = app.fin!.accountById.get(String(p.accountId))?.currency ?? 'CZK'
  const f = p.kind === 'TRANSFER' ? null : foreign ?? (Number(p.useFormula ?? 0) ? null : foreignOf(String(p.expression ?? ''), cur))
  const transfer = p.kind === 'TRANSFER' && p.toAccountId != null
  const id = put('transactions', null, {
    alias: suggestAlias(`${p.alias}_${isoDay(fromEpochDay(o.original)).replace(/-/g, '')}`), kind: p.kind, accountId: p.accountId,
    toAccountId: transfer ? p.toAccountId : null, amount, toAmount: null, categoryId: transfer ? null : p.categoryId ?? null, timestamp,
    title: p.title, note: [p.note, extraNote].filter((x) => x && String(x).trim()).join(' · '), expression,
    plannedId: o.planUid, occurrenceDate: o.original, receiptImage: null, attachments: '', tags: p.tags ?? '', externalId,
    foreignAmount: f?.amount ?? null, foreignCurrency: f?.currency ?? null, foreignEstimate: f && estimate ? 1 : 0,
    // příjem od osoby (plán s plátcem) = splátka jejího dluhu
    personId: p.kind === 'INCOME' && p.payer ? app.vault!.all('persons').find((r) => r.fields.alias === p.payer)?.uid ?? null : null,
  })
  if (p.kind === 'EXPENSE') subItemsOf(o.planUid).forEach((s, i) => put('transaction_items', null, {
    transactionId: id, name: s.fields.name, amount: s.fields.amount, expression: s.fields.expression ?? '', categoryId: null,
    sortOrder: i, receiptBox: null, quantity: null, unit: null,
  }))
  afterTxSaved(id)
  addShareDebts(o.planUid, o.original, amount, timestamp)
  return id
}

/** Uloží plán a rozpis; u změny ceny zapíše historii (platí od [priceFrom]). */
export function savePlanned(uid: string | null, fields: Fields, subs: Fields[], priceFrom: number): string {
  const old = uid ? fieldsOf('planned', uid) : null
  const id = put('planned', uid, { ...(old ?? {}), ...fields })
  if (old) {
    const nf = { ...old, ...fields }
    const of = Boolean(Number(old.useFormula)), nfF = Boolean(Number(nf.useFormula))
    const foreign = (e: unknown) => !nfF && /[\p{L}€$¥£@]/u.test(String(e ?? ''))
    const ch = (o: Fields) => put('planned_price_changes', null, { plannedId: id, effectiveFrom: priceFrom, changedAt: Date.now(), ...o })
    if (!of && !nfF && Number(old.amount) !== Number(nf.amount) &&
      (!(foreign(old.expression) || foreign(nf.expression)) || String(old.expression ?? '').trim() !== String(nf.expression ?? '').trim()))
      ch({ oldAmount: old.amount, newAmount: nf.amount, oldExpression: old.expression ?? '', newExpression: nf.expression ?? '' })
    else if (of !== nfF || (nfF && old.expression !== nf.expression))
      ch({ oldAmount: of ? null : old.amount, newAmount: nfF ? null : nf.amount, oldExpression: of ? old.expression : '', newExpression: nfF ? nf.expression : '' })
  }
  for (const r of uid ? subItemsOf(uid) : []) del('planned_sub_items', r.uid)
  subs.forEach((s, i) => put('planned_sub_items', null, { ...s, plannedId: id, sortOrder: i }))
  return id
}

export function pausePlanned(uid: string, from: number | null, until: number | null) {
  put('planned', uid, { ...fieldsOf('planned', uid), pausedFrom: from, pausedUntil: from == null ? null : until })
}

/** Smaže plán: navázané plány se osamostatní, potvrzené pohyby zůstanou jako běžné. */
export function deletePlanned(uid: string) {
  const v = app.vault!, m = app.fin!.model
  for (const r of v.all('planned')) if (r.fields.followsPlanId === uid) put('planned', r.uid, { ...r.fields, ...JSON.parse(m.planDetach(r.uid, uid)) })
  for (const r of v.all('transactions')) if (r.fields.plannedId === uid) put('transactions', r.uid, { ...r.fields, plannedId: null, occurrenceDate: null })
  for (const t of ['planned_sub_items', 'planned_exceptions', 'planned_price_changes']) for (const r of v.all(t)) if (r.fields.plannedId === uid) del(t, r.uid)
  del('planned', uid)
}
