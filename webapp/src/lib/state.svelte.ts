// Globální stav webu: přihlášení, trezor, odvozená data (Finance, nastavení, kurzy, kalkulačka).
import { Session, Vault } from './vault.svelte'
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

  async start(s: Session) {
    this.session = s
    const v = new Vault(s)
    await v.open()
    this.vault = v
    v.sync().then(() => this.checkAuth())
    this.refreshRates()
    setInterval(() => v.sync().then(() => this.checkAuth()), 60_000)
    addEventListener('focus', () => v.sync().then(() => this.checkAuth()))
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

  async refreshRates() {
    if (!this.session) return
    const t = this.rateTable
    if (t && Date.now() - (Number(localStorage.getItem('cnbRatesAt')) || 0) < 3 * 3600_000) return
    try { this.rateTable = await fetchRates(this.session.api); localStorage.setItem('cnbRatesAt', String(Date.now())) } catch (e) { console.warn(e) }
  }

  async logout() {
    try { await this.session?.api.logout() } catch { /* offline */ }
    await this.vault?.wipe()
    Session.clear()
    location.hash = ''
    location.reload()
  }
}

export const app = new AppState()
export const go = (path: string) => { location.hash = path }
