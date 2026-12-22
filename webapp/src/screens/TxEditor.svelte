<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Úprava pohybu — stejná pole, výchozí hodnoty a kontroly jako TransactionEditor v aplikaci.
  import { untrack } from 'svelte'
  import { app } from '../lib/state.svelte'
  import { TX_KIND_LABEL, isValidAlias, joinTags, noticeSource, parseTags, slug, uniqueAlias, type Tx, type TxKind } from '../lib/finance'
  import { evaluateAmount, convert, CalcError } from '../lib/calc'
  import { formatMoney, fromMinor, toInput, toMinor } from '../lib/money'
  import { dayOfMs, isoDay, msOfDay, toEpochDay } from '../lib/dates'
  import { css, newUid } from '../lib/ui'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import Files from '../components/Files.svelte'
  import { foreignOf } from '../lib/plans'
  import { ratesOnDays } from '../lib/rates'
  import { afterTxSaved, deleteShareDebts, deleteTxDebts } from '../lib/repay'

  let { uid, presetAccount = null, onDone }: { uid: string | null; presetAccount?: string | null; onDone: (savedUid: string | null) => void } = $props()

  const fin = untrack(() => app.fin!)
  const s = untrack(() => app.settings!)
  const comma = s.decimalComma
  const existing: Tx | undefined = untrack(() => (uid ? fin.txs.find((t) => t.uid === uid) : undefined))
  const preset = untrack(() => presetAccount)
  const defaultAccount = (preset && fin.accountById.get(preset)) || fin.accounts.find((a) => !a.archived && a.inOverview) || fin.accounts[0]

  const notice = noticeSource(existing?.source)
  let kind = $state<TxKind>(existing?.kind ?? 'EXPENSE')
  let title = $state(existing?.title ?? '')
  let accountId = $state<string | null>(existing?.accountId ?? defaultAccount?.uid ?? null)
  let toAccountId = $state<string | null>(existing?.toAccountId ?? null)
  const startCur = (existing?.accountId && fin.accountById.get(existing.accountId)?.currency) || defaultAccount?.currency || 'CZK'
  // platba v cizí měně: jen částka v měně účtu, jinak by ji výraz „50 USD“ při uložení přepočítal novým kurzem
  let amount = $state(existing ? (existing.f.foreignCurrency ? '' : existing.expression.trim()) || toInput(existing.amount, startCur, comma) : '')
  let toAmount = $state(existing?.toAmount != null ? toInput(existing.toAmount, (existing.toAccountId && fin.accountById.get(existing.toAccountId)?.currency) || 'CZK', comma) : '')
  // Zaplaceno v cizí měně („50 USD“): kurz banky a srovnání s ČNB
  let foreignText = $state(existing?.f.foreignCurrency ? `${toInput(Number(existing.f.foreignAmount), String(existing.f.foreignCurrency), comma)} ${existing.f.foreignCurrency}` : '')
  let showForeign = $state(!!existing?.f.foreignCurrency)
  let realAmount = $state(false)
  let realExpr = $state<string | null>(null)
  let categoryId = $state<string | null>(existing?.categoryId ?? null)
  let timestamp = $state(existing?.timestamp ?? Date.now())
  let note = $state(existing?.note ?? '')
  let tags = $state(existing?.tags ?? '')
  // Nový výdaj během výletu dostane jeho štítek, dokud na štítky uživatel nesáhne
  let tagsTouched = $state(!!existing)
  let alias = $state(existing?.alias ?? '')
  let aliasEdited = $state(!!existing)
  let receipt = $state<string | null>(existing?.receiptImage ?? null)
  let attachments = $state<string[]>(existing?.attachments ?? [])
  interface ItemForm { name: string; expr: string; qty: string; box: string | null; personId: string | null; part: string; warranty: number | null; f: Record<string, unknown> }
  // Příjem od osoby = splátka jejího dluhu
  let personId = $state<string | null>((existing?.f.personId as string) ?? null)
  let personTouched = $state(!!existing)
  const activePersons = fin.persons.filter((p) => !p.f.archived || p.f.archived === 0 || p.f.archived === '0')
  const personOpts = (none: string, sel: string | null) => [{ value: null as string | null, label: none, color: 0xff9e9e9e },
    ...fin.persons.filter((p) => activePersons.includes(p) || p.uid === sel).map((p) => ({ value: p.uid as string | null, label: p.name, color: p.color }))]
  $effect(() => {
    if (personTouched || kind !== 'INCOME' || !accountId) return
    const t = title
    personId = untrack(() => fin.model.guessPayer(t, accountId!) ?? null)
  })
  const fmtQty = (q: number | null, u: string | null) => {
    if (q == null) return ''
    const n = Number.isInteger(q) ? String(q) : String(Math.round(q * 1000) / 1000).replace('.', comma ? ',' : '.')
    return !u || u === 'ks' ? n : `${n} ${u}`
  }
  let items = $state<ItemForm[]>((existing ? fin.itemsByTx.get(existing.uid) ?? [] : []).map((i) => ({
    name: i.name, expr: i.expression.trim() || toInput(i.amount, startCur, comma), qty: fmtQty(i.quantity, i.unit), box: i.receiptBox,
    personId: (i.f.personId as string) ?? null, part: String(i.f.personExpression ?? '').trim() || (i.f.personAmount != null ? toInput(Number(i.f.personAmount), startCur, comma) : ''),
    warranty: i.f.warrantyMonths != null ? Number(i.f.warrantyMonths) : null, f: i.f,
  })))
  let showItems = $state(!existing?.receiptImage)
  let error = $state<string | null>(null)
  let aliasError = $state<string | null>(null)
  let confirmDelete = $state(false)

  let account = $derived(accountId ? fin.accountById.get(accountId) : undefined)
  let toAccount = $derived(toAccountId ? fin.accountById.get(toAccountId) : undefined)
  let currency = $derived(account?.currency ?? 'CZK')
  let catKind = $derived<'EXPENSE' | 'INCOME'>(kind === 'INCOME' ? 'INCOME' : 'EXPENSE')
  let category = $derived(categoryId ? fin.categoryById.get(categoryId) : undefined)
  let validCategory = $derived(category && category.kind === catKind ? category : undefined)
  let crossCurrency = $derived(kind === 'TRANSFER' && !!toAccount && toAccount.currency !== currency)
  let allTags = $derived(fin.allTags())
  $effect(() => {
    if (tagsTouched) return
    tags = kind === 'EXPENSE' ? fin.model.autoTags(timestamp, '') : ''
  })
  let currentTags = $derived(parseTags(tags))
  let suggestions = $derived(allTags.filter((t) => !currentTags.some((c) => c.toLowerCase() === t.toLowerCase())).slice(0, 12))

  const taken = untrack(() => fin.allAliases())
  $effect(() => {
    if (aliasEdited) return
    const base = title.trim() || validCategory?.name || TX_KIND_LABEL[kind]
    alias = uniqueAlias(slug(base), taken)
  })

  const ctx = $derived(app.ctx!)
  let amountEval = $derived(evaluateAmount(amount, currency, ctx))
  const canForeign = $derived(kind === 'EXPENSE' || kind === 'INCOME')
  let amountForeign = $derived(foreignOf(amount, currency))
  let foreign = $derived(canForeign ? amountForeign ?? foreignOf(foreignText, currency) : null)
  // odhad podle ČNB, dokud uživatel částku v měně účtu nepřepíše podle banky
  let estimate = $derived(!!amountForeign || (Number(existing?.f.foreignEstimate ?? 0) === 1 && !realAmount && amountEval.minor === existing!.amount))
  let dayRates = $state<(code: string) => string | null>(() => null)
  $effect(() => {
    if (!foreign && !crossCurrency) return
    const day = toEpochDay(dayOfMs(timestamp))
    let live = true
    ratesOnDays(app.session!.api, [day]).then((at) => { if (live) dayRates = (c) => at(day, c) })
    return () => { live = false }
  })
  let rateLines = $derived.by(() => {
    const m = amountEval.minor
    if (m == null) return []
    if (foreign) return fin.model.payRate(foreign.amount, foreign.currency, m, currency, kind === 'INCOME', estimate, dayRates, comma)
    const got = crossCurrency ? evaluateAmount(toAmount, toAccount!.currency, ctx).minor : null
    return got != null ? fin.model.exchangeRate(m, currency, got, toAccount!.currency, dayRates, comma) : []
  })
  function useReal() {
    // původní částka se z pole Částka přesune do cizí měny
    if (amountForeign) { foreignText = `${toInput(amountForeign.amount, amountForeign.currency, comma)} ${amountForeign.currency}`; showForeign = true }
    amount = realExpr!; realAmount = true; realExpr = null
  }
  let itemEvals = $derived(items.map((i) => evaluateAmount(i.expr, currency, ctx)))
  let itemsSum = $derived(itemEvals.reduce((a, e) => a + (e.minor ?? 0), 0))

  const UNITS = ['ks', 'kg', 'g', 'l', 'ml', 'bal', 'm']
  const QTY = /^\s*(\d+(?:[.,]\d+)?)\s*(ks|kg|g|l|ml|bal|m)?\s*$/i
  function parseQty(t: string): [number | null, string | null] | null {
    if (!t.trim()) return [null, null]
    const m = QTY.exec(t)
    if (!m) return null
    const q = Number(m[1].replace(',', '.'))
    if (!(q > 0)) return null
    const u = (m[2] ?? '').toLowerCase() || null
    return [q, u === 'ks' ? null : u]
  }

  const accountOpts = $derived(fin.accounts.map((a) => ({ value: a.uid as string | null, label: `${a.name} (${a.currency})`, color: a.color })))
  const categoryOpts = $derived([{ value: null as string | null, label: 'Bez kategorie', color: 0xff9e9e9e },
    ...fin.categoryTree(catKind).map((c) => ({ value: c.uid as string | null, label: c.parentId && fin.categoryById.get(c.parentId)?.kind === catKind ? c.name : c.name, color: c.color, indent: !!c.parentId && fin.categoryById.get(c.parentId)?.kind === catKind }))])

  function addTag(t: string) { tagsTouched = true; tags = joinTags([tags, t]) }

  function save() {
    const minor = amountEval.minor
    error =
      !account ? 'Vyber účet'
      : amountEval.error ? `Částka: ${amountEval.error}`
      : minor == null ? 'Vyplň částku'
      : kind !== 'ADJUSTMENT' && minor <= 0 ? 'Částka musí být kladná'
      : kind === 'ADJUSTMENT' && minor === 0 ? 'Oprava nesmí být nulová'
      : kind === 'TRANSFER' && !toAccount ? 'Vyber cílový účet'
      : canForeign && showForeign && foreignText.trim() && !foreign ? 'Zaplaceno v cizí měně: napiš i měnu, třeba 50 USD'
      : !alias.trim() ? 'Vyplň ID'
      : kind === 'EXPENSE' && items.some((i) => !i.name.trim()) ? 'Každá položka musí mít název'
      : kind === 'EXPENSE' && itemEvals.some((e) => e.minor == null) ? 'Každá položka musí mít platnou cenu'
      : kind === 'EXPENSE' && items.some((i) => parseQty(i.qty) == null) ? 'Množství položky: např. 2 nebo 0,5 kg'
      : null
    if (error?.includes('položk')) showItems = true
    if (error) return
    if (!isValidAlias(alias)) { aliasError = 'ID smí obsahovat jen písmena, číslice a _'; return }
    if (alias !== existing?.alias && taken.has(alias)) { aliasError = `ID @${alias} už používá jiný záznam`; return }

    let toMinorV: number | null = null
    if (crossCurrency) {
      const te = evaluateAmount(toAmount, toAccount!.currency, ctx)
      if (te.minor != null) toMinorV = te.minor
      else try { toMinorV = toMinor(convert(fromMinor(minor!, currency), currency, toAccount!.currency, ctx.rates), toAccount!.currency) }
      catch (e) { error = `Připsaná částka: ${(e as CalcError).message}`; return }
    }
    const finalTitle = title.trim() || validCategory?.name || TX_KIND_LABEL[kind]
    const id = existing?.uid ?? newUid()
    const v = app.vault!
    v.put('transactions', id, {
      ...(existing?.f ?? {}),
      alias, kind, accountId: account!.uid, toAccountId: kind === 'TRANSFER' ? toAccount?.uid ?? null : null,
      amount: minor, toAmount: toMinorV,
      categoryId: kind === 'EXPENSE' || kind === 'INCOME' ? validCategory?.uid ?? null : null,
      timestamp, title: finalTitle, note: note.trim(), expression: foreign && amountForeign ? toInput(minor!, currency, comma) : amount,
      foreignAmount: foreign?.amount ?? null, foreignCurrency: foreign?.currency ?? null, foreignEstimate: foreign && estimate ? 1 : 0,
      receiptImage: kind === 'EXPENSE' ? receipt : null,
      tags: joinTags([tags]), attachments: attachments.join('\n'),
      personId: kind === 'INCOME' && personId && fin.personById.get(personId) ? personId : null,
    })
    // Položky: jako aplikace (smazat a vložit znovu)
    for (const i of fin.itemsByTx.get(id) ?? []) v.delete('transaction_items', i.uid)
    if (kind === 'EXPENSE') items.forEach((it, idx) => {
      const q = parseQty(it.qty)!
      v.put('transaction_items', newUid(), {
        ...it.f, transactionId: id, name: it.name.trim(), amount: itemEvals[idx].minor!, expression: it.expr,
        receiptBox: it.box, quantity: q[0], unit: q[1], sortOrder: idx, categoryId: (it.f.categoryId as string) ?? null,
        personId: it.personId && fin.personById.get(it.personId) ? it.personId : null,
        personAmount: it.personId && it.part.trim() ? partEval(it, it.part).minor : null,
        personExpression: it.personId ? it.part.trim() : '', warrantyMonths: it.warranty,
      })
    })
    afterTxSaved(id, existing?.alias ?? null)
    v.sync()
    onDone(id)
  }

  function remove() {
    const v = app.vault!
    for (const i of fin.itemsByTx.get(existing!.uid) ?? []) v.delete('transaction_items', i.uid)
    v.delete('transactions', existing!.uid)
    deleteTxDebts(existing!.alias)
    const occ = existing!.f.occurrenceDate
    if (existing!.plannedId && occ != null) deleteShareDebts(existing!.plannedId, Number(occ))
    v.sync()
    onDone(null)
  }

  /** Kolik z položky platí osoba: „/ 5“, „50 %“, „cena / 2“ se počítá z ceny položky. */
  const partEval = (it: ItemForm, part: string) => evaluateAmount(fin.model.partExpr(part, it.expr), currency, ctx)

  // Nabídka položky: množství, jednotka, záruka, kdo platí
  const WARRANTIES = [12, 24, 36, 60]
  /** Měsíce záruky; null = nevyplněno nebo nesmysl. */
  const warrantyMonths = (w: string) => { const n = Number(w); return /^\d+$/.test(w.trim()) && n >= 1 && n <= 600 ? n : null }
  const untilDay = (m: number) => { const d = new Date(fin.model.warrantyUntil(timestamp, m) * 86_400_000); return `${d.getUTCDate()}. ${d.getUTCMonth() + 1}. ${d.getUTCFullYear()}` }
  let opt = $state<{ it: ItemForm; count: string; unit: string; personId: string | null; whole: boolean; part: string; warranty: string; ownWarranty: boolean } | null>(null)
  function openOptions(it: ItemForm) {
    const q = parseQty(it.qty)
    opt = { it, count: q?.[0] != null ? fmtQty(q[0], null) : '', unit: q?.[1] ?? 'ks', personId: it.personId, whole: !it.part.trim(), part: it.part,
      warranty: it.warranty != null ? String(it.warranty) : '', ownWarranty: it.warranty != null && !WARRANTIES.includes(it.warranty) }
  }
  function step(d: number) {
    const c = Number((opt!.count || '1').replace(',', '.')) + d
    if (c > 0) opt!.count = fmtQty(c, null)
  }
  const countOk = (c: string) => !c.trim() || Number(c.replace(',', '.')) > 0
  function applyOptions() {
    const o = opt!
    const c = o.count.trim().replace('.', comma ? ',' : '.')
    o.it.qty = !c ? '' : o.unit === 'ks' ? c : `${c} ${o.unit}`
    o.it.personId = o.personId
    o.it.part = o.personId && !o.whole ? o.part : ''
    o.it.warranty = warrantyMonths(o.warranty)
    opt = null
  }

  function setDate(e: Event) {
    const val = (e.target as HTMLInputElement).value
    const [y, m, d] = val.split('-').map(Number)
    if (!y) return
    const old = new Date(timestamp)
    timestamp = new Date(y, m - 1, d, old.getHours(), old.getMinutes(), old.getSeconds()).getTime()
  }
</script>

<form class="col" onsubmit={(e) => { e.preventDefault(); save() }}>
  <div class="row">
    <h2 class="grow">{existing ? 'Upravit pohyb' : 'Nový pohyb'}</h2>
    {#if existing}<button type="button" class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
    <button type="button" class="icon-btn" aria-label="Zavřít" onclick={() => onDone(existing?.uid ?? null)}><Icon name="close" /></button>
  </div>

  {#if notice}
    <div class="row muted small"><Icon name={notice.auto ? 'bolt' : 'notifications'} />{notice.auto ? 'Zapsáno automaticky z oznámení' : 'Z oznámení'} · {notice.bank}</div>
  {/if}

  {#if kind === 'ADJUSTMENT'}
    <h3>{TX_KIND_LABEL.ADJUSTMENT}</h3>
  {:else}
    <div class="seg">
      {#each ['EXPENSE', 'INCOME', 'TRANSFER'] as k}
        <button type="button" class:on={kind === k} onclick={() => (kind = k as TxKind)}>{TX_KIND_LABEL[k as TxKind]}</button>
      {/each}
    </div>
  {/if}
  {#if !fin.accounts.length}<div class="err">Nejdřív založ účet v záložce Účty.</div>{/if}

  <label class="field"><span>Název</span><input class="input" bind:value={title} /></label>
  <Pick label={kind === 'TRANSFER' ? 'Z účtu' : 'Účet'} options={accountOpts} value={accountId} onchange={(v) => (accountId = v)} />
  {#if kind === 'TRANSFER'}
    <Pick label="Na účet" options={accountOpts.filter((o) => o.value !== accountId)} value={toAccountId} onchange={(v) => (toAccountId = v)} />
  {/if}
  <AmountField bind:value={amount} {currency} label="Částka" allowNegative={kind === 'ADJUSTMENT'} />
  {#if crossCurrency}
    <AmountField bind:value={toAmount} currency={toAccount!.currency} label="Připsáno na cílový účet" hint="Prázdné = přepočet kurzem ČNB" />
  {/if}
  {#if canForeign && !amountForeign}
    {#if showForeign}
      <label class="field"><span>Zaplaceno v cizí měně</span><input class="input" class:bad={!!foreignText.trim() && !foreign} placeholder="např. 50 USD" bind:value={foreignText} />
        {#if foreignText.trim() && !foreign}<span class="hint err">Napiš částku i s měnou, třeba 50 USD</span>{/if}</label>
    {:else}<div><button type="button" class="btn text" onclick={() => (showForeign = true)}><Icon name="add" />Zaplaceno v cizí měně</button></div>{/if}
  {/if}
  {#if rateLines.length}
    <div class="col rate">{#each rateLines as l, i}<span class:small={i > 0} class:muted={i > 0}>{l}</span>{/each}</div>
    {#if foreign && estimate}
      {#if realExpr == null}<button type="button" class="btn" onclick={() => (realExpr = '')}><Icon name="edit" />Doplnit skutečnou částku</button>
      {:else}
        <div class="card col">
          <AmountField bind:value={() => realExpr ?? '', (v) => (realExpr = v)} {currency} label="Částka podle banky" hint="Kolik ti banka opravdu strhla nebo připsala" />
          <div class="row"><button type="button" class="btn primary" disabled={!((evaluateAmount(realExpr, currency, ctx).minor ?? 0) > 0)} onclick={useReal}><Icon name="check" />Použít</button>
            <button type="button" class="btn" onclick={() => (realExpr = null)}><Icon name="close" />Zrušit</button></div>
        </div>
      {/if}
    {/if}
  {/if}
  {#if kind === 'EXPENSE' || kind === 'INCOME'}
    <Pick label="Kategorie" options={categoryOpts} value={validCategory?.uid ?? null} onchange={(v) => (categoryId = v)} />
  {/if}
  {#if kind === 'INCOME' && (activePersons.length || personId)}
    <Pick label="Od osoby – splátka dluhu" options={personOpts('Nikdo – běžný příjem', personId)} value={personId}
      onchange={(v) => { personId = v; personTouched = true }} />
  {/if}
  <label class="field"><span>Datum</span><input class="input" type="date" value={isoDay(dayOfMs(timestamp))} onchange={setDate} /></label>
  <label class="field"><span>Poznámka</span><textarea class="input" bind:value={note}></textarea></label>
  <label class="field"><span>Štítky (oddělené čárkou)</span><input class="input" bind:value={tags} oninput={() => (tagsTouched = true)} /></label>
  {#if suggestions.length}
    <div class="chips">{#each suggestions as t}<button type="button" class="chip" onclick={() => addTag(t)}>#{t}</button>{/each}</div>
  {/if}
  <label class="field"><span>ID pro výpočty</span>
    <div class="row"><span class="muted">@</span><input class="input" class:bad={!!aliasError} value={alias}
      oninput={(e) => { alias = (e.target as HTMLInputElement).value.trim(); aliasEdited = true; aliasError = null }} /></div>
    {#if aliasError}<span class="hint err">{aliasError}</span>{/if}
  </label>

  {#if kind === 'EXPENSE'}
    <div class="row"><h3 class="grow">Položky účtenky</h3>
      {#if receipt}<button type="button" class="btn text" onclick={() => (showItems = !showItems)}>{showItems ? 'Skrýt položky' : `Zobrazit položky (${items.length})`}</button>{/if}
    </div>
    {#if !receipt || showItems}
      {#each items as it, i}
        {@const who = it.personId ? fin.personById.get(it.personId) : undefined}
        <div class="item">
          <div class="row"><input class="input grow" placeholder="Položka" bind:value={it.name} />
            <button type="button" class="icon-btn" aria-label="Odebrat položku" onclick={() => items.splice(i, 1)}><Icon name="close" /></button></div>
          <div class="row" style="align-items:flex-start;padding-right:42px">
            <div class="field qf"><span>Množství</span>
            <button type="button" class="qty" class:bad={parseQty(it.qty) == null} title="Množství, záruka a kdo platí" onclick={() => openOptions(it)}
              style={who ? `background:color-mix(in srgb, ${css(who.color)} 18%, transparent)` : ''}>
              <span class="grow"><b>{it.qty.trim() || '1 ks'}</b><small>{who ? who.name + (it.part.trim() ? ' · část' : '') : 'jen já'}</small></span>
              {#if it.warranty}<span class="sh" title="Záruka"><Icon name="shield" size={18} /></span>{/if}
              <Icon name="expand" />
            </button></div>
            <div class="grow"><AmountField bind:value={it.expr} {currency} label="Cena" allowNegative hint="" /></div>
          </div>
        </div>
      {/each}
      <div class="row wrap">
        <button type="button" class="btn" onclick={() => items.push({ name: '', expr: '', qty: '', box: null, personId: null, part: '', warranty: null, f: {} })}><Icon name="add" />Přidat položku</button>
        {#if items.length}<button type="button" class="btn text" onclick={() => (amount = toInput(itemsSum, currency, comma))}><Icon name="check" />Částka = součet ({formatMoney(itemsSum, currency, comma)})</button>{/if}
      </div>
    {/if}
    <p class="hint">Skenování účtenky a rozpoznání položek je v telefonu.</p>
  {/if}

  <Files bind:receipt bind:attachments showReceipt={kind === 'EXPENSE'} />

  {#if error}<div class="err">{error}</div>{/if}
  <div class="row"><button class="btn primary grow"><Icon name="save" />Uložit</button></div>
</form>

{#if opt}
  {@const wm = warrantyMonths(opt.warranty)}
  {@const pe = opt.personId && !opt.whole ? partEval(opt.it, opt.part) : null}
  <dialog open class="opt">
    <h2>{opt.it.name.trim() || 'Položka'}</h2>
    <div class="col">
      <span class="muted">Množství</span>
      <div class="row stepper">
        <button type="button" class="icon-btn tonal" aria-label="Méně" onclick={() => step(-1)}><Icon name="remove" /></button>
        <div class="grow cnt"><input class="input" class:bad={!countOk(opt.count)} inputmode="decimal" placeholder="1" bind:value={opt.count} /><span class="muted">{opt.unit}</span></div>
        <button type="button" class="icon-btn tonal" aria-label="Více" onclick={() => step(1)}><Icon name="add" /></button>
      </div>
      <div class="chips">{#each UNITS as u}<button type="button" class="chip" class:on={opt.unit === u} onclick={() => (opt!.unit = u)}>{u}</button>{/each}</div>
      <span class="muted">Záruka</span>
      <div class="chips">
        <button type="button" class="chip" class:on={!opt.ownWarranty && !opt.warranty} onclick={() => { opt!.ownWarranty = false; opt!.warranty = '' }}>Nehlídat</button>
        {#each WARRANTIES as m}<button type="button" class="chip" class:on={!opt.ownWarranty && opt.warranty === String(m)} onclick={() => { opt!.ownWarranty = false; opt!.warranty = String(m) }}>{fin.model.warrantyLength(m)}</button>{/each}
        <button type="button" class="chip" class:on={opt.ownWarranty} onclick={() => (opt!.ownWarranty = true)}>Jiná</button>
      </div>
      {#if opt.ownWarranty}<label class="field"><span>Délka záruky v měsících</span><input class="input" class:bad={!!opt.warranty.trim() && wm == null} inputmode="numeric" bind:value={opt.warranty} /></label>{/if}
      {#if wm != null}<p class="hint">Platí do {untilDay(wm)}. Měsíc předem přijde upozornění do telefonu.</p>{/if}
      {#if activePersons.length || opt.personId}
        <Pick label="Platí" options={personOpts('Já – neplatí nikdo jiný', opt.personId)} value={opt.personId} onchange={(v) => (opt!.personId = v)} />
        {#if opt.personId}
          <div class="seg">
            <button type="button" class:on={opt.whole} onclick={() => (opt!.whole = true)}>Celá položka</button>
            <button type="button" class:on={!opt.whole} onclick={() => (opt!.whole = false)}>Jen část</button>
          </div>
          {#if !opt.whole}
            <label class="field"><span>Kolik platí</span><input class="input" class:bad={!!opt.part.trim() && pe?.minor == null} bind:value={opt.part} />
              <span class="hint" class:err={!!pe?.error}>{pe?.text ? `= ${pe.text}` : pe?.error ?? 'Např. 50, / 2 nebo 50 % – počítá se z ceny položky'}</span></label>
          {/if}
          <p class="hint">Osobě se zapíše dluh „dluží mně“ s rozpisem položek.</p>
        {/if}
      {/if}
    </div>
    <div class="row" style="justify-content:flex-end">
      <button type="button" class="btn" onclick={() => (opt = null)}><Icon name="close" />Zrušit</button>
      <button type="button" class="btn primary" disabled={!countOk(opt.count) || (opt.ownWarranty && wm == null) || (!!opt.personId && !opt.whole && !((pe?.minor ?? 0) > 0))}
        onclick={applyOptions}><Icon name="check" />Hotovo</button>
    </div>
  </dialog>
{/if}

{#if confirmDelete && existing}
  <dialog open>
    <h2>Smazat pohyb?</h2>
    <p>„{existing.title}“ se smaže. Nejde to vrátit.</p>
    <div class="row" style="justify-content:flex-end">
      <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button>
      <button class="btn primary" onclick={remove}><Icon name="delete" />Smazat</button>
    </div>
  </dialog>
{/if}

<style>
  .qf { flex: .8; min-width: 0; }
  .qty { display: flex; align-items: center; gap: 4px; height: 40px; padding: 0 8px 0 12px; border: 0; line-height: 1.15;
    border-radius: 8px; background: var(--surface-2); color: inherit; text-align: left; cursor: pointer; font: inherit; }
  .qty span { display: flex; flex-direction: column; min-width: 0; }
  .qty .sh { color: var(--primary); }
  .qty b { font-size: .92rem; }
  .qty small { font-size: .74rem; opacity: .7; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .qty.bad b { color: var(--error); }
  .opt { width: min(420px, 92vw); padding: 20px 22px; display: flex; flex-direction: column; gap: 14px; }
  .opt h2 { margin: 0; }
  .opt .col { gap: 10px; }
  .stepper { align-items: center; }
  .cnt { display: flex; align-items: center; gap: 6px; }
  .cnt input { text-align: center; font-size: 1.15em; }
  .tonal { background: var(--primary-c); border-radius: 50%; }
  .item { border: 1px solid var(--outline); border-radius: 10px; padding: 8px; display: flex; flex-direction: column; gap: 6px; }
  dialog[open] { position: fixed; inset: 0; margin: auto; box-shadow: 0 0 0 100vmax #0006; z-index: 50; }
</style>
