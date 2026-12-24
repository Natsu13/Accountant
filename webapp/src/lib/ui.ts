// Drobnosti pro obrazovky.
export const css = (argb: number | null | undefined) => `#${((argb ?? 0xff9e9e9e) & 0xffffff).toString(16).padStart(6, '0')}`
export const plural = (n: number, one: string, few: string, many: string) => (n === 1 ? one : n >= 2 && n <= 4 ? few : many)

/** Hledání bez diakritiky; všechna slova musí být v některém z textů (ui/Filters.kt matchesQuery). */
export const searchKey = (s: string) => s.normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase()
export function matchesQuery(q: string, ...texts: (string | null | undefined)[]): boolean {
  const words = searchKey(q).split(' ').filter((w) => w.trim())
  if (!words.length) return true
  const hay = texts.filter((t) => t != null).map((t) => searchKey(t!)).join(' ')
  return words.every((w) => hay.includes(w.replace(/^#/, '')))
}

export const PALETTE = [0xffe53935, 0xffd81b60, 0xff8e24aa, 0xff5e35b1, 0xff3949ab, 0xff1e88e5, 0xff039be5, 0xff00acc1, 0xff00897b,
  0xff43a047, 0xff7cb342, 0xffc0ca33, 0xfffdd835, 0xffffb300, 0xfffb8c00, 0xfff4511e, 0xff6d4c41, 0xff757575, 0xff546e7a]

/** Barvy nabízené k výběru (Palette.quick), ostatní si jde namíchat. */
export const QUICK_COLORS = [0xffe53935, 0xfffb8c00, 0xfffdd835, 0xff43a047, 0xff1e88e5, 0xff8e24aa, 0xff757575]

export function newUid(): string { return crypto.randomUUID() }

export interface Slice { label: string; value: number; color: number; text: string }
/** Nejvýš [max] výsečí, zbytek jako „Ostatní (n)“ (foldSlices). */
export function foldSlices(slices: Slice[], max: number, text: (n: number) => string): Slice[] {
  const sorted = slices.filter((s) => s.value > 0).sort((a, b) => b.value - a.value)
  if (sorted.length <= max) return sorted
  const rest = sorted.slice(max - 1)
  const sum = rest.reduce((a, s) => a + s.value, 0)
  return [...sorted.slice(0, max - 1), { label: `Ostatní (${rest.length})`, value: sum, color: 0xff9e9e9e, text: text(sum) }]
}
