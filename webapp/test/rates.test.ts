import { describe, expect, it } from 'vitest'
import { parseCnbYear } from '../src/lib/rates'

describe('parseCnbYear', () => {
  it('čte roční soubor včetně opakované hlavičky a jednotek', () => {
    const t = parseCnbYear([
      'Datum|1 EUR|100 JPY',
      '02.01.2026|25,120|16,000',
      '03.01.2026|25,200|16,100',
      'Datum|1 EUR|1 USD',
      '05.01.2026|25,300|23,500',
      '',
    ].join('\n'))
    expect(t.EUR.map((p) => p.rate)).toEqual([25.12, 25.2, 25.3])
    expect(t.JPY[0].rate).toBeCloseTo(0.16)
    expect(t.USD).toEqual([{ day: Math.floor(Date.UTC(2026, 0, 5) / 86400000), rate: 23.5 }])
  })
})

import { ageShort } from '../src/lib/dates'
describe('ageShort', () => {
  it('s, m, h, pak datum', () => {
    const now = new Date(2026, 11, 12, 17, 0, 0).getTime()
    expect(ageShort(now - 5_000, now)).toBe('5s')
    expect(ageShort(now - 59_000, now)).toBe('59s')
    expect(ageShort(now - 3 * 60_000, now)).toBe('3m')
    expect(ageShort(now - 2 * 3600_000, now)).toBe('2h')
    expect(ageShort(new Date(2026, 11, 10, 9, 0).getTime(), now)).toBe('10. 12.')
    expect(ageShort(now + 5_000, now)).toBe('0s')
  })
})
