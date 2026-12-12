// Čtení CSV pro importy (výpis z banky, dluhy): kódování, oddělovač a tabulka přes sdílený kód (DebtCsvImport).
import { K } from './shared'

export type Encoding = 'AUTO' | 'UTF8' | 'CP1250'
export const ENCODINGS: [Encoding, string][] = [['AUTO', 'Automaticky'], ['UTF8', 'UTF-8'], ['CP1250', 'Windows-1250']]
export const DELIMITERS: [string, string][] = [['', 'Automaticky'], [';', 'Středník ;'], [',', 'Čárka ,'], ['\t', 'Tabulátor']]
export const DATE_FORMATS: [string, string][] = [['AUTO', 'Automaticky'], ['DMY', '31.12.2024'], ['ISO', '2024-12-31'], ['DMY_SLASH', '31/12/2024'], ['MDY_SLASH', '12/31/2024']]

/** Platné UTF-8 → UTF-8, jinak Windows-1250 (Excel v češtině). */
export function decode(bytes: Uint8Array, enc: Encoding): string {
  const t = enc === 'CP1250' ? new TextDecoder('windows-1250').decode(bytes)
    : enc === 'UTF8' ? new TextDecoder('utf-8').decode(bytes)
    : (() => { try { return new TextDecoder('utf-8', { fatal: true }).decode(bytes) } catch { return new TextDecoder('windows-1250').decode(bytes) } })()
  return t.replace(/^﻿/, '')
}

/** Binární soubor (Excel, ZIP…) místo textového CSV. */
export const notCsv = (b: Uint8Array) => b.slice(0, 4096).includes(0) || (b[0] === 0x50 && b[1] === 0x4b)

export const parseTable = (text: string, delimiter: string): string[][] => JSON.parse(K.csvParse(text, delimiter || null))
export const detectDelimiter = (text: string) => K.csvDelimiter(text)
export const looksLikeHeader = (t: string[][]) => K.debtCsvLooksLikeHeader(JSON.stringify(t))

/** Popisky sloupců pro výběr: „2. sloupec „Datum“: 1.11.2026“. */
export function columnOptions(table: string[][], skipRows: number, optional: boolean) {
  const cols = Math.max(1, ...table.map((r) => r.length))
  const header = skipRows > 0 ? table[skipRows - 1] : null
  const first = table.slice(skipRows).find((r) => r.some((c) => c.trim()))
  const opts = Array.from({ length: cols }, (_, i) => {
    const h = header?.[i]?.trim(), v = first?.[i]?.trim()
    return { value: i, label: `${i + 1}. sloupec${h ? ` „${h}“` : ''}`, sub: v ? v.slice(0, 24) : undefined }
  })
  return optional ? [{ value: -1, label: '— nepoužít' }, ...opts] : opts
}

export const delimiterLabel = (d: string) => (d === '\t' ? 'tabulátor' : `„${d}“`)
