<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Lidé a dluhy (PeopleScreen, PersonScreen, PersonEditScreen, HistoryScreen): součty podle směru, splatnost, položky, historie.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { hasTag, isValidAlias, parseTags, slug, uniqueAlias, type DebtItem } from '../lib/finance'
  import { formatMoney, toInput } from '../lib/money'
  import { formatDate, formatDateTime } from '../lib/dates'
  import { css, matchesQuery, PALETTE } from '../lib/ui'
  import { b, fieldsOf, put } from '../lib/records'
  import { DIRECTION_LABEL, deletePerson, setPaid, type Direction } from '../lib/debts'
  import ColorPick from '../components/ColorPick.svelte'
  import DebtEditor from './DebtEditor.svelte'
  import DebtImport from './DebtImport.svelte'
  import DebtExport from './DebtExport.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let cur = $derived(s.defaultCurrency)
  let parts = $derived(app.route.split('/'))
  let pid = $derived(parts[2] && parts[2] !== 'novy' && parts[2] !== 'export' ? parts[2] : null)
  let sub = $derived(parts[3] ?? null) // upravit | historie | polozka
  let itemSel = $derived(sub === 'polozka' ? parts[4] ?? null : null)
  let mode = $derived(parts[2] === 'novy' || sub === 'upravit' ? 'person-edit' : sub === 'historie' ? 'history' : itemSel ? 'item' : pid ? 'detail' : null)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  const sum = (items: DebtItem[]) => fin.model.debtSum(items.map((d) => d.uid), cur, rates)

  // ---------- seznam ----------
  let query = $state('')
  let dueOnly = $state(false)
  let hideArchived = $state(true)
  // Dluží mi celkem: jen kladné zůstatky osob (předplatba jednoho nesnižuje dluhy ostatních)
  let owed = $derived.by(() => {
    const parts = fin.persons.map((p) => sum(fin.debts.filter((d) => d.direction === 'OWED_TO_ME' && d.personId === p.uid)))
    return { sum: parts.reduce((a, x) => a + Math.max(0, x.sum), 0), missing: [...new Set(parts.flatMap((x) => x.missing))] }
  })
  let iOwe = $derived(sum(fin.debts.filter((d) => d.direction === 'I_OWE')))
  let rows = $derived(fin.persons.map((p) => {
    const items = fin.debts.filter((d) => d.personId === p.uid)
    const due = fin.model.dueEntries(p.uid)
    return { p, a: sum(items.filter((d) => d.direction === 'OWED_TO_ME')).sum, b: sum(items.filter((d) => d.direction === 'I_OWE')).sum,
      overdue: due.filter((e) => e.state === 'OVERDUE').length, today: due.filter((e) => e.state === 'TODAY').length, next: due[0]?.label ?? null,
      archived: Boolean(Number(p.f.archived ?? 0)) }
  }).filter((r) => (!hideArchived || !r.archived) && (!dueOnly || r.overdue + r.today > 0) && matchesQuery(query, r.p.name, r.p.alias, str(r.p.f.note)))
    .sort((x, y) => x.p.name.localeCompare(y.p.name, 'cs')))
  function str(v: unknown) { return v == null ? '' : String(v) }

  // ---------- detail ----------
  let person = $derived(pid ? fin.personById.get(pid) : undefined)
  let dir = $state<Direction>((sessionStorage.getItem('debt.dir') as Direction) || 'OWED_TO_ME')
  $effect(() => sessionStorage.setItem('debt.dir', dir))
  let iQuery = $state('')
  let iType = $state(0)
  let iStatus = $state(0)
  let iTag = $state<string | null>(null)
  let items = $derived(person ? fin.debts.filter((d) => d.personId === person!.uid && d.direction === dir).sort((a, b) => num(b.f.timestamp) - num(a.f.timestamp)) : [])
  function num(v: unknown) { return Number(v ?? 0) }
  let itemTags = $derived(parseTags(items.map((d) => d.tags).join(',')))
  let shown = $derived(items.filter((d) => {
    const due = fin.model.debtDue(d.uid), rep = d.amount < 0, paid = Boolean(num(d.f.paid))
    return (iType === 0 || (iType === 1 ? !rep : rep)) &&
      (iStatus === 0 || (iStatus === 1 ? !rep && !paid : iStatus === 2 ? !rep && paid : iStatus === 3 ? !!due && due.state !== 'UPCOMING' : !!due)) &&
      (!iTag || hasTag(d.tags, iTag)) && matchesQuery(iQuery, d.title, str(d.f.note), d.tags, toInput(Math.abs(d.amount), d.currency, comma))
  }))
  let total = $derived(sum(items))
  let dueList = $derived(person ? fin.model.dueEntries(person.uid).filter((e) => fin.debts.find((d) => d.uid === e.itemUid)?.direction === dir) : [])
  let histItem = $derived(sub === 'historie' ? parts[4] ?? null : null)
  let history = $derived(pid && fin ? app.vault!.all('debt_history').filter((r) => r.fields.personId === pid && (!histItem || r.fields.itemId === histItem)).sort((a, b) => num(b.fields.timestamp) - num(a.fields.timestamp)) : [])
  const ACTIONS: Record<string, string> = { CREATED: 'Přidáno', UPDATED: 'Změněno', DELETED: 'Smazáno', PAID: 'Označeno jako zaplacené', UNPAID: 'Zrušena značka zaplaceno' }

  // ---------- editor osoby ----------
  let name = $state(''), alias = $state(''), aliasEdited = $state(false), color = $state(PALETTE[8]), note = $state(''), archived = $state(false)
  let aliasError = $state<string | null>(null), error = $state<string | null>(null), confirmDelete = $state(false)
  $effect(() => {
    const p = mode === 'person-edit' ? person : undefined
    mode
    untrack(() => {
      name = p?.name ?? ''; alias = p?.alias ?? ''; aliasEdited = !!p; color = p?.color ?? PALETTE[8]
      note = str(p?.f.note); archived = Boolean(num(p?.f.archived)); aliasError = null; error = null; confirmDelete = false
    })
  })
  $effect(() => { if (mode === 'person-edit' && !aliasEdited) alias = uniqueAlias(slug(name) || 'osoba', untrack(() => fin.allAliases())) })
  function savePerson() {
    error = !name.trim() ? 'Vyplň jméno' : !alias.trim() ? 'Vyplň ID' : null
    if (error) return
    if (!isValidAlias(alias)) { aliasError = 'ID smí obsahovat jen písmena, číslice a _'; return }
    if (alias !== person?.alias && fin.allAliases().has(alias)) { aliasError = `ID @${alias} už používá jiný záznam`; return }
    const uid = put('persons', pid, { ...fieldsOf('persons', pid), alias, name: name.trim(), color: color | 0, note: note.trim(), archived: b(archived),
      createdAt: (person?.f.createdAt as number) ?? Date.now() })
    go('/lide/' + uid)
  }
</script>

{#if parts[2] === 'export' || sub === 'export'}
  <DebtExport personUid={sub === 'export' ? pid : null} />
{:else if (sub === 'import' || sub === 'importy') && pid}
  <DebtImport personUid={pid} tab={sub === 'importy' ? 'list' : 'new'} />
{:else}
<div class="split" class:editing={mode != null}>
  <section class="list col">
    <div class="row wrap">
      <h1 class="grow">Lidé a dluhy</h1>
      <button class="btn" onclick={() => go('/lide/export')}><Icon name="download" />Export</button>
      <button class="btn primary" onclick={() => go('/lide/novy')}><Icon name="add" />Osoba</button>
    </div>
    <div class="row wrap">
      <div class="card grow tot"><div class="muted small">Dluží mi celkem</div><b class="num inc">{formatMoney(owed.sum, cur, comma)}</b></div>
      <div class="card grow tot"><div class="muted small">Dlužím celkem</div><b class="num err">{formatMoney(iOwe.sum, cur, comma)}</b></div>
    </div>
    {#if owed.missing.length || iOwe.missing.length}<p class="muted small">Bez kurzu: {[...new Set([...owed.missing, ...iOwe.missing])].join(', ')}</p>{/if}
    <input class="input" placeholder="Hledat" bind:value={query} />
    <div class="chips">
      <button class="chip" class:on={dueOnly} onclick={() => (dueOnly = !dueOnly)}><Icon name="event" />Splatné dnes / po splatnosti</button>
      <button class="chip" class:on={hideArchived} onclick={() => (hideArchived = !hideArchived)}><Icon name="hide" />Skrýt archiv</button>
    </div>
    {#if !fin.persons.length}<p class="muted">Zatím tu nikdo není. Přidej osobu tlačítkem nahoře.</p>{/if}
    {#each rows as r (r.p.uid)}
      <button class="list-row" class:sel={pid === r.p.uid} onclick={() => go('/lide/' + r.p.uid)}>
        <span class="dot" style:background={css(r.p.color)}></span>
        <span class="grow col0"><span class="ell">{r.p.name}{r.archived ? ' (archiv)' : ''}</span>
          <span class="small ell" class:err={r.overdue > 0} class:muted={r.overdue === 0}>
            {[r.overdue ? `${r.overdue} po splatnosti` : '', r.today ? `${r.today} splatné dnes` : '', !r.overdue && !r.today && r.next ? r.next : ''].filter(Boolean).join(' · ') || '@' + r.p.alias}</span></span>
        <span class="col0 right-al">
          {#if r.a > 0}<span class="num inc">{formatMoney(r.a, cur, comma)}</span>{/if}
          {#if r.a < 0}<span class="small muted">zaplaceno dopředu {formatMoney(-r.a, cur, comma)}</span>{/if}
          {#if r.b}<span class="num err">−{formatMoney(r.b, cur, comma)}</span>{/if}
          {#if !r.a && !r.b}<span class="muted small">vyrovnáno</span>{/if}
        </span>
      </button>
    {/each}
  </section>

  {#if mode === 'person-edit'}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{person ? 'Upravit osobu' : 'Nová osoba'}</h2>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go(person ? '/lide/' + person.uid : '/lide')}><Icon name="close" /></button></div>
      <label class="field"><span>Jméno</span><input class="input" bind:value={name} /></label>
      <label class="field"><span>ID pro výpočty</span>
        <input class="input" class:bad={!!aliasError} value={alias} oninput={(e) => { alias = e.currentTarget.value.trim(); aliasEdited = true }} />
        <span class="hint" class:err={!!aliasError}>{aliasError ?? `@${alias || '…'} vrací „dluží mně“ minus „dlužím já“`}</span></label>
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if person}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat (skrýt ze seznamu)</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={savePerson}><Icon name="save" />Uložit</button>
        {#if person}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}</div>
      {#if confirmDelete && person}
        <div class="banner err col"><span>Smaže se „{person.name}“ i se všemi dluhy a historií. Nejde to vrátit.</span>
          <div class="row"><button class="btn danger" onclick={() => { deletePerson(person!.uid); go('/lide') }}><Icon name="delete" />Smazat</button>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
      {/if}
    </section>
  {:else if mode === 'item' && person}
    <section class="editor card">
      {#key itemSel}
        <DebtEditor personUid={person.uid} itemUid={itemSel === 'novy' || itemSel === 'splatka' ? null : itemSel} startDirection={dir}
          startRepayment={itemSel === 'splatka'} startRelated={sessionStorage.getItem('debt.related')} startTrip={parts[5] ?? null} />
      {/key}
    </section>
  {:else if mode === 'history' && person}
    <section class="editor card col">
      <div class="row"><h2 class="grow">Historie – {histItem ? str(history[0]?.fields.itemTitle ?? 'položka') : person.name}</h2>
        {#if histItem}<button class="btn text" onclick={() => go(`/lide/${person!.uid}/historie`)}><Icon name="people" />Celá osoba</button>{/if}
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go(histItem && fin.debts.some((d) => d.uid === histItem) ? `/lide/${person!.uid}/polozka/${histItem}` : '/lide/' + person!.uid)}><Icon name="close" /></button></div>
      {#if !history.length}<p class="muted">Zatím žádné změny.</p>{/if}
      {#each history as h (h.uid)}
        <div class="hist">
          <div class="row small"><b>{ACTIONS[str(h.fields.action)] ?? h.fields.action}</b>
            {#if !histItem && h.fields.itemId}<button class="plain grow ell link" onclick={() => go(`/lide/${person!.uid}/historie/${h.fields.itemId}`)}>{h.fields.itemTitle}</button>
            {:else}<span class="grow ell">{h.fields.itemTitle}</span>{/if}
            <span class="muted">{formatDateTime(num(h.fields.timestamp))}</span></div>
          <div class="small muted pre">{DIRECTION_LABEL[h.fields.direction as Direction] ?? ''} · {h.fields.details}</div>
        </div>
      {/each}
    </section>
  {:else if mode === 'detail'}
    <section class="editor card col">
      {#if !person}<p class="muted">Osoba neexistuje.</p>
      {:else}
        <div class="row"><span class="dot" style:background={css(person.color)}></span><h2 class="grow ell">{person.name}</h2>
          <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/lide')}><Icon name="close" /></button></div>
        <div class="actions">
          <button class="btn text" onclick={() => go(`/lide/${person!.uid}/historie`)}><Icon name="history" />Historie</button>
          <button class="btn text" onclick={() => go(`/lide/${person!.uid}/import`)}><Icon name="upload" />Import</button>
          <button class="btn text" onclick={() => go(`/lide/${person!.uid}/export`)}><Icon name="download" />Export</button>
          <button class="btn text" onclick={() => go(`/lide/${person!.uid}/upravit`)}><Icon name="edit" />Upravit</button>
        </div>
        <div class="seg">{#each ['OWED_TO_ME', 'I_OWE'] as d}<button class:on={dir === d} onclick={() => (dir = d as Direction)}>{DIRECTION_LABEL[d as Direction]}</button>{/each}</div>
        {#if dir === 'OWED_TO_ME' && total.sum < 0}<div class="muted small">{person.name} má zaplaceno dopředu</div>{/if}
        <div class="big num" class:inc={dir === 'OWED_TO_ME' && total.sum > 0} class:err={dir === 'I_OWE' && total.sum > 0}>{formatMoney(total.sum, cur, comma)}</div>
        {#if total.missing.length}<div class="muted small">Bez kurzu: {total.missing.join(', ')}</div>{/if}
        <div class="muted small">@{person.alias} · v poznámkách vrací „dluží mně“ minus „dlužím já“</div>
        {#if dueList.length}
          {@const over = dueList.filter((e) => e.state === 'OVERDUE')}
          {@const next = dueList.find((e) => e.state !== 'OVERDUE')}
          {#if over.length}<div class="small err">Po splatnosti: {over.map((e) => fin.debts.find((d) => d.uid === e.itemUid)?.title).join(', ')}</div>{/if}
          {#if next}{@const it = fin.debts.find((d) => d.uid === next.itemUid)}
            <div class="small">Další očekávaná splátka: {it?.title} – {formatMoney(next.remaining, it?.currency ?? cur, comma)}, {next.label}</div>{/if}
        {/if}
        <div class="row wrap">
          <button class="btn primary" onclick={() => { sessionStorage.removeItem('debt.related'); go(`/lide/${person!.uid}/polozka/novy`) }}><Icon name="add" />Dluh</button>
          <button class="btn" onclick={() => { sessionStorage.removeItem('debt.related'); go(`/lide/${person!.uid}/polozka/splatka`) }}><Icon name="payments" />Zapsat splátku</button>
        </div>
        <input class="input" placeholder="Hledat v položkách" bind:value={iQuery} />
        <div class="chips">
          {#each ['Vše', 'Dluhy', 'Splátky'] as l, i}<button class="chip" class:on={iType === i} onclick={() => (iType = i)}>{l}</button>{/each}
        </div>
        <div class="chips">
          {#each ['Jakýkoli stav', 'Nezaplacené', 'Zaplacené', 'Splatné / po splatnosti', 'Se splatností'] as l, i}<button class="chip" class:on={iStatus === i} onclick={() => (iStatus = i)}>{l}</button>{/each}
        </div>
        {#if itemTags.length}<div class="chips">{#each itemTags as t}<button class="chip" class:on={iTag === t} onclick={() => (iTag = iTag === t ? null : t)}>#{t}</button>{/each}</div>{/if}
        {#if !items.length}<p class="muted">Žádné položky.</p>{:else if !shown.length}<p class="muted">Nic neodpovídá hledání a filtrům.</p>{/if}
        {#each shown as d (d.uid)}
          {@const due = fin.model.debtDue(d.uid)}
          {@const paid = Boolean(num(d.f.paid))}
          <div class="list-row item">
            <button class="grow col0 plain" onclick={() => go(`/lide/${person!.uid}/polozka/${d.uid}`)}>
              <span class="ell">{d.amount < 0 ? '↩ ' : ''}{d.title}{paid ? ' ✓' : ''}</span>
              <span class="small ell" class:err={due?.state === 'OVERDUE'} class:muted={due?.state !== 'OVERDUE'}>{formatDate(num(d.f.timestamp))}{due ? ' · ' + due.label : ''}{d.tags ? ' · #' + parseTags(d.tags).join(' #') : ''}</span>
            </button>
            <span class="num" class:inc={d.amount < 0}>{formatMoney(d.amount, d.currency, comma)}</span>
            {#if d.amount > 0}<button class="icon-btn" title={paid ? 'Zrušit značku zaplaceno' : 'Označit jako zaplacené'} onclick={() => setPaid(d.uid, !paid)}>{paid ? '☑' : '☐'}</button>
              <button class="icon-btn" title="Zapsat splátku k této položce" onclick={() => { sessionStorage.setItem('debt.related', d.uid); go(`/lide/${person!.uid}/polozka/splatka`) }}><Icon name="undo" /></button>{/if}
          </div>
        {/each}
      {/if}
    </section>
  {/if}
</div>
{/if}

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .right-al { align-items: flex-end; }
  .tot { padding: 10px 12px; }
  .big { font-size: 1.7rem; font-weight: 600; }
  .hist { padding: 8px 0; border-bottom: 1px solid var(--outline); }
  .pre { white-space: pre-wrap; }
  .link { color: var(--primary); }
  .actions { display: flex; flex-wrap: wrap; gap: 2px; margin: -6px 0 0 -10px; }
  .plain { background: none; border: 0; text-align: left; padding: 0; color: inherit; font: inherit; cursor: pointer; }
  .item { cursor: default; }
</style>
