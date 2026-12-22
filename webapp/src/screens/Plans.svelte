<script lang="ts">
  import Pick from '../components/Pick.svelte'
  import Icon from '../components/Icon.svelte'
  // Plánované pohyby (PlannedListScreen + PlannedDetailScreen): termíny, filtry, vyřízené, detail s pauzou a historií ceny.
  import { app, go } from '../lib/state.svelte'
  import { hasTag, parseTags, TX_KIND_LABEL, type Planned, type TxKind } from '../lib/finance'
  import { formatMoney } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, parseDay, toEpochDay, today } from '../lib/dates'
  import { css, matchesQuery } from '../lib/ui'
  import { deletePlanned, occurrences, pausePlanned, subItemsOf } from '../lib/plans'
  import OccRow from '../components/OccRow.svelte'
  import PayTotal from '../components/PayTotal.svelte'
  import PlanEditor from './PlanEditor.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  let mode = $derived(sel === 'novy' ? 'new' : parts[3] === 'upravit' ? 'edit' : sel ? 'detail' : null)
  let t = $derived(toEpochDay(today()))

  let view = $state<'plans' | 'upcoming'>((sessionStorage.getItem('plan.view') as 'plans') || 'plans')
  $effect(() => sessionStorage.setItem('plan.view', view))
  let next = $derived(occurrences(t - 60, t + 730))
  let query = $state(''), kind = $state<TxKind | null>(null), st = $state(0), repeat = $state(0), accountId = $state<string | null>(null), tag = $state<string | null>(null)
  let showFinished = $state(false), confirmCleanup = $state(false)
  const pausedOn = (p: Planned, d: number) => p.f.pausedFrom != null && d >= Number(p.f.pausedFrom) && (p.f.pausedUntil == null || d <= Number(p.f.pausedUntil))
  const active = (p: Planned) => Boolean(Number(p.f.active ?? 1))
  const rec = (p: Planned) => String(p.f.recurrence ?? 'NONE')
  let allTags = $derived(parseTags(fin.planned.map((p) => p.tags).join(',')))
  let filtered = $derived(fin.planned.filter((p) => (kind == null || p.kind === kind) &&
    (st === 0 || (st === 1 ? active(p) && !pausedOn(p, t) : !active(p) || pausedOn(p, t))) &&
    (repeat === 0 || (repeat === 1 ? rec(p) === 'NONE' : rec(p) !== 'NONE')) &&
    (!accountId || p.accountId === accountId || p.f.toAccountId === accountId) && (!tag || hasTag(p.tags, tag)) &&
    matchesQuery(query, p.title, String(p.f.note ?? ''), p.tags, p.alias, p.expression, p.accountId ? fin.accountById.get(p.accountId)?.name : '',
      p.categoryId ? fin.categoryById.get(p.categoryId)?.name : '', fin.model.planDescribe(p.uid))))
  const finishedP = (p: Planned) => Number(p.f.startDate) <= t && (rec(p) === 'NONE' || p.f.endType !== 'NEVER') &&
    !next.some((o) => o.planUid === p.uid && !o.confirmedTxUid && !o.skipped)
  let finished = $derived(filtered.filter(finishedP))
  let current = $derived(filtered.filter((p) => !finishedP(p)))
  let upcoming = $derived(next.filter((o) => o.windowEnd >= t - 60 && o.date <= t + 60 && !o.confirmedTxUid && filtered.some((p) => p.uid === o.planUid)))
  const nextOf = (uid: string) => next.find((o) => o.planUid === uid && !o.confirmedTxUid && !o.skipped)
  const curOf = (p: Planned) => (p.accountId ? fin.accountById.get(p.accountId)?.currency : null) ?? 'CZK'
  const colorOf = (p: Planned) => (p.categoryId ? fin.categoryById.get(p.categoryId)?.color : null) ?? (p.accountId ? fin.accountById.get(p.accountId)?.color : 0) ?? 0
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}. ${x.y}` }

  // ---------- detail ----------
  let plan = $derived(sel && mode !== 'new' ? fin.planned.find((p) => p.uid === sel) : undefined)
  let occ = $derived(plan ? occurrences(t - 365, t + 365, plan.uid) : [])
  let past = $derived(occ.filter((o) => o.windowEnd < t || o.confirmedTxUid).slice(-12).reverse())
  let future = $derived(occ.filter((o) => o.windowEnd >= t && !o.confirmedTxUid).slice(0, 12))
  let subs = $derived(plan ? subItemsOf(plan.uid) : [])
  let linked = $derived(plan ? fin.planned.filter((p) => p.f.followsPlanId === plan!.uid) : [])
  let changes = $derived(plan ? app.vault!.all('planned_price_changes').filter((r) => r.fields.plannedId === plan!.uid)
    .sort((a, b) => Number(b.fields.effectiveFrom) - Number(a.fields.effectiveFrom)) : [])
  let pauseOpen = $state(false), pFrom = $state(''), pUntil = $state('')
  let paused = $derived(plan ? plan.f.pausedFrom != null && (plan.f.pausedUntil == null || Number(plan.f.pausedUntil) >= t) : false)
  let followSrc = $derived(plan?.f.followsPlanId ? fin.planned.find((p) => p.uid === plan!.f.followsPlanId) : undefined)
</script>

<div class="split" class:editing={mode != null}>
  <section class="list col">
    <div class="row wrap">
      <h1 class="grow">Plánované</h1>
      <button class="btn" onclick={() => go('/predplatne')}><Icon name="subscriptions" />Předplatné</button>
      <button class="btn primary" onclick={() => { sessionStorage.removeItem('plan.follow'); go('/plany/novy') }}><Icon name="add" />Nový plán</button>
    </div>
    <div class="seg">
      <button class:on={view === 'plans'} onclick={() => (view = 'plans')}>Plány</button>
      <button class:on={view === 'upcoming'} onclick={() => (view = 'upcoming')}>Termíny ±60 dní</button>
    </div>
    <input class="input" placeholder="Hledat" bind:value={query} />
    <div class="chips">
      {#each [null, 'EXPENSE', 'INCOME', 'TRANSFER'] as k}<button class="chip" class:on={kind === k} onclick={() => (kind = k as TxKind | null)}>{k ? TX_KIND_LABEL[k as TxKind] : 'Vše'}</button>{/each}
      <span class="sep"></span>
      {#each ['Jakýkoli stav', 'Běží', 'Pozastavené / vypnuté'] as l, i}<button class="chip" class:on={st === i} onclick={() => (st = i)}>{l}</button>{/each}
      <span class="sep"></span>
      {#each ['Vše', 'Jednorázové', 'Opakované'] as l, i}<button class="chip" class:on={repeat === i} onclick={() => (repeat = i)}>{l}</button>{/each}
    </div>
    <div class="row wrap">
      <Pick wide={false} ariaLabel="Účet" value={accountId ?? ''} onchange={(v) => (accountId = v || null)}
        options={[{ value: '', label: 'Všechny účty' }, ...fin.accounts.filter((a) => !a.archived).map((a) => ({ value: a.uid, label: a.name, color: a.color }))]} />
      {#each allTags as tg}<button class="chip" class:on={tag === tg} onclick={() => (tag = tag === tg ? null : tg)}>#{tg}</button>{/each}
    </div>
    {#if !fin.planned.length}
      <p class="muted">Zatím nic. Přidej třeba nájem (výdaj každý měsíc 1.), výplatu (příjem 10.–15.) nebo převod části výplaty na spořicí účet.</p>
    {:else if view === 'upcoming'}
      {#if !upcoming.length}<p class="muted">Žádné termíny.</p>{/if}
      {#each upcoming as o (o.planUid + ':' + o.original)}<OccRow {o} onopen={() => go('/plany/' + o.planUid)} />{/each}
    {:else}
      {#if filtered.length !== fin.planned.length}<p class="muted small">Zobrazeno {filtered.length} z {fin.planned.length}</p>{/if}
      {#each ['EXPENSE', 'INCOME', 'TRANSFER'] as k}
        {@const list = current.filter((p) => p.kind === k)}
        {#if list.length}
          <div class="section-title">{k === 'EXPENSE' ? 'Výdaje' : k === 'INCOME' ? 'Příjmy' : 'Převody'}</div>
          {#each list as p (p.uid)}
            {@const n = nextOf(p.uid)}
            <button class="list-row" class:sel={sel === p.uid} onclick={() => go('/plany/' + p.uid)}>
              <span class="dot" style:background={css(colorOf(p))}></span>
              <span class="grow col0"><span class="ell" class:muted={!active(p) || pausedOn(p, t)}>{p.title}{!active(p) ? ' (vypnuto)' : pausedOn(p, t) ? ' (pozastaveno)' : ''}</span>
                <span class="muted small ell">{fin.model.planDescribe(p.uid)}{n ? ' · další ' + short(n.date) : ''}</span></span>
              <span class="num">{p.useFormula ? 'vzorec' : formatMoney(n?.amount ?? p.amount, curOf(p), comma)}</span>
            </button>
          {/each}
        {/if}
      {/each}
      {#if finished.length}
        <button class="btn text" onclick={() => (showFinished = !showFinished)}>Vyřízené ({finished.length}) – zaplacené jednorázové a ukončené</button>
        {#if showFinished}
          {#each finished as p (p.uid)}
            <button class="list-row" class:sel={sel === p.uid} onclick={() => go('/plany/' + p.uid)}>
              <span class="dot" style:background={css(colorOf(p))}></span><span class="grow ell muted">{p.title}</span>
              <span class="num muted">{p.useFormula ? 'vzorec' : formatMoney(p.amount, curOf(p), comma)}</span>
            </button>
          {/each}
          <button class="btn danger" onclick={() => (confirmCleanup = true)}><Icon name="deleteSweep" />Smazat vyřízené plány ({finished.length})</button>
          {#if confirmCleanup}
            <div class="banner err col"><span>Smaže se {finished.length} vyřízených plánů. Potvrzené pohyby zůstanou.</span>
              <div class="row"><button class="btn danger" onclick={() => { finished.forEach((p) => deletePlanned(p.uid)); confirmCleanup = false }}><Icon name="delete" />Smazat</button>
                <button class="btn" onclick={() => (confirmCleanup = false)}><Icon name="close" />Zrušit</button></div></div>
          {/if}
        {/if}
      {/if}
    {/if}
  </section>

  {#if mode === 'new' || mode === 'edit'}
    <section class="editor card">
      {#key sel}<PlanEditor existing={mode === 'edit' ? plan : undefined} followInit={mode === 'new' ? sessionStorage.getItem('plan.follow') : null} />{/key}
    </section>
  {:else if mode === 'detail'}
    <section class="editor card col">
      {#if !plan}<p class="muted">Plán neexistuje.</p>
      {:else}
        {@const cur = curOf(plan)}
        <div class="row"><span class="dot" style:background={css(colorOf(plan))}></span><h2 class="grow ell">{plan.title}</h2>
          <button class="btn text" onclick={() => go(`/plany/${plan!.uid}/upravit`)}><Icon name="edit" />Upravit</button>
          <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/plany')}><Icon name="close" /></button></div>
        <div class="muted small">{TX_KIND_LABEL[plan.kind]} · {plan.accountId ? fin.accountById.get(plan.accountId)?.name ?? '?' : '?'}{plan.f.toAccountId ? ' → ' + (fin.accountById.get(plan.f.toAccountId as string)?.name ?? '?') : ''}{plan.categoryId ? ' · ' + (fin.categoryById.get(plan.categoryId)?.name ?? '') : ''} · @{plan.alias}</div>
        {#if plan.useFormula}<div><b>Vzorec: {plan.expression}</b></div>{/if}
        <div class="big num">≈ {formatMoney(future[0]?.amount ?? plan.amount, cur, comma)}</div>
        <div>{fin.model.planDescribe(plan.uid)}{followSrc ? ` (podle „${followSrc.title}“)` : ''}</div>
        <div class="muted small">Upozornění {plan.f.reminderDays ?? s.raw.reminderDays ?? 3} dní předem{plan.f.autoConfirmFrom != null ? ' · potvrzuje se automaticky' : ''}{Number(plan.f.workdayOnly) ? ' · jen pracovní dny' : ''}</div>
        {#if plan.f.note}<p class="small">{plan.f.note}</p>{/if}
        {#if plan.tags}<div class="small muted">#{parseTags(plan.tags).join(' #')}</div>{/if}
        {#each subs as si}<div class="small">• {si.fields.name}: {formatMoney(Number(si.fields.amount), cur, comma)}</div>{/each}

        <div class="row wrap">
          {#if paused}
            <span class="small">Pozastaveno od {formatDay(fromEpochDay(Number(plan.f.pausedFrom)))}{plan.f.pausedUntil != null ? ' do ' + formatDay(fromEpochDay(Number(plan.f.pausedUntil))) : ' do odvolání'}</span>
            <button class="btn primary" onclick={() => pausePlanned(plan!.uid, null, null)}><Icon name="restore" />Obnovit</button>
          {:else}
            <button class="btn" onclick={() => { pFrom = isoDay(today()); pUntil = ''; pauseOpen = !pauseOpen }}><Icon name="pause" />Pozastavit</button>
          {/if}
        </div>
        {#if pauseOpen && !paused}
          <div class="card col pad">
            <label class="field"><span>Od</span><input class="input" type="date" bind:value={pFrom} /></label>
            <label class="field"><span>Do (prázdné = do odvolání)</span><input class="input" type="date" bind:value={pUntil} /></label>
            <span class="muted small">Termíny v pauze se nebudou počítat do kalendáře ani připomínat.</span>
            <div class="row"><button class="btn primary" onclick={() => { const f = parseDay(pFrom), u = pUntil ? parseDay(pUntil) : null; if (f) pausePlanned(plan!.uid, toEpochDay(f), u ? toEpochDay(u) : null); pauseOpen = false }}><Icon name="pause" />Pozastavit</button>
              <button class="btn" onclick={() => (pauseOpen = false)}><Icon name="close" />Zrušit</button></div>
          </div>
        {/if}

        {#if linked.length || plan.kind === 'INCOME'}
          <div class="section-title">Navázané plány</div>
          {#each linked as l (l.uid)}
            <button class="list-row" onclick={() => go('/plany/' + l.uid)}><span class="grow ell">{l.title}</span>
              <span class="muted small">{Number(l.f.followDays) ? `${l.f.followDays} dní po` : 'týž den'}</span>
              <span class="num">{l.useFormula ? 'vzorec' : formatMoney(l.amount, curOf(l), comma)}</span></button>
          {/each}
          {#if plan.kind === 'INCOME' && !plan.useFormula}
            {@const sent = linked.filter((l) => l.accountId === plan!.accountId && !l.useFormula && (l.kind === 'TRANSFER' || l.kind === 'EXPENSE')).reduce((a, l) => a + l.amount, 0)}
            {#if linked.length}<div class="small">Zůstane na účtu: {formatMoney(plan.amount - sent, cur, comma)}</div>{/if}
          {/if}
          {#if plan.kind === 'INCOME'}<button class="btn text" onclick={() => { sessionStorage.setItem('plan.follow', plan!.uid); go('/plany/novy') }}><Icon name="add" />Přidat převod po výplatě</button>{/if}
        {/if}

        <PayTotal uids={fin.txs.filter((t) => t.plannedId === plan!.uid).map((t) => t.uid)} currency={cur} />
        {#if changes.length}
          <div class="section-title">Historie ceny</div>
          {#each changes as c (c.uid)}
            {@const f = c.fields}
            <div class="small">od {formatDay(fromEpochDay(Number(f.effectiveFrom)))}: {f.oldAmount != null ? formatMoney(Number(f.oldAmount), cur, comma) : f.oldExpression} → {f.newAmount != null ? formatMoney(Number(f.newAmount), cur, comma) : f.newExpression}</div>
          {/each}
        {/if}

        <div class="section-title">Další termíny</div>
        {#if !future.length}<p class="muted small">Žádné další termíny.</p>{/if}
        {#each future as o (o.original)}<OccRow {o} />{/each}
        {#if past.length}
          <div class="section-title">Proběhlé</div>
          {#each past as o (o.original)}<OccRow {o} onopen={o.confirmedTxUid ? () => go('/pohyby/' + o.confirmedTxUid) : undefined} />{/each}
        {/if}
      {/if}
    </section>
  {/if}
</div>

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .big { font-size: 1.5rem; font-weight: 600; }
  .sep { width: 8px; }
  .pad { padding: 10px; }
</style>
