// „Kolik můžu dnes utratit“ (DailyLimit ve sdíleném modulu) podle nastavení – pro obrazovku i dlaždici.
import { app } from './state.svelte'
import { toJs } from './calc'
import { scopeAccounts } from '../components/ScopePicker.svelte'

export interface Daily {
  title: string; main: string; bad: boolean; until: string; hint: string; rows: [string, string][]; notes: string[]
  upcoming: { plan: string; title: string; day: number; amount: string }[]
}
export function daily(): Daily {
  const fin = app.fin!, s = app.settings!, scope = s.raw.dailyAccounts || 'overview'
  return JSON.parse(fin.model.dailyLimit(scopeAccounts(fin, scope).map((a) => a.uid), !scope.startsWith('uids:'), toJs(app.ctx!), s.defaultCurrency,
    Number(s.raw.dailyReserve ?? 0) || 0, s.decimalComma))
}
