// Slučování po polích — stejná pravidla jako shared/.../sync/Merge.kt.
export type Fields = Record<string, unknown>

/** Nákupní seznam v kolekci „shared“ (SharedSync.SHOPPING_UID): co věc, to pole. Dva seznamy vzniklé zvlášť se spojí. */
export const SHOPPING_UID = '00000000-0000-4000-8000-000000000004'

const same = (a: unknown, b: unknown) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null)

export function mergeFields(base: Fields | null, local: Fields, localTime: number, remote: Fields, remoteTime: number) {
  const remoteWins = remoteTime > localTime
  const keys = new Set([...Object.keys(base ?? {}), ...Object.keys(local), ...Object.keys(remote)])
  if (base == null) {
    return { fields: remoteWins ? remote : local, conflicts: [...keys].filter((k) => !same(local[k], remote[k])) }
  }
  const out: Fields = {}
  const conflicts: string[] = []
  for (const k of keys) {
    const b = base[k] ?? null, l = local[k] ?? null, r = remote[k] ?? null
    if (same(l, r)) out[k] = l
    else if (same(l, b)) out[k] = r
    else if (same(r, b)) out[k] = l
    else { conflicts.push(k); out[k] = remoteWins ? r : l }
  }
  return { fields: out, conflicts }
}

export const deleteWins = (deleteTime: number, editTime: number) => deleteTime >= editTime

/** Co se maže spolu s rodičem: rodič → [tabulka, sloupec s odkazem] (SyncSchema.CHILDREN). Zachovaný rodič si je musí nechat. */
export const CHILDREN: Record<string, [string, string][]> = {
  accounts: [['transactions', 'accountId'], ['transactions', 'toAccountId'], ['goals', 'accountId']],
  transactions: [['transaction_items', 'transactionId']],
  persons: [['debt_imports', 'personId'], ['debt_items', 'personId'], ['debt_history', 'personId']],
  debt_items: [['debt_sub_items', 'debtItemId']],
  planned: [['planned_sub_items', 'plannedId'], ['planned_exceptions', 'plannedId'], ['planned_price_changes', 'plannedId']],
  invoices: [['invoice_items', 'invoiceId']],
  loans: [['loan_events', 'loanId']],
  meters: [['meter_readings', 'meterId']],
}
/** Smazané „spolu s rodičem“ = nejvýš tolik ms od něj. */
export const DELETED_TOGETHER_MS = 2000
const PARENTS = Object.keys(CHILDREN)
/** Pořadí zpracování změn: rodiče před podřízenými. */
export const parentsFirst = <T extends { collection: string }>(list: T[]): T[] => {
  const order = (c: string) => { const i = PARENTS.indexOf(c); return i < 0 ? PARENTS.length : i }
  return [...list].sort((a, b) => order(a.collection) - order(b.collection))
}
