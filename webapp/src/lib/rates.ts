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

/** Kurz v daný den (Kč za 1 jednotku); [day] = epoch day. */
export interface RatePoint { day: number; rate: number }

/** Roční soubor ČNB (CnbYear.parse): „Datum|1 AUD|…|100 JPY“, hlavička se může během roku opakovat. */
export function parseCnbYear(text: string): Record<string, RatePoint[]> {
  const out: Record<string, RatePoint[]> = {}
  let cols: [string, number][] = []
  for (const raw of text.split('\n')) {
    const line = raw.trim()
    if (!line) continue
    const parts = line.split('|')
    if (parts[0] === 'Datum') {
      cols = parts.slice(1).map((h) => { const [a, c] = h.trim().split(' '); return [c ?? '', Number(a) || 1] })
      continue
    }
    const m = /^(\d{2})\.(\d{2})\.(\d{4})$/.exec(parts[0])
    if (!m) continue
    const day = Math.floor(Date.UTC(+m[3], +m[2] - 1, +m[1]) / 86400000)
    parts.slice(1).forEach((v, i) => {
      const col = cols[i]
      const rate = Number(v.trim().replace(',', '.'))
      if (col && col[0] && Number.isFinite(rate) && col[1] > 0) (out[col[0]] ??= []).push({ day, rate: rate / col[1] })
    })
  }
  return out
}

const yearKey = (y: number) => `cnbYear.${y}`
/** Historie roku: uplynulé roky z localStorage natrvalo, letošní nejvýš 6 h stará; při výpadku i starší kopie. */
async function yearHistory(api: Api, year: number): Promise<Record<string, RatePoint[]>> {
  const now = new Date().getFullYear()
  let cached: { t: number; text: string } | null = null
  try { cached = JSON.parse(localStorage.getItem(yearKey(year)) ?? 'null') } catch { /* poškozené */ }
  if (cached && (year < now || Date.now() - cached.t < 6 * 3600_000)) return parseCnbYear(cached.text)
  try {
    const text = await api.getText(`/v1/rates/cnb/${year}`)
    try { localStorage.setItem(yearKey(year), JSON.stringify({ t: Date.now(), text })) } catch { /* plné úložiště */ }
    return parseCnbYear(text)
  } catch (e) {
    if (cached) return parseCnbYear(cached.text)
    throw e
  }
}

/** Kurzy měny [code] od dne [from] (epoch day) do dneška, podle data. */
export async function rateHistory(api: Api, code: string, from: number): Promise<RatePoint[]> {
  const y0 = new Date(from * 86400000).getUTCFullYear(), y1 = new Date().getFullYear()
  const out: RatePoint[] = []
  for (let y = y0; y <= y1; y++) out.push(...((await yearHistory(api, y))[code] ?? []).filter((p) => p.day >= from))
  return out.sort((a, b) => a.day - b.day)
}

/** Kurzy ČNB platné v zadané dny (poslední lístek nejpozději ten den); rok, který nejde načíst, je bez kurzů. */
export async function ratesOnDays(api: Api, days: number[]): Promise<(day: number, code: string) => string | null> {
  const yearOf = (d: number) => new Date(d * 86400000).getUTCFullYear()
  // první dny ledna platí ještě lístek z konce prosince
  const years = [...new Set(days.flatMap((d) => [yearOf(d), yearOf(d - 7)]))]
  const all = new Map(await Promise.all(years.map(async (y) =>
    [y, await yearHistory(api, y).catch(() => ({} as Record<string, RatePoint[]>))] as const)))
  return (day, code) => {
    for (const y of new Set([yearOf(day), yearOf(day - 7)])) {
      let best: RatePoint | null = null
      for (const p of all.get(y)?.[code] ?? []) if (p.day <= day && p.day > day - 14 && (!best || p.day > best.day)) best = p
      if (best) return best.rate.toFixed(10)
    }
    return null
  }
}
