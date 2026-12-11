// Měny a formátování částek — jako calc/Currencies.kt a money/Money.kt v aplikaci.
import { Dec } from './decimal'

const NBSP = String.fromCharCode(0xa0)
export const SYMBOLS: Record<string, string> = { '€': 'EUR', '$': 'USD', '¥': 'JPY', '£': 'GBP' }
const ALIASES: Record<string, string> = {
  'kč': 'CZK', kc: 'CZK', czk: 'CZK', eur: 'EUR', euro: 'EUR', eura: 'EUR', usd: 'USD', jpy: 'JPY', jen: 'JPY', 'jenů': 'JPY',
  gbp: 'GBP', pln: 'PLN', 'zł': 'PLN', chf: 'CHF',
}
// ISO 4217 (Intl zná všechny platné kódy)
const ISO: Set<string> = new Set((Intl as any).supportedValuesOf?.('currency') ?? ['CZK', 'EUR', 'USD', 'GBP', 'JPY', 'PLN', 'CHF', 'HUF'])
export const COMMON = ['CZK', 'EUR', 'USD', 'GBP', 'JPY', 'PLN', 'CHF']
export const isKnownCode = (c: string) => ISO.has(c)
export const ALL_CURRENCIES = [...ISO].sort()

export function resolveCurrency(word: string): string | null {
  if (word.length === 3 && /^[A-Z]{3}$/.test(word) && ISO.has(word)) return word
  return ALIASES[word.toLowerCase()] ?? null
}

const AMBIGUOUS = new Set(['jen', 'jenů'])
export function mentionsForeign(text: string): boolean {
  if (/[€¥£]/.test(text)) return true
  return text.split(/[^\p{L}]+/u).some((w) => w && !AMBIGUOUS.has(w.toLowerCase()) && (resolveCurrency(w) ?? 'CZK') !== 'CZK')
}

const RATE_UNITS: Record<string, number> = { JPY: 100, HUF: 100, ISK: 100, INR: 100, KRW: 100, PHP: 100, IDR: 1000 }
export const rateUnit = (code: string, conventional: boolean) => (conventional ? RATE_UNITS[code] ?? 1 : 1)

const fdCache = new Map<string, number>()
export function fractionDigits(code: string): number {
  let d = fdCache.get(code)
  if (d === undefined) {
    try { d = new Intl.NumberFormat('en', { style: 'currency', currency: code }).resolvedOptions().maximumFractionDigits ?? 2 } catch { d = 2 }
    // Java Currency: CZK má 2 (Intl v některých prohlížečích 2, jinde 0 pro hotovost) — držíme se aplikace
    if (code === 'CZK' || code === 'HUF') d = 2
    fdCache.set(code, d)
  }
  return d
}

export function symbol(code: string): string {
  return ({ CZK: 'Kč', EUR: '€', USD: '$', GBP: '£', JPY: '¥', PLN: 'zł' } as Record<string, string>)[code] ?? code
}

export const toMinor = (amount: Dec, currency: string) => amount.toMinor(fractionDigits(currency))
export const fromMinor = (minor: number, currency: string) => Dec.minor(minor, fractionDigits(currency))

/** 1 234,50 Kč · bez měny až 6 desetinných míst bez koncových nul. */
export function formatAmount(amount: Dec, currency: string | null, comma = true): string {
  const scaled = currency ? amount.setScale(fractionDigits(currency)) : amount.setScale(6).normalize()
  const plain = scaled.abs().toPlain()
  const [int, frac = ''] = plain.split('.')
  const grouped = int.replace(/\B(?=(\d{3})+(?!\d))/g, NBSP)
  let s = (scaled.sign() < 0 ? '-' : '') + grouped
  if (frac) s += (comma ? ',' : '.') + frac
  if (currency) s += NBSP + symbol(currency)
  return s
}

export const formatMoney = (minor: number, currency: string, comma = true) => formatAmount(fromMinor(minor, currency), currency, comma)

/** Hodnota pro předvyplnění pole: bez seskupení. */
export function toInput(minor: number, currency: string, comma = true): string {
  const s = fromMinor(minor, currency).normalize().toPlain()
  return comma ? s.replace('.', ',') : s
}
