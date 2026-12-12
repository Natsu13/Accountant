import { describe, expect, it } from 'vitest'
import { codeMatches } from '../src/lib/receipts'

describe('codeMatches (ReceiptStore.findByCode)', () => {
  it('celá shoda bez mezer a velikosti písmen', () => {
    expect(codeMatches('ABC 123', 'abc123')).toBe(true)
    expect(codeMatches('ABC123', 'ABC124')).toBe(false)
  })
  it('u kódů od 6 znaků stačí, když jeden obsahuje druhý', () => {
    expect(codeMatches('8591234567890123', '1234567890')).toBe(true)
    expect(codeMatches('85912', '5912')).toBe(false)
    expect(codeMatches('', 'x')).toBe(false)
  })
})
