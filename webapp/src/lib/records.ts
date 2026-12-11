// Zápis entit jako záznamů (pole = sloupce tabulky; Boolean 1/0, seznamy a mapy jako JSON text, odkazy uid).
import { app } from './state.svelte'
import { SETTINGS_UID, uniqueAlias, slug } from './finance'
import { newUid } from './ui'

export type Fields = Record<string, unknown>
export const b = (v: boolean) => (v ? 1 : 0)

export function put(table: string, uid: string | null | undefined, fields: Fields): string {
  const id = uid ?? newUid()
  app.vault!.put(table, id, fields)
  return id
}
export const del = (table: string, uid: string) => app.vault!.delete(table, uid)

/** Pole existujícího záznamu (aby se zachovaly sloupce, které web nezná). */
export const fieldsOf = (table: string, uid: string | null | undefined): Fields => (uid ? { ...(app.vault!.get(table, uid)?.fields ?? {}) } : {})

/** Navrhne volné ID (repo.suggestAlias). */
export const suggestAlias = (base: string) => uniqueAlias(slug(base) || 'x', app.fin!.allAliases())

/** Uloží sdílené nastavení (záznam „shared“, hodnoty jako text). */
export function setSetting(key: string, value: string) {
  const v = app.vault!
  v.put('shared', SETTINGS_UID, { ...(v.get('shared', SETTINGS_UID)?.fields ?? {}), [key]: value })
}

/** Záporná / kladná částka jako ARGB Int (barvy z aplikace jsou znaménkové 32bit). */
export const argb = (c: number) => c | 0
