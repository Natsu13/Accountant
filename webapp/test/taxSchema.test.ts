// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { TaxTools as Tools } from 'accountant-shared'
import { compareSchema } from '../src/lib/taxSchema'

const TaxTools = Tools.getInstance()

describe('daňové roky', () => {
  it('zabudovaná pravidla projdou náhledem a úprava se projeví', () => {
    const p = JSON.parse(TaxTools.preview(2026, '{}', false))
    expect(p.errors).toEqual([])
    expect(p.values.minHlavni.text).toBe('17139')
    expect(p.files.map((f: { id: string }) => f.id)).toEqual(['dpf', 'cssz', 'dph', 'kh'])
    const q = JSON.parse(TaxTools.preview(2027, JSON.stringify({ formulas: { mzda: '51663' }, templates: { dpf: '<A rok="{rok}" m="{minHlavni}"/>' } }), true))
    expect(q.files[0].text).toBe('<A rok="2027" m="18083"/>')
    expect(JSON.parse(TaxTools.preview(2027, JSON.stringify({ formulas: { dan: 'nesmysl' } }), false)).errors.length).toBeGreaterThan(0)
  })
  it('porovnání se schématem najde nové, chybějící a neznámé kolonky', () => {
    const col = (element: string, column: string, required = false) => ({ element, column, required, doc: '' })
    const d = compareSchema(JSON.parse(TaxTools.columns('<A x="1" y="{rok}"><B/><C z="1"/></A>')), [col('A', ''), col('A', 'x'), col('A', 'nova', true), col('B', ''), col('B', 'volna'), col('D', '')])
    expect(d.unknown).toEqual(['<A> y', '<C>'])
    expect(d.missing.map((m) => m.column)).toEqual(['nova'])
    expect(d.unused.map((m) => m.element + m.column)).toEqual(['Bvolna', 'D'])
    expect(TaxTools.columns('<A')).toBe('')
  })
})
