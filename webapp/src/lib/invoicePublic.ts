// Veřejný odkaz na fakturu z webu (stejné jako InvoicePublisher v aplikaci).
import type { Finance } from './finance'
import { fromEpochDay } from './dates'
import * as C from './crypto'
import { app } from './state.svelte'
import { fieldsOf, put } from './records'
import { qrDataUri, todayEpoch } from './invoices'

// ---------- veřejný odkaz (jako InvoicePublisher v aplikaci) ----------
// Faktura se vykreslí, zašifruje náhodným klíčem a nahraje na server. Klíč je jen v odkazu za # a v (šifrovaných) polích faktury.

export function publicLink(f: Record<string, unknown>): string | null {
  if (!f.publicId || !f.publicKey || !app.session) return null
  return `${app.session.server.replace(/\/$/, '')}/f/${f.publicId}#${f.publicKey}`
}

/** Konec platnosti pro server: začátek dne po [lastDay] (místní čas), unix sekundy. */
const expiresOf = (lastDay: unknown) => {
  if (lastDay == null) return null
  const x = fromEpochDay(Number(lastDay) + 1)
  return Math.floor(new Date(x.y, x.m - 1, x.d).getTime() / 1000)
}

async function sha256(text: string) {
  const h = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)))
  return [...h].map((b) => b.toString(16).padStart(2, '0')).join('')
}

/** Nahraje dokument, když se od posledního nahrání z tohoto prohlížeče změnil (nebo [force]). Vrací, jestli nahrál. */
export async function uploadPublic(fin: Finance, uid: string, comma: boolean, force: boolean): Promise<boolean> {
  const f = fieldsOf('invoices', uid)
  const s = app.session
  if (!s || !f.publicId || !f.publicKey) return false
  const payload = fin.model.invoicePublicPayload(uid, todayEpoch(), comma, qrDataUri)
  if (!payload) return false
  const expires = expiresOf(f.publicExpires)
  const id = String(f.publicId), key = 'inv.pub.' + id
  const hash = await sha256(payload + ':' + expires)
  if (!force && localStorage.getItem(key) === hash) return false
  await C.init()
  const text = JSON.stringify({ ...JSON.parse(payload), updated: Date.now() })
  await s.api.putPublic(s.vault, id, C.sealPublic(C.unb64(String(f.publicKey)), id, new TextEncoder().encode(text)), expires)
  localStorage.setItem(key, hash)
  return true
}

export async function createPublic(fin: Finance, uid: string, comma: boolean) {
  await C.init()
  put('invoices', uid, { ...fieldsOf('invoices', uid), publicId: C.b64(C.randomBytes(16)), publicKey: C.b64(C.randomBytes(32)) })
  await uploadPublic(fin, uid, comma, true)
}

export async function setPublicExpiry(fin: Finance, uid: string, lastDay: number | null, comma: boolean) {
  put('invoices', uid, { ...fieldsOf('invoices', uid), publicExpires: lastDay })
  await uploadPublic(fin, uid, comma, true)
}

/** Zruší odkaz: smaže dokument na serveru a zapomene klíč. */
export async function revokePublic(uid: string) {
  const f = fieldsOf('invoices', uid)
  const s = app.session
  if (s && f.publicId) await s.api.deletePublic(s.vault, String(f.publicId))
  if (f.publicId) localStorage.removeItem('inv.pub.' + f.publicId)
  put('invoices', uid, { ...f, publicId: '', publicKey: '', publicExpires: null })
}
