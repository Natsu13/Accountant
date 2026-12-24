// Inflace podle ČSÚ (otevřená data, CSV): stáhne se nejvýš jednou denně, bez připojení platí poslední uložená.
const BASE = 'https://data.csu.gov.cz/api/dotaz/v1/data/vybery/'
const SETS = { yearly: 'CEN0101ET01', rolling: 'CEN0101ET05' }
export type Csu = Record<keyof typeof SETS, string>

export const savedCsu = (): Csu => ({ yearly: localStorage.getItem('csu.yearly') ?? '', rolling: localStorage.getItem('csu.rolling') ?? '' })

export async function loadCsu(): Promise<Csu> {
  if (Date.now() - Number(localStorage.getItem('csu.at') ?? 0) < 24 * 3600_000) return savedCsu()
  try {
    for (const [k, code] of Object.entries(SETS)) {
      const r = await fetch(`${BASE}${code}?format=CSV`, { credentials: 'omit', referrerPolicy: 'no-referrer' })
      const t = r.ok ? await r.text() : ''
      if (!t.includes('"Hodnota"')) throw new Error('ČSÚ neposlalo data')
      localStorage.setItem('csu.' + k, t)
    }
    localStorage.setItem('csu.at', String(Date.now()))
  } catch (e) { console.warn(e) }
  return savedCsu()
}
