// Import zálohy z aplikace (BackupManager.exportZip): ZIP s data.json + receipts/, nebo starší JSON (fotky v Base64).
// Řádky s číselnými id se převedou na záznamy synchronizace stejně jako v aplikaci (RecordCodec.exportValue):
// odkazy → uid, cesty k souborům → jen název, logické hodnoty → 1/0, seznamy a mapy → JSON text.
import type { Fields } from './merge'
import type { Vault } from './vault.svelte'
import { SETTINGS_UID } from './finance'

/** Pole zálohy → kolekce synchronizace (SyncSchema.TABLES, pořadí rodiče před dětmi). */
export const BACKUP_TABLES: [string, string][] = [
  ['accountTypes', 'account_types'], ['accounts', 'accounts'], ['categories', 'categories'], ['persons', 'persons'], ['notes', 'notes'],
  ['planned', 'planned'], ['transactions', 'transactions'], ['transactionItems', 'transaction_items'], ['debtImports', 'debt_imports'],
  ['debtItems', 'debt_items'], ['debtSubItems', 'debt_sub_items'], ['debtHistory', 'debt_history'], ['plannedSubItems', 'planned_sub_items'],
  ['plannedExceptions', 'planned_exceptions'], ['priceChanges', 'planned_price_changes'], ['goals', 'goals'], ['trips', 'trips'], ['dashboard', 'dashboard_widgets'],
  ['invoiceSuppliers', 'invoice_suppliers'], ['invoiceSeries', 'invoice_series'],
  ['invoiceClients', 'invoice_clients'], ['invoices', 'invoices'], ['invoiceItems', 'invoice_items'], ['receivedDocs', 'received_docs'],
  ['loans', 'loans'], ['loanEvents', 'loan_events'], ['meters', 'meters'], ['meterReadings', 'meter_readings'], ['vouchers', 'vouchers'], ['priceItems', 'price_items'],
]

/** SyncSchema.REFS */
const REFS: Record<string, Record<string, string>> = {
  accounts: { typeId: 'account_types' },
  transactions: { accountId: 'accounts', toAccountId: 'accounts', categoryId: 'categories', plannedId: 'planned' },
  transaction_items: { transactionId: 'transactions', categoryId: 'categories' },
  categories: { parentId: 'categories' },
  debt_items: { personId: 'persons', relatedItemId: 'debt_items', importId: 'debt_imports' },
  debt_sub_items: { debtItemId: 'debt_items' },
  debt_history: { personId: 'persons', itemId: 'debt_items' },
  debt_imports: { personId: 'persons' },
  planned: { accountId: 'accounts', toAccountId: 'accounts', categoryId: 'categories', followsPlanId: 'planned' },
  planned_sub_items: { plannedId: 'planned' },
  planned_exceptions: { plannedId: 'planned' },
  planned_price_changes: { plannedId: 'planned' },
  goals: { accountId: 'accounts' },
  invoice_suppliers: { defaultAccountId: 'accounts' },
  invoice_series: { supplierId: 'invoice_suppliers' },
  invoices: {
    supplierId: 'invoice_suppliers', seriesId: 'invoice_series', clientId: 'invoice_clients',
    bankAccountId: 'accounts', relatedInvoiceId: 'invoices', paymentTxId: 'transactions',
    repeatPlannedId: 'planned', plannedId: 'planned',
  },
  invoice_items: { invoiceId: 'invoices' },
  received_docs: { supplierId: 'invoice_suppliers', transactionId: 'transactions' },
  loan_events: { loanId: 'loans' },
  meter_readings: { meterId: 'meters' },
}
const WIDGET_CONFIG_REFS: Record<string, string> = { accountId: 'accounts', noteId: 'notes', personId: 'persons', tripId: 'trips' }
const FILE_COLUMNS: Record<string, string[]> = { transactions: ['receiptImage'], debt_items: ['receiptImage'], debt_imports: ['storedPath'] }
const FILE_LIST_COLUMNS: Record<string, string[]> = { transactions: ['attachments'] }
/** SharedSync.SHARED_KEYS */
export const SHARED_KEYS = ['defaultCurrency', 'decimalMode', 'budgetStartDay', 'accountGroup', 'accountSort', 'autoRates', 'ratesPer100',
  'totalGreen', 'totalRed', 'thresholdsSet', 'optimistic', 'reminderDays', 'calendarAccounts', 'appIcon', 'closedMonths', 'dismissedAlerts', 'dailyAccounts', 'dailyReserve', 'vatRates']

export interface BackupRecord { collection: string; uid: string; fields: Fields }
export interface ParsedBackup { records: BackupRecord[]; settings: Record<string, string>; images: Map<string, Uint8Array>; counts: Record<string, number>; exportedAt: number | null }

const baseName = (p: string) => p.split(/[\\/]/).pop() ?? p

/** Převod dat zálohy na záznamy; [newUid] dává nová uid (v testu deterministická). */
export function toRecords(data: any, newUid: () => string = () => crypto.randomUUID()): Omit<ParsedBackup, 'images'> {
  const uids = new Map<string, string>()
  const uidOf = (table: string, id: unknown): string | null => {
    if (id == null) return null
    const k = `${table}/${id}`
    let u = uids.get(k)
    if (!u) { u = newUid(); uids.set(k, u) }
    return u
  }
  // nejdřív uid všech existujících řádků (odkaz na neexistující řádek → null, jako v aplikaci)
  const exists = new Set<string>()
  for (const [key, table] of BACKUP_TABLES) for (const r of data[key] ?? []) { exists.add(`${table}/${r.id}`); uidOf(table, r.id) }
  const ref = (table: string, id: unknown) => (id != null && exists.has(`${table}/${id}`) ? uidOf(table, id) : null)

  const records: BackupRecord[] = [], counts: Record<string, number> = {}
  for (const [key, table] of BACKUP_TABLES) {
    const rows: any[] = data[key] ?? []
    counts[table] = rows.length
    for (const r of rows) {
      const f: Fields = {}
      for (const [col, v] of Object.entries(r)) {
        if (col === 'id') continue
        const target = REFS[table]?.[col]
        if (target) f[col] = ref(target, v)
        else if (v == null) f[col] = null
        else if (FILE_COLUMNS[table]?.includes(col)) f[col] = baseName(String(v))
        else if (FILE_LIST_COLUMNS[table]?.includes(col)) f[col] = String(v).split('\n').filter((x) => x.trim()).map(baseName).join('\n')
        else if (table === 'dashboard_widgets' && col === 'config') {
          const c: Record<string, unknown> = typeof v === 'string' ? (() => { try { return JSON.parse(v) } catch { return {} } })() : (v as object)
          const out: Record<string, unknown> = {}
          for (const [k, x] of Object.entries(c)) {
            const t = WIDGET_CONFIG_REFS[k]
            if (k === 'accounts' && String(x).startsWith('ids:'))
              out[k] = 'uids:' + String(x).slice(4).split(',').map((y) => ref('accounts', Number(y))).filter(Boolean).join(',')
            else if (!t) out[k] = x
            else { const u = ref(t, Number(x)); if (u) out[k] = u }
          }
          f[col] = JSON.stringify(out)
        } else if (typeof v === 'boolean') f[col] = v ? 1 : 0
        else if (typeof v === 'object') f[col] = JSON.stringify(v)
        else f[col] = v as Fields[string]
      }
      records.push({ collection: table, uid: uidOf(table, r.id)!, fields: f })
    }
  }
  const settings: Record<string, string> = {}
  for (const k of SHARED_KEYS) {
    let v = data.settings?.[k]
    if (v == null) continue
    if ((k === 'calendarAccounts' || k === 'dailyAccounts') && String(v).startsWith('ids:'))
      v = 'uids:' + String(v).slice(4).split(',').map((x) => ref('accounts', Number(x))).filter(Boolean).join(',')
    settings[k] = String(v)
  }
  return { records, settings, counts, exportedAt: typeof data.exportedAt === 'number' ? data.exportedAt : null }
}

// ---------- ZIP (jen čtení: uložené a deflate položky) ----------

async function inflateRaw(b: Uint8Array): Promise<Uint8Array> {
  const s = new Blob([b as BlobPart]).stream().pipeThrough(new DecompressionStream('deflate-raw'))
  return new Uint8Array(await new Response(s).arrayBuffer())
}

export async function unzip(buf: Uint8Array): Promise<Map<string, Uint8Array>> {
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength)
  let eocd = -1
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 65535); i--) if (dv.getUint32(i, true) === 0x06054b50) { eocd = i; break }
  if (eocd < 0) throw new Error('Soubor není ZIP')
  const n = dv.getUint16(eocd + 10, true)
  let p = dv.getUint32(eocd + 16, true)
  const out = new Map<string, Uint8Array>(), dec = new TextDecoder()
  for (let i = 0; i < n; i++) {
    if (dv.getUint32(p, true) !== 0x02014b50) throw new Error('Poškozený ZIP')
    const method = dv.getUint16(p + 10, true), size = dv.getUint32(p + 20, true)
    const nameLen = dv.getUint16(p + 28, true), extraLen = dv.getUint16(p + 30, true), commentLen = dv.getUint16(p + 32, true)
    const local = dv.getUint32(p + 42, true)
    const name = dec.decode(buf.subarray(p + 46, p + 46 + nameLen))
    p += 46 + nameLen + extraLen + commentLen
    if (name.endsWith('/')) continue
    const start = local + 30 + dv.getUint16(local + 26, true) + dv.getUint16(local + 28, true)
    const raw = buf.subarray(start, start + size)
    if (method === 0) out.set(name, raw)
    else if (method === 8) out.set(name, await inflateRaw(raw))
    else throw new Error(`Nepodporovaná komprese v ZIPu (${method})`)
  }
  return out
}

/** Načte soubor zálohy (BackupManager.read). */
export async function parseBackup(bytes: Uint8Array): Promise<ParsedBackup> {
  const dec = new TextDecoder()
  if (bytes[0] === 0x50 && bytes[1] === 0x4b) {
    const files = await unzip(bytes)
    const data = files.get('data.json')
    if (!data) throw new Error('V ZIPu chybí data.json')
    const images = new Map<string, Uint8Array>()
    for (const [k, v] of files) if (k.startsWith('receipts/')) images.set(baseName(k), v)
    return { ...toRecords(JSON.parse(dec.decode(data))), images }
  }
  const data = JSON.parse(dec.decode(bytes))
  const images = new Map<string, Uint8Array>()
  for (const [k, v] of Object.entries((data.receipts ?? {}) as Record<string, string>))
    images.set(baseName(k), Uint8Array.from(atob(v), (c) => c.charCodeAt(0)))
  return { ...toRecords(data), images }
}

/** Nahradí data trezoru zálohou (BackupManager.restore: vše, nebo nic). Fotky se nahrají jako první – bez sítě se nic nesmaže. */
export async function applyBackup(v: Vault, b: ParsedBackup, progress: (text: string) => void = () => {}, files = true) {
  let i = 0
  // server bez synchronizace souborů: obnoví se jen data
  for (const [name, data] of files ? b.images : new Map<string, Uint8Array>()) {
    progress(`Nahrávám přílohy ${++i}/${b.images.size}`)
    await v.uploadFile(name, data)
  }
  progress('Nahrazuji data')
  for (const [, table] of BACKUP_TABLES) for (const r of v.all(table)) v.delete(table, r.uid)
  for (const r of b.records) v.put(r.collection, r.uid, r.fields)
  if (Object.keys(b.settings).length) v.put('shared', SETTINGS_UID, { ...(v.get('shared', SETTINGS_UID)?.fields ?? {}), ...b.settings })
  progress('Odesílám na server')
  await v.sync()
}

// ---------- export (BackupManager.exportZip): ZIP s data.json + receipts/ ----------

const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0 } return t })()
export function crc32(b: Uint8Array): number { let c = 0xffffffff; for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0 }

/** ZIP bez komprese (fotky se stejně nezmenší); data.json se zabalí deflate, když to prohlížeč umí. */
export async function zip(files: [string, Uint8Array][]): Promise<Uint8Array> {
  const enc = new TextEncoder(), parts: Uint8Array[] = [], central: Uint8Array[] = []
  let offset = 0
  const now = new Date()
  const dosTime = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1)
  const dosDate = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate()
  for (const [name, data] of files) {
    let body = data, method = 0
    if (name.endsWith('.json') && typeof CompressionStream !== 'undefined') {
      const s = new Blob([data as BlobPart]).stream().pipeThrough(new CompressionStream('deflate-raw'))
      body = new Uint8Array(await new Response(s).arrayBuffer()); method = 8
    }
    const n = enc.encode(name), crc = crc32(data)
    const h = new DataView(new ArrayBuffer(30))
    h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint16(6, 0x0800, true); h.setUint16(8, method, true)
    h.setUint16(10, dosTime, true); h.setUint16(12, dosDate, true); h.setUint32(14, crc, true)
    h.setUint32(18, body.length, true); h.setUint32(22, data.length, true); h.setUint16(26, n.length, true)
    parts.push(new Uint8Array(h.buffer), n, body)
    const c = new DataView(new ArrayBuffer(46))
    c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint16(8, 0x0800, true); c.setUint16(10, method, true)
    c.setUint16(12, dosTime, true); c.setUint16(14, dosDate, true); c.setUint32(16, crc, true); c.setUint32(20, body.length, true)
    c.setUint32(24, data.length, true); c.setUint16(28, n.length, true); c.setUint32(42, offset, true)
    central.push(new Uint8Array(c.buffer), n)
    offset += 30 + n.length + body.length
  }
  const cdSize = central.reduce((a, b) => a + b.length, 0)
  const e = new DataView(new ArrayBuffer(22))
  e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true)
  e.setUint32(12, cdSize, true); e.setUint32(16, offset, true)
  const all = [...parts, ...central, new Uint8Array(e.buffer)]
  const out = new Uint8Array(all.reduce((a, b) => a + b.length, 0))
  let p = 0
  for (const a of all) { out.set(a, p); p += a.length }
  return out
}

/** Záloha ve formátu aplikace: data.json (WebModel.backupJson) a všechny soubory trezoru do receipts/. */
export async function exportBackup(v: Vault, backupJson: (settings: string) => string, progress: (text: string) => void = () => {}): Promise<Uint8Array> {
  const shared = (v.get('shared', SETTINGS_UID)?.fields ?? {}) as Record<string, unknown>
  const settings: Record<string, string> = {}
  for (const k of SHARED_KEYS) if (shared[k] != null) settings[k] = String(shared[k])
  const files: [string, Uint8Array][] = [['data.json', new TextEncoder().encode(backupJson(JSON.stringify(settings)))]]
  const names = [...new Set(v.all('files').map((r) => String(r.fields.name ?? '')).filter(Boolean))]
  let i = 0
  for (const name of names) {
    progress(`Stahuji přílohy ${++i}/${names.length}`)
    try { const d = await v.loadFile(name); if (d) files.push([`receipts/${baseName(name)}`, d]) } catch (e) { console.warn('soubor', name, e) }
  }
  progress('Balím ZIP')
  return zip(files)
}
