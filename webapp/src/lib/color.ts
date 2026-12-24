// Převody barev pro míchání vlastní barvy. Odstín 0–360, sytost a jas 0–1, rgb = 0xRRGGBB.
export type Hsv = { h: number; s: number; v: number }

export function toHsv(rgb: number): Hsv {
  const r = ((rgb >> 16) & 255) / 255, g = ((rgb >> 8) & 255) / 255, b = (rgb & 255) / 255
  const max = Math.max(r, g, b), d = max - Math.min(r, g, b)
  const h = d === 0 ? 0 : max === r ? ((g - b) / d + 6) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4
  return { h: h * 60, s: max === 0 ? 0 : d / max, v: max }
}

export function fromHsv({ h, s, v }: Hsv): number {
  const f = (n: number) => { const k = (n + h / 60) % 6; return Math.round((v - v * s * Math.max(0, Math.min(k, 4 - k, 1))) * 255) }
  return (f(5) << 16) | (f(3) << 8) | f(1)
}

/** „#1e88e5“ i „1E88E5“; jinak null. */
export function parseHex(text: string): number | null {
  const m = /^#?([0-9a-f]{6})$/i.exec(text.trim())
  return m ? parseInt(m[1], 16) : null
}
