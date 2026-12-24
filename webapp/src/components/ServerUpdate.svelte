<script lang="ts">
  // Aktualizace serveru a webu podepsaným zipem: přetáhnout → server ho zkontroluje → potvrdit heslem → obnovit stránku.
  import DropZone from './DropZone.svelte'
  import Icon from './Icon.svelte'
  import { app } from '../lib/state.svelte'
  import { formatDateTime } from '../lib/dates'
  import { ApiError } from '../lib/api'

  let api = $derived(app.session!.api)
  let st = $state<any>(null), hidden = $state(false)
  let pkg = $state<any>(null), rollback = $state(false), password = $state('')
  let checking = $state(false), working = $state<string | null>(null), error = $state<string | null>(null)
  let asking = $derived(pkg != null || rollback)

  const errText = (e: unknown) => e instanceof ApiError ? (e.code === 'rate_limited' ? 'Moc pokusů, zkus to za minutu.' : e.message) : e instanceof TypeError ? 'Server není dostupný.' : e instanceof Error ? e.message : String(e)

  async function load() {
    try { st = await api.adminUpdate() } catch (e) {
      if (e instanceof ApiError && e.status === 404) hidden = true  // starší server
      else error = errText(e)
    }
  }
  load()

  function reset() { pkg = null; rollback = false; password = ''; error = null }
  async function check(files: File[]) {
    reset(); checking = true
    try { pkg = await api.adminUpdateCheck(files[0]) } catch (e) { error = errText(e) } finally { checking = false }
  }

  async function confirm(e: SubmitEvent) {
    e.preventDefault()
    error = null; working = 'Ověřuji heslo…'
    await new Promise((r) => setTimeout(r, 50))  // výpočet klíče z hesla na chvíli zastaví stránku
    try {
      const auth = await app.session!.authKey(password)
      working = rollback ? 'Vracím předchozí verzi…' : 'Instaluji…'
      const { version } = rollback ? await api.adminUpdateRollback(auth) : await api.adminUpdateInstall(pkg.id, auth)
      password = ''
      working = 'Čekám, až server naběhne…'
      if (await waitFor(version)) { location.reload(); return }
      const now = await api.adminUpdate().catch(() => null)
      if (now) { reset(); st = now; error = now.failed ? null : `Server běží dál ve verzi ${now.version}.` }
      else error = 'Server po výměně neodpovídá. Zkus obnovit stránku; když to nepomůže, nahraj předchozí balík ručně (FTP).'
    } catch (x) { error = errText(x) } finally { working = null }
  }

  /** Počká na server v dané verzi. Python server se restartuje, nepovedená verze se do 90 s sama vrátí. */
  async function waitFor(version: string): Promise<boolean> {
    let other = 0
    for (const end = Date.now() + 120_000; Date.now() < end;) {
      await new Promise((r) => setTimeout(r, 1500))
      try {
        const s = await api.adminUpdate()
        if (s.failed) return false
        if (s.version === version) return true
        if (++other > 8) return false
      } catch { /* restartuje se */ }
    }
    return false
  }
</script>

<div class="setrow">
  <div class="about"><b>Nová verze</b><span>Přetáhni podepsaný zip a potvrď heslem. Data ani nastavení se nezmění.</span></div>
  <div class="ctl">
    {#if hidden}<span class="muted">Tenhle server aktualizace ze správy neumí.</span>
    {:else if st}
      {#if st.failed}<p class="err small">Verze {st.failed.version} se {formatDateTime(st.failed.at * 1000)} nespustila, server se vrátil k verzi {st.version}.</p>{/if}
      {#if st.problems.length}
        <p>Odsud aktualizovat nejde:</p>
        {#each st.problems as p}<p class="small muted">{p}</p>{/each}
      {:else if working}
        <p class="row"><span class="spin"><Icon name="sync" /></span>{working}</p>
      {:else if asking}
        <form class="ctl" onsubmit={confirm}>
          <p>{rollback ? 'Vrátit verzi' : pkg.version === pkg.current ? 'Znovu nainstalovat verzi' : 'Aktualizovat na verzi'} <b>{rollback ? st.previous.version : pkg.version}</b> <span class="muted">(teď běží {st.version})</span></p>
          {#if !rollback}<p class="small muted">Podpis balíku je v pořádku{pkg.built ? `, sestaven ${formatDateTime(pkg.built * 1000)}` : ''}.</p>{/if}
          <input type="text" autocomplete="username" value={app.session!.email} hidden readonly />
          <input class="input" type="password" autocomplete="current-password" bind:value={password} placeholder="Tvoje heslo" aria-label="Tvoje heslo" />
          <div class="acts">
            <button type="button" class="btn" onclick={reset}><Icon name="close" />Zrušit</button>
            <button class="btn primary" disabled={!password}><Icon name={rollback ? 'restore' : 'upload'} />{rollback ? 'Vrátit' : 'Nainstalovat'}</button></div>
        </form>
      {:else}
        <DropZone compact accept=".zip" label={`Nahrát zip (${st.target === 'php' ? 'PHP' : 'Python'} server)`} busy={checking} onfiles={check} />
        {#if st.previous}
          <div class="row"><span class="small muted grow">Uložená předchozí verze: {st.previous.version}</span>
            <button class="btn" onclick={() => { reset(); rollback = true }}><Icon name="restore" />Vrátit</button></div>
        {/if}
      {/if}
    {:else if !error}<span class="muted">Načítám…</span>{/if}
    {#if error}<p class="err small">{error}</p>{/if}
  </div>
</div>

<style>
  .spin :global(svg) { animation: spin 1s linear infinite; }
  .spin { display: grid; }
  @keyframes spin { to { transform: rotate(360deg); } }
</style>
