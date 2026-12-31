// Přihlášení a data trezoru: v paměti + šifrovaná kopie v IndexedDB (offline, rychlý start).
// Pravidla synchronizace jako v aplikaci (SyncEngine): slučování po polích, smazání vs. úprava → novější vyhraje.
import * as C from './crypto'
import { Api, ApiError, key, type Change, type Tokens } from './api'
import { CHILDREN, DELETED_TOGETHER_MS, deleteWins, mergeFields, parentsFirst, SHOPPING_UID, type Fields } from './merge'
import * as idb from './idb'

export interface Rec {
  collection: string
  uid: string
  seq: number
  time: number
  fields: Fields
  /** Poslední verze ze serveru (základ pro slučování). */
  base: Fields | null
  dirty: boolean
  deleted: boolean
}

const SS = sessionStorage
/** Co přežije zavření okna: přihlášení (tokeny) a zabalený klíč – jen se „Zapamatovat zařízení“. Klíč trezoru nikdy. */
const KEYS = ['server', 'email', 'vault', 'access', 'refresh', 'kdf', 'wrap']
const P = 'acc.'
const remembered = () => localStorage.getItem(P + 'vault') != null
const store = () => (remembered() ? localStorage : SS)
const read = (k: string) => (remembered() ? localStorage.getItem(P + k) : SS.getItem(k))

/** Zapsaný konflikt (jako sync_conflicts v aplikaci): pole, ponechané a přepsané hodnoty (JSON). */
export interface Conflict { ts: number; table: string; uid: string; fields: string; kept: string; lost: string }

export interface Locked { server: string; email: string }

export class Session {
  api: Api
  constructor(public server: string, public email: string, public vault: string, public mk: Uint8Array, tokens: Tokens) {
    this.api = new Api(server, tokens, (t) => { const st = store(), pre = st === SS ? '' : P; st.setItem(pre + 'access', t.access); st.setItem(pre + 'refresh', t.refresh) })
  }

  /** Přihlášení se uloží do sessionStorage (do zavření karty), s [remember] do localStorage. Klíč trezoru jen do sessionStorage. */
  private save(t: Tokens, kdf: string, wrap: string, remember: boolean) {
    Session.clear()
    const st = remember ? localStorage : SS, pre = remember ? P : ''
    const v: Record<string, string> = { server: this.server, email: this.email, vault: this.vault, access: t.access, refresh: t.refresh, kdf, wrap }
    for (const k of KEYS) st.setItem(pre + k, v[k])
    SS.setItem('mk', C.toHex(this.mk))
  }

  static restore(): Session | null {
    const v = KEYS.map(read), mk = SS.getItem('mk')
    if (v.some((x) => x == null) || !mk) return null
    return new Session(v[0]!, v[1]!, v[2]!, C.fromHex(mk), { access: v[3]!, refresh: v[4]! })
  }

  /** Přihlášení je uložené, ale klíč ne (zamčeno, nebo nové okno zapamatovaného zařízení) → stačí heslo, bez serveru. */
  static locked(): Locked | null {
    const v = KEYS.map(read)
    return v.every((x) => x != null) && !SS.getItem('mk') ? { server: v[0]!, email: v[1]! } : null
  }

  /** Odemknutí heslem: klíč trezoru se rozbalí z uloženého obalu, nic se neposílá na server. */
  static async unlock(password: string): Promise<Session> {
    await C.init()
    const v = KEYS.map(read)
    const kdf = JSON.parse(v[5]!)
    const keys = C.derivePassword(password, C.unb64(kdf.salt), Number(kdf.ops), Number(kdf.mem))
    const mk = C.unwrapKey(keys.kek, C.unb64(v[6]!), 'password', v[2]!)
    SS.setItem('mk', C.toHex(mk))
    return new Session(v[0]!, v[1]!, v[2]!, mk, { access: v[3]!, refresh: v[4]! })
  }

  /** Odhlášení ze zamčeného stavu: zrušit přihlášení na serveru (když jde) a smazat šifrovanou offline kopii. */
  static async forget() {
    const v = KEYS.map(read)
    if (v[0] && v[3] && v[4]) try { await new Api(v[0], { access: v[3], refresh: v[4] }).logout() } catch { /* offline */ }
    if (v[2]) await idb.deleteDb(dbName(v[2]))
    Session.clear()
  }

  /** Klíče ze současného hesla; ověří se rozbalením uloženého klíče trezoru. */
  private checkPassword(password: string): C.PasswordKeys {
    const kdf = JSON.parse(read('kdf')!)
    const keys = C.derivePassword(password, C.unb64(kdf.salt), Number(kdf.ops), Number(kdf.mem))
    try { C.unwrapKey(keys.kek, C.unb64(read('wrap')!), 'password', this.vault) } catch { throw new Error('Současné heslo nesedí.') }
    return keys
  }

  /** Důkaz hesla pro server (potvrzení citlivé akce). */
  async authKey(password: string): Promise<string> {
    await C.init()
    return C.b64(this.checkPassword(password).authKey)
  }

  /**
   * Změna hesla (PUT /v1/account/password): staré heslo se ověří rozbalením uloženého klíče, klíč trezoru se zabalí
   * novým heslem. Hlavní klíč se nemění, data zůstanou; ostatní zařízení server odhlásí.
   */
  async changePassword(current: string, next: string) {
    await C.init()
    const cur = this.checkPassword(current)
    const salt = C.randomBytes(16)
    const keys = C.derivePassword(next, salt)
    const acc = await this.api.account()
    const ids: string[] = (acc.vaults ?? []).map((v: { id: string }) => v.id)
    if (ids.some((id) => id !== this.vault)) throw new Error('Účet má víc trezorů – heslo změň v aplikaci.')
    const wrap = C.b64(C.wrapKey(keys.kek, this.mk, 'password', this.vault))
    const newKdf = { alg: 'argon2id13', ops: C.OPS_DEFAULT, mem: C.MEM_DEFAULT, salt: C.b64(salt) }
    await this.api.changePassword({ currentAuthKey: C.b64(cur.authKey), authKey: C.b64(keys.authKey), kdf: newKdf, wraps: [{ vaultId: this.vault, wrap }] })
    const st = store(), pre = st === SS ? '' : P
    st.setItem(pre + 'kdf', JSON.stringify({ salt: newKdf.salt, ops: newKdf.ops, mem: newKdf.mem }))
    st.setItem(pre + 'wrap', wrap)
  }

  /** Zamknout: zapomenout klíč trezoru (přihlášení zůstává). */
  static lock() { SS.removeItem('mk') }

  static clear() {
    for (const k of [...KEYS, 'mk']) SS.removeItem(k)
    for (const k of KEYS) localStorage.removeItem(P + k)
  }

  /**
   * Zapomenuté heslo (SyncAuth.recover): klíčem pro obnovení se odemknou klíče trezorů a zabalí novým heslem.
   * Server pak ukončí všechna přihlášení; přihlásit se je potřeba znovu novým heslem.
   */
  static async recover(server: string, email: string, recoveryKey: string, newPassword: string) {
    await C.init()
    let rk: Uint8Array
    try { rk = C.recoveryDecode(recoveryKey) } catch { throw new Error('Klíč pro obnovení má špatný tvar – zkontroluj, že je opsaný celý (11 skupin po 5 znacích).') }
    const api0 = new Api(server)
    const res = await api0.recover(email, C.recoveryAuth(rk), 'Web (obnovení)')
    const salt = C.randomBytes(16)
    const keys = C.derivePassword(newPassword, salt)
    const wraps = (res.vaults as { id: string; wrapRecovery: string | null }[]).map((v) => {
      if (!v.wrapRecovery) throw new Error('Trezor nemá klíč pro obnovení – heslo tak obnovit nejde.')
      const mk = C.unwrapKey(rk, C.unb64(v.wrapRecovery), 'recovery', v.id)
      return { vaultId: v.id, wrap: C.b64(C.wrapKey(keys.kek, mk, 'password', v.id)) }
    })
    const api = new Api(server, { access: res.accessToken, refresh: res.refreshToken ?? '' })
    await api.changePassword({ authKey: C.b64(keys.authKey), kdf: { alg: 'argon2id13', ops: C.OPS_DEFAULT, mem: C.MEM_DEFAULT, salt: C.b64(salt) }, wraps })
    Session.clear()
  }

  static async login(server: string, email: string, password: string, totp: string | null, remember = false): Promise<Session> {
    await C.init()
    const api = new Api(server)
    const kdf = (await api.prelogin(email)).kdf
    const keys = C.derivePassword(password, C.unb64(kdf.salt), Number(kdf.ops), Number(kdf.mem))
    const res = await api.login(email, keys.authKey, totp, 'Web')
    const v = res.vaults[0]
    const mk = C.unwrapKey(keys.kek, C.unb64(v.wrapPassword), 'password', v.id)
    const tokens = { access: res.accessToken, refresh: res.refreshToken }
    localStorage.setItem('lastServer', server); localStorage.setItem('lastEmail', email)
    const s = new Session(server, email, v.id, mk, tokens)
    s.save(tokens, JSON.stringify({ salt: kdf.salt, ops: kdf.ops, mem: kdf.mem }), v.wrapPassword, remember)
    return s
  }
}

const dbName = (vault: string) => `accountant-${vault}`

export class Vault {
  private recs = new Map<string, Rec>()
  private cursor = 0
  private db: IDBDatabase | null = null
  private toPersist = new Set<string>()
  private running: Promise<void> | null = null

  /** Mění se po každé změně dat; komponenty podle něj přepočítávají. */
  version = $state(0)
  syncing = $state(false)
  lastSync = $state<number | null>(null)
  lastError = $state<string | null>(null)
  conflicts = $state(0)
  /** Posledních 200 konfliktů (nejnovější první); offline kopie je šifrovaná. */
  conflictLog = $state<Conflict[]>([])
  loaded = $state(false)
  /** Server odmítl přihlášení (vypršelo / zrušené zařízení) → je potřeba se přihlásit znovu. */
  authFailed = $state(false)

  constructor(public session: Session) {}

  // ---------- čtení ----------

  all(collection: string): Rec[] {
    const out: Rec[] = []
    for (const r of this.recs.values()) if (r.collection === collection && !r.deleted) out.push(r)
    return out
  }
  get(collection: string, uid: string | null | undefined): Rec | undefined {
    if (!uid) return undefined
    const r = this.recs.get(key(collection, uid))
    return r && !r.deleted ? r : undefined
  }
  get pending() { let n = 0; for (const r of this.recs.values()) if (r.dirty) n++; return n }

  // ---------- úpravy ----------

  put(collection: string, uid: string, fields: Fields) {
    const k = key(collection, uid)
    const old = this.recs.get(k)
    this.set(k, { collection, uid, seq: old?.seq ?? 0, time: Date.now(), fields, base: old?.base ?? null, dirty: true, deleted: false })
    this.changed()
  }

  delete(collection: string, uid: string) {
    const k = key(collection, uid)
    const old = this.recs.get(k)
    if (!old) return
    this.set(k, { ...old, time: Date.now(), dirty: true, deleted: true })
    this.changed()
  }

  // Místní změnu hned uložit do offline kopie (jinak by ji zavření stránky před synchronizací ztratilo) a brzy odeslat.
  private saveTimer: ReturnType<typeof setTimeout> | undefined
  private syncTimer: ReturnType<typeof setTimeout> | undefined
  private changed() {
    clearTimeout(this.saveTimer)
    this.saveTimer = setTimeout(() => this.persist().catch((e) => console.warn(e)), 150)
    clearTimeout(this.syncTimer)
    this.syncTimer = setTimeout(() => this.sync().catch(() => {}), 2000)
  }

  private set(k: string, r: Rec | null) {
    if (r) this.recs.set(k, r); else this.recs.delete(k)
    this.toPersist.add(k)
    this.version++
  }

  // ---------- offline kopie ----------

  async open() {
    await C.init()
    try {
      this.db = await idb.openDb(dbName(this.session.vault))
      this.cursor = Number((await idb.getOne(this.db, 'meta', 'cursor')) ?? 0)
      const cl = await idb.getOne(this.db, 'meta', 'conflicts')
      if (cl) try { this.conflictLog = JSON.parse(C.fromUtf8(C.openRecord(this.session.mk, this.session.vault, 'local', 'conflicts', cl))) } catch { /* jiný klíč */ }
      for (const [k, env] of await idb.getAll(this.db, 'recs')) {
        try { this.recs.set(k, JSON.parse(C.fromUtf8(C.openRecord(this.session.mk, this.session.vault, 'local', k, env)))) } catch { /* jiný klíč */ }
      }
    } catch (e) {
      console.warn('IndexedDB nedostupná', e)
    }
    this.loaded = this.recs.size > 0
    this.version++
  }

  private logConflict(table: string, uid: string, fields: string[], kept: string, lost: string) {
    this.conflictLog = [{ ts: Date.now(), table, uid, fields: fields.join(','), kept, lost }, ...this.conflictLog].slice(0, 200)
    this.saveConflicts()
  }
  private saveConflicts() {
    if (this.db) void idb.write(this.db, 'meta', [['conflicts', C.sealRecord(this.session.mk, this.session.vault, 'local', 'conflicts', C.utf8(JSON.stringify(this.conflictLog)))]])
  }
  /** Rozdělaná práce jen v tomhle prohlížeči (třeba nákup); uložená šifrovaně jako ostatní offline data. */
  async loadLocal(name: string): Promise<string | null> {
    if (!this.db) return null
    try {
      const v = await idb.getOne(this.db, 'meta', 'draft:' + name)
      return v ? C.fromUtf8(C.openRecord(this.session.mk, this.session.vault, 'local', 'draft:' + name, v)) : null
    } catch { return null }
  }
  saveLocal(name: string, text: string) {
    if (this.db) void idb.write(this.db, 'meta', [['draft:' + name, C.sealRecord(this.session.mk, this.session.vault, 'local', 'draft:' + name, C.utf8(text))]])
  }
  clearConflicts() { this.conflictLog = []; this.conflicts = 0; this.saveConflicts() }

  private async persist() {
    if (!this.db || this.toPersist.size === 0) return
    const puts: [string, Uint8Array][] = []
    const dels: string[] = []
    for (const k of this.toPersist) {
      const r = this.recs.get(k)
      if (r) puts.push([k, C.sealRecord(this.session.mk, this.session.vault, 'local', k, C.utf8(JSON.stringify(r)))])
      else dels.push(k)
    }
    this.toPersist.clear()
    await idb.write(this.db, 'recs', puts, dels)
    await idb.write(this.db, 'meta', [['cursor', this.cursor]])
  }

  /** Odhlášení: smaže offline kopii. */
  async wipe() {
    this.db?.close()
    await idb.deleteDb(dbName(this.session.vault))
  }

  // ---------- synchronizace ----------

  sync(): Promise<void> {
    if (this.running) return this.running
    this.running = this.doSync().finally(() => { this.running = null })
    return this.running
  }

  private async doSync() {
    this.syncing = true
    try {
      await this.pull()
      for (let i = 0; i < 5; i++) if ((await this.push()) === 0) break
      this.lastSync = Date.now()
      this.lastError = null
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) this.authFailed = true
      this.lastError = e instanceof ApiError ? (e.status === 401 ? 'Přihlášení vypršelo, přihlas se znovu' : `${e.status}: ${e.message}`)
        : e instanceof TypeError ? 'Server není dostupný (pracuješ offline)' : String((e as Error)?.message ?? e)
    } finally {
      this.syncing = false
      this.loaded = true
      await this.persist().catch((e) => console.warn(e))
      this.version++
    }
  }

  private async pull() {
    let since = this.cursor, full = false
    const seen = new Set<string>()
    for (;;) {
      const page = await this.session.api.changes(this.session.vault, since)
      if (page.reset) { since = 0; full = true; seen.clear(); continue }
      for (const ch of parentsFirst(page.records)) { seen.add(key(ch.collection, ch.uid)); this.applyRemote(ch) }
      since = page.hasMore ? page.records[page.records.length - 1].seq : Math.max(page.seq, page.records.at(-1)?.seq ?? 0)
      if (!page.hasMore) break
    }
    if (full) for (const [k, r] of [...this.recs]) if (!seen.has(k) && !r.dirty) this.set(k, null)
    this.cursor = since
  }

  private decode(ch: Change): [number, Fields] {
    const o = JSON.parse(C.fromUtf8(C.openRecord(this.session.mk, this.session.vault, ch.collection, ch.uid, ch.data!)))
    if (o.v !== 1) throw new Error(`neznámá verze záznamu ${o.v}`)
    return [Number(o.t ?? 0), o.f]
  }

  private applyRemote(ch: Change) {
    const k = key(ch.collection, ch.uid)
    const local = this.recs.get(k)
    const base = { collection: ch.collection, uid: ch.uid, seq: ch.seq }
    if (ch.deleted || !ch.data) {
      if (!local || !local.dirty || local.deleted) this.set(k, null)
      else { this.set(k, { ...local, seq: ch.seq, base: null }); this.keepChildren(ch.collection, ch.uid); this.logConflict(ch.collection, ch.uid, ['*'], 'upraveno zde', 'smazáno jinde') }
      return
    }
    let time: number, fields: Fields
    try { [time, fields] = this.decode(ch) } catch { return }
    if (!local || !local.dirty) { this.set(k, { ...base, time, fields, base: fields, dirty: false, deleted: false }); return }
    if (local.deleted) {
      if (deleteWins(local.time, time)) this.set(k, { ...base, time: local.time, fields, base: fields, dirty: true, deleted: true })
      else {
        this.set(k, { ...base, time, fields, base: fields, dirty: false, deleted: false })
        this.restoreChildren(ch.collection, ch.uid, local.time)
      }
      return
    }
    const m = mergeFields(local.base ?? (ch.uid === SHOPPING_UID ? {} : null), local.fields, local.time, fields, time)
    if (m.conflicts.length) {
      this.conflicts++
      const pick = (f: Fields) => JSON.stringify(Object.fromEntries(m.conflicts.map((c) => [c, f[c] ?? null])))
      const remoteWins = time > local.time
      this.logConflict(ch.collection, ch.uid, m.conflicts, pick(remoteWins ? fields : local.fields), pick(remoteWins ? local.fields : fields))
    }
    this.set(k, { ...base, time: Math.max(time, local.time), fields: m.fields, base: fields,
      dirty: JSON.stringify(m.fields) !== JSON.stringify(fields), deleted: false })
  }

  private children(collection: string, uid: string): Rec[] {
    const cols = CHILDREN[collection]
    return cols ? [...this.recs.values()].filter((r) => cols.some(([t, c]) => r.collection === t && r.fields[c] === uid)) : []
  }

  /** Zachovaný záznam si nechá i svoje podřízené: jejich smazání odjinud neplatí a odešlou se znovu. */
  private keepChildren(collection: string, uid: string) {
    for (const r of this.children(collection, uid)) {
      if (r.deleted) continue
      this.set(key(r.collection, r.uid), { ...r, time: Date.now(), dirty: true })
      this.keepChildren(r.collection, r.uid)
    }
  }

  /** Rodič se vrátil (úprava odjinud je novější než zdejší smazání): vrátit i podřízené smazané spolu s ním. */
  private restoreChildren(collection: string, uid: string, deletedAt: number) {
    for (const r of this.children(collection, uid)) {
      if (!r.deleted || Math.abs(r.time - deletedAt) > DELETED_TOGETHER_MS) continue
      this.set(key(r.collection, r.uid), { ...r, fields: r.base ?? r.fields, dirty: r.base == null, deleted: false })
      this.restoreChildren(r.collection, r.uid, r.time)
    }
  }

  private async push(): Promise<number> {
    const dirty = [...this.recs.values()].filter((r) => r.dirty)
    if (!dirty.length) return 0
    let conflicts = 0
    for (let i = 0; i < dirty.length; i += 200) {
      const batch = dirty.slice(i, i + 200)
      const res = await this.session.api.push(this.session.vault, batch.map((r) => ({
        collection: r.collection, uid: r.uid, baseSeq: r.seq, deleted: r.deleted,
        data: r.deleted ? null : C.sealRecord(this.session.mk, this.session.vault, r.collection, r.uid, C.utf8(JSON.stringify({ v: 1, t: r.time, f: r.fields }))),
      })))
      for (const ch of parentsFirst(res.conflicts)) { this.applyRemote(ch); conflicts++ }
      for (const r of batch) {
        const k = key(r.collection, r.uid)
        const seq = res.accepted.get(k)
        const now = this.recs.get(k)
        // smazání server přijal, ale záznam se mezitím vrátil (s rodičem) → poslat ho znovu
        if (seq !== undefined && r.deleted && now && !now.deleted) this.set(k, { ...now, seq, base: null, dirty: true })
        if (seq === undefined || now !== r) continue
        this.set(k, r.deleted ? null : { ...r, seq, base: r.fields, dirty: false })
      }
    }
    return conflicts
  }

  // ---------- soubory (účtenky, přílohy) ----------

  private fileCache = new Map<string, Uint8Array>()

  /** uid záznamu souboru = klíčovaný hash názvu (FileSync.uidFor v aplikaci). */
  fileUid(name: string): string {
    const h = C.fileId(this.session.mk, C.utf8(`name:${name}`)).slice(0, 32).split('')
    h[12] = '4'
    h[16] = '89ab'[parseInt(h[16], 16) & 3]
    const s = h.join('')
    return `${s.slice(0, 8)}-${s.slice(8, 12)}-${s.slice(12, 16)}-${s.slice(16, 20)}-${s.slice(20)}`
  }

  async loadFile(name: string): Promise<Uint8Array | null> {
    const c = this.fileCache.get(name)
    if (c) return c
    const fid = this.get('files', this.fileUid(name))?.fields.fid as string | undefined
    if (!fid) return null
    const data = C.openFile(this.session.mk, fid, await this.session.api.getBlob(this.session.vault, fid))
    this.fileCache.set(name, data)
    return data
  }

  async uploadFile(name: string, data: Uint8Array) {
    const [fid, sealed] = C.sealFile(this.session.mk, data)
    await this.session.api.putBlob(this.session.vault, fid, sealed)
    this.put('files', this.fileUid(name), { name, fid, size: data.length })
    this.fileCache.set(name, data)
  }
}
