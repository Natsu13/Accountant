<script lang="ts">
  import Icon from './Icon.svelte'
  // Řádek výskytu plánu (OccurrenceRow): termín, účet, stav, částka; potvrzení a výjimky termínu.
  import { app } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { formatMoney, toInput } from '../lib/money'
  import { fromEpochDay, isoDay, parseDay, toEpochDay, today } from '../lib/dates'
  import { css } from '../lib/ui'
  import { confirmOccurrence, foreignOf, setException, type Occ } from '../lib/plans'
  import AmountField from './AmountField.svelte'

  // confirmOnDate = potvrzení předvyplní den termínu místo dneška (uzávěrka: platba má zůstat ve svém měsíci)
  let { o, onopen, showActions = true, confirmOnDate = false }: { o: Occ; onopen?: () => void; showActions?: boolean; confirmOnDate?: boolean } = $props()
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let p = $derived(fin.planned.find((x) => x.uid === o.planUid)!)
  let acc = $derived(p?.accountId ? fin.accountById.get(p.accountId) : undefined)
  let to = $derived(p?.f.toAccountId ? fin.accountById.get(p.f.toAccountId as string) : undefined)
  let cur = $derived(acc?.currency ?? 'CZK')
  let transfer = $derived(p?.kind === 'TRANSFER' && !!to)
  let live = $derived(!!p && !p.useFormula && /[\p{L}€$¥£@]/u.test(p.expression) && !o.confirmedTxUid && o.exceptionAmount == null)
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
  let when = $derived(o.windowEnd !== o.date ? `${short(o.date)}–${short(o.windowEnd)} ${fromEpochDay(o.windowEnd).y}` : `${short(o.date)} ${fromEpochDay(o.date).y}`)
  let color = $derived(p?.f.categoryId ? fin.categoryById.get(p.f.categoryId as string)?.color ?? acc?.color ?? 0 : acc?.color ?? 0)
  let open = $derived(o.status !== 'CONFIRMED' && o.status !== 'SKIPPED')

  let panel = $state<null | 'confirm' | 'move' | 'amount' | 'menu'>(null)
  let expr = $state('')
  let date = $state('')
  let err = $state<string | null>(null)
  function show(k: typeof panel) {
    err = null
    if (k === 'confirm') { expr = live ? p.expression : o.amount != null ? toInput(o.amount, cur, comma) : ''; date = isoDay(confirmOnDate && o.date < toEpochDay(today()) ? fromEpochDay(o.date) : today()) }
    if (k === 'move') date = isoDay(fromEpochDay(o.date))
    if (k === 'amount') expr = o.amount != null ? toInput(o.amount, cur, comma) : ''
    panel = panel === k ? null : k
  }
  function confirm() {
    const ev = evaluateAmount(expr, cur, app.ctx!)
    if (ev.minor == null || ev.minor <= 0) { err = ev.error ?? 'Částka musí být kladná'; return }
    const d = parseDay(date) ?? today(), now = new Date()
    const ts = new Date(d.y, d.m - 1, d.d, now.getHours(), now.getMinutes(), now.getSeconds()).getTime()
    // částka v cizí měně je zatím odhad podle ČNB, částka v měně účtu je skutečná
    const foreign = foreignOf(expr, cur)
    confirmOccurrence(o, ev.minor, ts, foreign ? toInput(ev.minor, cur, comma) : expr, '', null, foreign, !!foreign)
    panel = null
  }
  function move() { const d = parseDay(date); if (!d) { err = 'Neplatné datum'; return } setException(o, { movedTo: toEpochDay(d) }); panel = null }
  function amount() {
    const ev = evaluateAmount(expr, cur, app.ctx!)
    if (ev.minor == null || ev.minor <= 0) { err = ev.error ?? 'Částka musí být kladná'; return }
    setException(o, { amount: ev.minor }); panel = null
  }
</script>

{#if p}
<div class="occ">
  <div class="list-row" role="button" tabindex="0" onclick={() => onopen?.()} onkeydown={(e) => e.key === 'Enter' && onopen?.()}>
    <span class="dot" style:background={css(color)}></span>
    <span class="grow col0">
      <span class="ell">{p.title}</span>
      <span class="small ell" class:err={o.status === 'OVERDUE'} class:muted={o.status !== 'OVERDUE'}>
        {[when, transfer ? `${acc?.name ?? '?'} → ${to?.name ?? '?'}` : acc?.name, o.statusLabel, o.amountError ? `chyba vzorce: ${o.amountError}` : ''].filter(Boolean).join(' · ')}</span>
    </span>
    <span class="col0 right-al">
      {#if o.amount != null}
        <span class="num" class:inc={!transfer && p.kind === 'INCOME'} class:err={!transfer && p.kind !== 'INCOME'} class:muted={o.skipped}>
          {live ? '≈ ' : ''}{transfer ? '' : p.kind === 'INCOME' ? '+' : '−'}{formatMoney(o.amount, cur, comma)}</span>
      {/if}
      {#if live}<span class="muted tiny">{p.expression} · podle kurzu</span>{/if}
    </span>
    {#if showActions && open}
      <button class="btn text" onclick={(e) => { e.stopPropagation(); show('confirm') }}>{transfer ? 'Převedeno' : p.kind === 'INCOME' ? 'Přišlo' : 'Zaplaceno'}</button>
    {/if}
    {#if showActions && o.status !== 'CONFIRMED'}
      <button class="icon-btn" aria-label="Možnosti" onclick={(e) => { e.stopPropagation(); show('menu') }}><Icon name="more" /></button>
    {/if}
  </div>
  {#if panel === 'menu'}
    <div class="chips pad">
      <button class="chip" onclick={() => { setException(o, { skip: !o.skipped }); panel = null }}>{o.skipped ? 'Obnovit' : 'Zrušit tento termín'}</button>
      <button class="chip" onclick={() => show('move')}><Icon name="event" />Posunout datum</button>
      <button class="chip" onclick={() => show('amount')}><Icon name="edit" />Jiná částka pro tento termín</button>
      {#if o.exceptionUid}<button class="chip" onclick={() => { setException(o, { skip: false, movedTo: null, amount: null }); panel = null }}><Icon name="undo" />Vrátit podle pravidla</button>{/if}
    </div>
  {:else if panel === 'confirm'}
    <div class="card col pad">
      <span class="small">Zapíše se skutečný pohyb s tímto datem.{live ? ' Částka se přepočítá dnešním kurzem ČNB jako odhad. Pokud už víš, kolik banka strhla, přepiš ji – uvidíš pak skutečný kurz.' : ''}</span>
      <AmountField bind:value={expr} currency={cur} label="Skutečná částka" />
      <label class="field"><span>Datum</span><input class="input" type="date" bind:value={date} /></label>
      {#if err}<span class="err small">{err}</span>{/if}
      <div class="row"><button class="btn primary" onclick={confirm}><Icon name="check" />Potvrdit</button><button class="btn" onclick={() => (panel = null)}><Icon name="close" />Zrušit</button></div>
    </div>
  {:else if panel === 'move'}
    <div class="card col pad">
      <label class="field"><span>Nové datum</span><input class="input" type="date" bind:value={date} /></label>
      {#if err}<span class="err small">{err}</span>{/if}
      <div class="row"><button class="btn primary" onclick={move}><Icon name="save" />Uložit</button><button class="btn" onclick={() => (panel = null)}><Icon name="close" />Zrušit</button></div>
    </div>
  {:else if panel === 'amount'}
    <div class="card col pad">
      <AmountField bind:value={expr} currency={cur} label={`Částka pro ${when}`} />
      {#if err}<span class="err small">{err}</span>{/if}
      <div class="row"><button class="btn primary" onclick={amount}><Icon name="save" />Uložit</button><button class="btn" onclick={() => (panel = null)}><Icon name="close" />Zrušit</button></div>
    </div>
  {/if}
</div>
{/if}

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .right-al { align-items: flex-end; }
  .tiny { font-size: 0.72rem; }
  .pad { margin: 4px 0 8px 34px; padding: 10px; }
</style>
