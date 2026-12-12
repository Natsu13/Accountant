// Import zálohy: data.json z aplikace (app/src/test/.../BackupSampleTest.kt → docs/backup-sample.json).
import { describe, expect, it } from 'vitest'
import sample from '../../docs/backup-sample.json'
import { toRecords, unzip } from '../src/lib/backup'

describe('import zálohy', () => {
  let n = 0
  const r = toRecords(sample, () => `u${++n}`)
  const get = (c: string, title: (f: any) => boolean) => r.records.find((x) => x.collection === c && title(x.fields))!
  const uid = (c: string, t: (f: any) => boolean) => get(c, t).uid

  it('odkazy jsou uid', () => {
    const bezny = uid('accounts', (f) => f.alias === 'bezny'), eura = uid('accounts', (f) => f.alias === 'eura')
    const t = get('transactions', (f) => f.alias === 'prevod').fields
    expect(t.accountId).toBe(bezny)
    expect(t.toAccountId).toBe(eura)
    expect(t.plannedId).toBe(uid('planned', (f) => f.alias === 'sporeni'))
    expect(get('categories', (f) => f.name === 'Restaurace').fields.parentId).toBe(uid('categories', (f) => f.name === 'Jídlo'))
    expect(get('transaction_items', (f) => f.name === 'Polévka').fields.transactionId).toBe(uid('transactions', (f) => f.alias === 'obed'))
    expect(get('accounts', (f) => f.alias === 'bezny').fields.typeId).toBe(uid('account_types', () => true))
    expect(get('goals', () => true).fields.accountId).toBe(bezny)
  })

  it('typy hodnot jako v databázi aplikace', () => {
    const a = get('accounts', (f) => f.alias === 'eura').fields
    expect(a.archived).toBe(1)
    expect(a.inOverview).toBe(1)
    expect(a.fieldValues).toBe('{}')
    expect(get('accounts', (f) => f.alias === 'bezny').fields.fieldValues).toBe('{"iban":"CZ65 0800 0000 1920 0014 5399"}')
    expect(JSON.parse(get('account_types', () => true).fields.fields as string)[0].key).toBe('iban')
    expect(get('planned_exceptions', () => true).fields.skip).toBe(1)
    expect('id' in get('notes', () => true).fields).toBe(false)
  })

  it('soubory jen názvem, dlaždice a nastavení s uid', () => {
    const t = get('transactions', (f) => f.alias === 'obed').fields
    expect(t.receiptImage).toBe('r1.jpg')
    expect(t.attachments).toBe('a1.pdf\na2.png')
    const w = JSON.parse(get('dashboard_widgets', () => true).fields.config as string)
    expect(w).toEqual({ accountId: uid('accounts', (f) => f.alias === 'bezny'), title: 'Hlavní' })
    expect(r.settings.calendarAccounts).toBe(`uids:${uid('accounts', (f) => f.alias === 'bezny')},${uid('accounts', (f) => f.alias === 'eura')}`)
    expect(r.settings.budgetStartDay).toBe('15')
    expect('appLock' in r.settings).toBe(false)
    expect(r.counts.transactions).toBe(2)
  })

  it('ZIP bez komprese', async () => {
    const enc = new TextEncoder(), name = enc.encode('data.json'), body = enc.encode('{"a":1}')
    const local = new Uint8Array(30 + name.length + body.length), lv = new DataView(local.buffer)
    lv.setUint32(0, 0x04034b50, true); lv.setUint16(26, name.length, true); local.set(name, 30); local.set(body, 30 + name.length)
    const cen = new Uint8Array(46 + name.length), cv = new DataView(cen.buffer)
    cv.setUint32(0, 0x02014b50, true); cv.setUint32(20, body.length, true); cv.setUint16(28, name.length, true); cen.set(name, 46)
    const end = new Uint8Array(22), ev = new DataView(end.buffer)
    ev.setUint32(0, 0x06054b50, true); ev.setUint16(10, 1, true); ev.setUint32(16, local.length, true)
    const zip = new Uint8Array([...local, ...cen, ...end])
    const files = await unzip(zip)
    expect(new TextDecoder().decode(files.get('data.json'))).toBe('{"a":1}')
  })
})
