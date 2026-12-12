<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Spořicí cíle (GoalsScreen + GoalEditScreen): průběh podle účtu nebo ručně, potřeba měsíčně, tempo a odhad.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { formatMoney, toInput } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, parseDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { css, PALETTE } from '../lib/ui'
  import { del, fieldsOf, put, suggestAlias } from '../lib/records'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  // fin se přestaví po každé změně trezoru – přes něj se přepočítá i tenhle seznam
  let goals = $derived(fin && [...app.vault!.all('goals')].sort((a, b) => Number(a.fields.sortOrder ?? 0) - Number(b.fields.sortOrder ?? 0)))
  let progress = $derived(new Map([...fin.model.goals(rates)].map((p) => [p.goalUid, p])))
  let showArchived = $state(false)
  const STATE_COLOR: Record<string, string> = { REACHED: '#43a047', ON_TRACK: '#43a047', BEHIND: '#e53935', NO_DATE: 'var(--muted)', NO_PACE: 'var(--muted)' }
  let shown = $derived(goals.filter((g) => showArchived || !Number(g.fields.archived ?? 0)))
  let adjusting = $state<string | null>(null)
  let adjExpr = $state('')

  // ---------- editor ----------
  let existing = $derived(sel && sel !== 'novy' ? goals.find((g) => g.uid === sel) : undefined)
  let name = $state(''), target = $state(''), linked = $state(true), accountId = $state<string | null>(null), saved = $state('')
  let hasDate = $state(false), date = $state(''), color = $state(PALETTE[5]), note = $state(''), archived = $state(false)
  let error = $state<string | null>(null), confirmDelete = $state(false)
  let currency = $derived(String(existing?.fields.currency ?? s.defaultCurrency))
  $effect(() => {
    const g = existing?.fields, _ = sel
    untrack(() => {
      const cur = String(g?.currency ?? s.defaultCurrency)
      name = String(g?.name ?? ''); target = g?.target != null ? toInput(Number(g.target), cur, comma) : ''
      linked = g ? g.accountId != null : true; accountId = (g?.accountId as string) ?? null
      saved = g && Number(g.saved) ? toInput(Number(g.saved), cur, comma) : ''
      hasDate = g?.targetDate != null; date = isoDay(g?.targetDate != null ? fromEpochDay(Number(g.targetDate)) : plusMonths(today(), 12))
      color = g?.color != null ? Number(g.color) : PALETTE[5]; note = String(g?.note ?? ''); archived = Boolean(Number(g?.archived ?? 0))
      error = null; confirmDelete = false
    })
  })
  function newAccount() {
    const type = fin.types.find((t) => t.icon === 'savings') ?? fin.types[0]
    if (!type) { error = 'Nejdřív založ aspoň jeden typ účtu'; return }
    const accName = name.trim() || 'Spoření'
    accountId = put('accounts', null, { alias: suggestAlias(accName), name: accName, typeId: type.uid, currency, color: color | 0, icon: null,
      initialBalance: 0, initialExpression: '', inOverview: 1, redBelow: null, greenAbove: null, fieldValues: '{}', note: '', archived: 0, groupName: '',
      sortOrder: fin.accounts.length, createdAt: Date.now() })
    error = null
  }
  function save() {
    const t = evaluateAmount(target, currency, app.ctx!).minor
    const sv = saved.trim() ? evaluateAmount(saved, currency, app.ctx!).minor : 0
    const d = parseDay(date)
    error = !name.trim() ? 'Vyplň název' : t == null || t <= 0 ? 'Zadej cílovou částku' : linked && !accountId ? 'Vyber účet'
      : !linked && sv == null ? 'Naspořená částka není platná' : hasDate && !d ? 'Neplatné datum' : null
    if (error) return
    const uid = put('goals', existing?.uid, { ...fieldsOf('goals', existing?.uid), name: name.trim(), target: t, currency,
      accountId: linked ? accountId : null, saved: linked ? 0 : sv, targetDate: hasDate ? toEpochDay(d!) : null, color: color | 0,
      note: note.trim(), archived: archived ? 1 : 0, sortOrder: existing?.fields.sortOrder ?? goals.length, createdAt: existing?.fields.createdAt ?? Date.now() })
    go('/cile/' + uid)
  }
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Spořicí cíle</h1>
      <button class="btn primary" onclick={() => go('/cile/novy')}><Icon name="add" />Nový cíl</button></div>
    {#if !goals.length}<p class="muted">Zatím žádný cíl. Přidej třeba „Dovolená 40 000 Kč do června“ – napoj ho na spořicí účet, nebo zapisuj naspořené ručně.</p>{/if}
    {#each shown as g (g.uid)}
      {@const f = g.fields}
      {@const p = progress.get(g.uid)}
      {@const cur = String(f.currency)}
      {@const m = (v: number) => formatMoney(v, cur, comma)}
      {#if p}
        <div class="card col gcard" class:sel={sel === g.uid}>
          <button class="plain col" onclick={() => go('/cile/' + g.uid)}>
            <div class="row"><span class="dot" style:background={css(Number(f.color))}></span><b class="grow ell">{f.name}</b>
              <span class="small" style:color={STATE_COLOR[p.state]}>{Math.min(999, Math.floor(p.ratio * 100))} %</span></div>
            <div class="bar"><div style:width="{Math.min(100, p.ratio * 100)}%" style:background={css(Number(f.color))}></div></div>
            <div class="small muted">{m(p.current)} z {m(Number(f.target))}{p.remaining > 0 ? ' · zbývá ' + m(p.remaining) : ''}</div>
            {#if p.state === 'REACHED'}<div class="small">Splněno 🎉</div>{/if}
            {#if f.targetDate != null}
              {#if p.perMonthNeeded != null}<div class="small muted">Do {formatDay(fromEpochDay(Number(f.targetDate)))}: {m(p.perMonthNeeded)} měsíčně</div>
              {:else if p.state !== 'REACHED'}<div class="small muted">Termín {formatDay(fromEpochDay(Number(f.targetDate)))}</div>{/if}
            {/if}
            {#if p.state !== 'REACHED' && p.pacePerMonth != null}
              <div class="small muted">{p.pacePerMonth > 0 ? `Tempo ${m(p.pacePerMonth)} měsíčně → hotovo ${p.etaDay != null ? formatDay(fromEpochDay(p.etaDay)) : '?'}` : 'Za poslední 3 měsíce nepřibývá'}</div>
            {/if}
            <div class="small muted">{f.accountId == null ? 'Naspořeno zadáváš ručně' : `Podle zůstatku účtu ${fin.accountById.get(f.accountId as string)?.name ?? '?'}`}</div>
            {#if p.state === 'BEHIND'}<div class="small err">Tímhle tempem to do termínu nestihneš.</div>{/if}
            {#if Number(f.archived)}<div class="small muted">Archivováno</div>{/if}
          </button>
          {#if f.accountId == null}
            {#if adjusting === g.uid}
              <AmountField bind:value={adjExpr} currency={cur} label="Přidat (záporně = ubrat)" allowNegative />
              <div class="row"><button class="btn primary" onclick={() => { const v = evaluateAmount(adjExpr, cur, app.ctx!).minor; if (v) put('goals', g.uid, { ...g.fields, saved: Number(f.saved ?? 0) + v }); adjusting = null }}><Icon name="save" />Uložit</button>
                <button class="btn" onclick={() => (adjusting = null)}><Icon name="close" />Zrušit</button></div>
            {:else}<button class="btn" onclick={() => { adjExpr = ''; adjusting = g.uid }}><Icon name="swap" />Přidat / ubrat</button>{/if}
          {/if}
        </div>
      {/if}
    {/each}
    {#if goals.some((g) => Number(g.fields.archived ?? 0))}
      <button class="btn text" onclick={() => (showArchived = !showArchived)}>{showArchived ? 'Skrýt' : 'Zobrazit'} archivované</button>
    {/if}
  </section>

  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit cíl' : 'Nový cíl'}</h2>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/cile')}><Icon name="close" /></button></div>
      <label class="field"><span>Název (např. Dovolená)</span><input class="input" bind:value={name} /></label>
      <AmountField bind:value={target} {currency} label="Cílová částka" />
      <div class="field"><span>Naspořeno</span>
        <div class="seg"><button class:on={linked} onclick={() => (linked = true)}>Zůstatek účtu</button><button class:on={!linked} onclick={() => (linked = false)}>Ručně</button></div></div>
      {#if linked}
        <Pick label="Účet" value={accountId} onchange={(v) => (accountId = v)} options={fin.accounts.filter((a) => !a.archived).map((a) => ({ value: a.uid as string | null, label: `${a.name} (${a.currency})`, color: a.color }))} />
        <button class="btn text" onclick={newAccount}><Icon name="add" />Založit nový účet (obálku) pro tenhle cíl</button>
        <span class="muted small">Vklady na cíl pak zapisuj jako převod na tenhle účet.</span>
      {:else}
        <AmountField bind:value={saved} {currency} label="Už naspořeno" />
      {/if}
      <label class="switch"><input type="checkbox" bind:checked={hasDate} /> Termín</label>
      {#if hasDate}<label class="field"><span>Do kdy</span><input class="input" type="date" bind:value={date} /></label>{/if}
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat (splněné nebo zrušené)</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}</div>
      {#if confirmDelete && existing}
        <div class="banner err col"><span>„{existing.fields.name}“ se smaže. Peníze na účtu zůstanou.</span>
          <div class="row"><button class="btn danger" onclick={() => { del('goals', existing!.uid); go('/cile') }}><Icon name="delete" />Smazat</button>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
      {/if}
    </section>
  {/if}
</div>

<style>
  .gcard { padding: 12px; gap: 6px; }
  .gcard.sel { outline: 2px solid var(--primary); }
  .plain { background: none; border: 0; text-align: left; padding: 0; color: inherit; font: inherit; cursor: pointer; gap: 4px; display: flex; }
  .bar { height: 8px; border-radius: 4px; background: var(--surface-2); overflow: hidden; }
  .bar div { height: 100%; }
</style>
