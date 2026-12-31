<script lang="ts">
  // Výlety a projekty (TripsScreen, TripScreen, TripEditScreen): štítek s rozpočtem a měnou, kolik zbývá a za co to bylo.
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'
  import TxRow from '../components/TxRow.svelte'
  import TripSettle from './TripSettle.svelte'
  import PayTotal from '../components/PayTotal.svelte'
  import { DEFAULT_BOARD, DEFAULT_WIDGETS, BOARD_KEY, boardOf } from '../components/WidgetTile.svelte'
  import { app, go } from '../lib/state.svelte'
  import { tripList, type TripRow } from '../lib/trips'
  import { evaluateAmount } from '../lib/calc'
  import { formatDate } from '../lib/dates'
  import { saveDebtItem, subItemsOf } from '../lib/debts'
  import { ALL_CURRENCIES, formatMoney, rateUnit, toInput } from '../lib/money'
  import { fromEpochDay, isoDay, parseDay, plusDays, toEpochDay, today } from '../lib/dates'
  import { css, PALETTE } from '../lib/ui'
  import { hasTag, joinTags, type Tx } from '../lib/finance'
  import { del, fieldsOf, put } from '../lib/records'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  let editing = $derived(sel === 'novy' || parts[3] === 'upravit')
  // fin se přestaví po každé změně trezoru – přes něj se přepočítá i tenhle seznam
  let trips = $derived(new Map(fin && app.vault!.all('trips').map((r) => [r.uid, r.fields])))
  let list = $derived(tripList())
  let cur = $derived(list.find((p) => p.uid === sel))
  let txByUid = $derived(new Map(fin.txs.map((t) => [t.uid, t])))
  const pickTxs = (uids: string[]) => uids.map((u) => txByUid.get(u)).filter((t): t is Tx => !!t)
  function addTag(txs: Tx[], tag: string) {
    for (const t of txs) put('transactions', t.uid, { ...fieldsOf('transactions', t.uid), tags: joinTags([t.tags, tag]) })
  }

  // ---------- dluhy výletu ----------
  let debtByUid = $derived(new Map(fin.debts.map((d) => [d.uid, d])))
  const pickDebts = (uids: string[]) => uids.map((u) => debtByUid.get(u)).filter((d): d is NonNullable<typeof d> => !!d)
  function addDebts(uids: string[], tag: string) {
    for (const u of uids) { const f = fieldsOf('debt_items', u); saveDebtItem(u, { ...f, tags: joinTags([String(f.tags ?? ''), tag]) }, subItemsOf(u).map((r) => r.fields)) }
  }
  let choosing = $state(false)
  function newDebt(person: string) { sessionStorage.setItem('debt.dir', 'OWED_TO_ME'); sessionStorage.removeItem('debt.related'); go(`/lide/${person}/polozka/novy/${sel}`) }

  // ---------- přehled s dlaždicemi výletu ----------
  let board = $derived(fin.widgets.find((w) => w.type.startsWith('TRIP_') && w.config.tripId === sel))
  function openBoard(uid: string, name: string) {
    let b = board ? boardOf(board) : null
    if (!b) {
      const put1 = (x: { type: string; width: number; height: number; config: Record<string, string> }, sortOrder: number) =>
        put('dashboard_widgets', null, { type: x.type, width: x.width, height: x.height, sortOrder, config: JSON.stringify(x.config) })
      const stored = fin.widgets
      // Výchozí přehled ještě není uložený: zapsat ho, aby s novým přehledem nezmizel
      if (!stored.length) DEFAULT_WIDGETS.forEach(([type, width, height], i) => put1({ type, width, height, config: {} }, i))
      const start = stored.length ? Math.max(...stored.map((w) => w.sortOrder)) + 1 : DEFAULT_WIDGETS.length
      const taken = new Set([DEFAULT_BOARD, ...stored.map(boardOf)].map((x) => x.toLowerCase()))
      b = name
      for (let i = 2; taken.has(b.toLowerCase()); i++) b = `${name} ${i}`
      ;(JSON.parse(fin.model.tripBoard(uid, b)) as Parameters<typeof put1>[0][]).forEach((x, i) => put1(x, start + i))
    }
    localStorage.setItem(BOARD_KEY, b)
    go('/')
  }

  // ---------- editor ----------
  let local = $state(''), rate = $state('')
  let name = $state(''), tag = $state(''), tagTouched = $state(false), budget = $state(''), currency = $state('CZK'), hasDates = $state(true)
  let extra = $state<{ amount: string; currency: string; label: string }[]>([])
  let start = $state(''), end = $state(''), autoTag = $state(true), color = $state(PALETTE[0]), note = $state(''), archived = $state(false)
  let error = $state<string | null>(null), confirmDelete = $state(false)
  let existing = $derived(sel && sel !== 'novy' ? trips.get(sel) : undefined)
  $effect(() => {
    const _ = [sel, editing]
    untrack(() => {
      const f = existing
      name = String(f?.name ?? ''); tag = String(f?.tag ?? ''); tagTouched = !!f; currency = String(f?.currency ?? s.defaultCurrency)
      budget = f?.budget != null ? toInput(Number(f.budget), currency, comma) : ''
      local = f?.localCurrency && f.localCurrency !== currency ? String(f.localCurrency) : ''
      rate = local ? fin.model.tripRateInput(f?.localRate != null ? String(f.localRate) : null, local, comma) : ''
      extra = parseMoney(f?.budgetExtra).map((x) => ({ amount: toInput(x.amount, x.currency, comma), currency: x.currency, label: x.label ?? '' }))
      hasDates = !f || f.startDay != null
      start = isoDay(f?.startDay != null ? fromEpochDay(Number(f.startDay)) : today())
      end = isoDay(f?.endDay != null ? fromEpochDay(Number(f.endDay)) : plusDays(today(), 6))
      autoTag = f ? !!Number(f.autoTag ?? 0) : true; color = f?.color != null ? Number(f.color) : PALETTE[(trips.size + 5) % PALETTE.length]
      note = String(f?.note ?? ''); archived = !!Number(f?.archived ?? 0); error = null; confirmDelete = false
    })
  })
  // ---------- další peníze k rozpočtu ----------
  interface Money { amount: number; currency: string; label?: string }
  function parseMoney(v: unknown): Money[] { try { const l = JSON.parse(String(v ?? '') || '[]'); return Array.isArray(l) ? l.filter((x) => x?.amount > 0 && x.currency) : [] } catch { return [] } }
  let currencies = $derived([...new Set([...ALL_CURRENCIES, currency])])
  /** null = neplatná částka; prázdné řádky se přeskočí. */
  let money = $derived(extra.filter((x) => x.amount.trim()).map((x): Money | null => {
    const m = app.ctx ? evaluateAmount(x.amount, x.currency, app.ctx).minor : null
    return m != null && m > 0 ? { amount: m, currency: x.currency, label: x.label.trim() } : null
  }))
  let total = $derived.by(() => {
    if (!extra.length || !app.ctx) return null
    const b = budget.trim() ? evaluateAmount(budget, currency, app.ctx).minor : null
    const all = [...(b != null && b > 0 ? [{ amount: b, currency, label: '' }] : []), ...money.filter((x) => !!x)]
    return fin.model.tripBudgetTotal(JSON.stringify(all), currency, local || null, local ? fin.model.parseTripRate(rate, local) ?? null : null, (c) => app.rates(c)?.toPlain() ?? null, comma)
  })
  function save() {
    const b = budget.trim() ? evaluateAmount(budget, currency, app.ctx!).minor : null
    const cleaned = fin.model.cleanTag(tag), from = parseDay(start), to = parseDay(end)
    const own = local ? fin.model.parseTripRate(rate, local) ?? null : null
    error = !name.trim() ? 'Vyplň název' : !cleaned ? 'Vyplň štítek'
      : [...trips].some(([u, f]) => u !== sel && String(f.tag).toLowerCase() === cleaned.toLowerCase()) ? 'Tenhle štítek už má jiný výlet'
      : budget.trim() && !(b != null && b > 0) ? 'Rozpočet není platná částka'
      : money.some((x) => !x) ? 'Další peníze nejsou platná částka'
      : local && rate.trim() && !own ? 'Vlastní kurz není platné číslo'
      : hasDates && (!from || !to) ? 'Neplatné datum' : hasDates && toEpochDay(to!) < toEpochDay(from!) ? 'Konec je dřív než začátek' : null
    if (error) return
    const id = existing ? sel : null
    const uid = put('trips', id, { ...fieldsOf('trips', id), name: name.trim(), tag: cleaned, budget: b, currency,
      startDay: hasDates ? toEpochDay(from!) : null, endDay: hasDates ? toEpochDay(to!) : null, autoTag: hasDates && autoTag ? 1 : 0,
      color: color | 0, note: note.trim(), archived: archived ? 1 : 0, localCurrency: local || null, localRate: own, budgetExtra: money.length ? JSON.stringify(money) : null, createdAt: existing?.createdAt ?? Date.now() })
    go('/vylety/' + uid)
  }
</script>

{#snippet debtRow(d: (typeof fin.debts)[number], named: boolean)}
  <button class="list-row sub" onclick={() => go(`/lide/${d.personId}/polozka/${d.uid}`)}>
    <span class="grow c"><span class="ell">{d.title}</span><span class="small muted">{named ? (fin.personById.get(d.personId ?? '')?.name ?? '') + ' · ' : ''}{formatDate(Number(d.f.timestamp))}{Number(d.f.paid ?? 0) ? ' · zaplaceno' : ''}</span></span>
    <span class="num" class:inc={d.amount < 0}>{formatMoney(d.amount, d.currency, comma)}</span>
  </button>
{/snippet}

{#snippet summary(p: TripRow, f: Record<string, unknown>, detail = false)}
  {@const over = p.left.bad}
  {@const head = [p.left.title, p.left.main, p.left.local].filter(Boolean).join(' ')}
  {#if p.dates}<div class="small muted">{p.dates}</div>{/if}
  {#if p.remaining != null}
    <div class="bar"><div style:width="{Math.max(0, Math.min(100, p.ratio * 100))}%" style:background={over ? 'var(--error)' : css(Number(f.color))}></div></div>
    <div class="row" class:err={over}><b class="grow">{head}</b><span>{Math.trunc(p.ratio * 100)} %</span></div>
    {#each p.left.lines.filter((l) => !detail || !p.purses.length || !l.startsWith('Po měnách')) as l}<div class="small muted">{l}</div>{/each}
    {#if detail}{#each p.purses as x}<div class:err={x.bad}>{x.text}</div>{/each}{/if}
  {:else}<b>{head}</b>{#each p.left.lines as l}<div class="small muted">{l}</div>{/each}{/if}
  {#if p.missingBudget}<div class="small err">Do rozpočtu se nezapočítalo, chybí kurz: {p.missingBudget}. Stáhni kurzy měn.</div>{/if}
  {#if p.missing}<div class="small err">Bez kurzu se nezapočítalo pohybů: {p.missing}. Stáhni kurzy měn.</div>{/if}
{/snippet}

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Výlety a projekty</h1>
      <button class="btn primary" onclick={() => go('/vylety/novy')}><Icon name="add" />Nový</button></div>
    {#if !list.length}<p class="muted">Zatím nic. Přidej třeba „Chorvatsko 2027“ s rozpočtem v eurech: během cesty uvidíš, kolik zbývá, a na konci, za co to bylo. Hodí se i na rekonstrukci nebo svatbu.</p>{/if}
    {#each list as p (p.uid)}
      {@const f = trips.get(p.uid)!}
      <button class="card col tcard" class:sel={sel === p.uid} class:off={Number(f.archived ?? 0) || p.state === 'DONE'} onclick={() => go('/vylety/' + p.uid)}>
        <div class="row"><span class="dot" style:background={css(Number(f.color))}></span><b class="grow ell">{f.name}</b></div>
        {@render summary(p, f)}
        {#if Number(f.archived ?? 0)}<div class="small muted">Archivováno</div>{/if}
      </button>
    {/each}
  </section>

  {#if sel && editing}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit výlet' : 'Nový výlet nebo projekt'}</h2>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go(existing ? '/vylety/' + sel : '/vylety')}><Icon name="close" /></button></div>
      <label class="field"><span>Název (např. Chorvatsko 2027)</span><input class="input" bind:value={name} oninput={() => { if (!tagTouched) tag = fin.model.cleanTag(name) }} /></label>
      <label class="field"><span>Štítek</span><input class="input" bind:value={tag} oninput={() => (tagTouched = true)} /><span class="hint">Do výletu se počítají pohyby s tímhle štítkem.</span></label>
      <AmountField bind:value={budget} {currency} label="Rozpočet (nepovinný)" hint="" {currencies} oncurrency={(v) => { if (v !== currency) rate = ''; currency = v; if (local === v) local = '' }} />
      {#each extra as x, i}
        <div class="more">
          <AmountField bind:value={x.amount} currency={x.currency} label="Další peníze" hint="" {currencies} oncurrency={(v) => (x.currency = v)} />
          <div class="row end"><label class="field grow min"><span>Kde jsou</span><input class="input" maxlength="40" placeholder="Třeba hotovost" bind:value={x.label} /></label>
            <button class="icon-btn" title="Odebrat" aria-label="Odebrat další peníze" onclick={() => extra.splice(i, 1)}><Icon name="close" /></button></div>
        </div>
      {/each}
      <div><button class="btn" onclick={() => extra.push({ amount: '', currency: local || currency, label: '' })}><Icon name="add" />Přidat další peníze</button></div>
      {#if total}
        <b>Celkem {total[0]}{total[1] ? ` (chybí kurz ${total[1]})` : ''}</b>
        <span class="small muted">Uvidíš, kolik zbývá v každé měně. Platby se poznají podle měny účtu. Směně mezi měnami dej štítek výletu, peníze se pak přesunou.</span>
      {/if}
      <Pick label="Měna v cílové zemi" value={local} onchange={(v) => { if (v !== local) rate = ''; local = v }}
        options={[{ value: '', label: 'Stejná jako rozpočet' }, ...[...new Set([...ALL_CURRENCIES, ...(local ? [local] : [])])].filter((c) => c !== currency).map((c) => ({ value: c, label: c }))]} />
      {#if local}
        <label class="field"><span>Vlastní kurz (nepovinný): {rateUnit(local, true)} {local} = ? {currency}</span><input class="input num" bind:value={rate} inputmode="decimal" autocomplete="off" />
          <span class="hint">Třeba ze směnárny. Prázdné = dnešní kurz ČNB.</span></label>
      {/if}
      <label class="switch"><input type="checkbox" bind:checked={hasDates} /> Termín</label>
      {#if hasDates}
        <div class="row"><label class="field grow"><span>Od</span><input class="input" type="date" bind:value={start} /></label>
          <label class="field grow"><span>Do</span><input class="input" type="date" bind:value={end} /></label></div>
        <label class="switch"><input type="checkbox" bind:checked={autoTag} /> Štítek přidávat sám</label>
        <span class="muted small">Dostane ho každý nový výdaj v termínu, i z oznámení banky. Pravidelné platby z plánů ne.</span>
      {/if}
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}</div>
      {#if confirmDelete && existing}
        <div class="banner err col"><span>„{existing.name}“ se smaže. Pohyby i jejich štítky zůstanou.</span>
          <div class="row"><button class="btn danger" onclick={() => { del('trips', sel!); go('/vylety') }}><Icon name="delete" />Smazat</button>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
      {/if}
    </section>
  {:else if cur && parts[3] === 'vyuctovani'}
    <section class="editor card col"><TripSettle trip={cur} personUid={parts[4] ?? null} /></section>
  {:else if cur && existing}
    {@const f = existing}
    {@const total = Math.max(1, cur.categories.reduce((a, c) => a + c.amount, 0))}
    {@const cands = pickTxs(cur.candidates)}
    <section class="editor card col">
      <div class="row"><h2 class="grow ell">{f.name}</h2>
        <button class="btn" onclick={() => go(`/vylety/${sel}/upravit`)}><Icon name="edit" />Upravit</button>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/vylety')}><Icon name="close" /></button></div>
      {@render summary(cur, f, true)}
          <PayTotal uids={fin.txs.filter((t) => t.kind !== 'ADJUSTMENT' && hasTag(t.tags, String(f.tag))).map((t) => t.uid)} currency={String(f.currency)} />
      <div class="small muted">Štítek: {f.tag}</div>
      {#if f.note}<p>{f.note}</p>{/if}
      <button class="btn" onclick={() => openBoard(sel!, String(f.name))}><Icon name="dashboard" />{board ? 'Otevřít přehled' : 'Vytvořit přehled'}</button>
      {#if cur.categories.length}
        <h3>Za co</h3>
        {#each cur.categories as c (c.uid)}
          {@const cat = c.uid ? fin.categoryById.get(c.uid) : undefined}
          <div class="row"><span class="dot" style:background={css(cat?.color ?? 0xff9e9e9e)}></span><span class="grow ell">{cat?.name ?? 'Bez kategorie'}</span>
            <span class="muted small">{Math.floor(c.amount * 100 / total)} %</span><span class="num">{formatMoney(c.amount, String(f.currency), comma)}</span></div>
        {/each}
      {/if}
      <h3>Kdo mi dluží</h3>
      <div class="row"><button class="btn grow" onclick={() => (choosing = !choosing)}><Icon name="add" />Přidat dluh</button>
        {#if cur.debts.length}<button class="btn grow" onclick={() => go(`/vylety/${sel}/vyuctovani/${cur!.debts[0].person}`)}><Icon name="share" />Vyúčtování</button>{/if}</div>
      {#if choosing}<div class="chips">{#each fin.persons.filter((p) => !Number(p.f.archived ?? 0)) as p (p.uid)}<button class="chip" onclick={() => newDebt(p.uid)}>{p.name}</button>{/each}
        <button class="chip" onclick={() => go('/lide/novy')}><Icon name="add" />Nová osoba</button></div>{/if}
      {#if !cur.debts.length}<p class="muted">Zatím nikdo. Patří sem dluhy se štítkem „{f.tag}“ a z rozdělených účtenek výletu.</p>{/if}
      {#if cur.debtMissing}<p class="err small">Bez kurzu se nezapočítalo: {cur.debtMissing}</p>{/if}
      {#each cur.debts as g (g.person + g.direction)}
        {@const who = fin.personById.get(g.person)}
        <button class="list-row" onclick={() => go(`/vylety/${sel}/vyuctovani/${g.person}`)}>
          <span class="dot" style:background={css(who?.color ?? 0)}></span>
          <span class="grow c"><b class="ell">{who?.name}{g.direction === 'I_OWE' ? ' (dlužím já)' : ''}</b><span class="small muted">{g.figure.lines[0]}</span></span>
          <span class="c right"><span class="num" class:err={g.figure.bad}>{g.figure.title}{g.figure.title === 'Vyrovnáno' ? '' : ' ' + g.figure.main}</span>
            {#if g.figure.local && g.figure.title !== 'Vyrovnáno'}<span class="small muted num">{g.figure.local}</span>{/if}</span>
        </button>
        {#each pickDebts(g.items) as d (d.uid)}{@render debtRow(d, false)}{/each}
      {/each}
      {#if cur.debtCandidates.length}
        <div class="row"><h3 class="grow">Dluhy v termínu mimo výlet ({cur.debtCandidates.length})</h3>
          {#if cur.debtCandidates.length > 1}<button class="btn" onclick={() => addDebts(cur!.debtCandidates, String(f.tag))}><Icon name="add" />Přidat všechny</button>{/if}</div>
        {#each pickDebts(cur.debtCandidates) as d (d.uid)}
          <div class="row"><div class="grow min">{@render debtRow(d, true)}</div>
            <button class="icon-btn" title="Přidat do výletu" aria-label="Přidat do výletu" onclick={() => addDebts([d.uid], String(f.tag))}><Icon name="add" /></button></div>
        {/each}
      {/if}
      {#if cands.length}
        <div class="row"><h3 class="grow">V termínu bez štítku ({cands.length})</h3>
          {#if cands.length > 1}<button class="btn" onclick={() => addTag(cands, String(f.tag))}><Icon name="add" />Přidat všechny</button>{/if}</div>
        {#each cands as t (t.uid)}
          <div class="row"><div class="grow min"><TxRow {t} {fin} {comma} onclick={() => go('/pohyby/' + t.uid)} /></div>
            <button class="icon-btn" title="Přidat do výletu" aria-label="Přidat do výletu" onclick={() => addTag([t], String(f.tag))}><Icon name="add" /></button></div>
        {/each}
      {/if}
      <h3>Pohyby ({cur.txs.length})</h3>
      {#if !cur.txs.length}<p class="muted">Zatím žádný. Počítají se výdaje a příjmy se štítkem „{f.tag}“.</p>{/if}
      {#each pickTxs(cur.txs) as t (t.uid)}<TxRow {t} {fin} {comma} onclick={() => go('/pohyby/' + t.uid)} />{/each}
    </section>
  {/if}
</div>

<style>
  .tcard { padding: 12px; gap: 4px; text-align: left; font: inherit; color: inherit; cursor: pointer; }
  .tcard.sel { outline: 2px solid var(--primary); }
  .off { opacity: .7; }
  .more { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 10px; align-items: end; padding-left: 10px; border-left: 3px solid var(--outline); } .end { align-items: flex-end; }
  @media (max-width: 560px) { .more { grid-template-columns: minmax(0, 1fr); } }
  .min { min-width: 0; } .c { display: flex; flex-direction: column; min-width: 0; } .right { align-items: flex-end; flex: none; } .sub { padding-left: 30px; }
  .bar { height: 8px; border-radius: 4px; background: var(--surface-2); overflow: hidden; margin: 4px 0; }
  .bar div { height: 100%; }
</style>
