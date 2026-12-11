// Datum bez času (LocalDate) jako {y,m,d}; epoch day jako v aplikaci (plánované termíny).
export interface Day { y: number; m: number; d: number }

export const dayOf = (y: number, m: number, d: number): Day => {
  const t = new Date(Date.UTC(y, m - 1, d))
  return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate() }
}
export const toEpochDay = (x: Day) => Math.floor(Date.UTC(x.y, x.m - 1, x.d) / 86400000)
export const fromEpochDay = (e: number): Day => { const t = new Date(e * 86400000); return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate() } }
export const today = (): Day => { const t = new Date(); return { y: t.getFullYear(), m: t.getMonth() + 1, d: t.getDate() } }
export const plusDays = (x: Day, n: number) => fromEpochDay(toEpochDay(x) + n)
export const plusMonths = (x: Day, n: number): Day => {
  const total = x.y * 12 + (x.m - 1) + n
  const y = Math.floor(total / 12), m = (total % 12) + 1
  return { y, m, d: Math.min(x.d, lengthOfMonth(y, m)) }
}
export const lengthOfMonth = (y: number, m: number) => new Date(Date.UTC(y, m, 0)).getUTCDate()
/** 1 = pondělí … 7 = neděle */
export const dayOfWeek = (x: Day) => ((new Date(Date.UTC(x.y, x.m - 1, x.d)).getUTCDay() + 6) % 7) + 1
export const sameDay = (a: Day, b: Day) => a.y === b.y && a.m === b.m && a.d === b.d
export const cmpDay = (a: Day, b: Day) => toEpochDay(a) - toEpochDay(b)

/** ms (místní čas) → den */
export const dayOfMs = (ms: number): Day => { const t = new Date(ms); return { y: t.getFullYear(), m: t.getMonth() + 1, d: t.getDate() } }
/** začátek dne v ms (místní čas) */
export const msOfDay = (x: Day) => new Date(x.y, x.m - 1, x.d).getTime()

export const formatDay = (x: Day) => `${x.d}. ${x.m}. ${x.y}`
export const formatDate = (ms: number) => formatDay(dayOfMs(ms))
export const formatDateTime = (ms: number) => { const t = new Date(ms); return `${formatDate(ms)} ${t.getHours()}:${String(t.getMinutes()).padStart(2, '0')}` }
const WEEKDAYS = ['pondělí', 'úterý', 'středa', 'čtvrtek', 'pátek', 'sobota', 'neděle']
const MONTHS_GEN = ['ledna', 'února', 'března', 'dubna', 'května', 'června', 'července', 'srpna', 'září', 'října', 'listopadu', 'prosince']
export const MONTHS = ['leden', 'únor', 'březen', 'duben', 'květen', 'červen', 'červenec', 'srpen', 'září', 'říjen', 'listopad', 'prosinec']
/** „Pondělí 7. prosince 2026“ (jako formatDay v aplikaci) */
export const formatLongDay = (x: Day) => { const w = WEEKDAYS[dayOfWeek(x) - 1]; return `${w[0].toUpperCase()}${w.slice(1)} ${x.d}. ${MONTHS_GEN[x.m - 1]} ${x.y}` }

/** „11. 12. 2026“ / „11.12.2026“ / „2026-12-11“ → den */
export function parseDay(text: string): Day | null {
  const t = text.trim()
  let m = /^(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4})$/.exec(t)
  if (m) return valid(+m[3], +m[2], +m[1])
  m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(t)
  if (m) return valid(+m[1], +m[2], +m[3])
  return null
}
const valid = (y: number, m: number, d: number) => (m >= 1 && m <= 12 && d >= 1 && d <= lengthOfMonth(y, m) ? { y, m, d } : null)
export const isoDay = (x: Day) => `${x.y}-${String(x.m).padStart(2, '0')}-${String(x.d).padStart(2, '0')}`

// ---------- české svátky (data/Schedule.kt CzechHolidays) ----------

const FIXED: Record<string, string> = {
  '1-1': 'Den obnovy samostatného českého státu, Nový rok', '5-1': 'Svátek práce', '5-8': 'Den vítězství',
  '7-5': 'Den slovanských věrozvěstů Cyrila a Metoděje', '7-6': 'Den upálení mistra Jana Husa', '9-28': 'Den české státnosti',
  '10-28': 'Den vzniku samostatného československého státu', '11-17': 'Den boje za svobodu a demokracii',
  '12-24': 'Štědrý den', '12-25': '1. svátek vánoční', '12-26': '2. svátek vánoční',
}
export function easterSunday(year: number): Day {
  const a = year % 19, b = Math.floor(year / 100), c = year % 100, d = Math.floor(b / 4), e = b % 4
  const f = Math.floor((b + 8) / 25), g = Math.floor((b - f + 1) / 3), h = (19 * a + b - d - g + 15) % 30
  const i = Math.floor(c / 4), k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7, m = Math.floor((a + 11 * h + 22 * l) / 451)
  const month = Math.floor((h + l - 7 * m + 114) / 31), day = ((h + l - 7 * m + 114) % 31) + 1
  return { y: year, m: month, d: day }
}
export function holidayName(x: Day): string | null {
  const f = FIXED[`${x.m}-${x.d}`]
  if (f) return f
  const e = easterSunday(x.y)
  if (sameDay(x, plusDays(e, 1))) return 'Velikonoční pondělí'
  if (x.y >= 2016 && sameDay(x, plusDays(e, -2))) return 'Velký pátek'
  return null
}
export const isWorkingDay = (x: Day) => dayOfWeek(x) < 6 && !holidayName(x)
export function workingDays(y: number, m: number) {
  let n = 0
  for (let d = 1; d <= lengthOfMonth(y, m); d++) if (isWorkingDay({ y, m, d })) n++
  return n
}
