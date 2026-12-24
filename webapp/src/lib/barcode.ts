// Kódy na poukazech: čárové počítá sdílený modul (Barcodes), QR knihovna s kontrolou zpětným přečtením.
import { qrMatrix } from './invoices'

export interface CodeSvg { w: number; h: number; linear: boolean; path: string }
export function codeSvg(model: { barcodeBars(format: string, code: string): string | null | undefined }, format: string, code: string): CodeSvg | null {
  if (format === 'QR_CODE') {
    try {
      const m = qrMatrix(code), q = 4
      return { w: m.length + 2 * q, h: m.length + 2 * q, linear: false, path: m.map((r, y) => r.map((on, x) => (on ? `M${x + q} ${y + q}h1v1h-1z` : '')).join('')).join('') }
    } catch { return null }
  }
  const bars = model.barcodeBars(format, code)
  if (!bars) return null
  const q = 11
  return { w: bars.length + 2 * q, h: 1, linear: true, path: [...bars.matchAll(/1+/g)].map((r) => `M${r.index + q} 0h${r[0].length}v1h-${r[0].length}z`).join('') }
}
