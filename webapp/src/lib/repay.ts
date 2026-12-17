// Dluhy vznikající samy jako v aplikaci (FinanceRepository): podíly lidí na plánu, příjem od osoby jako splátka,
// rozpočítaná účtenka a párování splátek s dluhy. Značky v debt_items.source: plan:<alias>:<den>, tx:<alias>, items:<alias>.
import { app } from './state.svelte'
import { put, type Fields } from './records'
import { deleteDebtItem, saveDebtItem, setPaid, subItemsOf } from './debts'
import { fromEpochDay } from './dates'

const v = () => app.vault!
const n = (x: unknown) => Number(x ?? 0)
const yes = (x: unknown) => x === true || x === 1 || x === '1' || x === 'true'
const debts = () => v().all('debt_items')
const bySource = (src: string) => debts().filter((r) => r.fields.source === src)
const curOf = (accountUid: unknown) => (accountUid ? (v().get('accounts', String(accountUid))?.fields.currency as string) : null) || 'CZK'

export const txSource = (alias: string) => `tx:${alias}`
export const itemsSource = (alias: string) => `items:${alias}`
export const planSource = (alias: string, occ: number) => `plan:${alias}:${occ}`

// ---------- podíly na plánu (PlanShares) ----------

export interface PlanShare { alias: string; amount: number | null; percent: number | null }

export function parseShares(text: string): PlanShare[] {
  return (text ?? '').split('\n').flatMap((line): PlanShare[] => {
    const [alias, rest] = line.trim().split(/\s+(.*)/s)
    const val = (rest ?? '').trim()
    if (!alias || !val) return []
    if (val.endsWith('%')) { const p = Number(val.slice(0, -1).trim().replace(',', '.')); return isNaN(p) ? [] : [{ alias, amount: null, percent: p }] }
    return /^-?\d+$/.test(val) ? [{ alias, amount: Number(val), percent: null }] : []
  })
}
export const formatShares = (l: PlanShare[]) => l.map((s) => `${s.alias} ${s.amount != null ? s.amount : `${s.percent}%`}`).join('\n')
export const shareOf = (s: PlanShare, paid: number) => s.amount ?? Math.round(((s.percent ?? 0) * paid) / 100)

const personByAlias = (alias: string) => v().all('persons').find((r) => r.fields.alias === alias)

/** Za zaplacený termín plánu s podíly vznikne každému dluh „dluží mně“ (jen jednou na termín). */
export function addShareDebts(planUid: string, occ: number, paid: number, timestamp: number): number {
  const p = v().get('planned', planUid)?.fields
  if (!p || p.kind !== 'EXPENSE') return 0
  const shares = parseShares(String(p.shares ?? ''))
  if (!shares.length) return 0
  const source = planSource(String(p.alias), occ)
  const d = fromEpochDay(occ)
  let count = 0
  const touched = new Set<string>()
  for (const sh of shares) {
    const person = personByAlias(sh.alias)
    if (!person) continue
    touched.add(person.uid)
    const amount = Math.min(shareOf(sh, paid), paid)
    if (amount <= 0 || bySource(source).some((r) => r.fields.personId === person.uid)) continue
    saveDebtItem(null, { personId: person.uid, direction: 'OWED_TO_ME', title: `${p.title} · ${d.d}. ${d.m}. ${d.y}`, amount, currency: curOf(p.accountId),
      timestamp, note: '', expression: '', paid: 0, relatedItemId: null, receiptImage: null, dueDate: null, tags: p.tags ?? '', importId: null, source }, [])
    count++
  }
  if (count) touched.forEach(pairRepayments)
  return count
}

/** Zrušené potvrzení termínu: nezaplacené dluhy z podílů se smažou. */
export function deleteShareDebts(planUid: string, occ: number) {
  const p = v().get('planned', planUid)?.fields
  if (!p) return
  const related = new Set(debts().map((r) => r.fields.relatedItemId).filter(Boolean))
  for (const r of bySource(planSource(String(p.alias), occ))) if (!yes(r.fields.paid) && !related.has(r.uid)) deleteDebtItem(r.uid)
}

// ---------- příjem od osoby ----------

/** Spáruje splátky z příjmů s nezaplacenými dluhy osoby stejné částky (i dopředu poslané); dluh označí zaplacený. */
export function pairRepayments(personUid: string) {
  const all = debts()
  const repaid = new Set(all.map((r) => r.fields.relatedItemId).filter(Boolean))
  const mine = all.filter((r) => r.fields.personId === personUid && r.fields.direction !== 'I_OWE')
  const byCur = new Map<string, typeof mine>()
  for (const r of mine) { const c = String(r.fields.currency ?? 'CZK'); byCur.set(c, [...(byCur.get(c) ?? []), r]) }
  for (const list of byCur.values()) {
    const ts = (r: (typeof list)[number]) => n(r.fields.timestamp)
    const reps = list.filter((r) => n(r.fields.amount) < 0 && !r.fields.relatedItemId && String(r.fields.source ?? '').startsWith('tx:')).sort((a, b) => ts(a) - ts(b))
    const open = list.filter((r) => n(r.fields.amount) > 0 && !yes(r.fields.paid) && !repaid.has(r.uid)).sort((a, b) => ts(a) - ts(b))
    for (const r of reps) {
      const i = open.findIndex((d) => n(d.fields.amount) === -n(r.fields.amount))
      if (i < 0) continue
      const [d] = open.splice(i, 1)
      put('debt_items', r.uid, { ...r.fields, relatedItemId: d.uid })
      setPaid(d.uid, true)
    }
  }
}

/** Příjem s osobou = splátka jejího dluhu (položka „Splátka – …“ se značkou pohybu); bez osoby se smaže. */
export function syncRepayment(txUid: string, oldAlias: string | null = null) {
  const t = v().get('transactions', txUid)?.fields
  if (!t) return
  const source = txSource(String(t.alias))
  const existing = [...bySource(source), ...(oldAlias && oldAlias !== t.alias ? bySource(txSource(oldAlias)) : [])]
  const person = t.kind === 'INCOME' && n(t.amount) > 0 && t.personId ? v().get('persons', String(t.personId)) : undefined
  if (!person) { existing.forEach((r) => deleteDebtItem(r.uid)); return }
  const keep = existing.find((r) => r.fields.personId === person.uid)
  existing.filter((r) => r !== keep).forEach((r) => deleteDebtItem(r.uid))
  const k = keep?.fields
  const item: Fields = { personId: person.uid, direction: 'OWED_TO_ME', title: `Splátka – ${t.title}`, amount: -n(t.amount), currency: curOf(t.accountId),
    timestamp: t.timestamp, tags: k?.tags ?? '', relatedItemId: k && n(k.amount) === -n(t.amount) ? k.relatedItemId ?? null : null, paid: k?.paid ?? 0, source }
  if (!k || (['title', 'amount', 'currency', 'timestamp', 'relatedItemId'] as const).some((f) => String(k[f] ?? '') !== String(item[f] ?? '')))
    saveDebtItem(keep?.uid ?? null, keep ? item : { ...item, note: '', expression: '', receiptImage: null, dueDate: null, importId: null }, [])
  pairRepayments(person.uid)
}

/** Komu patřil poslední příjem se stejným názvem (pro příjem z banky). */
export const guessPayer = (title: string, accountUid: string | null) => (accountUid ? app.fin!.model.guessPayer(title, accountUid) ?? null : null)

// ---------- rozpočítaná účtenka ----------

/** Za položky přiřazené osobě jí vznikne jeden dluh s rozpisem; po úpravě se přepočítá, bez položek nezaplacený zmizí. */
export function syncItemDebts(txUid: string, oldAlias: string | null = null) {
  const t = v().get('transactions', txUid)?.fields
  if (!t) return
  const source = itemsSource(String(t.alias))
  const existing = [...bySource(source), ...(oldAlias && oldAlias !== t.alias ? bySource(itemsSource(oldAlias)) : [])]
  const shares = new Map<string, [string, number][]>()
  if (t.kind === 'EXPENSE') {
    const items = v().all('transaction_items').filter((r) => r.fields.transactionId === txUid).sort((a, b) => n(a.fields.sortOrder) - n(b.fields.sortOrder))
    for (const i of items) {
      const pid = i.fields.personId as string | null
      if (!pid || !v().get('persons', pid)) continue
      const amt = Math.min(i.fields.personAmount != null ? n(i.fields.personAmount) : n(i.fields.amount), n(i.fields.amount))
      if (amt > 0) shares.set(pid, [...(shares.get(pid) ?? []), [String(i.fields.name ?? ''), amt]])
    }
  }
  if (!existing.length && !shares.size) return
  const related = new Set(debts().map((r) => r.fields.relatedItemId).filter(Boolean))
  existing.filter((r) => !shares.has(String(r.fields.personId)) && !yes(r.fields.paid) && !related.has(r.uid)).forEach((r) => deleteDebtItem(r.uid))
  for (const [pid, rows] of shares) {
    const keep = existing.find((r) => r.fields.personId === pid)
    const k = keep?.fields
    const item: Fields = { personId: pid, direction: 'OWED_TO_ME', title: t.title, amount: rows.reduce((a, r) => a + r[1], 0), currency: curOf(t.accountId),
      timestamp: t.timestamp, tags: k?.tags ?? t.tags ?? '', paid: k?.paid ?? 0, source }
    const oldSubs = keep ? subItemsOf(keep.uid).map((s) => `${s.fields.name}|${s.fields.amount}`).join('\n') : null
    const changed = !k || (['title', 'amount', 'currency', 'timestamp'] as const).some((f) => String(k[f] ?? '') !== String(item[f] ?? ''))
      || oldSubs !== rows.map(([nm, a]) => `${nm}|${a}`).join('\n')
    if (changed) saveDebtItem(keep?.uid ?? null, keep ? item : { ...item, note: '', expression: '', relatedItemId: null, receiptImage: null, dueDate: null, importId: null },
      rows.map(([name, amount]) => ({ name, amount, expression: '', receiptBox: null })))
    pairRepayments(pid)
  }
}

/** Smazaný pohyb: jeho splátka a nezaplacené dluhy z účtenky zmizí. */
export function deleteTxDebts(alias: string) {
  for (const r of [...bySource(txSource(alias)), ...bySource(itemsSource(alias))])
    if (!yes(r.fields.paid) || n(r.fields.amount) < 0) deleteDebtItem(r.uid)
}

/** Po uložení pohybu (editor, potvrzení termínu, import). */
export function afterTxSaved(txUid: string, oldAlias: string | null = null) {
  syncRepayment(txUid, oldAlias)
  syncItemDebts(txUid, oldAlias)
}
