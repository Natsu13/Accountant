// Klient API serveru (stejné API jako aplikace: app/.../sync/SyncApi.kt).
import { b64, unb64 } from './crypto'

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message || code) }
}

export interface Tokens { access: string; refresh: string }
export interface Change { collection: string; uid: string; seq: number; deleted: boolean; data: Uint8Array | null }
export interface Changes { reset: boolean; seq: number; hasMore: boolean; records: Change[] }
export interface PushItem { collection: string; uid: string; baseSeq: number; deleted: boolean; data: Uint8Array | null }
export interface PushResult { accepted: Map<string, number>; conflicts: Change[] }

export const key = (collection: string, uid: string) => `${collection}/${uid}`

type Json = Record<string, any>

export class Api {
  constructor(public base: string, private tokens: Tokens | null = null, private onTokens: (t: Tokens) => void = () => {}) {}

  private async raw(method: string, path: string, body?: BodyInit, json = false, auth = true, retry = true): Promise<Response> {
    const h: Record<string, string> = { Accept: 'application/json' }
    if (body !== undefined) h['Content-Type'] = json ? 'application/json' : 'application/octet-stream'
    if (auth && this.tokens) h.Authorization = `Bearer ${this.tokens.access}`
    const r = await fetch(this.base + path, { method, headers: h, body, cache: 'no-store' })
    if (r.status === 401 && auth && retry && this.tokens && (await this.refresh())) return this.raw(method, path, body, json, auth, false)
    if (r.status >= 400) {
      let o: Json = {}
      try { o = await r.json() } catch { /* bez těla */ }
      throw new ApiError(r.status, o.error ?? `http_${r.status}`, o.message ?? '')
    }
    return r
  }

  async call(method: string, path: string, body?: Json, auth = true): Promise<Json> {
    const r = await this.raw(method, path, body === undefined ? undefined : JSON.stringify(body), true, auth)
    const t = await r.text()
    return t ? JSON.parse(t) : {}
  }

  private async refresh(): Promise<boolean> {
    if (!this.tokens) return false
    try {
      const o = await this.call('POST', '/v1/auth/refresh', { refreshToken: this.tokens.refresh }, false)
      this.tokens = { access: o.accessToken, refresh: o.refreshToken ?? this.tokens.refresh }
      this.onTokens(this.tokens)
      return true
    } catch { return false }
  }

  info = () => this.call('GET', '/.well-known/accountant', undefined, false)
  prelogin = (email: string) => this.call('POST', '/v1/auth/prelogin', { email }, false)
  login = (email: string, authKey: Uint8Array, totp: string | null, device: string) =>
    this.call('POST', '/v1/auth/login', { email, authKey: b64(authKey), ...(totp ? { totp } : {}), device }, false)
  recover = (email: string, recoveryAuth: Uint8Array, device: string) =>
    this.call('POST', '/v1/auth/recover', { email, recoveryAuth: b64(recoveryAuth), device }, false)
  logout = () => this.call('POST', '/v1/auth/logout')
  account = () => this.call('GET', '/v1/account')
  sessions = () => this.call('GET', '/v1/account/sessions')
  revokeSession = (id: number) => this.call('DELETE', `/v1/account/sessions/${id}`)
  logins = () => this.call('GET', '/v1/account/logins')
  changePassword = (body: Json) => this.call('PUT', '/v1/account/password', body)
  /** Zveřejněná pravidla pro daně podle roků (TaxYears), text tak, jak přišel. */
  taxYears = () => this.getText('/v1/tax-years')
  // administrace serveru (jen admin)
  adminTaxYears = () => this.call('GET', '/v1/admin/tax-years')
  adminTaxYearPut = (year: number, data: Json, publish: boolean) => this.call('PUT', `/v1/admin/tax-years/${year}`, { data, publish })
  adminTaxYearDelete = (year: number) => this.call('DELETE', `/v1/admin/tax-years/${year}`)
  adminOverview = () => this.call('GET', '/v1/admin/overview')
  adminUsers = () => this.call('GET', '/v1/admin/users')
  adminUser = (id: number, body: Json) => this.call('PUT', `/v1/admin/users/${id}`, body)
  adminLogoutUser = (id: number) => this.call('DELETE', `/v1/admin/users/${id}/sessions`)
  adminDeleteUser = (id: number) => this.call('DELETE', `/v1/admin/users/${id}`)
  adminSettings = (body: Json) => this.call('PUT', '/v1/admin/settings', body)
  adminUpdate = () => this.call('GET', '/v1/admin/update')
  adminUpdateCheck = async (zip: Blob) => (await this.raw('POST', '/v1/admin/update/check', zip)).json() as Promise<Json>
  adminUpdateInstall = (id: string, authKey: string) => this.call('POST', '/v1/admin/update/install', { id, authKey })
  adminUpdateRollback = (authKey: string) => this.call('POST', '/v1/admin/update/rollback', { authKey })
  deployTokenCreate = (authKey: string) => this.call('POST', '/v1/admin/deploy-token', { authKey })
  deployTokenDelete = () => this.call('DELETE', '/v1/admin/deploy-token')
  adminInvites = () => this.call('GET', '/v1/admin/invites')
  adminInviteCreate = (note: string, days: number) => this.call('POST', '/v1/admin/invites', { note, days })
  adminInviteDelete = (id: number) => this.call('DELETE', `/v1/admin/invites/${id}`)
  adminLogins = () => this.call('GET', '/v1/admin/logins')

  private change(o: Json): Change {
    return { collection: o.collection, uid: o.uid, seq: Number(o.seq), deleted: !!o.deleted, data: o.data ? unb64(o.data) : null }
  }

  async changes(vault: string, since: number, limit = 500): Promise<Changes> {
    const o = await this.call('GET', `/v1/vaults/${vault}/changes?since=${since}&limit=${limit}`)
    return { reset: !!o.reset, seq: Number(o.seq), hasMore: !!o.hasMore, records: (o.records ?? []).map((r: Json) => this.change(r)) }
  }

  async push(vault: string, items: PushItem[]): Promise<PushResult> {
    const o = await this.call('POST', `/v1/vaults/${vault}/push`, {
      records: items.map((i) => ({ collection: i.collection, uid: i.uid, baseSeq: i.baseSeq, deleted: i.deleted, data: i.data ? b64(i.data) : null })),
    })
    return {
      accepted: new Map((o.accepted ?? []).map((a: Json) => [key(a.collection, a.uid), Number(a.seq)])),
      conflicts: (o.conflicts ?? []).map((c: Json) => this.change(c)),
    }
  }

  async getText(path: string) { return (await this.raw('GET', path)).text() }

  async putBlob(vault: string, id: string, data: Uint8Array) { await this.raw('PUT', `/v1/vaults/${vault}/blobs/${id}`, data as unknown as BodyInit) }
  /** Veřejný dokument (odkaz na fakturu); [expires] = unix sekundy, kdy přestane platit. */
  async putPublic(vault: string, id: string, data: Uint8Array, expires: number | null) {
    await this.raw('PUT', `/v1/vaults/${vault}/public/${id}` + (expires != null ? `?expires=${expires}` : ''), data as unknown as BodyInit)
  }
  async deletePublic(vault: string, id: string) { await this.raw('DELETE', `/v1/vaults/${vault}/public/${id}`) }
  async getBlob(vault: string, id: string) { return new Uint8Array(await (await this.raw('GET', `/v1/vaults/${vault}/blobs/${id}`)).arrayBuffer()) }
}
