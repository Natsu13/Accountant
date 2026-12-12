<script lang="ts">
  import { app } from '../lib/state.svelte'
  import { Session } from '../lib/vault.svelte'
  import { ApiError } from '../lib/api'
  import { CryptoError } from '../lib/crypto'

  let server = $state(localStorage.getItem('lastServer') ?? location.origin)
  let email = $state(localStorage.getItem('lastEmail') ?? '')
  let password = $state('')
  let totp = $state('')
  let needTotp = $state(false)
  let remember = $state(false)
  let busy = $state(false)
  let error = $state<string | null>(app.authExpired ? 'Přihlášení vypršelo, přihlas se znovu' : null)
  let info = $state<string | null>(null)

  // ---------- zapomenuté heslo (klíč pro obnovení) ----------
  let recovering = $state(false)
  let rkey = $state(''), pw1 = $state(''), pw2 = $state('')
  let recProblem = $derived(
    !email.includes('@') ? 'Vyplň e-mail.' : rkey.replace(/[^0-9a-z]/gi, '').replace(/^ACCT?RK1?/i, '').length < 55 ? 'Opiš celý klíč pro obnovení.'
      : pw1.length < 10 ? 'Nové heslo musí mít aspoň 10 znaků.' : pw1 !== pw2 ? 'Hesla se liší.' : null)
  async function recover(e: Event) {
    e.preventDefault()
    if (recProblem) return
    busy = true; error = null
    try {
      const srv = server.replace(/\/+$/, '')
      await Session.recover(srv, email.trim(), rkey, pw1)
      rkey = ''; password = pw1; pw1 = pw2 = ''
      recovering = false
      info = 'Heslo je změněné, ostatní zařízení se musí přihlásit znovu. Přihlašuji…'
      try {
        await app.start(await Session.login(srv, email.trim(), password, null, remember))
        password = ''
      } catch (x) {
        if (x instanceof ApiError && x.code === 'totp_required') { needTotp = true; info = 'Heslo je změněné. Přihlas se – zadej kód z ověřovací aplikace.' }
        else { password = ''; info = 'Heslo je změněné. Přihlas se novým heslem.' }
      }
    } catch (x) {
      if (x instanceof ApiError) {
        if (x.code === 'bad_credentials' || x.status === 401) error = 'E-mail nebo klíč pro obnovení nesedí.'
        else if (x.code === 'rate_limited') error = 'Moc pokusů, zkus to za chvíli.'
        else if (x.code === 'blocked') error = 'Účet je zablokovaný.'
        else error = `${x.status}: ${x.message}`
      } else if (x instanceof TypeError) error = 'Server není dostupný'
      else error = x instanceof CryptoError ? 'Klíč pro obnovení neodemkl trezor.' : (x as Error).message
    } finally { busy = false }
  }

  async function submit(e: Event) {
    e.preventDefault()
    busy = true
    error = null; info = null
    try {
      const s = await Session.login(server.replace(/\/+$/, ''), email.trim(), password, needTotp ? totp.trim() : null, remember)
      password = ''
      await app.start(s)
    } catch (x) {
      if (x instanceof ApiError) {
        if (x.code === 'totp_required') { needTotp = true; error = 'Zadej kód z ověřovací aplikace' }
        else if (x.code === 'bad_totp') error = 'Neplatný kód z ověřovací aplikace'
        else if (x.code === 'bad_credentials' || x.status === 401) error = 'Špatný e-mail nebo heslo'
        else error = `${x.status}: ${x.message}`
      } else if (x instanceof TypeError) error = 'Server není dostupný'
      else error = 'Heslo nesedí s klíčem trezoru'
    } finally {
      busy = false
    }
  }
</script>

<div class="wrap">
  {#if recovering}
  <form class="card col" onsubmit={recover}>
    <h1>Zapomenuté heslo</h1>
    <p class="muted small">Klíčem pro obnovení (dostal jsi ho při založení účtu, 11 skupin po 5 znacích) nastavíš nové heslo. Data na serveru zůstanou, ostatní zařízení se pak musí přihlásit znovu.</p>
    <label class="field"><span>Server</span><input class="input" bind:value={server} autocomplete="url" /></label>
    <label class="field"><span>E-mail</span><input class="input" type="email" bind:value={email} autocomplete="username" required /></label>
    <label class="field"><span>Klíč pro obnovení</span><textarea class="input mono" rows="2" bind:value={rkey} placeholder="XXXXX-XXXXX-…" autocomplete="off" spellcheck="false" oninput={() => (rkey = rkey.toUpperCase())}></textarea></label>
    <label class="field"><span>Nové heslo (aspoň 10 znaků)</span><input class="input" type="password" bind:value={pw1} autocomplete="new-password" /></label>
    <label class="field"><span>Nové heslo znovu</span><input class="input" type="password" bind:value={pw2} autocomplete="new-password" /></label>
    {#if pw2 && recProblem}<div class="err small">{recProblem}</div>{/if}
    {#if error}<div class="err small">{error}</div>{/if}
    <button class="btn primary" disabled={busy || !!recProblem}>{busy ? 'Obnovuji… (odvození klíče chvíli trvá)' : 'Obnovit a přihlásit'}</button>
    <button type="button" class="btn text" onclick={() => { recovering = false; error = null }}>Zpět na přihlášení</button>
  </form>
  {:else}
  <form class="card col" onsubmit={submit}>
    <h1>Accountant</h1>
    <p class="muted small">Data se dešifrují až v prohlížeči. Heslo ani klíč server nikdy nevidí.</p>
    <label class="field"><span>Server</span><input class="input" bind:value={server} autocomplete="url" /></label>
    <label class="field"><span>E-mail</span><input class="input" type="email" bind:value={email} autocomplete="username" required /></label>
    <label class="field"><span>Heslo</span><input class="input" type="password" bind:value={password} autocomplete="current-password" required /></label>
    {#if needTotp}
      <label class="field"><span>Kód z ověřovací aplikace</span><input class="input" bind:value={totp} inputmode="numeric" autocomplete="one-time-code" /></label>
    {/if}
    <label class="switch"><input type="checkbox" bind:checked={remember} /> Zapamatovat toto zařízení</label>
    {#if remember}<p class="muted small">Po zavření okna (i bez internetu) pak stačí heslo. Na cizím počítači nezapínej.</p>{/if}
    {#if info}<div class="inc small">{info}</div>{/if}
    {#if error}<div class="err small">{error}</div>{/if}
    <button class="btn primary" disabled={busy}>{busy ? 'Přihlašuji… (odvození klíče chvíli trvá)' : 'Přihlásit'}</button>
    <button type="button" class="btn text" onclick={() => { recovering = true; error = null; info = null }}>Zapomenuté heslo?</button>
  </form>
  {/if}
</div>

<style>
  .wrap { min-height: 100vh; display: grid; place-items: center; padding: 16px; }
  form { width: min(400px, 100%); }
  .mono { font-family: ui-monospace, Consolas, monospace; resize: vertical; }
</style>
