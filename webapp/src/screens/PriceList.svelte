<script lang="ts">
  // Ceník: klepnutím na zboží se skládá rychlá faktura. /cenik · /cenik/novy · /cenik/<uid>
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { todayEpoch } from '../lib/invoices'
  import { css, matchesQuery, newUid, PALETTE } from '../lib/ui'
  import { del, fieldsOf, put, type Fields } from '../lib/records'
  import { picked, priceItems, priceRows, quantity, type PriceItem } from '../lib/pricelist.svelte'

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let all = $derived(priceItems())
  let query = $state(''), group = $state<string | null>(null), old = $state(false)
  let groups = $derived([...new Set(all.filter((p) => !p.archived).map((p) => p.category).filter(Boolean))].sort((a, b) => a.localeCompare(b, 'cs')))
  let shown = $derived(all.filter((p) => p.archived === old && (!group || p.category === group) && matchesQuery(query, p.name, p.code, p.category)))
  let sections = $derived([...groups.map((g) => [g, shown.filter((p) => p.category === g)] as const), ['', shown.filter((p) => !groups.includes(p.category))] as const].filter(([, l]) => l.length))
  let archivedCount = $derived(all.filter((p) => p.archived).length)
  $effect(() => { if (group && !groups.includes(group)) group = null })
  $effect(() => { if (old && !archivedCount) old = false })

  const supplier = () => app.vault!.all('invoice_suppliers').sort((a, b) => Number(b.fields.isDefault ?? 0) - Number(a.fields.isDefault ?? 0) || Number(a.fields.sortOrder ?? 0) - Number(b.fields.sortOrder ?? 0))[0]
  let payer = $derived(!!Number(supplier()?.fields.vatPayer ?? 0))

  // ---------- rychlá faktura ----------
  let chosen = $derived(all.filter((p) => picked.qty[p.uid] != null))
  const step = (p: PriceItem, d: number) => {
    const q = (quantity(picked.qty[p.uid] ?? '') ?? 0) + d
    if (q <= 0) delete picked.qty[p.uid]
    else picked.qty[p.uid] = String(Math.round(q * 1000) / 1000).replace('.', comma ? ',' : '.')
  }
  const METHODS = [['TRANSFER', 'Převodem'], ['CASH', 'Hotově'], ['CARD', 'Kartou']] as const
  let method = $state<string | null>(null)
  let clients = $derived(app.vault!.all('invoice_clients').filter((r) => !Number(r.fields.archived ?? 0)).map((r) => ({ value: r.uid as string | null, label: String(r.fields.name ?? ''),
    sub: [r.fields.ico ? 'IČ ' + r.fields.ico : '', String(r.fields.city ?? '')].filter(Boolean).join(' · ') })).sort((a, b) => a.label.localeCompare(b.label, 'cs')))
  const id = $state({ v: newUid() })
  /** Rozpracovaná faktura z výběru; null = chybí dodavatel nebo není nic vybrané. */
  let quick = $derived.by(() => {
    if (!chosen.length || !supplier()) return null
    const f = JSON.parse(fin.model.invoiceNew(id.v, todayEpoch(), picked.client && clients.some((c) => c.value === picked.client) ? picked.client : null) ?? 'null') as Fields | null
    if (!f) return null
    // všechno v jedné cizí měně = faktura v ní
    const cur = new Set(chosen.map((p) => p.currency))
    if (cur.size === 1) f.currency = [...cur][0]
    if (method) f.paymentMethod = method
    const r = priceRows(chosen.map((p) => [p.uid, quantity(picked.qty[p.uid]) ?? 0]), String(f.supplierId), null, String(f.currency))
    f.vatMode = r.vatMode
    const ev = JSON.parse(fin.model.invoiceEval(id.v, JSON.stringify(f), JSON.stringify(r.items), comma)) as { problems: string[]; total: string; vat: string }
    return { f, rows: r.items, ev, foreign: f.currency !== 'CZK', missing: r.missing }
  })
  let badQty = $derived(chosen.some((p) => quantity(picked.qty[p.uid]) == null))
  let errors = $state<string[]>([])
  $effect(() => { quick; untrack(() => (errors = [])) })
  let panel = $state<HTMLElement>(), panelSeen = $state(false)
  $effect(() => {
    if (!panel) return
    const o = new IntersectionObserver((e) => (panelSeen = e.at(-1)!.isIntersecting), { threshold: 0.9 })
    o.observe(panel)
    return () => o.disconnect()
  })

  function invoice(issue: boolean) {
    if (!quick) return
    errors = badQty ? ['Zkontroluj množství'] : quick.missing ? [`Chybí kurz pro ${quick.missing}.`] : issue ? quick.ev.problems : []
    if (errors.length) return
    let f = quick.f
    if (issue) {
      const r = fin.model.invoiceIssue(id.v, JSON.stringify(f), JSON.stringify(quick.rows))
      if (!r) { errors = ['Fakturu nejde vystavit, zkus ji upravit podrobně.']; return }
      f = JSON.parse(r)
    }
    const uid = put('invoices', id.v, f)
    quick.rows.forEach((r, i) => put('invoice_items', null, { ...r, invoiceId: uid, sortOrder: i }))
    picked.qty = {}; picked.client = null; method = null; id.v = newUid()
    go('/faktury/' + uid + (issue ? '' : '/upravit'))
  }

  // ---------- úprava položky ----------
  let existing = $derived(sel && sel !== 'novy' ? all.find((p) => p.uid === sel) : undefined)
  let name = $state(''), code = $state(''), unit = $state(''), price = $state(''), currency = $state('CZK'), withVat = $state(true), vatRate = $state(21), category = $state(''), color = $state(0), archived = $state(false)
  let error = $state<string | null>(null), sure = $state(false)
  const RATES = [21, 12, 0], UNITS = ['ks', 'hod', 'kg', 'm', 'm²', 'den']
  const CURRENCIES = ['CZK', 'EUR', 'USD', 'GBP', 'PLN', 'CHF']
  $effect(() => {
    const _ = sel
    untrack(() => {
      const e = existing, last = all.at(-1)
      name = e?.name ?? ''; code = e?.code ?? ''; unit = e?.unit ?? ''; currency = e?.currency ?? 'CZK'; price = e ? toInput(e.price, e.currency, comma) : ''
      withVat = e?.withVat ?? last?.withVat ?? true; vatRate = e?.vatRate ?? last?.vatRate ?? 21; category = e?.category ?? group ?? ''
      color = e?.color ?? PALETTE[all.length % PALETTE.length]; archived = e?.archived ?? false; error = null; sure = false
    })
  })
  let groupOpts = $derived([{ value: '', label: 'Bez skupiny' }, ...[...new Set([...groups, ...(category ? [category] : [])])].sort((a, b) => a.localeCompare(b, 'cs')).map((g) => ({ value: g, label: g }))])
  function save(more = false) {
    const v = evaluateAmount(price, currency, app.ctx!).minor
    error = !name.trim() ? 'Vyplň název' : v == null || v <= 0 ? 'Vyplň cenu' : null
    if (error) return
    put('price_items', existing?.uid, { ...fieldsOf('price_items', existing?.uid), name: name.trim(), code: code.trim(), unit: unit.trim(), price: v, currency, withVat: withVat ? 1 : 0, vatRate, category: category.trim(),
      color: color | 0, archived: archived ? 1 : 0, sortOrder: existing?.sortOrder ?? all.length, createdAt: fieldsOf('price_items', existing?.uid).createdAt ?? Date.now() })
    if (!more) { go('/cenik'); return }
    name = ''; code = ''; price = ''; color = PALETTE[all.length % PALETTE.length]
    document.getElementById('price-name')?.focus()
  }
  function remove() {
    if (!sure) { sure = true; return }
    delete picked.qty[existing!.uid]; del('price_items', existing!.uid); go('/cenik')
  }
</script>

<div class="split" class:editing={sel != null || chosen.length > 0} class:quick={!sel}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Ceník</h1><button class="btn primary" onclick={() => go('/cenik/novy')}><Icon name="add" />Nová položka</button></div>
    {#if !all.length}<p class="muted">Zatím nic. Přidej zboží nebo služby, které prodáváš. Fakturu pak složíš pár klepnutími.</p>
    {:else}
      <input class="input" type="search" placeholder="Hledat název nebo kód" aria-label="Hledat v ceníku" bind:value={query} />
      {#if groups.length || archivedCount}
        <div class="chips">
          {#each groups as g}<button class="chip" class:on={group === g} onclick={() => (group = group === g ? null : g)}>{g}</button>{/each}
          {#if archivedCount}<button class="chip" class:on={old} onclick={() => (old = !old)}>Archiv ({archivedCount})</button>{/if}
        </div>
      {/if}
      {#each sections as [g, items] (g)}
        {#if groups.length}<h3>{g || 'Ostatní'}</h3>{/if}
        <div class="grid">
          {#each items as p (p.uid)}
            {@const q = picked.qty[p.uid]}
            <div class="tile card" class:on={q != null} style:--c={css(p.color)}>
              <button class="face" onclick={() => step(p, 1)} disabled={p.archived} aria-label={`Přidat ${p.name}`}>
                <b class="nm">{p.name}</b><span class="num">{p.priceText}</span>
                {#if payer}<span class="small muted">{p.withVat ? 's DPH' : 'bez DPH'} {p.vatRate} %</span>{/if}
              </button>
              <div class="side">
                <button class="icon-btn" title="Upravit" aria-label={`Upravit ${p.name}`} onclick={() => go('/cenik/' + p.uid)}><Icon name="edit" size={18} /></button>
                {#if q != null}<span class="count num">{q}×</span>{/if}
              </div>
            </div>
          {/each}
        </div>
      {:else}<p class="muted">Nic nenalezeno.</p>{/each}
    {/if}
  </section>

  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit položku' : 'Nová položka'}</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/cenik')}><Icon name="close" /></button></div>
      <label class="field"><span>Název</span><input class="input" id="price-name" maxlength="200" bind:value={name} /></label>
      <AmountField bind:value={price} {currency} currencies={CURRENCIES} oncurrency={(c) => (currency = c)} label={payer ? (withVat ? 'Cena s DPH' : 'Cena bez DPH') : 'Cena'} hint="" />
      {#if payer}
        <div class="seg"><button class:on={withVat} onclick={() => (withVat = true)}>S DPH</button><button class:on={!withVat} onclick={() => (withVat = false)}>Bez DPH</button></div>
        <div class="field"><span>Sazba DPH</span><div class="chips">{#each RATES as r}<button class="chip" class:on={vatRate === r} onclick={() => (vatRate = r)}>{r} %</button>{/each}</div></div>
      {/if}
      <label class="field"><span>Jednotka</span><input class="input" maxlength="20" placeholder="ks, hod" bind:value={unit} /></label>
      <div class="chips">{#each UNITS as u}<button class="chip" class:on={unit === u} onclick={() => (unit = unit === u ? '' : u)}>{u}</button>{/each}</div>
      <Pick label="Skupina" options={groupOpts} value={category} onchange={(v) => (category = v)} create={(t) => t.slice(0, 40)} searchHint={groups.length ? 'Hledat nebo napsat novou…' : 'Napiš název skupiny…'} />
      <label class="field"><span>Kód</span><input class="input" maxlength="60" bind:value={code} /></label>
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Už neprodávám (do archivu)</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row wrap"><button class="btn primary grow" onclick={() => save()}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={remove}><Icon name="delete" />{sure ? 'Opravdu smazat' : 'Smazat'}</button>
        {:else}<button class="btn grow" onclick={() => save(true)}><Icon name="add" />Uložit a další</button>{/if}</div>
    </section>
  {:else if chosen.length}
    <section class="editor card col" bind:this={panel}>
      <div class="row"><h2 class="grow">Rychlá faktura</h2><button class="icon-btn" title="Zrušit výběr" aria-label="Zrušit výběr" onclick={() => (picked.qty = {})}><Icon name="deleteSweep" /></button></div>
      {#each chosen as p (p.uid)}
        <div class="row pick"><span class="grow nm">{p.name}<span class="small muted num block">{p.priceText}</span></span>
          <button class="icon-btn" aria-label={`Ubrat ${p.name}`} onclick={() => step(p, -1)}><span class="sign">−</span></button>
          <input class="input num q" class:bad={quantity(picked.qty[p.uid]) == null} inputmode="decimal" aria-label={`Množství ${p.name}`} bind:value={picked.qty[p.uid]} />
          <button class="icon-btn" aria-label={`Přidat ${p.name}`} onclick={() => step(p, 1)}><span class="sign">+</span></button></div>
      {/each}
      {#if !supplier()}
        <p class="muted">Nejdřív vyplň svoje údaje na fakturu.</p>
        <button class="btn primary" onclick={() => go('/faktury-nastaveni/SUPPLIER')}><Icon name="settings" />Nastavení fakturace</button>
      {:else if quick}
        <div class="row end"><div class="grow min"><Pick label="Odběratel" options={clients} value={picked.client} onchange={(v) => (picked.client = v)} placeholder="Vyber odběratele" /></div>
          <button class="btn" onclick={() => go('/odberatele/novy')}><Icon name="add" />Nový</button></div>
        <div class="field"><span>Úhrada</span><div class="chips">{#each METHODS as [v, l]}<button class="chip" class:on={quick.f.paymentMethod === v} onclick={() => (method = v)}>{l}</button>{/each}</div></div>
        <div class="row total"><b class="grow">Celkem</b><b class="num">{quick.ev.total}</b></div>
        {#if payer}<span class="small muted right">z toho DPH {quick.ev.vat}</span>{/if}
        {#each errors as e}<p class="err small">{e}</p>{/each}
        {#if !quick.foreign}<button class="btn primary" onclick={() => invoice(true)}><Icon name="check" />Vystavit fakturu</button>
        {:else}<span class="small muted">U cizí měny se ještě doplní kurz ČNB, proto pokračuj podrobnou úpravou.</span>{/if}
        <button class="btn" class:primary={quick.foreign} onclick={() => invoice(false)}><Icon name="edit" />Upravit podrobně</button>
      {/if}
    </section>
    {#if !panelSeen}<button class="btn primary bar" onclick={() => panel?.scrollIntoView({ behavior: 'smooth' })}><Icon name="check" />Faktura · {quick?.ev.total ?? `${chosen.length} položek`}</button>{/if}
  {/if}
</div>

<style>
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(200px, 100%), 1fr)); gap: 10px; }
  .tile { display: flex; padding: 0; overflow: hidden; border-left: 5px solid var(--c); min-width: 0; }
  .tile.on { background: var(--primary-c); color: var(--on-primary-c); }
  .face { flex: 1; min-width: 0; border: 0; background: transparent; color: inherit; font: inherit; text-align: left; padding: 12px; display: flex; flex-direction: column; gap: 3px; cursor: pointer; }
  .side { display: flex; flex-direction: column; align-items: center; justify-content: space-between; padding: 4px 4px 10px; }
  .count { font-weight: 700; }
  .nm { overflow-wrap: anywhere; min-width: 0; }
  .block { display: block; }
  .pick { gap: 4px; } .q { width: 72px; text-align: center; }
  .sign { font-size: 1.3rem; line-height: 1; width: 20px; text-align: center; }
  .end { align-items: flex-end; } .min { min-width: 0; } .right { text-align: right; }
  .total { font-size: 1.15rem; }
  h3 { margin: 6px 0 0; font-size: .95rem; color: var(--primary); }
  .bar { display: none; }
  /* na mobilu zůstane ceník vidět, faktura je pod ním a skočí se na ni tlačítkem dole */
  @media (max-width: 900px) {
    .split.editing.quick .list { display: flex; }
    .grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .bar { display: inline-flex; justify-content: center; position: sticky; bottom: 8px; z-index: 5; box-shadow: 0 4px 16px #0005; }
  }
</style>
