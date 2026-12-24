import { expect, test } from 'vitest'
import { fromHsv, parseHex, toHsv } from '../src/lib/color'
import { PALETTE } from '../src/lib/ui'

test('převod barvy tam a zpět nic nezmění', () => {
  for (const c of [...PALETTE.map((x) => x & 0xffffff), 0, 0xffffff, 0x808080, 0xff0000, 0x00ff00, 0x0000ff, 0x010203, 0xfe01fd]) expect(fromHsv(toHsv(c))).toBe(c)
  expect(fromHsv({ h: 360, s: 1, v: 1 })).toBe(0xff0000)
})
test('kód barvy', () => {
  expect(parseHex(' #1E88e5 ')).toBe(0x1e88e5); expect(parseHex('1e88e5')).toBe(0x1e88e5)
  expect(parseHex('#fff')).toBeNull(); expect(parseHex('#gggggg')).toBeNull()
})
