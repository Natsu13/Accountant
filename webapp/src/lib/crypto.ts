// Šifrovací formát v1 — přesně podle docs/crypto-format.md, ověřeno vektory docs/crypto-vectors-v1.json
// (stejně jako Kotlin CryptoV1 a Python reference).
import _sodium from 'libsodium-wrappers-sumo'

export class CryptoError extends Error {}

export const VERSION = 1, KIND_RECORD = 1, KIND_WRAP = 2, KIND_FILE = 3, KIND_PUBLIC = 4
export const NONCE = 24, TAG = 16, HEADER = 2 + NONCE, CHUNK = 65536
const SS_ABYTES = 17, SS_TAG_MESSAGE = 0, SS_TAG_FINAL = 3
const KDF_CTX = 'acctkey1'
export const SUBKEY_RECORD = 1, SUBKEY_FILE = 2, SUBKEY_FILE_ID = 3
export const OPS_DEFAULT = 3, MEM_DEFAULT = 64 * 1024 * 1024
const CROCKFORD = '0123456789ABCDEFGHJKMNPQRSTVWXYZ'
export const RK_PREFIX = 'ACCTRK1:'

let S: typeof _sodium
export async function init() {
  await _sodium.ready
  S = _sodium
}

const enc = new TextEncoder()
const dec = new TextDecoder()
export const utf8 = (s: string) => enc.encode(s)
export const fromUtf8 = (b: Uint8Array) => dec.decode(b)

export function concat(...parts: Uint8Array[]): Uint8Array {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0))
  let o = 0
  for (const p of parts) { out.set(p, o); o += p.length }
  return out
}

export const toHex = (b: Uint8Array) => Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('')
export function fromHex(h: string): Uint8Array {
  const out = new Uint8Array(h.length / 2)
  for (let i = 0; i < out.length; i++) out[i] = parseInt(h.substr(i * 2, 2), 16)
  return out
}

export const randomBytes = (n: number) => S.randombytes_buf(n)

// ---------- pomocné ----------

export function pad64(data: Uint8Array): Uint8Array {
  const len = data.length + 1
  const out = new Uint8Array(len + ((64 - (len % 64)) % 64))
  out.set(data)
  out[data.length] = 0x80
  return out
}

export function unpad64(data: Uint8Array): Uint8Array {
  if (data.length === 0 || data.length % 64 !== 0) throw new CryptoError('bad padding')
  let i = data.length - 1
  while (i >= 0 && data[i] === 0) i--
  if (i < 0 || data[i] !== 0x80) throw new CryptoError('bad padding')
  return data.slice(0, i)
}

// ---------- klíče ----------

export interface PasswordKeys { authKey: Uint8Array; kek: Uint8Array }

/** Argon2id → (authKey, kek). Pomalé (záměrně). */
export function derivePassword(password: string, salt: Uint8Array, ops = OPS_DEFAULT, mem = MEM_DEFAULT): PasswordKeys {
  const pw = utf8(password.normalize('NFC'))
  let out: Uint8Array
  try {
    out = S.crypto_pwhash(64, pw, salt, ops, mem, S.crypto_pwhash_ALG_ARGON2ID13)
  } catch {
    throw new CryptoError('pwhash failed (out of memory?)')
  } finally {
    pw.fill(0)
  }
  return { authKey: out.slice(0, 32), kek: out.slice(32, 64) }
}

export const authHash = (authKey: Uint8Array) => S.crypto_hash_sha256(authKey)

export const subkey = (mk: Uint8Array, id: number) => S.crypto_kdf_derive_from_key(32, id, KDF_CTX, mk)

// ---------- obálky ----------

function seal(kind: number, key: Uint8Array, plaintext: Uint8Array, context: string, nonce?: Uint8Array): Uint8Array {
  const n = nonce ?? randomBytes(NONCE)
  const head = new Uint8Array([VERSION, kind])
  const ct = S.crypto_aead_xchacha20poly1305_ietf_encrypt(plaintext, concat(head, utf8(context)), null, n, key)
  return concat(head, n, ct)
}

function open(kind: number, key: Uint8Array, env: Uint8Array, context: string): Uint8Array {
  if (env.length < HEADER + TAG || env[0] !== VERSION || env[1] !== kind) throw new CryptoError('bad envelope')
  try {
    return S.crypto_aead_xchacha20poly1305_ietf_decrypt(null, env.slice(HEADER), concat(env.slice(0, 2), utf8(context)), env.slice(2, HEADER), key)
  } catch {
    throw new CryptoError('decrypt failed')
  }
}

export const recordContext = (vault: string, collection: string, uid: string) => `rec:${vault}:${collection}:${uid}`

export const sealRecord = (mk: Uint8Array, vault: string, collection: string, uid: string, json: Uint8Array, nonce?: Uint8Array) =>
  seal(KIND_RECORD, subkey(mk, SUBKEY_RECORD), pad64(json), recordContext(vault, collection, uid), nonce)

export const openRecord = (mk: Uint8Array, vault: string, collection: string, uid: string, env: Uint8Array) =>
  unpad64(open(KIND_RECORD, subkey(mk, SUBKEY_RECORD), env, recordContext(vault, collection, uid)))

export const wrapKey = (wrappingKey: Uint8Array, mk: Uint8Array, purpose: string, vault: string, nonce?: Uint8Array) =>
  seal(KIND_WRAP, wrappingKey, mk, `wrap:${purpose}:${vault}`, nonce)

export function unwrapKey(wrappingKey: Uint8Array, env: Uint8Array, purpose: string, vault: string): Uint8Array {
  const k = open(KIND_WRAP, wrappingKey, env, `wrap:${purpose}:${vault}`)
  if (k.length !== 32) throw new CryptoError('bad key length')
  return k
}

// ---------- veřejné odkazy ----------

/** Dokument pro veřejný odkaz (faktura): klíč je jen v odkazu (#klíč), server ho nezná. */
export const sealPublic = (key: Uint8Array, id: string, data: Uint8Array, nonce?: Uint8Array) =>
  seal(KIND_PUBLIC, key, pad64(data), `pub:${id}`, nonce)

export const openPublic = (key: Uint8Array, id: string, env: Uint8Array) => unpad64(open(KIND_PUBLIC, key, env, `pub:${id}`))

// ---------- soubory ----------

export const fileId = (mk: Uint8Array, data: Uint8Array) => toHex(S.crypto_generichash(32, data, subkey(mk, SUBKEY_FILE_ID)))

export function sealFile(mk: Uint8Array, data: Uint8Array): [string, Uint8Array] {
  const fid = fileId(mk, data)
  const ad = utf8(`file:${fid}`)
  const { state, header } = S.crypto_secretstream_xchacha20poly1305_init_push(subkey(mk, SUBKEY_FILE))
  const chunks: Uint8Array[] = []
  for (let i = 0; i < data.length; i += CHUNK) chunks.push(data.subarray(i, Math.min(i + CHUNK, data.length)))
  if (chunks.length === 0 || chunks[chunks.length - 1].length === CHUNK) chunks.push(new Uint8Array(0))
  const parts: Uint8Array[] = [new Uint8Array([VERSION, KIND_FILE]), header]
  chunks.forEach((c, i) => parts.push(S.crypto_secretstream_xchacha20poly1305_push(state, c, ad, i === chunks.length - 1 ? SS_TAG_FINAL : SS_TAG_MESSAGE)))
  return [fid, concat(...parts)]
}

export function openFile(mk: Uint8Array, fid: string, blob: Uint8Array): Uint8Array {
  if (blob.length < HEADER + SS_ABYTES || blob[0] !== VERSION || blob[1] !== KIND_FILE) throw new CryptoError('bad file envelope')
  const ad = utf8(`file:${fid}`)
  const parts: Uint8Array[] = []
  let st
  try { st = S.crypto_secretstream_xchacha20poly1305_init_pull(blob.slice(2, HEADER), subkey(mk, SUBKEY_FILE)) } catch { throw new CryptoError('decrypt failed') }
  let pos = HEADER, final = false
  while (pos < blob.length) {
    if (final) throw new CryptoError('data after final chunk')
    const end = Math.min(pos + CHUNK + SS_ABYTES, blob.length)
    let r
    try { r = S.crypto_secretstream_xchacha20poly1305_pull(st, blob.slice(pos, end), ad) } catch { r = false }
    if (!r) throw new CryptoError('decrypt failed')
    pos = end
    parts.push(r.message)
    final = r.tag === SS_TAG_FINAL
  }
  if (!final) throw new CryptoError('truncated file')
  const data = concat(...parts)
  if (fileId(mk, data) !== fid) throw new CryptoError('file id mismatch')
  return data
}

// ---------- klíč pro obnovení ----------

const checksum = (rk: Uint8Array) => S.crypto_generichash(32, rk, null).slice(0, 2)

/** 55 znaků Crockford Base32 ve skupinách po 5, oddělených pomlčkou. */
export function recoveryEncode(rk: Uint8Array): string {
  if (rk.length !== 32) throw new CryptoError('bad key length')
  const data = concat(rk, checksum(rk))
  let s = '', acc = 0, bits = 0
  for (const b of data) {
    acc = (acc << 8) | b
    bits += 8
    while (bits >= 5) { bits -= 5; s += CROCKFORD[(acc >> bits) & 31] }
    acc &= (1 << bits) - 1
  }
  if (bits > 0) s += CROCKFORD[(acc << (5 - bits)) & 31]
  return s.match(/.{1,5}/g)!.join('-')
}

export function recoveryDecode(text: string): Uint8Array {
  let s = text.trim().toUpperCase()
  if (s.startsWith(RK_PREFIX)) s = s.slice(RK_PREFIX.length)
  s = s.replace(/[-\s]/g, '').replace(/I/g, '1').replace(/L/g, '1').replace(/O/g, '0')
  if (s.length !== 55 || [...s].some((c) => !CROCKFORD.includes(c))) throw new CryptoError('bad recovery key')
  const out = new Uint8Array(34)
  let acc = 0, bits = 0, n = 0
  for (const ch of s) {
    acc = (acc << 5) | CROCKFORD.indexOf(ch)
    bits += 5
    if (bits >= 8) { bits -= 8; if (n < 34) out[n++] = (acc >> bits) & 0xff; acc &= (1 << bits) - 1 }
  }
  if (n !== 34 || acc !== 0) throw new CryptoError('bad recovery key')
  const rk = out.slice(0, 32)
  const c = checksum(rk)
  if (c[0] !== out[32] || c[1] !== out[33]) throw new CryptoError('bad recovery key checksum')
  return rk
}

export const recoveryQr = (rk: Uint8Array) => RK_PREFIX + recoveryEncode(rk).replace(/-/g, '')

export const recoveryAuth = (rk: Uint8Array) => S.crypto_generichash(32, utf8('acct-recovery-auth'), rk)

export const fingerprint = (mk: Uint8Array) =>
  toHex(S.crypto_generichash(16, utf8('acct-key-fingerprint'), mk)).toUpperCase().match(/.{4}/g)!.join(' ')

// ---------- base64 (URL-safe bez paddingu, jako aplikace) ----------

export function b64(data: Uint8Array): string {
  let s = ''
  for (let i = 0; i < data.length; i += 0x8000) s += String.fromCharCode(...data.subarray(i, i + 0x8000))
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

export function unb64(text: string): Uint8Array {
  const s = text.replace(/-/g, '+').replace(/_/g, '/')
  const bin = atob(s + '='.repeat((4 - (s.length % 4)) % 4))
  const out = new Uint8Array(bin.length)
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
  return out
}
