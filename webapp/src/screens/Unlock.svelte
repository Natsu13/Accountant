<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Zamčený web: přihlášení je uložené, klíč trezoru ne. Heslo rozbalí klíč přímo v prohlížeči (bez serveru, funguje i offline).
  import { app } from '../lib/state.svelte'
  import { Session } from '../lib/vault.svelte'
  let password = $state('')
  let busy = $state(false)
  let error = $state<string | null>(null)
  async function submit(e: Event) {
    e.preventDefault()
    busy = true; error = null
    try {
      const s = await Session.unlock(password)
      password = ''
      await app.start(s)
    } catch { error = 'Špatné heslo' } finally { busy = false }
  }
</script>

<div class="wrap">
  <form class="card col" onsubmit={submit}>
    <h1>Zamčeno</h1>
    <p class="muted small">{app.locked?.email} · {app.locked?.server}</p>
    <!-- svelte-ignore a11y_autofocus -->
    <label class="field"><span>Heslo</span><input class="input" type="password" bind:value={password} autocomplete="current-password" required autofocus /></label>
    {#if error}<div class="err small">{error}</div>{/if}
    <button class="btn primary" disabled={busy}>{busy ? 'Odemykám… (odvození klíče chvíli trvá)' : 'Odemknout'}</button>
    <button type="button" class="btn text" onclick={() => app.logout()}><Icon name="logout" />Odhlásit a smazat data z tohoto prohlížeče</button>
  </form>
</div>

<style>
  .wrap { min-height: 100vh; display: grid; place-items: center; padding: 16px; }
  form { width: min(400px, 100%); }
</style>
