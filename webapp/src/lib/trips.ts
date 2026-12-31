// Výlety a projekty: stav a texty ze sdíleného modelu (Trips, TripTiles) spojené s poli záznamu.
import { app } from './state.svelte'
import type { Fields } from './records'

export interface TripFigure { title: string; main: string; local: string | null; lines: string[]; bad: boolean }
export interface TripRow {
  uid: string; fields: Fields; spent: number; remaining: number | null; ratio: number; state: 'NO_DATES' | 'BEFORE' | 'ACTIVE' | 'DONE'
  daysLeft: number | null; perDay: number | null; missing: number; missingBudget: string; purses: { text: string; bad: boolean }[]; dates: string; categories: { uid: string | null; amount: number }[]; txs: string[]; candidates: string[]
  left: TripFigure; today: TripFigure; countdown: TripFigure; spentText: string; dayLimit: number | null; days: [number, number][]
  debts: { person: string; direction: 'OWED_TO_ME' | 'I_OWE'; figure: TripFigure; items: string[] }[]
  /** Dluhy v termínu, které k výletu nepatří */
  debtCandidates: string[]; debtMissing: number; debtFigure: TripFigure
  /** uid pohybu → částka v druhé měně („≈ 1 590 ¥“) */
  other: Record<string, string>
}

/** Výlety v pořadí k zobrazení; volat uvnitř $derived (přepočítá se po každé změně trezoru). */
export function tripList(): TripRow[] {
  const fin = app.fin!
  const fields = new Map(app.vault!.all('trips').map((r) => [r.uid, r.fields]))
  return (JSON.parse(fin.model.trips((c) => app.rates(c)?.toPlain() ?? null, app.settings!.decimalComma)) as TripRow[])
    .filter((p) => fields.has(p.uid)).map((p) => ({ ...p, fields: fields.get(p.uid)! }))
}
