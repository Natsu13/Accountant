// Měny a formátování částek — calc/Currencies.kt a money/Money.kt ze sdíleného modulu.
import { Dec } from './decimal'
import { K } from './shared'

export const SYMBOLS: Record<string, string> = { '€': 'EUR', '$': 'USD', '¥': 'JPY', '£': 'GBP' }
export const COMMON: string[] = K.commonCurrencies()
export const ALL_CURRENCIES: string[] = K.allCurrencies()
export const isKnownCode = (c: string) => K.isKnownCurrency(c)
export const resolveCurrency = (word: string): string | null => K.resolveCurrency(word) ?? null
export const mentionsForeign = (text: string) => K.mentionsForeign(text)
export const rateUnit = (code: string, conventional: boolean) => K.rateUnit(code, conventional)

const fdCache = new Map<string, number>()
export function fractionDigits(code: string): number {
  let d = fdCache.get(code)
  if (d === undefined) { d = K.fractionDigits(code); fdCache.set(code, d) }
  return d
}
export const symbol = (code: string) => K.currencySymbol(code)

export const toMinor = (amount: Dec, currency: string) => K.toMinor(amount.toPlain(), currency)
export const fromMinor = (minor: number, currency: string) => Dec.minor(minor, fractionDigits(currency))

/** 1 234,50 Kč · bez měny až 6 desetinných míst bez koncových nul. */
export const formatAmount = (amount: Dec, currency: string | null, comma = true) => K.formatAmount(amount.toPlain(), currency, comma)
export const formatMoney = (minor: number, currency: string, comma = true) => K.formatMoney(minor, currency, comma)
/** Hodnota pro předvyplnění pole: bez seskupení. */
export const toInput = (minor: number, currency: string, comma = true) => K.toInput(minor, currency, comma)
