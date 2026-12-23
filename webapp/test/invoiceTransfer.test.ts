// Hromadný export a import faktur: ZIP, kódování, spojení dokumentů a cesta export → import přes sdílený model.
import { deflateRawSync } from 'node:zlib'
import { describe, expect, it } from 'vitest'
import { crc32, unzip, zip } from '../src/lib/zip'
import { decodeXml, joinDocuments, xmlFiles } from '../src/lib/invoiceFiles'

const enc = new TextEncoder()
const base = [
  { c: 'invoice_suppliers', u: 'S1', f: { name: 'Jan Test', ico: '12345678', vatPayer: 0, dueDays: 14, currency: 'CZK', isDefault: 1, sortOrder: 0 } },
  { c: 'invoice_series', u: 'R1', f: { supplierId: 'S1', name: 'Faktury', kind: 'INVOICE', format: '{RRRR}{NNNN}', isDefault: 1, sortOrder: 0 } },
]
const inv = (kind: string, number: string, extra = {}) => ({ kind, status: 'ISSUED', supplierId: 'S1', seriesId: 'R1', clientId: 'C1', number, issueDate: 20760, taxDate: 20760, dueDate: 20774,
  currency: 'CZK', vatMode: 'NONE', paymentMethod: 'TRANSFER', variableSymbol: '1', createdAt: 2, ...extra })
const full = [...base,
  { c: 'invoice_clients', u: 'C1', f: { name: 'Žluťoučký & syn', ico: '27082440', city: 'Praha', archived: 0, createdAt: 1 } },
  { c: 'invoices', u: 'I1', f: inv('INVOICE', '20260001') }, { c: 'invoice_items', u: 'L1', f: { invoiceId: 'I1', name: 'Web', quantity: 2, unit: 'ks', unitPrice: 425000, vatRate: 0, sortOrder: 0 } },
  { c: 'invoices', u: 'I2', f: inv('CREDIT_NOTE', 'D1', { relatedInvoiceId: 'I1' }) }, { c: 'invoice_items', u: 'L2', f: { invoiceId: 'I2', name: 'Web', quantity: 1, unit: 'ks', unitPrice: -425000, vatRate: 0, sortOrder: 0 } },
]
const filter = JSON.stringify({ from: 20700, to: 20800, by: 'ISSUE', states: ['UNPAID', 'OVERDUE', 'PAID', 'CANCELLED'], kinds: [], clients: [] })

describe('ZIP', () => {
  it('zapíše a přečte zpět, i s diakritikou', async () => {
    expect(crc32(enc.encode('123456789'))).toBe(0xcbf43926)
    const z = zip([['ž.xml', 'čau'], ['b.txt', 'x']])
    const got = await unzip(z, (n) => n.endsWith('.xml'))
    expect(got.map(([n, d]) => [n, new TextDecoder().decode(d)])).toEqual([['ž.xml', 'čau']])
    await expect(unzip(z, () => true, 2)).rejects.toThrow('moc velký')
    await expect(unzip(enc.encode('PK' + 'x'.repeat(40)), () => true)).rejects.toThrow('poškozený')
  })
  it('rozbalí komprimovaný soubor a vnořený ISDOCX', async () => {
    const text = '<a>' + 'x'.repeat(500) + '</a>', raw = deflateRawSync(enc.encode(text))
    const z = zip([['s/a.xml', raw]]) // stejný ZIP, jen s metodou deflate v centrálním adresáři
    z[z.length - 22 - 46 - 's/a.xml'.length + 10] = 8
    expect(await xmlFiles('f.zip', zip([['x.isdocx', z], ['manifest.xml', '<m/>']]))).toEqual([['a.xml', text]])
  })
  it('kódování podle hlavičky', () => {
    const b = Uint8Array.from([...enc.encode('<?xml version="1.0" encoding="windows-1250"?><a>'), 0xe8, ...enc.encode('</a>')])
    expect(decodeXml(b)).toContain('<a>č</a>')
  })
})

it('spojí dokumenty se stejným vzhledem', () => {
  const doc = (t: string, css = 'a') => `<!DOCTYPE html><html><head><title>${t}</title><style>${css}</style></head><body>${t}</body></html>`
  const out = joinDocuments([doc('1'), doc('2'), doc('3', 'b')])
  expect(out).toHaveLength(2)
  expect(out[0]).toContain('<body><div>1</div><div style="break-before:page">2</div></body></html>')
})

describe('export a import přes model', () => {
  it('ISDOC z jednoho účtu se naimportuje do druhého', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const a = new WebModel(JSON.stringify(full))
    expect(JSON.parse(a.invoiceExportInfo(filter, 'ISDOC', 20800, true))).toMatchObject({ uids: ['I1', 'I2'], name: 'faktury-2026-09-04_2026-12-13-isdoc.zip' })
    const files = await xmlFiles('f.zip', zip(JSON.parse(a.invoiceExport(filter, 'ISDOC', 20800, true, () => ''))))
    expect(files.map(([n]) => n)).toEqual(['faktura-20260001.isdoc', 'dobropis-D1.isdoc'])
    expect(JSON.parse(a.invoiceImportPlan(JSON.stringify(files), true)).rows.map((r: { state: string }) => r.state)).toEqual(['DUPLICATE', 'DUPLICATE'])

    const b = new WebModel(JSON.stringify(base))
    const plan = JSON.parse(b.invoiceImportPlan(JSON.stringify(files), true))
    expect(plan.rows.map((r: { state: string }) => r.state)).toEqual(['NEW', 'NEW'])
    // bez účtu ISDOC splatnost nenese
    expect(plan.rows[0].notes).toEqual(['V souboru chybí splatnost, použije se den vystavení'])
    let n = 0
    const rec = JSON.parse(b.invoiceImportBuild(JSON.stringify(files), Int32Array.from([0, 1]) as never, true, 20800, () => 'N' + n++)) as [string, string, Record<string, unknown>][]
    expect(rec.map(([t]) => t)).toEqual(['invoice_clients', 'invoices', 'invoice_items', 'invoices', 'invoice_items'])
    const [client, i1, l1, i2] = rec
    expect(client[2]).toMatchObject({ name: 'Žluťoučký & syn', ico: '27082440' })
    expect(i1[2]).toMatchObject({ number: '20260001', clientId: client[1], supplierId: 'S1', seriesId: 'R1', paidDate: 20760, status: 'ISSUED' })
    expect(l1[2]).toMatchObject({ invoiceId: i1[1], quantity: 2, unitPrice: 425000 })
    expect(i2[2]).toMatchObject({ kind: 'CREDIT_NOTE', relatedInvoiceId: i1[1] })
    // uložené záznamy model zase načte
    const c = new WebModel(JSON.stringify([...base, ...rec.map(([t, u, f]) => ({ c: t, u, f }))]))
    expect(JSON.parse(c.invoiceList(20800, true)).map((r: { total: number }) => r.total).sort()).toEqual([-425000, 850000])
  })
  it('všechny formáty jdou vytvořit', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(full))
    for (const [f] of JSON.parse(m.invoiceExportFormats())) expect(JSON.parse(m.invoiceExport(filter, f, 20800, true, () => '')).length, f).toBeGreaterThan(0)
  })
})
