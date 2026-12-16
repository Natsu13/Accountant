// Faktury na webu: data a dokument počítá sdílený modul (WebModel), tady jen typy a QR obrázek.
import QRCode from 'qrcode'
import jsQR from 'jsqr'
import type { Finance } from './finance'
import { toEpochDay, today } from './dates'

export type InvoiceState = 'DRAFT' | 'UNPAID' | 'OVERDUE' | 'PAID' | 'CANCELLED'
export const STATE_ORDER: InvoiceState[] = ['DRAFT', 'UNPAID', 'OVERDUE', 'PAID', 'CANCELLED']
export const STATE_LABEL: Record<InvoiceState, string> = {
  DRAFT: 'Koncept', UNPAID: 'Neuhrazená', OVERDUE: 'Po splatnosti', PAID: 'Uhrazená', CANCELLED: 'Stornovaná',
}

export interface InvoiceRow {
  uid: string; kind: string; kindLabel: string; status: 'DRAFT' | 'ISSUED' | 'CANCELLED'; state: InvoiceState; stateLabel: string
  number: string; title: string; client: string; clientUid: string | null; total: number; totalText: string; currency: string
  issueDate: number; taxDate: number; dueDate: number; paidDate: number | null; reminderDate: number | null; label: string; locked: boolean
}
export interface InvoiceDetail extends InvoiceRow {
  docTitle: string; supplier: string; vatPayer: boolean; clientEmail: string; qrText: string | null; qrImage: string
  paymentMethod: string; account: string | null; variableSymbol: string; orderNumber: string; relatedUid: string | null; publicId: string; html: string
}

export const todayEpoch = () => toEpochDay(today())

export function invoiceList(fin: Finance, decimalComma: boolean): InvoiceRow[] {
  return JSON.parse(fin.model.invoiceList(todayEpoch(), decimalComma)) as InvoiceRow[]
}

export function invoiceDetail(fin: Finance, uid: string, decimalComma: boolean): InvoiceDetail | null {
  const json = fin.model.invoiceDetail(uid, todayEpoch(), decimalComma, qrDataUri)
  return json ? (JSON.parse(json) as InvoiceDetail) : null
}

/** Matice QR kódu (true = tmavý modul), ověřená zpětným přečtením — jinak výjimka. */
export function qrMatrix(text: string): boolean[][] {
  const q = QRCode.create(text, { errorCorrectionLevel: 'M' })
  const n = q.modules.size
  const m = Array.from({ length: n }, (_, y) => Array.from({ length: n }, (_, x) => !!q.modules.get(y, x)))
  if (qrDecode(m) !== text) throw new Error('QR kód se nepřečetl zpět správně')
  return m
}

/** Přečte matici zpět (obrázek s okrajem 4 moduly, 4 px na modul). */
export function qrDecode(m: boolean[][]): string | null {
  const scale = 4, quiet = 4, n = m.length, size = (n + quiet * 2) * scale
  const px = new Uint8ClampedArray(size * size * 4).fill(255)
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (m[y][x])
    for (let dy = 0; dy < scale; dy++) for (let dx = 0; dx < scale; dx++) {
      const i = (((y + quiet) * scale + dy) * size + (x + quiet) * scale + dx) * 4
      px[i] = px[i + 1] = px[i + 2] = 0
    }
  return jsQR(px, size, size)?.data ?? null
}

/** QR jako SVG data URI (okraj 1 modul jako v aplikaci); při chybě prázdné. */
export function qrDataUri(text: string): string {
  try {
    const m = qrMatrix(text), n = m.length + 2
    let d = ''
    m.forEach((row, y) => row.forEach((on, x) => { if (on) d += `M${x + 1} ${y + 1}h1v1h-1z` }))
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${n} ${n}" shape-rendering="crispEdges"><rect width="${n}" height="${n}" fill="#fff"/><path d="${d}" fill="#000"/></svg>`
    return 'data:image/svg+xml;base64,' + btoa(svg)
  } catch {
    return ''
  }
}
