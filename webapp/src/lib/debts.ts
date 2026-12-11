// Zápis dluhů jako aplikace (FinanceRepository.saveDebtItem / deleteDebtItem / deletePerson) včetně historie.
import { app } from './state.svelte'
import { del, fieldsOf, put, type Fields } from './records'

export type Direction = 'OWED_TO_ME' | 'I_OWE'
export const DIRECTION_LABEL: Record<Direction, string> = { OWED_TO_ME: 'Dluží mně', I_OWE: 'Dlužím já' }

export const subItemsOf = (itemUid: string) =>
  app.vault!.all('debt_sub_items').filter((r) => r.fields.debtItemId === itemUid)
    .sort((a, b) => Number(a.fields.sortOrder ?? 0) - Number(b.fields.sortOrder ?? 0))

const j = (x: unknown) => JSON.stringify(x)

function history(f: Fields, itemUid: string, action: string, details: string) {
  put('debt_history', null, { personId: f.personId, itemId: itemUid, direction: f.direction, action, itemTitle: f.title, details, timestamp: Date.now() })
}

/** Uloží položku a její rozpis; do historie „Přidáno“ / „Změněno“ (+ zaplaceno). Vrátí uid. */
export function saveDebtItem(uid: string | null, item: Fields, subs: Fields[]): string {
  const m = app.fin!.model, comma = app.settings!.decimalComma
  const old = uid ? fieldsOf('debt_items', uid) : null
  const oldSubs = uid ? subItemsOf(uid).map((r) => r.fields) : []
  const id = put('debt_items', uid, { ...(old ?? {}), ...item })
  for (const r of uid ? subItemsOf(uid) : []) del('debt_sub_items', r.uid)
  const newSubs = subs.map((s, i) => ({ ...s, debtItemId: id, sortOrder: i }))
  for (const s of newSubs) put('debt_sub_items', null, s)
  const fields = { ...(old ?? {}), ...item }
  if (!old) history(fields, id, 'CREATED', m.debtDescribe(id, j(fields), j(newSubs), comma))
  else {
    const changes = m.debtChanges(id, j(old), j(oldSubs), j(fields), j(newSubs), comma)
    if (changes) history(fields, id, 'UPDATED', changes)
    if (Boolean(Number(old.paid ?? 0)) !== Boolean(Number(fields.paid ?? 0))) history(fields, id, fields.paid ? 'PAID' : 'UNPAID', m.debtPaidText(id, j(fields), comma))
  }
  return id
}

export function setPaid(uid: string, paid: boolean) {
  const f = { ...fieldsOf('debt_items', uid), paid: paid ? 1 : 0 }
  put('debt_items', uid, f)
  history(f, uid, paid ? 'PAID' : 'UNPAID', app.fin!.model.debtPaidText(uid, j(f), app.settings!.decimalComma))
}

/** Smaže položku: splátky se od ní odpojí, rozpis zmizí, do historie „Smazáno“. */
export function deleteDebtItem(uid: string) {
  const f = fieldsOf('debt_items', uid)
  const subs = subItemsOf(uid)
  const details = app.fin!.model.debtDescribe(uid, j(f), j(subs.map((r) => r.fields)), app.settings!.decimalComma)
  for (const r of app.vault!.all('debt_items')) if (r.fields.relatedItemId === uid) put('debt_items', r.uid, { ...r.fields, relatedItemId: null })
  for (const r of subs) del('debt_sub_items', r.uid)
  del('debt_items', uid)
  history(f, uid, 'DELETED', details)
}

/** Smaže osobu i se vším, co k ní patří (v aplikaci cizí klíče s CASCADE). */
export function deletePerson(uid: string) {
  const v = app.vault!
  const items = v.all('debt_items').filter((r) => r.fields.personId === uid)
  const ids = new Set(items.map((r) => r.uid))
  for (const r of v.all('debt_sub_items')) if (ids.has(r.fields.debtItemId as string)) del('debt_sub_items', r.uid)
  for (const r of items) del('debt_items', r.uid)
  for (const t of ['debt_history', 'debt_imports']) for (const r of v.all(t)) if (r.fields.personId === uid) del(t, r.uid)
  del('persons', uid)
}
