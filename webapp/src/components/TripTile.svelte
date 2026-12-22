<script lang="ts">
  // Dlaždice výletu (TripTile.kt); texty a výpočty ze sdíleného TripTiles přes model.trips().
  import Icon, { type IconName } from './Icon.svelte'
  import Donut from './Donut.svelte'
  import Columns from './Columns.svelte'
  import { app, go } from '../lib/state.svelte'
  import { tripList, type TripFigure } from '../lib/trips'
  import { evaluateAmount } from '../lib/calc'
  import { formatAmount, formatMoney, fromMinor, rateUnit, symbol } from '../lib/money'
  import { rateHistory, type RatePoint } from '../lib/rates'
  import { formatDate, fromEpochDay, toEpochDay, today } from '../lib/dates'
  import { Dec } from '../lib/decimal'
  import { css, foldSlices } from '../lib/ui'
  import type { Tx, Widget } from '../lib/finance'

  let { w, icon, label }: { w: Widget; icon: IconName; label: string } = $props()
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let list = $derived(tripList())
  // Vybraný výlet, jinak první v pořadí (probíhající, nejbližší)
  let p = $derived(w.config.tripId ? list.find((x) => x.uid === w.config.tripId) : list.find((x) => !Number(x.fields.archived ?? 0)))
  let cur = $derived(String(p?.fields.currency ?? 'CZK'))
  let local = $derived(p?.fields.localCurrency && p.fields.localCurrency !== cur ? String(p.fields.localCurrency) : null)
  let figure = $derived<TripFigure | null>(!p ? null : w.type === 'TRIP_LEFT' ? p.left : w.type === 'TRIP_TODAY' ? p.today : w.type === 'TRIP_COUNTDOWN' ? p.countdown : w.type === 'TRIP_DEBTS' ? p.debtFigure : null)
  let title = $derived(w.config.title || (figure ? (w.type === 'TRIP_LEFT' ? `${p!.fields.name} · ${figure.title.toLowerCase()}` : figure.title) : label))
  const fmt = (n: number) => formatAmount(Dec.parse(n.toFixed(2)), cur, comma)
  const major = (minor: number) => fromMinor(minor, cur).toNumber()
  const open = () => go(p ? '/vylety/' + p.uid : '/vylety')
  let txs = $derived.by(() => {
    if (w.type !== 'TRIP_SPENDING' || !p) return []
    const m = new Map(fin.txs.map((t) => [t.uid, t]))
    return p.txs.slice(0, 20).map((u) => m.get(u)).filter((t): t is Tx => !!t)
  })

  // --- rychlý převod
  let text = $state('')
  let ev = $derived(local && app.ctx ? evaluateAmount(text, local, app.ctx) : { minor: null, text: null, error: null })
  let quick = $derived(p && ev.minor != null ? fin.model.tripQuick(p.uid, ev.minor, (c) => app.rates(c)?.toPlain() ?? null, comma) : null)

  // --- kurz
  let code = $derived(w.config.currency || (local ?? (cur !== 'CZK' ? cur : 'EUR')))
  let points = $state<RatePoint[]>([])
  $effect(() => {
    if (w.type !== 'TRIP_RATE' || !app.session) return
    const c = code
    points = []
    rateHistory(app.session.api, c, toEpochDay(today()) - 35).then((r) => { if (c === code) points = r }).catch(() => { /* offline: zůstane jen dnešní kurz */ })
  })
  let rate = $derived(points.at(-1)?.rate ?? (app.rateTable?.rates[code] ? Number(app.rateTable.rates[code]) : null))
  let unit = $derived(rateUnit(code, s.ratesPer100))
  let week = $derived.by(() => { const l = points.at(-1), a = l && points.filter((x) => x.day <= l.day - 7).at(-1); return l && a ? (l.rate / a.rate - 1) * 100 : null })
  const num = (v: number, d: number) => v.toLocaleString(comma ? 'cs-CZ' : 'en-US', { minimumFractionDigits: d, maximumFractionDigits: d })
  let lo = $derived(Math.min(...points.map((x) => x.rate))), hi = $derived(Math.max(...points.map((x) => x.rate)))
  let path = $derived(points.length < 2 ? '' : points.map((x, i) => {
    const a = points[0].day, b = points.at(-1)!.day
    return `${i ? 'L' : 'M'}${(((x.day - a) / Math.max(1, b - a)) * 400).toFixed(1)},${(hi > lo ? 4 + ((hi - x.rate) / (hi - lo)) * 92 : 50).toFixed(1)}`
  }).join(''))
</script>

<div class="head"><Icon name={icon} size={16} /><span class="grow ell">{title}</span></div>
<div class="body">
  {#if w.type === 'TRIP_RATE'}
    {#if rate == null}<span class="small muted">Kurz {code} není stažený</span>
    {:else}
      <button class="plain" onclick={() => go('/kurzy/' + code)}>
        <span class="row"><b class="grow num mid">{unit} {symbol(code)} = {num(rate * unit, 3)} Kč</b>
          {#if week != null}<span class="small muted">{week > 0 ? '+' : ''}{num(week, 1)} % za týden</span>{/if}</span>
        {#if w.height >= 2 && path}
          <svg viewBox="0 0 400 100" preserveAspectRatio="none"><path d={path} /></svg>
          <span class="small muted">Posledních {points.at(-1)!.day - points[0].day} dní: {num(lo * unit, 3)} až {num(hi * unit, 3)} Kč</span>
        {/if}
      </button>
    {/if}
  {:else if !p}
    <button class="plain small" onclick={() => go('/vylety')}>Vyber výlet v nastavení dlaždice, nebo ho založ ve Výletech.</button>
  {:else if figure}
    <button class="plain" onclick={open}>
      <span class:wide={w.width >= 3} class="fig"><b class="num" class:err={figure.bad}>{figure.main}</b>{#if figure.local}<span class="muted num">{figure.local}</span>{/if}</span>
      {#if w.type === 'TRIP_LEFT' && p.remaining != null}<span class="bar"><i style:width="{Math.max(0, Math.min(100, p.ratio * 100))}%" style:background={figure.bad ? 'var(--error)' : css(Number(p.fields.color))}></i></span>{/if}
      {#each figure.lines as l}<span class="small muted">{l}</span>{/each}
      {#if w.type === 'TRIP_DEBTS'}<span class="debts">{#each p.debts as g (g.person + g.direction)}<span class="row small"><span class="grow ell">{fin.personById.get(g.person)?.name}{g.direction === 'I_OWE' ? ' (dlužím já)' : ''}</span>
        <span class="num" class:err={g.figure.bad} class:muted={!g.figure.bad}>{g.figure.title === 'Zbývá' ? g.figure.main : g.figure.title === 'Vyrovnáno' ? g.figure.title : `${g.figure.title} ${g.figure.main}`}</span></span>{/each}</span>{/if}
    </button>
  {:else if w.type === 'TRIP_CONVERT'}
    {#if !local}<button class="plain small" onclick={open}>Výlet nemá měnu cílové země. Doplň ji v jeho úpravě.</button>
    {:else}
      <div class="row conv">
        <label class="field grow"><span>Cena ({symbol(local)})</span><input class="input num" class:bad={!!ev.error} bind:value={text} inputmode="decimal" autocomplete="off" /></label>
        <div class="grow res">
          {#if quick}<b class="num mid">{quick[0]}</b>{#if quick[1]}<span class="small muted">{quick[1]}</span>{/if}
          {:else}<span class="small" class:err={!!ev.error} class:muted={!ev.error}>{ev.error ?? (ev.minor != null ? 'Chybí kurz, stáhni kurzy měn' : `Napiš cenu a uvidíš ji v ${symbol(cur)}`)}</span>{/if}
        </div>
      </div>
    {/if}
  {:else if w.type === 'TRIP_SPENDING'}
    <div class="scroll">
      {#if !txs.length}<span class="small muted">Zatím žádné výdaje se štítkem „{p.fields.tag}“</span>{/if}
      {#each txs as t (t.uid)}
        <button class="plain row line" onclick={() => go('/pohyby/' + t.uid)}>
          <span class="grow c"><span class="ell">{t.title}</span><span class="small muted">{formatDate(t.timestamp)}</span></span>
          <span class="c right"><span class="num" class:err={t.kind !== 'INCOME'} class:inc={t.kind === 'INCOME'}>{t.kind === 'INCOME' ? '+' : '−'}{formatMoney(t.amount, fin.currencyOf(t), comma)}</span>
            {#if p.other[t.uid]}<span class="small muted num">{p.other[t.uid]}</span>{/if}</span>
        </button>
      {/each}
    </div>
  {:else if w.type === 'TRIP_CATEGORIES'}
    {@const sl = foldSlices(p.categories.map((c) => { const k = c.uid ? fin.categoryById.get(c.uid) : undefined; const v = major(c.amount); return { label: k?.name ?? 'Bez kategorie', value: v, color: k?.color ?? 0xff9e9e9e, text: fmt(v) } }), 7, fmt)}
    <Donut slices={sl} title="Výdaje" value={fmt(sl.reduce((a, x) => a + x.value, 0))} bars={w.config.style === 'bars'} />
  {:else if w.type === 'TRIP_DAYS'}
    {#if !p.days.length}<span class="small muted">Výlet ještě nezačal</span>
    {:else}<Columns groups={p.days.map(([d, v]) => { const x = fromEpochDay(d); return { label: `${x.d}. ${x.m}.`, values: [major(v)] } })} series={[{ label: 'Výdaje', color: Number(p.fields.color) }]} {fmt}
      limit={p.dayLimit != null ? major(p.dayLimit) : null} />{/if}
  {/if}
</div>

<style>
  .head { display: flex; align-items: center; gap: 8px; font-size: .86rem; color: var(--muted); font-weight: 600; margin-bottom: 8px; }
  .body { flex: 1; min-height: 0; display: flex; flex-direction: column; justify-content: center; }
  .plain { background: none; border: 0; padding: 0; color: inherit; font: inherit; text-align: left; cursor: pointer; width: 100%; display: flex; flex-direction: column; gap: 2px; min-width: 0; }
  .plain.row { flex-direction: row; }
  .fig { display: flex; flex-direction: column; } .fig b { font-size: 1.35rem; } .fig.wide { flex-direction: row; align-items: baseline; gap: 10px; }
  .mid { font-size: 1.15rem; }
  .bar { display: block; height: 8px; border-radius: 4px; background: var(--surface-2); overflow: hidden; margin: 4px 0; } .bar i { display: block; height: 100%; }
  svg { width: 100%; height: 40px; } path { fill: none; stroke: var(--primary); stroke-width: 2.5; vector-effect: non-scaling-stroke; }
  .scroll { overflow-y: auto; flex: 1; min-height: 0; } .line { padding: 4px 0; }
  .c, .res { display: flex; flex-direction: column; min-width: 0; } .right { align-items: flex-end; flex: none; }
  .conv { gap: 16px; } .debts { max-height: 90px; overflow-y: auto; }
</style>
