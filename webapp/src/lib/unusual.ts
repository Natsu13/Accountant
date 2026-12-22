// Neobvyklé platby (Unusual ve sdíleném modulu): zdražení, stejná platba dvakrát, útrata nad průměrem.
import { app } from './state.svelte'
import { toJs } from './calc'
import { setSetting } from './records'

export interface Alert { key: string; kind: 'PRICE' | 'DUPLICATE' | 'CATEGORY'; title: string; text: string; txs: string[]; planUid: string | null; categoryUid: string | null }

export function allAlerts(): Alert[] {
  const s = app.settings
  if (!app.fin || !s || !app.ctx) return []
  return JSON.parse(app.fin.model.unusual(s.budgetStartDay || 1, toJs(app.ctx), s.defaultCurrency, s.decimalComma))
}
const saved = () => app.settings?.raw.dismissedAlerts ?? ''
export const dismissedKeys = () => new Set(saved().split(',').filter(Boolean))
export const openAlerts = () => { const d = dismissedKeys(); return allAlerts().filter((a) => !d.has(a.key)) }
/** „V pořádku“ / vrátit; synchronizuje se s telefonem. */
export const dismiss = (key: string, on: boolean) => setSetting('dismissedAlerts', app.fin!.model.unusualDismiss(saved(), key, on))
