// Faktury na webu: QR se ověřuje zpětným přečtením, seznam a detail ze sdíleného modelu.
import { describe, expect, it } from 'vitest'
import { qrDataUri, qrDecode, qrMatrix } from '../src/lib/invoices'

const records = [
  { c: 'account_types', u: 'T1', f: { name: 'Banka', icon: 'bank', sortOrder: 0,
    fields: JSON.stringify([{ key: 'cislo', label: 'Číslo účtu', kind: 'ACCOUNT_NUMBER', options: [] }]) } },
  { c: 'accounts', u: 'A1', f: { alias: 'fio', name: 'Fio', typeId: 'T1', currency: 'CZK', color: 0, initialBalance: 0, inOverview: 1,
    fieldValues: JSON.stringify({ cislo: '19-2000145399/0800' }), note: '', archived: 0, sortOrder: 0, createdAt: 1, groupName: '' } },
  { c: 'invoice_suppliers', u: 'S1', f: { name: 'Jan Test', ico: '12345678', vatPayer: 0, dueDays: 14, currency: 'CZK', defaultAccountId: 'A1', isDefault: 1, sortOrder: 0 } },
  { c: 'invoice_clients', u: 'C1', f: { name: 'Alza.cz a.s.', ico: '27082440', city: 'Praha', archived: 0, createdAt: 1 } },
  { c: 'invoices', u: 'I1', f: { kind: 'INVOICE', status: 'ISSUED', supplierId: 'S1', seriesId: 'R1', clientId: 'C1', number: '20260001', issueDate: 20800, taxDate: 20800,
    dueDate: 20814, currency: 'CZK', vatMode: 'NONE', bankAccountId: 'A1', paymentMethod: 'TRANSFER', variableSymbol: '20260001', createdAt: 2, label: 'web', locked: 1 } },
  { c: 'invoices', u: 'I2', f: { kind: 'INVOICE', status: 'DRAFT', supplierId: 'S1', clientId: 'C1', number: '', issueDate: 20801, taxDate: 20801,
    dueDate: 20815, currency: 'CZK', vatMode: 'NONE', paymentMethod: 'TRANSFER', createdAt: 3 } },
  { c: 'invoice_series', u: 'R1', f: { supplierId: 'S1', name: 'Faktury', kind: 'INVOICE', format: '{RRRR}{NNNN}', isDefault: 1, sortOrder: 0 } },
  { c: 'invoice_items', u: 'L1', f: { invoiceId: 'I1', name: 'Web', quantity: 2, unit: 'ks', unitPrice: 425000, vatRate: 0, sortOrder: 0 } },
]

describe('QR platba', () => {
  it('matice se přečte zpět stejně (i s diakritikou)', () => {
    const t = 'SPD*1.0*ACC:CZ6508000000192000145399*AM:8500.00*CC:CZK*X-VS:20260001*MSG:Faktura 20260001*RN:Jan Test – Žluťoučký'
    expect(qrDecode(qrMatrix(t))).toBe(t)
    expect(qrDataUri(t)).toMatch(/^data:image\/svg\+xml;base64,/)
  })
})

describe('faktury ze sdíleného modelu', () => {
  it('seznam, detail, dokument a QR', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    const list = JSON.parse(m.invoiceList(20810, true))
    expect(list.map((r: { uid: string }) => r.uid)).toEqual(['I2', 'I1'])
    const i1 = list[1]
    expect(i1).toMatchObject({ number: '20260001', client: 'Alza.cz a.s.', state: 'UNPAID', total: 850000, label: 'web', locked: true })
    expect(i1.totalText.replace(/\s/g, ' ')).toContain('8 500,00')
    expect(list[0].state).toBe('DRAFT')
    expect(JSON.parse(m.invoiceList(20820, true))[1].state).toBe('OVERDUE')

    let qrIn = ''
    const d = JSON.parse(m.invoiceDetail('I1', 20810, true, (t: string) => { qrIn = t; return 'data:qr' })!)
    expect(qrIn).toContain('ACC:CZ6508000000192000145399')
    expect(qrIn).toContain('AM:8500.00')
    expect(d.qrText).toBe(qrIn)
    expect(d.html).toContain('20260001')
    expect(d.html).toContain('Alza.cz a.s.')
    expect(d.html).toContain('data:qr')
    expect(d.account).toContain('19-2000145399/0800')
    // koncept nemá QR
    expect(JSON.parse(m.invoiceDetail('I2', 20810, true, () => 'x')!).qrText).toBeNull()
    expect(m.invoiceDetail('nic', 20810, true, () => 'x')).toBeNull()
  })
})

describe('editor faktury ze sdíleného modelu', () => {
  it('koncept, kontrola, číslo, součty a vystavení', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    const f = JSON.parse(m.invoiceNew('N1', 20810, 'C1')!)
    expect(f).toMatchObject({ status: 'DRAFT', kind: 'INVOICE', supplierId: 'S1', clientId: 'C1', seriesId: 'R1', bankAccountId: 'A1',
      issueDate: 20810, dueDate: 20824, vatMode: 'NONE', currency: 'CZK', locked: 0 })
    expect(f.id).toBeUndefined()

    const items = [{ name: 'Konzultace', quantity: 1.5, unit: 'hod', unitPrice: 100000, vatRate: 0 }]
    let ev = JSON.parse(m.invoiceEval('N1', JSON.stringify(f), '[]', true))
    expect(ev.autoNumber).toBe('20260002') // 20260001 už je vystavená
    expect(ev.problems).toContain('Přidej aspoň jednu položku')
    ev = JSON.parse(m.invoiceEval('N1', JSON.stringify(f), JSON.stringify(items), true))
    expect(ev.problems).toEqual([])
    expect(ev.total.replace(/\s/g, ' ')).toContain('1 500,00')
    expect(JSON.parse(m.invoiceEval('N1', JSON.stringify({ ...f, number: '20260001' }), JSON.stringify(items), true)).numberTaken).toBe(true)
    expect(m.invoiceIssue('N1', JSON.stringify({ ...f, number: '20260001' }), JSON.stringify(items))).toBeNull()

    const iss = JSON.parse(m.invoiceIssue('N1', JSON.stringify(f), JSON.stringify(items))!)
    expect(iss).toMatchObject({ status: 'ISSUED', number: '20260002', variableSymbol: '20260002', clientId: 'C1', seriesId: 'R1' })
    expect(JSON.parse(iss.clientSnapshot).name).toBe('Alza.cz a.s.')
    // úprava vystavené: číslo zůstane, sama sebe nebere jako duplicitu
    expect(JSON.parse(m.invoiceEval('I1', JSON.stringify({ ...f, number: '20260001' }), JSON.stringify(items), true)).numberTaken).toBe(false)
    expect(m.invoiceDueDays('S1', null)).toBe(14)
    expect(m.invoiceDefaultSeries('S1', 'INVOICE')).toBe('R1')
    expect(m.invoiceDefaultSeries('S1', 'CREDIT_NOTE')).toBeNull()
    expect(JSON.parse(m.invoiceAccounts())[0]).toMatchObject({ uid: 'A1', name: 'Fio' })
  })
})
