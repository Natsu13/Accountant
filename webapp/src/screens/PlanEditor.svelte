<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Editor plánu (PlannedEditor): druh, účty, kategorie, pevná částka nebo vzorec, opakování, rozmezí, konec, navázání na výplatu, rozpis.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { isValidAlias, joinTags, slug, uniqueAlias, TX_KIND_LABEL, type Planned, type TxKind } from '../lib/finance'
  import { evaluateAmount, toJs } from '../lib/calc'
  import { formatMoney, toInput } from '../lib/money'
  import { fromEpochDay, isoDay, parseDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { fieldsOf } from '../lib/records'
  import { deletePlanned, END_TYPE, RECURRENCE, savePlanned, subItemsOf } from '../lib/plans'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import { formatShares, parseShares } from '../lib/repay'

  let { existing, followInit }: { existing?: Planned; followInit: string | null } = $props()
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  const e = untrack(() => existing)
  const f0 = e ? fieldsOf('planned', e.uid) : {}
  const fin0 = untrack(() => app.fin!)
  const follow0 = untrack(() => followInit) ? fin0.planned.find((p) => p.uid === untrack(() => followInit)) : undefined
  const comma = untrack(() => app.settings!.decimalComma)
  const tday = toEpochDay(today())
  const num = (v: unknown, d: number) => (v == null || v === '' ? d : Number(v))
  const day = (d: number) => isoDay(fromEpochDay(d))

  let kind = $state<TxKind>(e?.kind ?? (follow0 ? 'TRANSFER' : 'EXPENSE'))
  let title = $state(e?.title ?? '')
  let accountId = $state<string | null>(e?.accountId ?? follow0?.accountId ?? fin0.accounts.find((a) => a.inOverview && !a.archived)?.uid ?? fin0.accounts[0]?.uid ?? null)
  let toAccountId = $state<string | null>((f0.toAccountId as string) ?? null)
  let followsId = $state<string | null>((f0.followsPlanId as string) ?? follow0?.uid ?? null)
  let followDays = $state(num(f0.followDays, 0) ? String(f0.followDays) : '')
  let categoryId = $state<string | null>(e?.categoryId ?? null)
  let useFormula = $state(e?.useFormula ?? false)
  const acc0 = untrack(() => accountId)
  const cur0 = (acc0 ? fin0.accountById.get(acc0)?.currency : null) ?? 'CZK'
  let amount = $state(e && !e.useFormula ? e.expression || toInput(e.amount, cur0, comma) : '')
  let formula = $state(e?.useFormula ? e.expression : '')
  let priceFrom = $state(day(tday))
  let start = $state(day(num(f0.startDate, tday)))
  let recurrence = $state(String(f0.recurrence ?? 'MONTHLY'))
  let interval = $state(String(num(f0.interval, 1)))
  let windowDays = $state(num(f0.windowDays, 0) ? String(f0.windowDays) : '')
  let endType = $state(String(f0.endType ?? 'NEVER'))
  let endDate = $state(day(f0.endDate != null ? Number(f0.endDate) : toEpochDay(plusMonths(today(), 12))))
  let endCount = $state(String(num(f0.endCount, 12)))
  let reminder = $state(f0.reminderDays != null ? String(f0.reminderDays) : '')
  let note = $state(String(f0.note ?? ''))
  let tags = $state(e?.tags ?? '')
  let active = $state(Boolean(num(f0.active, 1)))
  let workdayOnly = $state(Boolean(num(f0.workdayOnly, 0)))
  let autoConfirm = $state(f0.autoConfirmFrom != null)
  let dueDateRate = $state(Boolean(num(f0.dueDateRate, 1)))
  let alias = $state(e?.alias ?? '')
  let aliasEdited = $state(!!e)
  let subs = $state(e ? subItemsOf(e.uid).map((r) => ({ name: String(r.fields.name ?? ''), expr: String(r.fields.expression || toInput(Number(r.fields.amount), cur0, comma)) })) : [] as { name: string; expr: string }[])
  // Plátce u příjmu (alias osoby) a podíly lidí u výdaje
  const personActive = (p: { f: Record<string, unknown> }) => !p.f.archived || p.f.archived === 0 || p.f.archived === '0'
  let payer = $state<string | null>(fin0.persons.find((p) => p.alias === f0.payer)?.uid ?? null)
  let shareRows = $state(parseShares(String(f0.shares ?? '')).map((x) => ({
    alias: x.alias, value: x.amount != null ? toInput(x.amount, cur0, comma) : `${String(x.percent).replace('.', comma ? ',' : '.')} %`,
  })))
  let error = $state<string | null>(null)
  let confirmDelete = $state(false)

  $effect(() => { if (!aliasEdited) alias = title.trim() ? uniqueAlias(slug(title) || 'plan', untrack(() => fin.allAliases())) : '' })
  let account = $derived(accountId ? fin.accountById.get(accountId) : undefined)
  let currency = $derived(account?.currency ?? 'CZK')
  let transfer = $derived(kind === 'TRANSFER')
  let targets = $derived(fin.accounts.filter((a) => a.uid !== accountId && a.currency === currency && !a.archived))
  let sources = $derived(fin.planned.filter((p) => Boolean(Number(p.f.active ?? 1)) && !p.f.followsPlanId && p.uid !== e?.uid && p.f.recurrence !== 'NONE')
    .sort((a, b) => (a.kind === 'INCOME' ? 0 : 1) - (b.kind === 'INCOME' ? 0 : 1)))
  let followSrc = $derived(followsId ? sources.find((p) => p.uid === followsId) : undefined)
  let catKind = $derived<'INCOME' | 'EXPENSE'>(kind === 'INCOME' ? 'INCOME' : 'EXPENSE')
  let ctx = $derived(app.ctx!)
  let amountEval = $derived(evaluateAmount(amount, currency, ctx))
  let subEvals = $derived(subs.map((x) => evaluateAmount(x.expr, currency, ctx)))
  let subSum = $derived(subEvals.reduce((a, x) => a + (x.minor ?? 0), 0))
  let startDay = $derived(parseDay(start))
  let preview = $derived(useFormula && formula.trim() && accountId && startDay ? fin.model.planFormula(formula, accountId, toEpochDay(startDay), toJs(ctx)) : null)
  let priceChanged = $derived(!!e && (useFormula !== e.useFormula || (useFormula ? formula !== e.expression : amountEval.minor != null && amountEval.minor !== e.amount)))

  function save() {
    const minor = amountEval.minor
    error = !title.trim() ? 'Vyplň název' : !account ? 'Vyber účet' : transfer && !targets.some((a) => a.uid === toAccountId) ? 'Vyber cílový účet'
      : !useFormula && amountEval.error ? `Částka: ${amountEval.error}` : !useFormula && (minor ?? 0) <= 0 ? 'Částka musí být kladná'
      : useFormula && !formula.trim() ? 'Vyplň vzorec' : useFormula && preview?.error ? `Vzorec: ${preview.error}`
      : !alias.trim() ? 'Vyplň ID' : !isValidAlias(alias) ? 'ID smí obsahovat jen písmena, číslice a _'
      : alias !== e?.alias && fin.allAliases().has(alias) ? `ID @${alias} už používá jiný záznam`
      : subs.some((x) => !x.name.trim()) || subEvals.some((x) => x.minor == null) ? 'Doplň názvy a částky v rozpisu'
      : !startDay ? 'Neplatné datum'
      : kind === 'EXPENSE' && shareRows.some((r) => !r.alias || shareParse(r.value) == null) ? 'Podíly lidí: vyber osobu a zadej částku nebo %' : null
    if (error) return
    const ed = parseDay(endDate)
    const uid = savePlanned(e?.uid ?? null, {
      alias, title: title.trim(), kind, accountId, categoryId: transfer ? null : (categoryId && fin.categoryById.get(categoryId)?.kind === catKind ? categoryId : null),
      toAccountId: transfer ? toAccountId : null, followsPlanId: followSrc?.uid ?? null, followDays: followSrc ? Number(followDays) || 0 : 0,
      amount: useFormula ? 0 : minor!, expression: useFormula ? formula : amount, useFormula: useFormula ? 1 : 0,
      startDate: toEpochDay(startDay!), recurrence: followSrc ? String(followSrc.f.recurrence) : recurrence,
      interval: Math.max(1, Number(interval) || 1), windowDays: Number(windowDays) || 0,
      endType: followSrc ? (endType === 'COUNT' ? 'NEVER' : endType) : recurrence === 'NONE' ? 'NEVER' : endType,
      endDate: endType === 'DATE' && ed ? toEpochDay(ed) : null, endCount: endType === 'COUNT' ? Math.max(1, Number(endCount) || 1) : null,
      reminderDays: reminder.trim() ? Number(reminder) : null, note: note.trim(), active: active ? 1 : 0, workdayOnly: workdayOnly ? 1 : 0,
      createdAt: (f0.createdAt as number) ?? Date.now(), pausedFrom: f0.pausedFrom ?? null, pausedUntil: f0.pausedUntil ?? null,
      autoConfirmFrom: autoConfirm ? (f0.autoConfirmFrom ?? tday) : null, dueDateRate: dueDateRate ? 1 : 0, tags: joinTags([tags]),
      payer: kind === 'INCOME' && payer ? fin.personById.get(payer)?.alias ?? '' : '',
      shares: kind === 'EXPENSE' ? formatShares(shareRows.map((r) => ({ alias: r.alias, ...shareParse(r.value)! }))) : '',
    }, subs.map((x, i) => ({ name: x.name.trim(), amount: subEvals[i].minor!, expression: x.expr })), toEpochDay(parseDay(priceFrom) ?? today()))
    go('/plany/' + uid)
  }
  /** „100“ = částka, „50 %“ = podíl z ceny. */
  function shareParse(v: string): { amount: number | null; percent: number | null } | null {
    const t = v.trim()
    if (t.endsWith('%')) { const p = Number(t.slice(0, -1).trim().replace(',', '.')); return p > 0 && p <= 100 ? { amount: null, percent: p } : null }
    const m = evaluateAmount(t, currency, ctx).minor
    return m != null && m > 0 ? { amount: m, percent: null } : null
  }
  let followers = $derived(e ? fin.planned.filter((p) => p.f.followsPlanId === e.uid).length : 0)
</script>

<div class="col">
  <div class="row"><h2 class="grow">{e ? 'Upravit plán' : 'Nový plán'}</h2>
    <button class="icon-btn" aria-label="Zavřít" onclick={() => go(e ? '/plany/' + e.uid : '/plany')}><Icon name="close" /></button></div>
  <div class="seg">{#each ['EXPENSE', 'INCOME', 'TRANSFER'] as k}<button class:on={kind === k} onclick={() => (kind = k as TxKind)}>{TX_KIND_LABEL[k as TxKind]}</button>{/each}</div>
  <label class="field"><span>Název</span><input class="input" bind:value={title} /></label>
  <Pick label={transfer ? 'Z účtu' : 'Účet'} value={accountId} onchange={(v) => (accountId = v)}
    options={fin.accounts.filter((a) => !a.archived || a.uid === accountId).map((a) => ({ value: a.uid as string | null, label: `${a.name} (${a.currency})`, color: a.color }))} />
  {#if transfer}
    <Pick label="Na účet" value={toAccountId} onchange={(v) => (toAccountId = v)} options={targets.map((a) => ({ value: a.uid as string | null, label: a.name, color: a.color }))} />
  {:else}
    <Pick label="Kategorie" value={categoryId && fin.categoryById.get(categoryId)?.kind === catKind ? categoryId : null} onchange={(v) => (categoryId = v)}
      options={[{ value: null as string | null, label: 'Bez kategorie', color: 0xff9e9e9e }, ...fin.categoryTree(catKind).map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: !!c.parentId }))]} />
  {/if}
  <div class="seg"><button class:on={!useFormula} onclick={() => (useFormula = false)}>Pevná částka</button><button class:on={useFormula} onclick={() => (useFormula = true)}>Vzorec</button></div>
  {#if useFormula}
    <label class="field"><span>Vzorec</span><input class="input" bind:value={formula} placeholder="pracovni_dny() * 1200" />
      <span class="hint" class:err={!!preview?.error}>{preview?.error ?? (preview?.amount != null ? `První termín: ${formatMoney(preview.amount, currency, s.decimalComma)}` : 'Počítá se pro každý termín zvlášť')}</span></label>
  {:else}
    <AmountField bind:value={amount} {currency} label="Částka" hint="Částka v cizí měně (50 EUR) se přepočítává aktuálním kurzem až do potvrzení" />
  {/if}
  {#if priceChanged}<label class="field"><span>Nová cena platí od</span><input class="input" type="date" bind:value={priceFrom} /></label>{/if}

  {#if sources.length && (transfer || kind === 'EXPENSE')}
    <Pick label="Termín podle jiného plánu (např. po výplatě)" value={followsId} onchange={(v) => (followsId = v)}
      options={[{ value: null as string | null, label: 'Ne – vlastní opakování' }, ...sources.map((p) => ({ value: p.uid as string | null, label: `${p.title} (${fin.model.planDescribe(p.uid)})` }))]} />
  {/if}
  {#if followSrc}
    <label class="field"><span>Kolik dní po „{followSrc.title}“</span><input class="input" inputmode="numeric" bind:value={followDays} placeholder="0" /></label>
    <label class="field"><span>Platí od</span><input class="input" type="date" bind:value={start} /></label>
  {:else}
    <label class="field"><span>{recurrence === 'NONE' ? 'Datum' : 'První termín'}</span><input class="input" type="date" bind:value={start} /></label>
    <Pick ariaLabel="Opakování" value={recurrence} onchange={(v) => (recurrence = v)} options={Object.entries(RECURRENCE).map(([k, [l]]) => ({ value: k, label: l }))} />
    {#if recurrence !== 'NONE'}
      <label class="field"><span>Každých ({RECURRENCE[recurrence][1]})</span><input class="input" inputmode="numeric" bind:value={interval} /></label>
    {/if}
  {/if}
  <label class="field"><span>Rozmezí – může přijít až o N dní později</span><input class="input" inputmode="numeric" bind:value={windowDays} placeholder="0" /></label>
  {#if recurrence !== 'NONE' || followSrc}
    <Pick ariaLabel="Konec" value={endType} onchange={(v) => (endType = v)} options={Object.entries(END_TYPE).filter(([k]) => !followSrc || k !== 'COUNT').map(([k, l]) => ({ value: k, label: l }))} />
    {#if endType === 'DATE'}<label class="field"><span>Poslední termín</span><input class="input" type="date" bind:value={endDate} /></label>{/if}
    {#if endType === 'COUNT'}<label class="field"><span>Počet opakování</span><input class="input" inputmode="numeric" bind:value={endCount} /></label>{/if}
  {/if}
  {#if !followSrc}<label class="switch"><input type="checkbox" bind:checked={workdayOnly} /> Jen pracovní den (víkend a svátek se posunou)</label>{/if}
  <label class="field"><span>Upozornit dní předem</span><input class="input" inputmode="numeric" bind:value={reminder} placeholder="výchozí z nastavení" /></label>
  <label class="switch"><input type="checkbox" bind:checked={autoConfirm} /> Potvrzovat automaticky (v aplikaci)</label>
  {#if !useFormula && /[\p{L}€$¥£@]/u.test(amount)}<label class="switch"><input type="checkbox" bind:checked={dueDateRate} /> Po termínu přepočítat kurzem ze dne splatnosti</label>{/if}
  <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
  <label class="field"><span>Štítky (oddělené čárkou)</span><input class="input" bind:value={tags} /></label>
  <label class="field"><span>ID pro výpočty</span><input class="input" value={alias} oninput={(ev) => { alias = ev.currentTarget.value.trim(); aliasEdited = true }} />
    <span class="hint">@{alias || '…'} vrací částku dalšího termínu</span></label>
  {#if kind === 'EXPENSE'}
    <div class="section-title">Rozpis</div>
    {#each subs as x, i}
      <div class="row"><input class="input grow" placeholder="Položka" bind:value={x.name} />
        <input class="input num subw" placeholder="Částka" bind:value={x.expr} class:bad={!!subEvals[i]?.error} />
        <button class="icon-btn" aria-label="Odebrat" onclick={() => subs.splice(i, 1)}><Icon name="close" /></button></div>
    {/each}
    <div class="row wrap"><button class="btn" onclick={() => subs.push({ name: '', expr: '' })}><Icon name="add" />Přidat položku</button>
      {#if subs.length && !useFormula}<button class="btn text" onclick={() => (amount = toInput(subSum, currency, s.decimalComma))}><Icon name="check" />Částka = součet ({formatMoney(subSum, currency, s.decimalComma)})</button>{/if}</div>
  {/if}
  {#if kind === 'INCOME' && (fin.persons.some(personActive) || payer)}
    <Pick label="Od osoby – splátka dluhu" value={payer} onchange={(v) => (payer = v)}
      options={[{ value: null as string | null, label: 'Nikdo – běžný příjem', color: 0xff9e9e9e },
        ...fin.persons.filter((p) => personActive(p) || p.uid === payer).map((p) => ({ value: p.uid as string | null, label: p.name, color: p.color }))]} />
    {#if payer}<p class="hint">Potvrzený termín se zapíše jako splátka dluhu – i když přijde dřív, než dluh vznikne.</p>{/if}
  {/if}
  {#if kind === 'EXPENSE' && (fin.persons.some(personActive) || shareRows.length)}
    <div class="section-title">Podíly lidí – kolik ti z toho platí ostatní</div>
    {#each shareRows as r, i}
      <div class="row">
        <div class="grow"><Pick ariaLabel="Osoba" value={r.alias || null} onchange={(v) => (r.alias = v ?? '')}
          options={[{ value: null as string | null, label: 'Vyber osobu', color: 0xff9e9e9e },
            ...fin.persons.filter((p) => personActive(p) || p.alias === r.alias).map((p) => ({ value: p.alias as string | null, label: p.name, color: p.color }))]} /></div>
        <input class="input num subw" placeholder="100 nebo 50 %" bind:value={r.value} class:bad={!!r.value.trim() && shareParse(r.value) == null} />
        <button class="icon-btn" aria-label="Odebrat" onclick={() => shareRows.splice(i, 1)}><Icon name="close" /></button></div>
    {/each}
    {#if fin.persons.some(personActive)}<div class="row"><button class="btn" onclick={() => shareRows.push({ alias: '', value: '' })}><Icon name="personAdd" />Přidat podíl</button></div>{/if}
    {#if shareRows.length}<p class="hint">Za každý zaplacený termín se osobě zapíše dluh „dluží mně“.</p>{/if}
  {/if}
  {#if e}<label class="switch"><input type="checkbox" bind:checked={active} /> Aktivní</label>{/if}
  {#if error}<p class="err">{error}</p>{/if}
  <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
    {#if e}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}</div>
  {#if confirmDelete && e}
    <div class="banner err col"><span>„{e.title}“ se smaže i s výjimkami. Už potvrzené pohyby zůstanou.{followers ? ` Navázané plány (${followers}) poběží dál samy se stejným opakováním.` : ''}</span>
      <div class="row"><button class="btn danger" onclick={() => { deletePlanned(e.uid); go('/plany') }}><Icon name="delete" />Smazat</button>
        <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
  {/if}
</div>

<style>.subw { width: 130px; }</style>
