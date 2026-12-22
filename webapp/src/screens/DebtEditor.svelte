<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Položka dluhu nebo splátka (DebtItemEditor): za co, částka výrazem, měna, splátka k položce, datum, splatnost, rozpis, štítky.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { ALL_CURRENCIES, COMMON, formatMoney, symbol, toInput } from '../lib/money'
  import { dayOfMs, fromEpochDay, isoDay, parseDay, toEpochDay } from '../lib/dates'
  import { joinTags, num, str } from '../lib/finance'
  import { DIRECTION_LABEL, deleteDebtItem, saveDebtItem, subItemsOf, type Direction } from '../lib/debts'
  import AmountField from '../components/AmountField.svelte'
  import Pick from '../components/Pick.svelte'

  let { personUid, itemUid, startDirection, startRepayment, startRelated, startTrip = null }:
    { personUid: string; itemUid: string | null; startDirection: Direction; startRepayment: boolean; startRelated: string | null; startTrip?: string | null } = $props()
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  const comma = untrack(() => app.settings!.decimalComma)
  const ex = untrack(() => (itemUid ? app.vault!.get('debt_items', itemUid)?.fields : undefined))
  const relStart = untrack(() => (startRelated ? app.vault!.get('debt_items', startRelated)?.fields : undefined))
  let direction = $state<Direction>(ex ? (str(ex, 'direction') as Direction) : untrack(() => startDirection))
  let repayment = $state(ex ? (num(ex, 'amount') ?? 0) < 0 : untrack(() => startRepayment))
  let title = $state(ex ? str(ex, 'title') ?? '' : untrack(() => repayment) ? 'Splátka' : '')
  let currency = $state(ex ? str(ex, 'currency') ?? 'CZK' : (relStart?.currency as string) ?? untrack(() => app.settings!.defaultCurrency))
  let amount = $state(ex ? (str(ex, 'expression') || toInput(Math.abs(num(ex, 'amount') ?? 0), str(ex, 'currency') ?? 'CZK', comma)) : '')
  const ts0 = ex ? num(ex, 'timestamp') ?? Date.now() : Date.now()
  let date = $state(isoDay(dayOfMs(ts0)))
  let note = $state(ex ? str(ex, 'note') ?? '' : '')
  let tags = $state(ex ? str(ex, 'tags') ?? '' : untrack(() => (startTrip ? app.fin!.model.tagsWithTrip('', startTrip) : '')))
  // Nový dluh během výletu dostane jeho štítek sám (podle data), dokud ho uživatel nezmění
  let tagsTouched = $state(!!ex || !!untrack(() => startTrip))
  $effect(() => {
    const d = parseDay(date), rep = repayment
    untrack(() => { if (!tagsTouched) tags = rep || !d ? '' : app.fin!.model.autoTags(new Date(d.y, d.m - 1, d.d, 12).getTime(), '') })
  })
  let tripUid = $derived(app.fin!.model.tripOfTags(tags) ?? null)
  let trips = $derived(app.fin ? app.vault!.all('trips').filter((t) => !Number(t.fields.archived ?? 0) || t.uid === tripUid) : [])
  let paid = $state(ex ? Boolean(Number(ex.paid ?? 0)) : false)
  let due = $state(ex?.dueDate != null ? isoDay(fromEpochDay(Number(ex.dueDate))) : '')
  let relatedId = $state<string | null>(ex ? str(ex, 'relatedItemId') : untrack(() => startRelated))
  interface Sub { name: string; expr: string; box: string | null }
  const uid0 = untrack(() => itemUid), cur0 = untrack(() => currency)
  let subs = $state<Sub[]>(uid0 ? untrack(() => subItemsOf(uid0)).map((r) => ({ name: str(r.fields, 'name') ?? '',
    expr: str(r.fields, 'expression') || toInput(num(r.fields, 'amount') ?? 0, cur0, comma), box: str(r.fields, 'receiptBox') })) : [])
  let error = $state<string | null>(null)
  let confirmDelete = $state(false)

  let ctx = $derived(app.ctx!)
  let amountEval = $derived(evaluateAmount(amount, currency, ctx))
  let subEvals = $derived(subs.map((x) => evaluateAmount(x.expr, currency, ctx)))
  let subSum = $derived(subEvals.reduce((a, e) => a + (e.minor ?? 0), 0))
  let related = $derived(fin.debts.filter((d) => d.personId === personUid && d.direction === direction && d.amount >= 0 && d.uid !== itemUid))
  let currencies = $derived([...new Set([...COMMON, ...ALL_CURRENCIES])])
  let person = $derived(fin.personById.get(personUid))
  const back = () => go(startTrip ? `/vylety/${startTrip}` : `/lide/${personUid}`)

  function save() {
    const minor = amountEval.minor
    error = !title.trim() ? 'Vyplň, za co to je' : amountEval.error ? `Částka: ${amountEval.error}` : minor == null || minor <= 0 ? 'Částka musí být kladná'
      : !repayment && subs.some((x) => !x.name.trim()) ? 'Každá položka rozpisu musí mít název'
      : !repayment && subEvals.some((e) => e.minor == null) ? 'Každá položka rozpisu musí mít platnou částku' : null
    if (error) return
    const d = parseDay(date) ?? dayOfMs(ts0), t0 = new Date(ts0)
    const timestamp = new Date(d.y, d.m - 1, d.d, t0.getHours(), t0.getMinutes(), t0.getSeconds()).getTime()
    const dueDay = due ? parseDay(due) : null
    saveDebtItem(itemUid, {
      personId: personUid, direction, title: title.trim(), amount: repayment ? -minor! : minor!, currency, timestamp,
      note: note.trim(), expression: amount, paid: repayment ? 0 : paid ? 1 : 0, relatedItemId: repayment ? relatedId : null,
      receiptImage: repayment ? null : ex?.receiptImage ?? null, dueDate: repayment || !dueDay ? null : toEpochDay(dueDay),
      tags: joinTags([tags]), importId: ex?.importId ?? null,
    }, repayment ? [] : subs.map((x, i) => ({ name: x.name.trim(), amount: subEvals[i].minor!, expression: x.expr, receiptBox: x.box })))
    back()
  }
</script>

<div class="col">
  <div class="row">
    <h2 class="grow">{itemUid ? 'Upravit položku' : repayment ? 'Nová splátka' : 'Nový dluh'}</h2>
    {#if itemUid}<button class="btn text" onclick={() => go(`/lide/${personUid}/historie/${itemUid}`)}><Icon name="history" />Historie</button>{/if}
    <button class="icon-btn" aria-label="Zavřít" onclick={back}><Icon name="close" /></button>
  </div>
  {#if person}<div class="muted">{person.name}</div>{/if}
  <div class="seg">
    {#each ['OWED_TO_ME', 'I_OWE'] as d}<button class:on={direction === d} onclick={() => { direction = d as Direction; relatedId = null }}>{DIRECTION_LABEL[d as Direction]}</button>{/each}
  </div>
  <div class="seg">
    <button class:on={!repayment} onclick={() => (repayment = false)}>Dluh</button>
    <button class:on={repayment} onclick={() => (repayment = true)}>Splátka</button>
  </div>
  <label class="field"><span>Za co</span><input class="input" bind:value={title} /></label>
  <div class="row top">
    <div class="grow"><AmountField bind:value={amount} {currency} label={repayment ? 'Splaceno' : 'Částka'} /></div>
    <Pick label="Měna" value={currency} onchange={(v) => (currency = v)} options={currencies.map((c) => ({ value: c, label: `${c} (${symbol(c)})` }))} />
  </div>
  {#if repayment}
    <Pick label="Splátka k položce (nepovinné)" value={relatedId} onchange={(v) => { relatedId = v; const r = v ? fin.debts.find((d) => d.uid === v) : null; if (r) currency = r.currency }}
      options={[{ value: null as string | null, label: '—' }, ...related.map((d) => ({ value: d.uid as string | null, label: `${d.title} (${formatMoney(d.amount, d.currency, s.decimalComma)})` }))]} />
  {/if}
  <label class="field"><span>Datum</span><input class="input" type="date" bind:value={date} /></label>
  <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
  {#if trips.length && !(repayment && relatedId)}
    <Pick label="Výlet" value={tripUid} onchange={(v) => { tagsTouched = true; tags = fin.model.tagsWithTrip(tags, v) }}
      options={[{ value: null as string | null, label: 'Žádný' }, ...trips.map((t) => ({ value: t.uid as string | null, label: String(t.fields.name), color: Number(t.fields.color) }))]} />
  {/if}
  <label class="field"><span>Štítky (oddělené čárkou)</span><input class="input" bind:value={tags} oninput={() => (tagsTouched = true)} /></label>
  {#if !repayment}
    <label class="field"><span>Očekávaná splátka (splatnost)</span><input class="input" type="date" bind:value={due} />
      <span class="hint">Prázdné = bez splatnosti</span></label>
    <label class="switch"><input type="checkbox" bind:checked={paid} /> Zaplaceno (jen značka, zůstatek nemění)</label>
    <div class="section-title">Rozpis – za co to je</div>
    {#each subs as x, i}
      <div class="row top">
        <input class="input grow" placeholder="Položka" bind:value={x.name} />
        <input class="input num sub" placeholder="Částka" bind:value={x.expr} class:bad={!!subEvals[i]?.error} />
        <button class="icon-btn" aria-label="Odebrat" onclick={() => subs.splice(i, 1)}><Icon name="close" /></button>
      </div>
    {/each}
    <div class="row wrap">
      <button class="btn" onclick={() => subs.push({ name: '', expr: '', box: null })}><Icon name="add" />Přidat do rozpisu</button>
      {#if subs.length}<button class="btn text" onclick={() => (amount = toInput(subSum, currency, s.decimalComma))}><Icon name="check" />Částka = součet ({formatMoney(subSum, currency, s.decimalComma)})</button>{/if}
    </div>
  {/if}
  {#if error}<p class="err">{error}</p>{/if}
  <div class="row">
    <button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
    {#if itemUid}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
  </div>
  {#if confirmDelete && itemUid}
    <div class="banner err col"><span>Položka „{title}“ se smaže (zůstane v historii).</span>
      <div class="row"><button class="btn danger" onclick={() => { deleteDebtItem(itemUid!); back() }}><Icon name="delete" />Smazat</button>
        <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
  {/if}
</div>

<style>.top { align-items: flex-start; } .sub { width: 130px; }</style>
