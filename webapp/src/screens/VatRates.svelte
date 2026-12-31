<script lang="ts">
  // Sazby DPH podle zemí (VatScreen v aplikaci). Úpravy se synchronizují v nastavení „vatRates“.
  import Icon from '../components/Icon.svelte'
  import { formatDay, fromEpochDay, toEpochDay, today } from '../lib/dates'
  import { setSetting } from '../lib/records'
  import { SW } from '../lib/shared'
  import { app } from '../lib/state.svelte'

  interface Country { code: string; name: string; currency: string; own: boolean; changed: boolean; rates: number[] }
  type Change = Country & { old: number[] }
  let s = $derived(app.settings!)
  let raw = $derived(s.raw.vatRates ?? '')
  let query = $state('')
  let list = $derived(JSON.parse(SW.vatCountries(raw, query)) as Country[])
  let loadedAt = $derived(SW.vatLoadedAt(raw))
  const save = (json: string) => setSetting('vatRates', json)
  const one = (r: number) => SW.rateText(r, s.decimalComma)
  const all = (r: number[]) => (r.length ? r.map((x) => one(x).replace(/\s*%$/, '')).join(' / ') + ' %' : 'bez daně')
  const flag = (c: Country) => (c.own ? '' : c.code)

  // ---------- načtení ----------
  let loading = $state(false), message = $state(''), failed = $state(false)
  let changes = $state<Change[] | null>(null)
  async function load() {
    loading = true; failed = false; message = ''; changes = null
    try {
      const r = await fetch(SW.vatSourceUrl(), { credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-cache' })
      if (!r.ok) throw new Error(String(r.status))
      const day = toEpochDay(today()), found = JSON.parse(SW.vatChanges(raw, await r.text(), day)) as Change[]
      if (found.length) changes = found
      else { save(SW.vatLoaded(raw, day)); message = 'Sazby jsou aktuální.' }
    } catch (e) { console.warn(e); failed = true; message = 'Sazby se nepovedlo načíst. Zkontroluj připojení a zkus to znovu.' }
    loading = false
  }
  function apply(use: boolean) {
    let next = raw
    if (use) for (const c of changes ?? []) next = SW.vatSave(next, JSON.stringify(c))
    save(SW.vatLoaded(next, toEpochDay(today())))
    message = use ? 'Sazby jsou upravené.' : ''; changes = null
  }

  // ---------- úprava ----------
  let edited = $state<Country | null>(null), rate = $state(''), error = $state('')
  function open(c: Country | null) {
    edited = c ? { ...c, rates: [...c.rates] } : { code: '', name: '', currency: s.defaultCurrency, own: true, changed: false, rates: [] }
    rate = ''; error = ''
  }
  function addRate(): boolean {
    if (!rate.trim()) return true
    const r = SW.parseRate(rate)
    if (r == null) { error = 'Sazba musí být číslo od 0 do 100'; return false }
    if (!edited!.rates.includes(r)) edited!.rates.push(r)
    rate = ''; error = ''
    return true
  }
  function store() {
    const c = edited!
    if (!addRate()) return
    c.name = c.name.trim(); c.currency = c.currency.trim().toUpperCase()
    error = !c.name ? 'Vyplň název země' : !/^[A-Z]{3}$/.test(c.currency) ? 'Měna má tři písmena, třeba EUR' : ''
    if (error) return
    save(SW.vatSave(raw, JSON.stringify(c))); edited = null
  }
  function reset() { save(SW.vatReset(raw, edited!.code)); edited = null }
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') edited = null }} />

<div class="split" class:editing={edited != null}>
  <section class="list col">
    <h1>Sazby DPH</h1>
    <div class="card col">
      <span>Synchronizují se s aplikací, kde s nimi počítá nákupní kalkulačka. Klepnutím na zemi sazby upravíš.</span>
      <div class="row wrap"><button class="btn primary" disabled={loading} onclick={load}><span class:spin={loading}><Icon name="sync" /></span>Načíst sazby</button>
        <button class="btn" onclick={() => open(null)}><Icon name="add" />Přidat zemi</button></div>
      {#if message}<span class="small" class:err={failed} role="status">{message}</span>{/if}
      <span class="small muted">Zdroj: {SW.vatSourceName()}.{#if loadedAt != null} Naposledy načteno {formatDay(fromEpochDay(loadedAt))}.{/if}</span>
    </div>
    {#if changes}
      <div class="card col">
        <h2>Nalezené změny</h2>
        {#each changes as c (c.code)}<div class="row wrap"><span class="grow">{c.name}</span><span class="num">{all(c.old)} → <b>{all(c.rates)}</b></span></div>{/each}
        <div class="row wrap"><button class="btn primary" onclick={() => apply(true)}><Icon name="check" />Použít</button>
          <button class="btn" onclick={() => apply(false)}><Icon name="close" />Nechat moje</button></div>
      </div>
    {/if}
    <input class="input" placeholder="Hledat zemi nebo měnu" aria-label="Hledat zemi nebo měnu" bind:value={query} />
    <div class="card countries">
      {#each list as c (c.code)}
        <button class="list-row plain" class:sel={edited?.code === c.code} onclick={() => open(c)}>
          <span class="code">{flag(c)}</span>
          <span class="grow name"><span>{c.name}</span><span class="small muted">{c.currency}{c.own ? ' · vlastní' : c.changed ? ' · upraveno' : ''}</span></span>
          <b class="num">{all(c.rates)}</b>
        </button>
      {:else}<p class="muted">Nic nenalezeno.</p>{/each}
    </div>
  </section>

  {#if edited}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{edited.code ? edited.name : 'Nová země'}</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => (edited = null)}><Icon name="close" /></button></div>
      {#if edited.own}
        <label class="field"><span>Název</span><input class="input" bind:value={edited.name} /></label>
        <label class="field"><span>Měna</span><input class="input" maxlength="3" bind:value={edited.currency} /></label>
      {/if}
      <div class="field"><span>Sazby</span>
        <div class="chips">
          {#each edited.rates as r, i (r)}
            <span class="chip rate" class:on={i === 0}><button class="plain" title="Nastavit jako základní" onclick={() => (edited!.rates = [r, ...edited!.rates.filter((x) => x !== r)])}>{one(r)}{i === 0 ? ' základní' : ''}</button>
              <button class="plain x" aria-label={`Odebrat ${one(r)}`} onclick={() => (edited!.rates = edited!.rates.filter((x) => x !== r))}><Icon name="close" size={16} /></button></span>
          {:else}<span class="muted small">Bez daně</span>{/each}
        </div>
      </div>
      <form class="row" onsubmit={(e) => { e.preventDefault(); addRate() }}>
        <input class="input grow" inputmode="decimal" placeholder="Sazba v %" aria-label="Sazba v procentech" bind:value={rate} />
        <button class="btn"><Icon name="add" />Přidat sazbu</button></form>
      <span class="small muted">Klepnutím na sazbu ji nastavíš jako základní.</span>
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row wrap"><button class="btn primary grow" onclick={store}><Icon name="save" />Uložit</button>
        {#if edited.code && edited.own}<button class="btn danger" onclick={reset}><Icon name="delete" />Smazat zemi</button>
        {:else if edited.changed}<button class="btn" onclick={reset}><Icon name="undo" />Obnovit výchozí</button>{/if}</div>
    </section>
  {/if}
</div>

<style>
  .countries { padding: 6px; }
  .countries .list-row { width: 100%; text-align: left; }
  .code { width: 28px; flex: none; color: var(--muted); font-size: .85rem; }
  .name { display: flex; flex-direction: column; min-width: 0; overflow-wrap: anywhere; }
  .num { text-align: right; }
  .rate { gap: 6px; align-items: center; }
  .rate button { background: none; border: 0; padding: 0; color: inherit; font: inherit; cursor: pointer; }
  .rate .x { display: inline-flex; }
</style>
