<script module lang="ts">
  export interface Change { kind: 'EXPENSE' | 'INCOME' | 'DROP'; title: string; amount: number; from: number; until: number | null; recurrence: string; planUid: string | null }
</script>

<script lang="ts">
  // Karta „Co když“ ve výhledu (ScenarioUi.kt): změny scénáře, nikam se neukládají.
  import Icon from './Icon.svelte'
  import Pick from './Pick.svelte'
  import AmountField from './AmountField.svelte'
  import { app } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { formatMoney, fractionDigits } from '../lib/money'
  import { fromEpochDay, isoDay, parseDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { JsScenario } from '../lib/shared'

  let { changes, currency, onchange }: { changes: Change[]; currency: string; onchange: (c: Change[]) => void } = $props()
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  const KINDS: [Change['kind'], string][] = [['EXPENSE', 'Nový výdaj'], ['INCOME', 'Nový příjem'], ['DROP', 'Vynechat plán']]
  const REPEAT = [['NONE', 'Jednorázově'], ['WEEKLY', 'Týdně'], ['MONTHLY', 'Měsíčně'], ['YEARLY', 'Ročně']]
  const now = toEpochDay(today())
  const iso = (d: number) => isoDay(fromEpochDay(d))
  const period = (c: Change) => new JsScenario(c.kind, c.title, c.amount, c.from, c.until, c.recurrence, c.planUid).period()

  // null = zavřeno, -1 = nová změna, jinak pořadí upravované
  let editing = $state<number | null>(null)
  let kind = $state<Change['kind']>('EXPENSE')
  let title = $state(''), amount = $state(''), from = $state(''), until = $state(''), recurrence = $state('NONE'), planUid = $state<string | null>(null)
  let plans = $derived(fin.planned.filter((p) => Boolean(Number(p.f.active ?? 1))).sort((a, b) => a.title.localeCompare(b.title, 'cs')).map((p) => ({ value: p.uid as string | null, label: p.title })))
  let ranged = $derived(kind === 'DROP' || recurrence !== 'NONE')
  let minor = $derived(app.ctx ? evaluateAmount(amount, currency, app.ctx).minor : null)
  let fromDay = $derived(parseDay(from)), untilDay = $derived(parseDay(until))
  let err = $derived(!fromDay ? 'Vyplň datum.' : toEpochDay(fromDay) < now ? 'Datum už je v minulosti.'
    : ranged && untilDay && toEpochDay(untilDay) < toEpochDay(fromDay) ? 'Konec je dřív než začátek.' : '')
  let valid = $derived(!err && (kind === 'DROP' ? plans.some((p) => p.value === planUid) : (minor ?? 0) > 0))

  function edit(i: number) {
    const c = changes[i]
    kind = c?.kind ?? 'EXPENSE'; title = c?.title ?? ''; recurrence = c?.recurrence ?? 'NONE'; planUid = c?.planUid ?? null
    amount = c?.amount ? String(c.amount / 10 ** fractionDigits(currency)) : ''
    from = iso(c?.from ?? now); until = c?.until != null ? iso(c.until) : ''
    editing = i
  }
  function save() {
    if (!valid || editing == null) return
    const drop = kind === 'DROP'
    const c: Change = {
      kind, from: toEpochDay(fromDay!), until: ranged && untilDay ? toEpochDay(untilDay) : null,
      title: drop ? '' : title.trim() || KINDS.find(([k]) => k === kind)![1], amount: drop ? 0 : minor!,
      recurrence: drop ? 'NONE' : recurrence, planUid: drop ? planUid : null,
    }
    onchange(editing < 0 ? [...changes, c] : changes.map((old, i) => (i === editing ? c : old)))
    editing = null
  }
  function remove(i: number) { editing = null; onchange(changes.filter((_, n) => n !== i)) }
</script>

<div class="card col box">
  <b>Co když…</b>
  <span class="small muted">Zkus novou platbu nebo výpadek příjmu. Nic se nezapíše, po odchodu z výhledu scénář zmizí.</span>
  {#each changes as c, i}
    <div class="row">
      <button class="list-row grow" onclick={() => edit(i)}>
        <span class="grow col0"><span class="ell">{c.kind === 'DROP' ? `Bez: ${fin.planned.find((p) => p.uid === c.planUid)?.title ?? 'smazaný plán'}` : c.title}</span>
          <span class="muted small">{period(c)}</span></span>
        {#if c.kind !== 'DROP'}<span class="num" class:inc={c.kind === 'INCOME'} class:err={c.kind === 'EXPENSE'}>{c.kind === 'INCOME' ? '+' : '−'}{formatMoney(c.amount, currency, comma)}</span>{/if}
      </button>
      <button class="icon-btn" aria-label="Odebrat ze scénáře" onclick={() => remove(i)}><Icon name="close" /></button>
    </div>
  {/each}
  {#if editing != null}
    <div class="chips">{#each KINDS as [k, l]}<button class="chip" class:on={kind === k} onclick={() => (kind = k)}>{l}</button>{/each}</div>
    {#if kind === 'DROP'}
      <Pick label="Plán" value={planUid} onchange={(v) => (planUid = v)} options={plans} />
    {:else}
      <label class="field"><span>Název (nepovinný)</span><input class="input" bind:value={title} /></label>
      <AmountField bind:value={amount} {currency} label="Částka" />
      <Pick label="Opakování" value={recurrence} onchange={(v) => (recurrence = v)} options={REPEAT.map(([value, label]) => ({ value, label }))} />
    {/if}
    <div class="row wrap">
      <label class="field grow"><span>{ranged ? 'Od' : 'Datum'}</span><input class="input" type="date" min={iso(now)} bind:value={from} /></label>
      {#if ranged}<label class="field grow"><span>Do včetně (nepovinné)</span><input class="input" type="date" min={from} bind:value={until} /></label>{/if}
    </div>
    {#if err}<span class="err small">{err}</span>{/if}
    <div class="row"><button class="btn primary" disabled={!valid} onclick={save}><Icon name="check" />{editing < 0 ? 'Přidat' : 'Uložit'}</button>
      <button class="btn" onclick={() => (editing = null)}><Icon name="close" />Zrušit</button></div>
  {:else}
    <div class="row"><button class="btn" class:primary={!changes.length} onclick={() => edit(-1)}><Icon name="add" />Přidat změnu</button>
      {#if changes.length}<button class="btn" onclick={() => onchange([])}><Icon name="delete" />Zrušit scénář</button>{/if}</div>
  {/if}
</div>

<style>
  .box { padding: 12px; gap: 8px; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
</style>
