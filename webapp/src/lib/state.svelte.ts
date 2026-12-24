// Globální stav webu: přihlášení, trezor, odvozená data (Finance, nastavení, kurzy, kalkulačka).
import { Session, Vault, type Locked } from './vault.svelte'
import { Finance, readSettings, type Settings } from './finance'
import { fetchRates, loadRates, rateProvider, type RateTable } from './rates'
import type { CalcContext, Rates } from './calc'

class AppState {
  session = $state<Session | null>(null)
  vault = $state<Vault | null>(null)
  rateTable = $state<RateTable | null>(loadRates())
  route = $state(location.hash.slice(1) || '/')

  fin = $derived.by(() => { this.vault?.version; return this.vault ? new Finance(this.vault) : null })
  settings = $derived.by((): Settings | null => { this.vault?.version; return this.vault ? readSettings(this.vault) : null })
  rates = $derived.by((): Rates => rateProvider(this.rateTable))
  ctx = $derived.by((): CalcContext | null => (this.fin && this.settings ? this.fin.calcContext(this.rates, this.settings) : null))

  constructor() {
    addEventListener('hashchange', () => { this.route = location.hash.slice(1) || '/' })
  }

  /** Zamčeno: přihlášení je uložené, klíč a data v paměti ne. */
  locked = $state<Locked | null>(Session.locked())
  private timer = 0
  private lastActive = Date.now()

  async start(s: Session) {
    this.session = s
    this.locked = null
    const v = new Vault(s)
    await v.open()
    this.vault = v
    const sync = () => { if (this.vault === v) v.sync().then(() => this.checkAuth()) }
    sync()
    this.refreshRates()
    this.refreshTaxYears()
    this.refreshServer()
    this.lastActive = Date.now()
    clearInterval(this.timer)
    this.timer = setInterval(() => { sync(); this.checkIdle() }, 60_000) as unknown as number
    addEventListener('focus', sync)
  }

  /** Zamknout po nečinnosti: minuty z localStorage (nastavení jen pro tenhle prohlížeč), 0 = nikdy. */
  get lockMinutes() { return Number(localStorage.getItem('lockMinutes') ?? '15') }
  touch() { this.lastActive = Date.now() }
  checkIdle() {
    const m = this.lockMinutes
    if (this.vault && m > 0 && Date.now() - this.lastActive >= m * 60_000) this.lock()
  }

  /** Zapomene klíč a dešifrovaná data (offline kopie v IndexedDB zůstává šifrovaná); odemkne se heslem. */
  lock() {
    const v = this.vault
    if (!v || !this.session) return
    v.sync().catch(() => {})
    clearInterval(this.timer)
    Session.lock()
    this.locked = { server: this.session.server, email: this.session.email }
    this.vault = null
    this.session = null
  }

  /** Neplatné přihlášení: zpět na přihlášení (offline kopie zůstane, po přihlášení se dosynchronizuje). */
  private checkAuth() {
    if (!this.vault?.authFailed) return
    Session.clear()
    this.authExpired = true
    this.vault = null
    this.session = null
  }
  authExpired = $state(false)

  /** Oznámení správce serveru (/.well-known) a jestli je přihlášený správce. */
  serverMessage = $state<{ text: string; level: string } | null>(null)
  isAdmin = $state(false)
  /** Server přijímá soubory (účtenky, přílohy); false = synchronizují se jen data. */
  serverFiles = $state(true)
  async refreshServer() {
    const s = this.session
    if (!s) return
    try {
      const [i, a] = await Promise.all([s.api.info(), s.api.account()])
      this.serverMessage = i.message ? { text: String(i.message), level: String(i.messageLevel ?? 'info') } : null
      this.isAdmin = !!a.isAdmin
      this.serverFiles = i.files !== false
    } catch { /* bez sítě nevadí */ }
  }

  /** Kdy se naposledy stáhl lístek (ms). */
  ratesAt = $state<number | null>(Number(localStorage.getItem('cnbRatesAt')) || null)

  /** Stáhne lístek ČNB přes server (nejvýš jednou za 3 h; [force] = hned). Vrátí, jestli se povedlo. */
  async refreshRates(force = false): Promise<boolean> {
    if (!this.session) return false
    const t = this.rateTable
    if (!force && t && Date.now() - (this.ratesAt ?? 0) < 3 * 3600_000) return true
    try {
      this.rateTable = await fetchRates(this.session.api)
      this.ratesAt = Date.now(); localStorage.setItem('cnbRatesAt', String(this.ratesAt))
      return true
    } catch (e) { console.warn(e); return false }
  }

  /** Pravidla pro daně ze serveru (JSON pro TaxYears); poslední stažená platí i bez připojení. */
  taxYears = $state(localStorage.getItem('taxYears') ?? '')
  private taxYearsAt = 0
  async refreshTaxYears(force = false) {
    if (!this.session || (!force && Date.now() - this.taxYearsAt < 3600_000)) return
    try {
      const t = await this.session.api.taxYears()
      this.taxYearsAt = Date.now()
      if (t !== this.taxYears) { this.taxYears = t; localStorage.setItem('taxYears', t) }
    } catch (e) { console.warn(e) } // starší server je neumí, platí zabudovaná
  }

  async logout() {
    if (!this.session) await Session.forget()
    else {
      try { await this.session.api.logout() } catch { /* offline */ }
      await this.vault?.wipe()
      Session.clear()
    }
    location.hash = ''
    location.reload()
  }
}

export const app = new AppState()
for (const ev of ['pointerdown', 'keydown', 'wheel', 'touchstart']) addEventListener(ev, () => app.touch(), { passive: true })
// Návrat do zapomenuté karty: zamknout hned, ne až při další kontrole
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') app.checkIdle() })
setInterval(() => app.checkIdle(), 15_000)
export const go = (path: string) => { location.hash = path }
