<script lang="ts">
  // Vývoj majetku (NetWorthScreen): součet všech účtů v čase, volitelně i s dluhy lidí, ve výchozí měně.
  import { app } from '../lib/state.svelte'
  import { formatMoney } from '../lib/money'
  import { fromEpochDay, plusMonths, toEpochDay, today, lengthOfMonth } from '../lib/dates'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let cur = $derived(s.defaultCurrency)
  const RANGES: [string, number | null][] = [['3 měsíce', 3], ['Rok', 12], ['3 roky', 36], ['Vše', null]]
  let months = $state<number | null>(sessionStorage.getItem('nw.m') === 'all' ? null : Number(sessionStorage.getItem('nw.m')) || 12)
  let withDebts = $state(sessionStorage.getItem('nw.d') !== '0')
  $effect(() => { sessionStorage.setItem('nw.m', months == null ? 'all' : String(months)); sessionStorage.setItem('nw.d', withDebts ? '1' : '0') })

  const t = today(), tDay = toEpochDay(t)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let first = $derived(fin.model.netWorthFirstDay())
  let from = $derived.by(() => {
    const f0 = first < 0 ? tDay : first - 1
    return months == null ? f0 : Math.max(toEpochDay(plusMonths(t, -months)), f0)
  })
  type P = [number, number, number]
  let hasLoans = $derived(fin && app.vault!.all('loans').some((l) => Number(l.fields.inNetWorth)))
  let series = $derived(JSON.parse(fin.model.netWorth(from, tDay, cur, rates, withDebts, 160)) as P[])
  // Konce měsíců s měsíční změnou (nejnovější nahoře)
  let monthRows = $derived.by(() => {
    const ends: number[] = [tDay]
    let d = t
    for (let i = 0; i < 36; i++) {
      d = { y: d.m === 1 ? d.y - 1 : d.y, m: d.m === 1 ? 12 : d.m - 1, d: 1 }
      const end = toEpochDay({ ...d, d: lengthOfMonth(d.y, d.m) })
      if (end < from) break
      ends.unshift(end)
    }
    const vals = ends.map((e) => { const p = (JSON.parse(fin.model.netWorth(e, e, cur, rates, withDebts, 1)) as P[])[0]; return p[1] + p[2] })
    return ends.map((e, i) => ({ day: e, value: vals[i], change: i ? vals[i] - vals[i - 1] : null })).reverse()
  })
  const m = (v: number) => formatMoney(v, cur, s.decimalComma)
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}. ${x.y}` }

  // graf
  const W = 800, H = 240, P = 6
  let totals = $derived(series.map((p) => p[1] + p[2]))
  let minV = $derived(Math.min(...totals)), maxV = $derived(Math.max(...totals))
  let pad = $derived(Math.max(1, (maxV - minV) / 8))
  const xOf = (i: number, n: number) => P + (i / Math.max(1, n - 1)) * (W - 2 * P)
  let yOf = $derived((v: number) => H - P - ((v - (minV - pad)) / Math.max(1, maxV - minV + 2 * pad)) * (H - 2 * P))
  let path = $derived(totals.map((v, i) => `${i ? 'L' : 'M'}${xOf(i, totals.length).toFixed(1)},${yOf(v).toFixed(1)}`).join(''))
  let hover = $state<number | null>(null)
  function pick(e: PointerEvent) {
    const r = (e.currentTarget as SVGElement).getBoundingClientRect()
    hover = Math.max(0, Math.min(totals.length - 1, Math.round(((e.clientX - r.left) / r.width) * (totals.length - 1))))
  }
  let last = $derived(series[series.length - 1])
  let diff = $derived(totals.length ? totals[totals.length - 1] - totals[0] : 0)
</script>

<section class="col nw">
  <h1>Vývoj majetku</h1>
  <div class="row wrap">
    <div class="chips ranges">{#each RANGES as [l, v]}<button class="chip" class:on={months === v} onclick={() => (months = v)}>{l}</button>{/each}</div>
    <label class="switch"><input type="checkbox" bind:checked={withDebts} /> Včetně dluhů s lidmi{hasLoans ? ' a půjček' : ''}</label>
  </div>
  {#if !last}
    <p class="muted">Zatím žádné pohyby.</p>
  {:else}
    <div class="duo">
    <div class="col">
    <div class="card col sum">
      <span class="muted small">Čisté jmění dnes</span>
      <b class="big num">{m(last[1] + last[2])}</b>
      <span class:inc={diff >= 0} class:err={diff < 0}>{diff >= 0 ? '+' : ''}{m(diff)} za zvolené období</span>
      <span class="muted small">Účty {m(last[1])}{withDebts ? ` · ${hasLoans ? 'dluhy' : 'lidé'} ${m(last[2])}` : ''}</span>
    </div>
    {#if totals.length > 1}
      <div class="muted small">{hover != null ? `${short(series[hover][0])}: ${m(totals[hover])}` : `${short(series[0][0])} → ${short(last[0])}`}</div>
      <svg viewBox="0 0 {W} {H}" class="chart" role="img" aria-label="Vývoj majetku" onpointermove={pick} onpointerleave={() => (hover = null)}>
        {#if minV - pad < 0 && maxV + pad > 0}<line x1={P} x2={W - P} y1={yOf(0)} y2={yOf(0)} class="zero" />{/if}
        <path d={path} class="line" />
        {#if hover != null}<line x1={xOf(hover, totals.length)} x2={xOf(hover, totals.length)} y1={P} y2={H - P} class="zero" />
          <circle cx={xOf(hover, totals.length)} cy={yOf(totals[hover])} r="5" class="dot" />{/if}
      </svg>
    {/if}
    </div>
    <div class="col">
    <div class="section-title">Po měsících</div>
    <div class="card col list">
      {#each monthRows as r (r.day)}
        <div class="row"><span class="grow">{r.day === tDay ? 'Dnes' : `${fromEpochDay(r.day).m}/${fromEpochDay(r.day).y}`}</span>
          {#if r.change != null}<span class="small num" class:inc={r.change >= 0} class:err={r.change < 0}>{r.change >= 0 ? '+' : ''}{m(r.change)}</span>{/if}
          <b class="num val">{m(r.value)}</b></div>
      {/each}
    </div>
    </div>
    </div>
  {/if}
</section>

<style>
  .ranges { flex: 1 1 260px; }
  .sum { padding: 14px; gap: 2px; }
  .big { font-size: 1.8rem; }
  .chart { width: 100%; height: auto; background: var(--surface); border-radius: 12px; touch-action: none; }
  .line { fill: none; stroke: var(--primary); stroke-width: 2.5; }
  .zero { stroke: var(--outline); stroke-dasharray: 4 4; }
  .dot { fill: var(--primary); }
  .list { padding: 8px 14px; gap: 6px; }
  .val { min-width: 120px; text-align: right; }
</style>
