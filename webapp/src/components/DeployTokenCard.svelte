<script lang="ts">
  // Token pro nasazení ze skriptu (scripts/pack_server.py deploy). Umí jen nainstalovat podepsaný zip a zjistit verzi.
  import Icon from './Icon.svelte'
  import { app } from '../lib/state.svelte'
  import { formatDateTime } from '../lib/dates'
  import { ApiError } from '../lib/api'

  let api = $derived(app.session!.api)
  let loaded = $state(false), token = $state<{ created: number; lastUsed: number | null } | null>(null)
  let asking = $state(false), password = $state(''), line = $state<string | null>(null)
  let busy = $state(false), copied = $state(false), error = $state<string | null>(null)
  const errText = (e: unknown) => e instanceof ApiError ? (e.code === 'rate_limited' ? 'Moc pokusů, zkus to za minutu.' : e.message) : e instanceof TypeError ? 'Server není dostupný.' : e instanceof Error ? e.message : String(e)

  async function load() {
    try {
      const s = await api.adminUpdate()
      if (s.problems.length || !('deploy' in s)) return
      token = s.deploy; loaded = true
    } catch { /* starší server: karta se neukáže */ }
  }
  load()

  async function create(e: SubmitEvent) {
    e.preventDefault()
    busy = true; error = null
    await new Promise((r) => setTimeout(r, 50))  // výpočet klíče z hesla na chvíli zastaví stránku
    try {
      const r = await api.deployTokenCreate(await app.session!.authKey(password))
      line = `${app.session!.server} ${r.token}`
      asking = false; password = ''
      await load()
    } catch (x) { error = errText(x) } finally { busy = false }
  }
  async function revoke() {
    busy = true; error = null
    try { await api.deployTokenDelete(); line = null; await load() } catch (x) { error = errText(x) } finally { busy = false }
  }
  async function copy() { await navigator.clipboard.writeText(line!); copied = true; setTimeout(() => (copied = false), 1500) }
  function save() {
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([line + '\n'], { type: 'text/plain' }))
    a.download = 'deploy-token.txt'
    a.click()
    setTimeout(() => URL.revokeObjectURL(a.href), 1000)
  }
</script>

{#if loaded}
  <div class="card col">
    <div class="section-title">Token pro nasazení</div>
    <p class="small muted">Pro nahrávání nových verzí skriptem. Umí jen nainstalovat podepsaný zip a zjistit verzi, k uživatelům ani datům se nedostane.</p>
    {#if line}
      <code class="tok">{line}</code>
      <p class="small">Teď ho vidíš naposledy. Ulož ho jako <b>deploy-token.txt</b> do složky <b>.accountant-update-keys</b> ve své domovské složce a nikomu ho neposílej.</p>
      <div class="row wrap"><span class="grow"></span>
        <button class="btn" onclick={copy}><Icon name="copy" />{copied ? 'Zkopírováno' : 'Kopírovat'}</button>
        <button class="btn primary" onclick={save}><Icon name="download" />Stáhnout</button></div>
    {/if}
    {#if token}
      <p class="small">Platný od {formatDateTime(token.created * 1000)} · {token.lastUsed ? `naposledy použit ${formatDateTime(token.lastUsed * 1000)}` : 'zatím nepoužitý'}</p>
    {/if}
    {#if asking}
      <form class="col" onsubmit={create}>
        {#if token}<p class="small">Dosavadní token přestane platit.</p>{/if}
        <input type="text" autocomplete="username" value={app.session!.email} hidden readonly />
        <input class="input" type="password" autocomplete="current-password" bind:value={password} placeholder="Tvoje heslo" aria-label="Tvoje heslo" />
        <div class="row wrap"><span class="grow"></span>
          <button type="button" class="btn" onclick={() => { asking = false; password = ''; error = null }}><Icon name="close" />Zrušit</button>
          <button class="btn primary" disabled={!password || busy}><Icon name="lock" />{busy ? 'Ověřuji…' : 'Vytvořit'}</button></div>
      </form>
    {:else if !line}
      <div class="row wrap"><span class="grow"></span>
        {#if token}<button class="btn text danger-text" disabled={busy} onclick={revoke}><Icon name="delete" />Zneplatnit</button>{/if}
        <button class="btn" onclick={() => (asking = true)}><Icon name={token ? 'sync' : 'add'} />{token ? 'Nový token' : 'Vytvořit token'}</button></div>
    {/if}
    {#if error}<p class="err small">{error}</p>{/if}
  </div>
{/if}

<style>
  .tok { overflow-wrap: anywhere; padding: 10px; border-radius: 10px; background: var(--surface-2); font-family: ui-monospace, monospace; font-size: .85em; }
</style>
