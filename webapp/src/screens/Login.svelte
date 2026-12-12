<script lang="ts">
  import { app } from '../lib/state.svelte'
  import { Session } from '../lib/vault.svelte'
  import { ApiError } from '../lib/api'

  let server = $state(localStorage.getItem('lastServer') ?? location.origin)
  let email = $state(localStorage.getItem('lastEmail') ?? '')
  let password = $state('')
  let totp = $state('')
  let needTotp = $state(false)
  let remember = $state(false)
  let busy = $state(false)
  let error = $state<string | null>(app.authExpired ? 'Přihlášení vypršelo, přihlas se znovu' : null)

  async function submit(e: Event) {
    e.preventDefault()
    busy = true
    error = null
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
    {#if error}<div class="err small">{error}</div>{/if}
    <button class="btn primary" disabled={busy}>{busy ? 'Přihlašuji… (odvození klíče chvíli trvá)' : 'Přihlásit'}</button>
  </form>
</div>

<style>
  .wrap { min-height: 100vh; display: grid; place-items: center; padding: 16px; }
  form { width: min(400px, 100%); }
</style>
