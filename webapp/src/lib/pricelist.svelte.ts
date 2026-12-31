// Ceník zboží a služeb (tabulka price_items) a výběr z něj pro rychlou fakturu.
import { app } from './state.svelte'
import { NO_RATES } from './calc'
import { formatMoney } from './money'

export interface PriceItem {
  uid: string; name: string; code: string; unit: string; price: number; currency: string; withVat: boolean; vatRate: number
  category: string; color: number; archived: boolean; sortOrder: number; priceText: string
}
export interface PriceRow { name: string; quantity: number; unit: string; unitPrice: number; vatRate: number }
export interface PriceRows { vatMode: string; missing: string; items: PriceRow[] }

export function priceItems(): PriceItem[] {
  const comma = app.settings!.decimalComma
  return app.vault!.all('price_items').map(({ uid, fields: f }) => {
    const s = (k: string) => String(f[k] ?? ''), n = (k: string) => Number(f[k] ?? 0)
    return { uid, name: s('name'), code: s('code'), unit: s('unit'), price: n('price'), currency: s('currency') || 'CZK', withVat: !!n('withVat'), vatRate: n('vatRate'), category: s('category'),
      color: n('color'), archived: !!n('archived'), sortOrder: n('sortOrder'), priceText: formatMoney(n('price'), s('currency') || 'CZK', comma) + (s('unit') ? ` / ${s('unit')}` : '') }
  }).sort((a, b) => a.sortOrder - b.sortOrder || a.name.localeCompare(b.name, 'cs'))
}

/** Vybrané zboží (uid → množství, jak bylo napsané). Přežije odskok třeba na založení odběratele. */
export const picked = $state<{ qty: Record<string, string>; client: string | null }>({ qty: {}, client: null })
export const quantity = (text: string) => { const q = Number(text.replace(',', '.').replace(/\s/g, '')); return text.trim() && Number.isFinite(q) && q > 0 ? q : null }

/** Řádky faktury; přepočet DPH a měny dělá sdílený modul (PriceList). Bez [vatMode] se zvolí podle cen v ceníku. */
export const priceRows = (picks: [string, number][], supplier: string | null, vatMode: string | null, currency: string): PriceRows =>
  JSON.parse(app.fin!.model.priceRows(JSON.stringify(picks), supplier, vatMode, currency, (c) => (app.ctx?.rates ?? NO_RATES)(c)?.toPlain() ?? null))
