// Kurzy ČNB přes server (/v1/rates/cnb), uložené v localStorage. Formát a výpočet jako RateTable.parseCnb.
import { Dec } from './decimal'
import type { Rates } from './calc'
import type { Api } from './api'

export interface RateTable { date: string; rates: Record<string, string> }

export function parseCnb(text: string): RateTable {
  const lines = text.split('\n').map((l) => l.trim()).filter(Boolean)
  if (lines.length < 3) throw new Error('Neplatný kurzovní lístek')
  const [d, m, y] = lines[0].split(' ')[0].split('.')
  const rates: Record<string, string> = {}
  for (const line of lines.slice(2)) {
    const p = line.split('|')
    if (p.length !== 5) continue
    const amount = Number(p[2].trim()), rate = p[4].trim().replace(',', '.')
    if (!(amount > 0) || !/^\d+(\.\d+)?$/.test(rate)) continue
    rates[p[3].trim()] = Dec.parse(rate).div(Dec.of(amount)).toPlain()
  }
  if (!Object.keys(rates).length) throw new Error('Kurzovní lístek je prázdný')
  return { date: `${y}-${m}-${d}`, rates }
}

const KEY = 'cnbRates'
export function loadRates(): RateTable | null {
  try { return JSON.parse(localStorage.getItem(KEY) ?? 'null') } catch { return null }
}

export async function fetchRates(api: Api): Promise<RateTable> {
  const t = parseCnb(await api.getText('/v1/rates/cnb'))
  localStorage.setItem(KEY, JSON.stringify(t))
  return t
}

export function rateProvider(t: RateTable | null): Rates {
  const cache = new Map<string, Dec>()
  return (code) => {
    if (code === 'CZK') return Dec.ONE
    const s = t?.rates[code]
    if (!s) return null
    let d = cache.get(code)
    if (!d) { d = Dec.parse(s); cache.set(code, d) }
    return d
  }
}
