import { beforeAll, expect, test, vi } from 'vitest'
import * as C from '../src/lib/crypto'
import { key, type Change } from '../src/lib/api'
vi.hoisted(() => { const s = { getItem: () => null, setItem() {}, removeItem() {} }; Object.assign(globalThis, { sessionStorage: s, localStorage: s }) })
import { Vault, type Session } from '../src/lib/vault.svelte'

// Dvě zařízení proti serveru v paměti: smazání na jednom, úprava na druhém (stejně jako SyncE2ETest.deleteAgainstEdit).
let mk: Uint8Array
beforeAll(async () => { await C.init(); mk = C.randomBytes(32) })

function server() {
  const recs = new Map<string, Change>()
  let seq = 0
  const api = {
    beforePush: null as (() => Promise<void>) | null,
    async changes(_: string, since: number) {
      return { reset: false, hasMore: false, seq, records: [...recs.values()].filter((r) => r.seq > since).sort((a, b) => a.seq - b.seq) }
    },
    async push(_: string, items: { collection: string; uid: string; baseSeq: number; deleted: boolean; data: Uint8Array | null }[]) {
      const hook = api.beforePush; api.beforePush = null
      if (hook) await hook()
      const accepted = new Map<string, number>(), conflicts: Change[] = []
      for (const i of items) {
        const k = key(i.collection, i.uid), cur = recs.get(k)
        if ((cur?.seq ?? 0) !== i.baseSeq) { conflicts.push(cur!); continue }
        recs.set(k, { collection: i.collection, uid: i.uid, seq: ++seq, deleted: i.deleted, data: i.data } as Change)
        accepted.set(k, seq)
      }
      return { accepted, conflicts }
    },
  }
  return { api, device: () => new Vault({ api, vault: 'v', mk } as unknown as Session) }
}

const state = (v: Vault) => [v.all('transactions').map((r) => r.fields.title), v.all('transaction_items').map((r) => r.fields.name), v.pending]
const remove = (v: Vault) => { v.delete('transaction_items', 'i'); v.delete('transactions', 't') }
const edit = (v: Vault) => v.put('transactions', 't', { title: 'nový' })

async function pair() {
  vi.useFakeTimers({ now: 1_000_000 })
  const s = server(), a = s.device(), b = s.device()
  a.put('transactions', 't', { title: 'starý' }); a.put('transaction_items', 'i', { name: 'Káva', transactionId: 't' })
  await a.sync(); await b.sync()
  return { s, a, b }
}
async function settle(a: Vault, b: Vault) { for (let i = 0; i < 2; i++) { await a.sync(); await b.sync() } await a.sync() }

test('smazané dorazí dřív než úprava: pohyb zůstane i s položkou', async () => {
  const { a, b } = await pair()
  remove(b); vi.advanceTimersByTime(20); edit(a)
  await b.sync(); await settle(a, b)
  expect(state(a)).toEqual([['nový'], ['Káva'], 0]); expect(state(b)).toEqual(state(a))
})
test('úprava dorazí dřív než starší smazání', async () => {
  const { a, b } = await pair()
  remove(b); vi.advanceTimersByTime(20); edit(a)
  await settle(a, b)
  expect(state(a)).toEqual([['nový'], ['Káva'], 0]); expect(state(b)).toEqual(state(a))
})
test('úprava dorazí mezi stažením a odesláním smazání', async () => {
  const { s, a, b } = await pair()
  remove(b); vi.advanceTimersByTime(20); edit(a)
  s.api.beforePush = () => a.sync()
  await b.sync(); await settle(a, b)
  expect(state(a)).toEqual([['nový'], ['Káva'], 0]); expect(state(b)).toEqual(state(a))
})
test('novější smazání platí všude', async () => {
  const { a, b } = await pair()
  edit(a); vi.advanceTimersByTime(20); remove(b)
  await settle(a, b)
  expect(state(a)).toEqual([[], [], 0]); expect(state(b)).toEqual(state(a))
})
