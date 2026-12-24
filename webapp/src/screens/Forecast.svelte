<script lang="ts">
  import Pick from '../components/Pick.svelte'
  import Icon from '../components/Icon.svelte'
  // Výhled (ForecastScreen): zůstatek po dnech ve výchozí měně, nejnižší bod, plánované pohyby v horizontu.
  import { app, go } from '../lib/state.svelte'
  import { toJs } from '../lib/calc'
  import { formatMoney } from '../lib/money'
  import { fromEpochDay } from '../lib/dates'
  import { JsScenario } from '../lib/shared'
  import ScenarioCard, { type Change } from '../components/ScenarioCard.svelte'
  import ScopePicker from '../components/ScopePicker.svelte'
  import { scopeAccounts } from '../components/ScopePicker.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let cur = $derived(s.defaultCurrency)
  let days = $state(Number(sessionStorage.getItem('fc.days')) || 90)
  let scope = $state(sessionStorage.getItem('fc.scope') || 'overview')
  let mode = $state(sessionStorage.getItem('fc.mode') || 'NONE')
  // scénář „co když“ žije jen na této obrazovce, nikam se neukládá
  let changes = $state<Change[]>([])
  $effect(() => { sessionStorage.setItem('fc.days', String(days)); sessionStorage.setItem('fc.scope', scope); sessionStorage.setItem('fc.mode', mode) })
  const MODES: Record<string, string> = { NONE: 'Jen plánované pohyby', AVERAGE: '+ běžná útrata (průměr 3 měsíců)', BUDGET: '+ běžná útrata podle rozpočtů' }
  let uids = $derived(scopeAccounts(fin, scope).map((a) => a.uid))
  let f = $derived(fin.model.forecast(uids, days, mode, toJs(app.ctx!), cur, s.budgetStartDay || 1, changes.map((c) => new JsScenario(c.kind, c.title, c.amount, c.from, c.until, c.recurrence, c.planUid))))
  // výhled beze změn na porovnání
  let plain = $derived(changes.length ? fin.model.forecast(uids, days, mode, toJs(app.ctx!), cur, s.budgetStartDay || 1) : null)
  let events = $derived([...f.added.map((e) => ({ e, added: true })), ...f.events.map((e) => ({ e, added: false }))].sort((a, b) => a.e.day - b.e.day))
  const m = (v: number) => formatMoney(v, cur, comma)
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
  let n = $derived(f.values.length)
  let bad = $derived(f.lowValue != null && s.totalRed != null && f.lowValue < s.totalRed)
  // graf
  const W = 800, H = 220, P = 6
  let minV = $derived(Math.min(0, ...f.values, ...(plain?.values ?? []))), maxV = $derived(Math.max(1, ...f.values, ...(plain?.values ?? [])))
  const xOf = (i: number) => P + (i / Math.max(1, n - 1)) * (W - 2 * P)
  const yOf = (v: number) => H - P - ((v - minV) / Math.max(1, maxV - minV)) * (H - 2 * P)
  const line = (vals: number[]) => vals.map((v, i) => `${i ? 'L' : 'M'}${xOf(i).toFixed(1)},${yOf(v).toFixed(1)}`).join('')
  let path = $derived(line(f.values))
  let diff = $derived(plain && n ? f.values[n - 1] - plain.values[n - 1] : 0)
  let lowIdx = $derived(f.lowDay != null ? f.days.indexOf(f.lowDay) : -1)
  let byDay = $derived(new Map(f.days.map((d, i) => [d, f.values[i]])))
</script>

<section class="col fc">
  <div class="row wrap"><h1 class="grow">Výhled</h1><button class="btn" onclick={() => go('/kalendar')}><Icon name="today" />Kalendář</button></div>
  <div class="chips">{#each [30, 60, 90, 180, 365] as d}<button class="chip" class:on={days === d} onclick={() => (days = d)}>{d === 365 ? 'rok' : `${d} dní`}</button>{/each}</div>
  <div class="row wrap top">
    <div class="grow"><ScopePicker value={scope} onchange={(v) => (scope = v)} /></div>
    <div class="grow"><Pick label="Počítat s" value={mode} onchange={(v) => (mode = v)} options={Object.entries(MODES).map(([k, l]) => ({ value: k, label: l }))} /></div>
  </div>
  <div class="duo">
  <div class="col">
  {#if n}
    <svg viewBox="0 0 {W} {H}" class="chart" role="img" aria-label="Výhled zůstatku">
      {#if minV < 0}<line x1={P} x2={W - P} y1={yOf(0)} y2={yOf(0)} class="zero" />{/if}
      {#if s.totalRed != null && s.totalRed > minV && s.totalRed < maxV}<line x1={P} x2={W - P} y1={yOf(s.totalRed)} y2={yOf(s.totalRed)} class="red" />{/if}
      {#if plain}<path d={line(plain.values)} class="plain" />{/if}
      <path d={path} class="line" />
      {#if lowIdx >= 0}<circle cx={xOf(lowIdx)} cy={yOf(f.values[lowIdx])} r="5" class:bad class="low" />{/if}
    </svg>
    {#if plain}<span class="small muted">Čárkovaně výhled beze změn</span>{/if}
  {:else}<p class="muted">Žádné účty k výhledu.</p>{/if}
  </div>
  <div class="col">
  {#if n}
    <div class="card col sum">
      <div class="row"><span class="grow">Dnes</span><b class="num">{m(f.values[0])}</b></div>
      <div class="row"><span class="grow">Za {days} dní ({short(f.days[n - 1])})</span><b class="num" class:err={f.values[n - 1] < 0}>{m(f.values[n - 1])}</b></div>
      {#if f.lowDay != null && f.lowValue != null}<div class="row"><span class="grow">Nejníž ({short(f.lowDay)})</span><b class="num" class:err={bad}>{m(f.lowValue)}</b></div>{/if}
      {#if bad}<span class="small err">Klesne pod hranici {m(s.totalRed!)} (Nastavení → barvy kalendáře).</span>{/if}
      {#if plain}
        <div class="row"><span class="grow">Rozdíl proti výhledu beze změn</span><b class="num" class:err={diff < 0}>{diff > 0 ? '+' : ''}{m(diff)}</b></div>
        {#if plain.lowDay != null && plain.lowValue != null}<div class="row"><span class="grow">Nejníž beze změn ({short(plain.lowDay)})</span><b class="num">{m(plain.lowValue)}</b></div>{/if}
      {/if}
      {#if mode !== 'NONE'}<span class="small muted">Běžná útrata: asi {m(f.dailySpending)} denně</span>{/if}
    </div>
  {/if}
  <ScenarioCard {changes} currency={cur} onchange={(c) => (changes = c)} />
  </div>
  </div>
  <div class="section-title">Plánované pohyby</div>
  {#if !events.length}<p class="muted small">V horizontu nic.</p>{/if}
  <div class="cards events">
  {#each events as { e, added }, i (i)}
    <button class="list-row" disabled={added} onclick={() => go('/plany/' + e.planUid)}>
      <span class="grow col0"><span class="ell" class:whatif={added}>{e.title}</span>
        <span class="muted small">{short(e.day)}{added ? ' · co když' : ''}{byDay.has(e.day) ? ' · pak ' + m(byDay.get(e.day)!) : ''}</span></span>
      <span class="num" class:inc={e.sign > 0} class:err={e.sign < 0}>{e.sign > 0 ? '+' : '−'}{formatMoney(e.amount, e.currency, comma)}</span>
    </button>
  {/each}
  </div>
</section>

<style>
  .events { --min: 420px; gap: 0 14px; }
  .events > :global(*) { grid-column: auto; }
  .top { align-items: flex-end; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .chart { width: 100%; height: auto; background: var(--surface); border-radius: 12px; }
  .line { fill: none; stroke: var(--primary); stroke-width: 2.5; }
  .plain { fill: none; stroke: var(--muted); stroke-width: 1.5; stroke-dasharray: 5 5; }
  .whatif { color: var(--primary); }
  .zero { stroke: var(--outline); stroke-dasharray: 4 4; }
  .red { stroke: #e53935; stroke-dasharray: 6 4; opacity: 0.7; }
  .low { fill: var(--primary); } .low.bad { fill: #e53935; }
  .sum { padding: 12px; gap: 4px; }
</style>
