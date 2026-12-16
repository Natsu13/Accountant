<script lang="ts">
  // Odběratelé (InvoiceClientsScreen, InvoiceClientDetailScreen, InvoiceClientEditScreen): seznam, přehled s grafem, úprava s ARES a VIES.
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Columns from '../components/Columns.svelte'
  import { app, go } from '../lib/state.svelte'
  import { b, del, fieldsOf, put } from '../lib/records'
  import { matchesQuery } from '../lib/ui'
  import { formatMoney } from '../lib/money'
  import { formatDay, fromEpochDay } from '../lib/dates'
  import { IT } from '../lib/shared'
  import { aresByIco, aresSearch, clientOverview, dueLabel, invoiceList, vies, type Company } from '../lib/invoices'

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let parts = $derived(app.route.split('/'))
  let creating = $derived(parts[2] === 'novy')
  let cid = $derived(!creating && parts[2] ? parts[2] : null)
  let editing = $derived(creating || (!!cid && parts[3] === 'upravit'))
  const s = (v: unknown) => (v == null ? '' : String(v))
  const day = (e: number) => formatDay(fromEpochDay(e))

  // ---------- seznam ----------
  let query = $state('')
  let clients = $derived(fin && app.vault!.all('invoice_clients').map((r) => ({ uid: r.uid, f: r.fields }))
    .sort((a, b) => Number(a.f.archived ?? 0) - Number(b.f.archived ?? 0) || s(a.f.name).localeCompare(s(b.f.name), 'cs')))
  let shown = $derived(clients.filter((c) => matchesQuery(query, s(c.f.name), s(c.f.ico), s(c.f.dic), s(c.f.city), s(c.f.email))))
  let hasSupplier = $derived(!!fin && app.vault!.all('invoice_suppliers').length > 0)

  // ---------- přehled ----------
  let c = $derived(fin && cid ? app.vault!.get('invoice_clients', cid)?.fields ?? null : null)
  let ov = $derived(cid && c ? clientOverview(fin, cid, comma) : null)
  let rows = $derived(cid ? invoiceList(fin, comma).filter((r) => r.clientUid === cid) : [])
  let address = $derived(c ? [s(c.street), [s(c.zip), s(c.city)].filter(Boolean).join(' '), s(c.country) !== 'CZ' ? s(c.country) : ''].filter(Boolean).join(', ') : '')

  // ---------- úprava ----------
  let f = $state<Record<string, unknown>>({})
  let dueDays = $state('')
  let busy = $state(false), info = $state<string | null>(null), error = $state<string | null>(null)
  let results = $state<Company[] | null>(null)
  let confirmDelete = $state(false)
  let autoLoaded = ''
  $effect(() => {
    editing; cid
    untrack(() => {
      const e = cid ? fieldsOf('invoice_clients', cid) : {}
      f = { name: '', ico: '', dic: '', street: '', zip: '', city: '', country: 'CZ', email: '', phone: '', note: '', archived: 0, ...e }
      dueDays = e.dueDays != null ? String(e.dueDays) : ''
      autoLoaded = s(e.ico); busy = false; info = null; error = null; results = null; confirmDelete = false
    })
  })
  /** Údaje z registru do formuláře; kontakty a poznámka zůstanou. */
  function apply(r: Company) { f = { ...f, name: r.name, ico: r.ico, dic: r.dic, street: r.street, zip: r.zip, city: r.city, country: r.country }; autoLoaded = r.ico }
  async function run(job: () => Promise<void>) {
    busy = true; error = null; info = null
    try { await job() } catch (e) { error = e instanceof Error ? e.message : String(e) } finally { busy = false }
  }
  function loadAres() {
    const ico = s(f.ico)
    if (!IT.icoValid(ico)) { error = 'IČ nemá platný kontrolní součet'; return }
    run(async () => { const r = await aresByIco(ico); if (!r) error = `IČ ${ico} v registru ARES není`; else { apply(r); info = 'Načteno z ARES' } })
  }
  function searchAres() {
    const name = s(f.name).trim()
    if (name.length < 3) { error = 'Pro hledání zadej aspoň 3 znaky názvu'; return }
    run(async () => { const r = await aresSearch(name); if (!r.length) error = 'V ARES nic nenalezeno'; else results = r })
  }
  function checkVies() {
    if (!IT.viesSplit(s(f.dic))) { error = 'DIČ musí začínat kódem státu, např. CZ12345678'; return }
    run(async () => {
      const r = await vies(app.session!.api, s(f.dic))
      if (!r) error = 'DIČ musí začínat kódem státu'
      else if (r.valid) {
        info = 'DIČ je platné (VIES)' + (r.name ? ': ' + r.name : '')
        // u zahraničního odběratele doplnit, co chybí
        if (s(f.country) !== 'CZ') f = { ...f, name: s(f.name) || r.name, street: s(f.street) || r.street, zip: s(f.zip) || r.zip, city: s(f.city) || r.city }
      } else error = 'DIČ ve VIES není platné – firma není registrovaná k DPH v EU'
    })
  }
  // automatické načtení, jakmile je zadané celé platné IČ
  $effect(() => { const ico = s(f.ico); if (editing && ico.length === 8 && ico !== autoLoaded && IT.icoValid(ico)) { autoLoaded = ico; untrack(loadAres) } })

  function save() {
    error = !s(f.name).trim() ? 'Vyplň název' : s(f.ico) && !IT.icoValid(s(f.ico)) ? 'IČ nemá platný kontrolní součet' : null
    if (error) return
    const v = { ...f, name: s(f.name).trim(), street: s(f.street).trim(), city: s(f.city).trim(), zip: s(f.zip).trim(), country: s(f.country) || 'CZ',
      dueDays: dueDays.trim() ? Number(dueDays) : null, note: s(f.note).trim(), archived: b(!!Number(f.archived ?? 0)), createdAt: f.createdAt ?? Date.now() }
    const uid = put('invoice_clients', cid, v)
    go('/odberatele/' + uid)
  }
  function remove() { del('invoice_clients', cid!); go('/odberatele') }
  const field = (k: string) => (e: Event) => (f = { ...f, [k]: (e.currentTarget as HTMLInputElement).value })
</script>

<div class="split" class:editing={!!cid || creating}>
  <section class="list col">
    <div class="row wrap"><button class="icon-btn" aria-label="Zpět na faktury" title="Faktury" onclick={() => go('/faktury')}><Icon name="back" /></button>
      <h1 class="grow">Odběratelé</h1>
      <button class="btn primary" onclick={() => go('/odberatele/novy')}><Icon name="add" />Odběratel</button></div>
    {#if clients.length}<input class="input" placeholder="Hledat název, IČ, město…" bind:value={query} />
    {:else}<p class="muted">Zatím žádný odběratel. Přidej ho tlačítkem nahoře – stačí zadat IČ a údaje se načtou z registru ARES.</p>{/if}
    {#each shown as x (x.uid)}
      <button class="list-row" class:sel={cid === x.uid} onclick={() => go('/odberatele/' + x.uid)}>
        <span class="grow col0"><span class="ell">{s(x.f.name)}</span>
          <span class="small muted ell">{[x.f.ico ? 'IČ ' + s(x.f.ico) : '', s(x.f.city), Number(x.f.archived ?? 0) ? 'archivováno' : ''].filter(Boolean).join(' · ')}</span></span>
      </button>
    {/each}
  </section>

  {#if editing}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{creating ? 'Nový odběratel' : 'Upravit odběratele'}</h2>
        {#if !creating}<button class="icon-btn" title="Smazat" aria-label="Smazat" onclick={() => (confirmDelete = true)}><Icon name="delete" /></button>{/if}
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go(cid ? '/odberatele/' + cid : '/odberatele')}><Icon name="close" /></button></div>
      {#if confirmDelete}
        <div class="banner err col"><span>„{s(f.name)}“ se smaže. Má-li faktury, raději ho archivuj.</span>
          <div class="row"><button class="btn danger" onclick={remove}><Icon name="delete" />Smazat</button>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
      {/if}
      <div class="row end"><label class="field grow"><span>IČ</span><input class="input" inputmode="numeric" value={s(f.ico)}
        oninput={(e) => (f = { ...f, ico: e.currentTarget.value.replace(/\D/g, '').slice(0, 8) })} /></label>
        <button class="btn" disabled={busy || !s(f.ico)} onclick={loadAres}><Icon name="download" />Načíst z ARES</button></div>
      <div class="row end"><label class="field grow"><span>Název / jméno</span><input class="input" value={s(f.name)} oninput={field('name')} /></label>
        <button class="btn" title="Hledat v ARES" disabled={busy || !s(f.name).trim()} onclick={searchAres}><Icon name="search" />Hledat</button></div>
      {#if busy}<p class="small muted">Načítám…</p>{/if}
      {#if info}<p class="small ok">{info}</p>{/if}
      {#if error}<p class="small err">{error}</p>{/if}
      {#if results}
        <div class="card col results">
          <div class="row"><b class="grow">Nalezeno v ARES</b><button class="icon-btn" aria-label="Zavřít" onclick={() => (results = null)}><Icon name="close" /></button></div>
          {#each results as r (r.ico)}
            <button class="list-row" onclick={() => { apply(r); info = 'Načteno z ARES'; results = null }}>
              <span class="grow col0"><span class="ell">{r.name}</span><span class="small muted ell">IČ {r.ico} · {[r.street, r.city].filter(Boolean).join(', ')}</span></span></button>
          {/each}
        </div>
      {/if}
      <div class="row end"><label class="field grow"><span>DIČ</span><input class="input" value={s(f.dic)}
        oninput={(e) => (f = { ...f, dic: e.currentTarget.value.toUpperCase().replace(/\s/g, '') })} /></label>
        <button class="btn" disabled={busy || !s(f.dic)} onclick={checkVies}><Icon name="check" />Ověřit</button></div>
      <label class="field"><span>Ulice a číslo</span><input class="input" value={s(f.street)} oninput={field('street')} /></label>
      <div class="grid2"><label class="field"><span>PSČ</span><input class="input" value={s(f.zip)} oninput={field('zip')} /></label>
        <label class="field"><span>Město</span><input class="input" value={s(f.city)} oninput={field('city')} /></label></div>
      <label class="field"><span>Stát (kód, např. CZ, SK, DE)</span><input class="input" value={s(f.country)}
        oninput={(e) => (f = { ...f, country: e.currentTarget.value.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 2) })} /></label>
      <div class="grid2"><label class="field"><span>E-mail</span><input class="input" type="email" value={s(f.email)} oninput={(e) => (f = { ...f, email: e.currentTarget.value.trim() })} /></label>
        <label class="field"><span>Telefon</span><input class="input" type="tel" value={s(f.phone)} oninput={field('phone')} /></label></div>
      <label class="field"><span>Vlastní splatnost (dny)</span><input class="input" inputmode="numeric" value={dueDays} oninput={(e) => (dueDays = e.currentTarget.value.replace(/\D/g, '').slice(0, 3))} />
        <span class="hint">Prázdné = výchozí splatnost z nastavení fakturace</span></label>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" value={s(f.note)} oninput={field('note')}></textarea></label>
      {#if !creating}<label class="switch"><input type="checkbox" checked={!!Number(f.archived ?? 0)} onchange={(e) => (f = { ...f, archived: b(e.currentTarget.checked) })} /> Archivovat (nenabízet na nových fakturách)</label>{/if}
      <button class="btn primary" disabled={busy} onclick={save}><Icon name="save" />Uložit</button>
    </section>
  {:else if cid}
    <section class="editor card col">
      {#if !c}<div class="row"><p class="muted grow">Odběratel neexistuje.</p><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/odberatele')}><Icon name="close" /></button></div>
      {:else}
        <div class="row"><h2 class="grow ell">{s(c.name)}</h2>
          <button class="icon-btn" title="Upravit" aria-label="Upravit" onclick={() => go(`/odberatele/${cid}/upravit`)}><Icon name="edit" /></button>
          <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/odberatele')}><Icon name="close" /></button></div>
        <div class="head col">
          {#if Number(c.archived ?? 0)}<span class="small muted">Archivováno – nenabízí se na nových fakturách</span>{/if}
          {#if c.ico || c.dic}<span><Icon name="bank" size={16} /> {[c.ico ? 'IČ ' + s(c.ico) : '', c.dic ? 'DIČ ' + s(c.dic) : ''].filter(Boolean).join(' · ')}</span>{/if}
          {#if address}<span><Icon name="open" size={16} /> {address}</span>{/if}
          {#if c.email}<span>✉ <a href={'mailto:' + s(c.email)}>{s(c.email)}</a></span>{/if}
          {#if c.phone}<span>☎ <a href={'tel:' + s(c.phone).replace(/[^\d+]/g, '')}>{s(c.phone)}</a></span>{/if}
          {#if c.dueDays != null}<span><Icon name="event" size={16} /> Splatnost {dueLabel(Number(c.dueDays))}</span>{/if}
          {#if c.note}<span class="muted pre">{s(c.note)}</span>{/if}
        </div>
        <div class="row wrap">
          {#if !Number(c.archived ?? 0) && hasSupplier}<button class="btn primary" onclick={() => go('/faktury/nova/' + cid)}><Icon name="add" />Faktura</button>{/if}
          <button class="btn" onclick={() => go(`/odberatele/${cid}/upravit`)}><Icon name="edit" />Upravit</button>
        </div>
        {#if ov && ov.count}
          <div class="head col">
            <b>Fakturováno: {ov.billed} ({ov.count})</b>
            {#if ov.openCount}<span>Neuhrazeno: {ov.open} ({ov.openCount})</span>{/if}
            {#if ov.overdueCount}<span class="err">Po splatnosti: {ov.overdue} ({ov.overdueCount})</span>{/if}
            {#if ov.avgPayDays != null}<span class="small muted">Platí v průměru za {dueLabel(ov.avgPayDays)} od vystavení</span>{/if}
          </div>
          {#if ov.months.some((m) => m.billed || m.paid)}
            <div class="chart"><b class="small">Vývoj za rok</b>
              <Columns groups={ov.months.map((m) => ({ label: m.label, values: [m.billed, m.paid] }))}
                series={[{ label: 'Vystaveno', color: 0xff1e6fd9 }, { label: 'Uhrazeno', color: 0xff43a047 }]} fmt={(v) => formatMoney(v, 'CZK', comma)} /></div>
          {/if}
        {/if}
        <b class="small sect">{rows.length ? 'Faktury' : 'Zatím žádná faktura.'}</b>
        {#each rows as r (r.uid)}
          <button class="list-row" onclick={() => go('/faktury/' + r.uid)}>
            <span class="grow col0"><span class="ell">{r.status === 'DRAFT' ? 'Koncept' : r.number}</span>
              <span class="small muted">{r.state === 'PAID' && r.paidDate != null ? 'uhrazeno ' + day(r.paidDate) : 'splatnost ' + day(r.dueDate)}</span></span>
            <span class="col0 right-al"><b class="num">{r.totalText}</b><span class="small muted">{r.stateLabel}</span></span>
          </button>
        {/each}
      {/if}
    </section>
  {/if}
</div>

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .right-al { align-items: flex-end; }
  .end { align-items: flex-end; }
  .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
  .head { gap: 6px; padding: 12px; border-radius: 12px; background: var(--surface-2); }
  .head span { display: flex; align-items: center; gap: 8px; }
  .chart { display: flex; flex-direction: column; gap: 6px; height: 170px; padding: 12px; border-radius: 12px; background: var(--surface-2); }
  .sect { color: var(--primary); margin-top: 4px; }
  .results { padding: 8px; max-height: 360px; overflow-y: auto; }
  .ok { color: var(--primary); }
  .pre { white-space: pre-wrap; }
</style>
