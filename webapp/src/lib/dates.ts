import { K } from './shared'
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

// ---------- české svátky (CzechHolidays ze sdíleného modulu) ----------

export const holidayName = (x: Day): string | null => K.holidayName(x.y, x.m, x.d) ?? null
export const isWorkingDay = (x: Day) => dayOfWeek(x) < 6 && !holidayName(x)
export const workingDays = (y: number, m: number) => K.workingDays(y, m)

/** Krátké stáří (ikonka synchronizace na mobilu): 5s, 3m, 2h, starší jako datum „12. 12.“. */
export function ageShort(ms: number, now = Date.now()): string {
  const s = Math.max(0, Math.floor((now - ms) / 1000))
  if (s < 60) return `${s}s`
  if (s < 3600) return `${Math.floor(s / 60)}m`
  if (s < 86400) return `${Math.floor(s / 3600)}h`
  const t = new Date(ms)
  return `${t.getDate()}. ${t.getMonth() + 1}.`
}
