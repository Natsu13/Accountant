// Stejné vektory jako Python (server/accountant_server/vectors.py) a Kotlin (CryptoV1VectorsTest).
import { beforeAll, describe, expect, it } from 'vitest'
import v from '../../docs/crypto-vectors-v1.json'
import * as C from '../src/lib/crypto'

const hex = C.fromHex
const mk = hex(v.mk)

beforeAll(async () => { await C.init() })

describe('crypto v1', () => {
  it('password', () => {
    const p = v.password
    const k = C.derivePassword(p.password, hex(p.salt), p.ops, p.mem)
    expect(C.toHex(k.authKey)).toBe(p.authKey)
    expect(C.toHex(k.kek)).toBe(p.kek)
    expect(C.toHex(C.authHash(k.authKey))).toBe(p.authHash)
  })
  it('public doc (vektor z Python serveru)', () => {
    const key = new Uint8Array(32).fill(1)
    const env = C.sealPublic(key, 'AbCdEfGhIjKlMnOpQrStUv', new TextEncoder().encode('{"a":1}'), new Uint8Array(24).fill(2))
    expect(C.toHex(env)).toBe('0104020202020202020202020202020202020202020202020202b74457cd904681cda06161917250799ecdd5f1a835e62b174067bc6e71d1ff989078c5d166044d0d5b6197e88fba383843cf614c2d2713fbcb912e784f956381c5f53eb1f1bc7e61d6b002d79477470f')
    expect(new TextDecoder().decode(C.openPublic(key, 'AbCdEfGhIjKlMnOpQrStUv', env))).toBe('{"a":1}')
    expect(() => C.openPublic(key, 'jine-id-xxxxxxxxxxxx', env)).toThrow()
  })
  it('subkeys', () => {
    expect(C.toHex(C.subkey(mk, 1))).toBe(v.subkeys.record)
    expect(C.toHex(C.subkey(mk, 2))).toBe(v.subkeys.file)
    expect(C.toHex(C.subkey(mk, 3))).toBe(v.subkeys.fileId)
  })
  it('wraps', () => {
    const kek = hex(v.password.kek)
    const env = C.wrapKey(kek, mk, 'password', v.vault, hex(v.wrapPassword.nonce))
    expect(C.toHex(env)).toBe(v.wrapPassword.envelope)
    expect(C.unwrapKey(kek, env, 'password', v.vault)).toEqual(mk)
    expect(() => C.unwrapKey(kek, env, 'recovery', v.vault)).toThrow(C.CryptoError)
    expect(C.unwrapKey(hex(v.wrapRecovery.rk), hex(v.wrapRecovery.envelope), 'recovery', v.vault)).toEqual(mk)
  })
  it('record', () => {
    const r = v.record
    const env = C.sealRecord(mk, v.vault, r.collection, r.uid, C.utf8(r.json), hex(r.nonce))
    expect(C.toHex(env)).toBe(r.envelope)
    expect(C.fromUtf8(C.openRecord(mk, v.vault, r.collection, r.uid, env))).toBe(r.json)
    expect(() => C.openRecord(mk, v.vault, r.collection, 'jine-uid', env)).toThrow(C.CryptoError)
    const bad = env.slice(); bad[bad.length - 1] ^= 1
    expect(() => C.openRecord(mk, v.vault, r.collection, r.uid, bad)).toThrow(C.CryptoError)
  })
  it('pad64', () => {
    for (const p of v.pad64) {
      expect(C.toHex(C.pad64(hex(p.in)))).toBe(p.out)
      expect(C.toHex(C.unpad64(hex(p.out)))).toBe(p.in)
    }
  })
  it('files', () => {
    const f = v.files[0] as { blob: string; plaintext: string; fileId: string }
    const blob = hex(f.blob)
    expect(C.toHex(C.openFile(mk, f.fileId, blob))).toBe(f.plaintext)
    expect(() => C.openFile(mk, f.fileId, blob.slice(0, blob.length - 17))).toThrow(C.CryptoError)
    const big = new Uint8Array((v.files[1] as { length: number }).length).map((_, i) => i % 251)
    const [fid, sealed] = C.sealFile(mk, big)
    expect(fid).toBe(v.files[1].fileId)
    expect(C.openFile(mk, fid, sealed)).toEqual(big)
    const [eid, empty] = C.sealFile(mk, new Uint8Array(0))
    expect(C.openFile(mk, eid, empty).length).toBe(0)
    expect(sealed.length).toBe(C.HEADER + big.length + 3 * 17)
  })
  it('recovery key', () => {
    const r = v.recoveryKey
    const rk = hex(r.rk)
    expect(C.recoveryEncode(rk)).toBe(r.text)
    expect(C.recoveryQr(rk)).toBe(r.qr)
    expect(C.recoveryDecode(r.text.toLowerCase().replace(/1/g, 'l').replace(/0/g, 'o'))).toEqual(rk)
    expect(C.recoveryDecode(r.qr)).toEqual(rk)
    expect(C.toHex(C.recoveryAuth(rk))).toBe(r.recoveryAuth)
    const wrong = (r.text[0] === 'Z' ? 'Y' : 'Z') + r.text.slice(1)
    expect(() => C.recoveryDecode(wrong)).toThrow(C.CryptoError)
  })
  it('base64', () => {
    const d = C.randomBytes(100)
    expect(C.unb64(C.b64(d))).toEqual(d)
  })
})
