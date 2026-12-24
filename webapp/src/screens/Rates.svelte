<script lang="ts">
  // Kurzy měn (RatesScreen) a vývoj kurzu (RateDetailScreen): lístek ČNB, stažení, graf za den / týden / měsíc / rok.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { rateHistory, type RatePoint } from '../lib/rates'
  import { rateUnit, symbol } from '../lib/money'
  import { setSetting } from '../lib/records'
  import { formatDateTime, formatDay, fromEpochDay, today, toEpochDay, plusDays, plusMonths } from '../lib/dates'

  let { code }: { code: string | null } = $props()
  let s = $derived(app.settings!)
  let table = $derived(app.rateTable)
  const fmtNum = (v: number, digits = 4) => v.toLocaleString(s.decimalComma ? 'cs-CZ' : 'en-US', { minimumFractionDigits: digits, maximumFractionDigits: digits })
  let tableDate = $derived(table ? (() => { const [y, m, d] = table.date.split('-').map(Number); return formatDay({ y, m, d }) })() : null)

  let syncing = $state(false), message = $state<string | null>(null)
  async function sync() {
    syncing = true; message = null
    const ok = await app.refreshRates(true)
    message = ok ? `Staženo: kurzy ze dne ${tableDate}` : 'Stažení se nepovedlo (je server online?).'
    syncing = false
  }
  let query = $state('')
  let list = $derived(table ? Object.entries(table.rates).filter(([c]) => !query || c.toLowerCase().includes(query.toLowerCase())) : [])

  // ---------- detail ----------
  const RANGES = [['DAY', 'Den'], ['WEEK', 'Týden'], ['MONTH', 'Měsíc'], ['YEAR', 'Rok']] as const
  let range = $state<'DAY' | 'WEEK' | 'MONTH' | 'YEAR'>('MONTH')
  let points = $state<RatePoint[]>([]), loading = $state(false), error = $state<string | null>(null)
  $effect(() => {
    if (!code) return
    const t = today()
    const from = toEpochDay(range === 'DAY' ? plusDays(t, -14) : range === 'WEEK' ? plusDays(t, -7) : range === 'MONTH' ? plusMonths(t, -1) : plusMonths(t, -12))
    const c = code
    loading = true; error = null
    rateHistory(app.session!.api, c, from).then((p) => { if (c === code) points = p }).catch((e) => { error = e instanceof Error ? e.message : String(e); points = [] })
      .finally(() => (loading = false))
  })
  let unit = $derived(code ? rateUnit(code, s.ratesPer100) : 1)
  let shown = $derived(range === 'DAY' ? points.slice(-2) : points)
  let current = $derived(shown.at(-1)?.rate ?? (code && table?.rates[code] ? Number(table.rates[code]) : null))
  let change = $derived(shown.length >= 2 ? { diff: shown.at(-1)!.rate - shown[0].rate, pct: (shown.at(-1)!.rate / shown[0].rate - 1) * 100 } : null)
  const RANGE_WORD = { DAY: 'den', WEEK: 'týden', MONTH: 'měsíc', YEAR: 'rok' }

  const W = 800, H = 260, PX = 8, PY = 16
  let minR = $derived(shown.length ? Math.min(...shown.map((p) => p.rate)) : 0)
  let maxR = $derived(shown.length ? Math.max(...shown.map((p) => p.rate)) : 1)
  const xOf = (i: number) => PX + (shown.length > 1 ? (i / (shown.length - 1)) * (W - 2 * PX) : 0)
  const yOf = (r: number) => PY + (maxR === minR ? 0.5 : 1 - (r - minR) / (maxR - minR)) * (H - 2 * PY)
  let path = $derived(shown.map((p, i) => `${i ? 'L' : 'M'}${xOf(i).toFixed(1)},${yOf(p.rate).toFixed(1)}`).join(''))
  let area = $derived(shown.length > 1 ? `${path}L${xOf(shown.length - 1)},${H}L${xOf(0)},${H}Z` : '')
  let hover = $state<number | null>(null)
  function onMove(e: PointerEvent) {
    const r = (e.currentTarget as SVGElement).getBoundingClientRect()
    const x = ((e.clientX - r.left) / r.width) * W
    hover = Math.max(0, Math.min(shown.length - 1, Math.round(((x - PX) / (W - 2 * PX)) * (shown.length - 1))))
  }
  let hp = $derived(hover != null ? shown[hover] : null)
</script>

{#if !code}
  <div class="col page">
    <h1>Kurzy měn</h1>
    <div class="card col">
      <span>{table ? `Kurzovní lístek ČNB ze dne ${tableDate}` : 'Kurzy zatím nejsou stažené – převody měn nebudou fungovat.'}</span>
      <span class="small muted">Kurzy se uloží do prohlížeče a fungují i bez internetu.{#if app.ratesAt} Staženo {formatDateTime(app.ratesAt)}.{/if}</span>
      <div class="row wrap"><button class="btn primary" disabled={syncing} onclick={sync}><span class:spin={syncing}><Icon name="sync" /></span>Stáhnout</button>
        {#if message}<span class="small">{message}</span>{/if}</div>
      <label class="switch"><input type="checkbox" checked={s.ratesPer100} onchange={(e) => setSetting('ratesPer100', String(e.currentTarget.checked))} />
        <span class="col0"><span>JPY, HUF… za 100 jednotek</span><span class="small muted">Kurz jako na lístku ČNB (100 ¥ = …), jinak za 1 jednotku.</span></span></label>
    </div>
    {#if table}
      <input class="input" placeholder="Hledat měnu" bind:value={query} />
      <div class="card list cards">
        {#each list as [c, perOne] (c)}
          {@const u = rateUnit(c, s.ratesPer100)}
          <button class="list-row" onclick={() => go('/kurzy/' + c)}>
            <span class="code">{c}</span>
            <span class="grow col0"><span>{u > 1 ? `${u} ` : ''}{c} ({symbol(c)})</span><span class="small muted">Vývoj kurzu</span></span>
            <b class="num">{fmtNum(Number(perOne) * u)} Kč</b><Icon name="right" size={18} />
          </button>
        {/each}
      </div>
    {/if}
  </div>
{:else}
  <div class="col page">
    <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/kurzy')}><Icon name="back" /></button>
      <h1 class="grow">{code} ({symbol(code)})</h1></div>
    <div class="card col">
      <span class="small muted">{unit} {code}</span>
      <b class="big num">{hp ? fmtNum(hp.rate * unit) : current != null ? fmtNum(current * unit) : '—'} Kč</b>
      {#if hp}<span class="small">{formatDay(fromEpochDay(hp.day))}</span>
      {:else if change}
        <span class="small" class:inc={change.diff >= 0} class:err={change.diff < 0}>{change.diff >= 0 ? '▲ +' : '▼ '}{fmtNum(change.diff * unit)} Kč ({change.diff >= 0 ? '+' : ''}{change.pct.toFixed(2).replace('.', s.decimalComma ? ',' : '.')} %) za {RANGE_WORD[range]}</span>
      {/if}
      <div class="seg">{#each RANGES as [k, l]}<button class:on={range === k} onclick={() => (range = k)}>{l}</button>{/each}</div>
      <div class="chartbox">
        {#if shown.length >= 2}
          <svg viewBox="0 0 {W} {H}" class="chart" role="img" aria-label="Vývoj kurzu" preserveAspectRatio="none"
            onpointermove={onMove} onpointerdown={onMove} onpointerleave={() => (hover = null)}>
            <path d={area} class="area" /><path d={path} class="line" />
            {#if hp}<line x1={xOf(hover!)} x2={xOf(hover!)} y1="0" y2={H} class="cursor" /><circle cx={xOf(hover!)} cy={yOf(hp.rate)} r="5" class="dot" />{/if}
          </svg>
        {:else if loading}<p class="muted center">Načítám…</p>
        {:else}<p class="muted center">{error ? `Historii se nepodařilo stáhnout: ${error}` : 'Pro toto období zatím nejsou data.'}</p>{/if}
      </div>
      {#if shown.length >= 2}
        <span class="small muted">{formatDay(fromEpochDay(shown[0].day))} – {formatDay(fromEpochDay(shown.at(-1)!.day))} · {shown.length} {shown.length <= 4 ? 'kurzy' : 'kurzů'} ·
          min {fmtNum(minR * unit)} Kč, max {fmtNum(maxR * unit)} Kč. Najetím nebo tažením v grafu uvidíš kurz v daný den.</span>
      {/if}
    </div>
  </div>
{/if}

<style>
  .page { gap: 14px; }
  .cards { --min: 340px; gap: 0 14px; }
  .cards > :global(*) { grid-column: auto; }
  .list { padding: 6px; }
  .code { width: 46px; font-weight: 700; color: var(--primary); }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .big { font-size: 1.8rem; }
  .chartbox { height: 260px; }
  .chart { width: 100%; height: 100%; touch-action: none; cursor: crosshair; }
  .line { fill: none; stroke: var(--primary); stroke-width: 2.5; vector-effect: non-scaling-stroke; }
  .area { fill: color-mix(in srgb, var(--primary) 14%, transparent); }
  .cursor { stroke: var(--muted); stroke-dasharray: 4 4; vector-effect: non-scaling-stroke; }
  .dot { fill: var(--primary); stroke: var(--surface); stroke-width: 2; }
  .center { text-align: center; padding-top: 100px; }
  .spin { display: inline-flex; animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
</style>
