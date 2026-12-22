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

describe('odběratelé a nastavení ze sdíleného modulu', () => {
  it('přehled odběratele, řady, náhled šablony a pomocné funkce', async () => {
    const { WebModel, IT } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    const ov = JSON.parse(m.clientOverview('C1', 20810, true))
    expect(ov).toMatchObject({ count: 1, openCount: 1, overdueCount: 0, avgPayDays: null })
    expect(ov.months).toHaveLength(12)
    // 20800 = 13. 12. 2026 → poslední měsíc grafu
    expect(ov.months[11]).toMatchObject({ label: '12', billed: 850000, paid: 0 })
    const sr = JSON.parse(m.invoiceSeriesInfo(20810))
    expect(sr[0]).toMatchObject({ uid: 'R1', supplierUid: 'S1', kindLabel: 'Faktura', next: '20260002', isDefault: true })
    let qr = ''
    const html = m.invoiceSample(JSON.stringify({ name: 'Jan Test', accentColor: '#B91C1C', template: 'modern', dueDays: 14, currency: 'CZK' }), 20810, true, (t: string) => { qr = t; return 'data:qr' })
    expect(html).toContain('Ukázkový odběratel')
    expect(html).toContain('#B91C1C')
    expect(qr).toContain('SPD*1.0')

    expect(IT.icoValid('27082440')).toBe(true)
    expect(IT.icoValid('27082441')).toBe(false)
    expect(IT.viesSplit('cz 27082440')).toEqual(['CZ', '27082440'])
    expect(IT.viesSplit('27082440')).toBeNull()
    expect(JSON.parse(IT.viesParse('{"isValid":true,"name":"ALZA.CZ A.S.","address":"Jankovcova 1522/53\n170 00  PRAHA 7"}')!)).toMatchObject({ valid: true, zip: '170 00', city: 'PRAHA 7' })
    expect(IT.numberExample('FV{RR}-{NNN}', 2026, 12)).toBe('FV26-001')
    expect(IT.templateError('{{#a}}x')).not.toBeNull()
    expect(IT.templateError(IT.templateHtml('classic'))).toBeNull()
    expect(JSON.parse(IT.templates()).map((t: { id: string }) => t.id)).toEqual(['classic', 'modern'])
    expect(IT.reminderText()).toContain('{cislo}')
  })
})

describe('úhrada, upomínka, dobropis, kopie, ISDOC, opakování', () => {
  it('akce s vystavenou fakturou', async () => {
    const { WebModel } = await import('../src/lib/shared')
    // příjem se stejnou částkou a VS v poznámce → nalezená platba
    const tx = { c: 'transactions', u: 'X1', f: { alias: 'p1', kind: 'INCOME', accountId: 'A1', amount: 850000, timestamp: Date.UTC(2026, 11, 20, 12),
      title: 'Platba Alza', note: 'VS20260001', expression: '8500' } }
    const m = new WebModel(JSON.stringify([...records, tx]))
    const matches = JSON.parse(m.invoiceMatches(true))
    expect(matches).toMatchObject([{ invoiceUid: 'I1', txUid: 'X1', byVs: true }])

    const pay = JSON.parse(m.invoicePayInfo('I1', true)!)
    expect(pay).toMatchObject({ currency: 'CZK', account: 'A1', accounts: [{ uid: 'A1', name: 'Fio' }], txUid: null })
    const t = JSON.parse(m.invoicePayTx('I1', 'A1', null, 20820, 'faktura_20260001', true)!)
    expect(t).toMatchObject({ kind: 'INCOME', accountId: 'A1', amount: 850000, alias: 'faktura_20260001', note: 'VS 20260001', categoryId: null })
    expect(t.title).toBe('Faktura 20260001 – Alza.cz a.s.')
    expect(t.id).toBeUndefined()

    const r = JSON.parse(m.invoiceReminder('I1', 20820, true, 'https://x/f/1#k')!)
    expect(r.subject).toBe('Upomínka: faktura 20260001 po splatnosti')
    expect(r.body).toContain('(před 6 dny)')
    expect(r.body).toContain('https://x/f/1#k')

    const cn = JSON.parse(m.invoiceCreditNote('I1', 20820)!)
    expect(cn.invoice).toMatchObject({ kind: 'CREDIT_NOTE', status: 'DRAFT', relatedInvoiceId: 'I1', number: '', clientId: 'C1' })
    expect(cn.items[0]).toMatchObject({ name: 'Web', unitPrice: -425000 })
    const dup = JSON.parse(m.invoiceDuplicate('I1', 20820)!)
    expect(dup.invoice).toMatchObject({ kind: 'INVOICE', status: 'DRAFT', issueDate: 20820, dueDate: 20834, relatedInvoiceId: null })

    const x = JSON.parse(m.invoiceIsdoc('I1', 20820, true)!)
    expect(x.name).toMatch(/faktura-.*\.isdoc$/)
    expect(x.xml).toContain('<ID>20260001</ID>')
    expect(m.invoiceIsdoc('I2', 20820, true)).toBeNull()

    const rep = JSON.parse(m.invoiceRepeatInfo('I1')!)
    expect(rep).toMatchObject({ on: false, text: 'Neopakuje se' })
    expect(rep.intervals[0]).toEqual({ months: 1, label: 'každý měsíc' })
    const m2 = new WebModel(JSON.stringify(records.map((x) => x.u === 'I1' ? { ...x, f: { ...x.f, repeatMonths: 3, repeatNext: 20890, repeatIssue: 1 } } : x)))
    expect(JSON.parse(m2.invoiceRepeatInfo('I1')!).text).toBe('Čtvrtletně, další 13. 3. 2027 · rovnou vystavit')
    expect(m.addMonths(20800, 1)).toBe(20831)
  })
})

describe('veřejný odkaz', () => {
  it('obsah dokumentu jako v aplikaci', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    // po splatnosti se posílá UNPAID (web si OVERDUE dopočítá sám)
    const p = JSON.parse(m.invoicePublicPayload('I1', 20900, true, () => 'data:qr')!)
    expect(p).toMatchObject({ v: 1, title: 'Faktura 20260001', number: '20260001', supplier: 'Jan Test', client: 'Alza.cz a.s.', state: 'UNPAID', dueDate: 20814, paidDate: null })
    expect(p.total.replace(/\s/g, ' ')).toBe('8 500,00 Kč')
    expect(p.html).toContain('20260001')
    expect(m.invoicePublicPayload('I2', 20900, true, () => '')).toBeNull()
  })
})

describe('fakturační dlaždice přehledu', () => {
  it('neuhrazené, splatnost, vyfakturováno, odběratelé, obrat, poslední', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    const t = (type: string, today = 20810) => JSON.parse(m.invoiceTile(type, 'THIS_YEAR', 6, 30, 2000000, today, 'CZK', () => null, true))
    const sp = (s: string) => s.replace(/\s/g, ' ')
    expect(t('INV_OPEN')).toMatchObject({ count: 1, overdueCount: 0 })
    expect(sp(t('INV_OPEN').sum)).toContain('8 500,00')
    expect(t('INV_OPEN', 20820)).toMatchObject({ overdueCount: 1 })
    expect(t('INV_DUE', 20820).rows).toMatchObject([{ uid: 'I1', number: '20260001', over: true, label: 'po splatnosti 6 dní' }])
    expect(t('INV_BILLED')).toMatchObject({ count: 1, hasPrevious: true, pct: null })
    expect(t('INV_CLIENTS').slices).toMatchObject([{ label: 'Alza.cz a.s.', value: 8500 }])
    expect(t('INV_MONTHLY').groups).toHaveLength(6)
    const to = t('INV_TURNOVER')
    expect(to.ratio).toBeCloseTo(8500 / 2000000)
    expect(to.over).toBe(false)
    expect(t('INV_RECENT').rows.map((r: { uid: string }) => r.uid)).toEqual(['I2', 'I1'])
  })
})

describe('hledání napříč aplikací', () => {
  it('najde sekci i nastavení, názvy mají přednost', async () => {
    const places = await import('../src/lib/places')
    const pages = [{ path: '/rozpocty', label: 'Rozpočty', icon: '' }]
    const findPlaces = (q: string, admin: boolean) => places.findPlaces(q, admin, pages)
    expect(findPlaces('oddelov', false).map((p) => p.path)).toEqual(['/nastaveni/oddelovac'])
    expect(findPlaces('rozpoc', false).map((p) => p.path)).toEqual(['/rozpocty', '/nastaveni/rozpocet'])
    expect(findPlaces('pozvan', false)).toEqual([])
    expect(findPlaces('pozvan', true).map((p) => p.path)).toEqual(['/sprava/pozvanky'])
    expect(findPlaces('', true)).toEqual([])
  })
  it('najde fakturu podle položky a odběratele podle IČ', async () => {
    const { WebModel } = await import('../src/lib/shared')
    const m = new WebModel(JSON.stringify(records))
    const find = (q: string) => JSON.parse(m.search(q, 5, true)) as { group: string; count: number; hits: { uid: string; amount: string | null }[] }[]
    const inv = find('ALZA 8 500')
    expect(inv.map((g) => [g.group, g.count, g.hits[0].uid])).toEqual([['INVOICE', 1, 'I1']])
    expect(inv[0].hits[0].amount?.replace(/\s/g, ' ')).toBe('8 500,00 Kč')
    expect(find('27082440').map((g) => g.group)).toEqual(['INVOICE', 'CLIENT'])
    expect(find('neexistuje')).toEqual([])
    const rc = JSON.stringify([{ image: 'u1.jpg', shop: 'Lidl', total: '99.90', code: '9876543210', items: ['Rohlík'] }])
    m.setSearchReceipts(rc)
    expect(find('98765432101').map((g) => [g.group, g.hits[0].uid])).toEqual([['RECEIPT', 'u1.jpg']])
  })
})
