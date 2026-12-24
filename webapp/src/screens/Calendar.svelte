<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Kalendář (CalendarScreen): zůstatky ke konci dne (skutečné + nepotvrzené plány), barvy podle hranic, výpis dne.
  import { app, go } from '../lib/state.svelte'
  import { toJs } from '../lib/calc'
  import { formatMoney } from '../lib/money'
  import { dayOfMs, dayOfWeek, formatLongDay, fromEpochDay, holidayName, MONTHS, toEpochDay, today } from '../lib/dates'
  import { setSetting } from '../lib/records'
  import { occurrences } from '../lib/plans'
  import OccRow from '../components/OccRow.svelte'
  import TxRow from '../components/TxRow.svelte'
  import ScopePicker, { scopeAccounts } from '../components/ScopePicker.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  const t0 = today()
  let tday = toEpochDay(t0)
  let ym = $state({ y: t0.y, m: t0.m })
  let selected = $state(tday)
  const shift = (n: number) => { const i = ym.y * 12 + ym.m - 1 + n; ym = { y: Math.floor(i / 12), m: (i % 12) + 1 } }
  const goToday = () => { ym = { y: t0.y, m: t0.m }; selected = tday }

  let accounts = $derived(scopeAccounts(fin, s.calendarAccounts))
  let uids = $derived(accounts.map((a) => a.uid))
  let single = $derived(accounts.length === 1 ? accounts[0] : null)
  let cur = $derived(single ? single.currency : s.defaultCurrency)
  let first = $derived(toEpochDay({ y: ym.y, m: ym.m, d: 1 }))
  let gridStart = $derived(first - (dayOfWeek(fromEpochDay(first)) - 1))
  let days = $derived.by(() => {
    const all = Array.from({ length: 42 }, (_, i) => gridStart + i)
    return fromEpochDay(all[35]).m !== ym.m ? all.slice(0, 35) : all
  })
  let from = $derived(Math.min(days[0], selected)), to = $derived(Math.max(days[days.length - 1], selected))
  const calc = (opt: boolean) => new Map([...fin.model.calendar(from, to, uids, opt, toJs(app.ctx!), s.defaultCurrency, s.totalRed, s.totalGreen)].map((d) => [d.day, d]))
  let cautious = $derived(calc(false))
  let optimistic = $derived(s.optimistic ? calc(true) : null)
  const valueOf = (d: { total?: number | null; accountUids: string[]; balances: number[] } | undefined) =>
    !d ? null : single ? d.balances[d.accountUids.indexOf(single.uid)] ?? null : d.total ?? null
  let occ = $derived(occurrences(tday - 365, to).filter((o) => {
    const p = fin.planned.find((x) => x.uid === o.planUid)
    return !!p && (uids.includes(p.accountId ?? '') || (p.kind === 'TRANSFER' && uids.includes(String(p.f.toAccountId ?? ''))))
  }))
  const lerp = (a: number[], b: number[], k: number) => a.map((x, i) => Math.round(x + (b[i] - x) * k))
  const RED = [229, 57, 53], AMBER = [255, 179, 0], GREEN = [67, 160, 71]
  const ratioColor = (r: number, alpha: number) => { const c = r < 0.5 ? lerp(RED, AMBER, r * 2) : lerp(AMBER, GREEN, (r - 0.5) * 2); return `rgba(${c[0]},${c[1]},${c[2]},${alpha})` }

  let selDay = $derived(fromEpochDay(selected))
  let holiday = $derived(holidayName(selDay))
  let weekend = $derived(dayOfWeek(selDay) >= 6)
  let selBal = $derived(cautious.get(selected)), selOpt = $derived(optimistic?.get(selected))
  let dayOcc = $derived(occ.filter((o) => o.date === selected || o.windowEnd === selected || (o.date < selected && o.windowEnd > selected)))
  let dayTx = $derived(fin.txs.filter((x) => toEpochDay(dayOfMs(x.timestamp)) === selected && (uids.includes(x.accountId ?? '') || uids.includes(x.toAccountId ?? ''))))
  const withOpt = (v: number | null, o: number | null) => v == null ? '—' : formatMoney(v, cur, comma) + (o != null && o !== v ? ` (${formatMoney(o, cur, comma)})` : '')
  function pick(d: number) { selected = d; const x = fromEpochDay(d); if (x.m !== ym.m) ym = { y: x.y, m: x.m } }
</script>

<section class="col cal">
  <div class="row wrap"><h1 class="grow">Kalendář</h1>
    <button class="btn" onclick={() => go('/vyhled')}><Icon name="chart" />Výhled</button>
    <button class="btn" onclick={() => go('/plany')}><Icon name="repeat" />Plánované</button></div>
  <div class="row wrap top">
    <div class="grow"><ScopePicker value={s.calendarAccounts} onchange={(v) => setSetting('calendarAccounts', v)} /></div>
    <label class="switch"><input type="checkbox" checked={s.optimistic} onchange={(e) => setSetting('optimistic', String(e.currentTarget.checked))} /> Zobrazit i optimisticky (v závorce)</label>
  </div>
  <div class="row">
    <button class="icon-btn" aria-label="Předchozí měsíc" onclick={() => shift(-1)}><Icon name="left" /></button>
    <button class="grow plain center" onclick={goToday}><b>{MONTHS[ym.m - 1][0].toUpperCase() + MONTHS[ym.m - 1].slice(1)} {ym.y}</b></button>
    <button class="icon-btn" aria-label="Další měsíc" onclick={() => shift(1)}><Icon name="right" /></button>
    <button class="btn text" onclick={goToday}><Icon name="today" />Dnes</button>
  </div>
  <div class="duo">
  <div class="col">
  <div class="grid">
    {#each ['Po', 'Út', 'St', 'Čt', 'Pá', 'So', 'Ne'] as d, i}<div class="dow" class:err={i >= 5}>{d}</div>{/each}
    {#each days as d (d)}
      {@const x = fromEpochDay(d)}
      {@const b = cautious.get(d)}
      {@const o = optimistic?.get(d)}
      {@const v = valueOf(b)}
      {@const ov = valueOf(o)}
      {@const r = (s.optimistic ? o : b)?.ratio}
      {@const inMonth = x.m === ym.m}
      {@const off = !!holidayName(x) || dayOfWeek(x) >= 6}
      <button class="cell" class:out={!inMonth} class:sel={d === selected} class:hol={!!holidayName(x)}
        style:background={r != null ? ratioColor(r, inMonth ? 0.35 : 0.15) : undefined} onclick={() => pick(d)}>
        <span class="dn" class:today={d === tday} class:err={off && d !== tday}>{x.d}{occ.some((q) => q.date === d || q.windowEnd === d) ? '•' : ''}</span>
        {#if v != null}<span class="v">{fin.model.compact(v, cur, comma)}</span>{/if}
        {#if ov != null && ov !== v}<span class="v muted">({fin.model.compact(ov, cur, comma)})</span>{/if}
      </button>
    {/each}
  </div>
  <div class="muted small">Víkend a svátky červeně · čárka nahoře = státní svátek · • = plánovaný pohyb{s.totalRed == null || s.totalGreen == null ? ' · Barvy: nastav hranice v Nastavení (součet) nebo u účtu.' : ''}</div>

  </div>
  <div class="col">
  <div class="section-title day">{formatLongDay(selDay)}</div>
  {#if holiday || weekend}
    <div class="small err">{holiday ?? 'Víkend'} – {holiday && weekend ? 'státní svátek o víkendu' : holiday ? 'státní svátek, nepracovní den' : 'nepracovní den'} · platby s „pracovní den“ se posunou</div>
  {/if}
  <div class="card row"><span class="grow">{single ? single.name : 'Celkem'}{selected >= tday ? ' (s plány)' : ''}</span><b class="num">{withOpt(valueOf(selBal), valueOf(selOpt))}</b></div>
  {#if !single && accounts.length > 1 && selBal}
    {#each accounts as a (a.uid)}
      {@const i = selBal.accountUids.indexOf(a.uid)}
      {@const oi = selOpt ? selOpt.accountUids.indexOf(a.uid) : -1}
      <div class="row small pad"><span class="grow muted">{a.name}</span>
        <span class="num">{formatMoney(selBal.balances[i] ?? 0, a.currency, comma)}{selOpt && selOpt.balances[oi] !== selBal.balances[i] ? ` (${formatMoney(selOpt.balances[oi], a.currency, comma)})` : ''}</span></div>
    {/each}
  {/if}
  {#if dayOcc.length}<div class="section-title">Plánované</div>{#each dayOcc as o (o.planUid + ':' + o.original)}<OccRow {o} onopen={() => go('/plany/' + o.planUid)} />{/each}{/if}
  {#if dayTx.length}<div class="section-title">Pohyby</div>{#each dayTx as t (t.uid)}<TxRow {t} {fin} {comma} onclick={() => go('/pohyby/' + t.uid)} />{/each}{/if}
  </div>
  </div>
</section>

<style>
  @media (min-width: 1100px) { .day { padding-top: 0; } .cell { min-height: 74px; } }
  .top { align-items: flex-end; } .top > .switch { min-height: 40px; } .top > .grow { min-width: min(100%, 220px); }
  .center { text-align: center; }
  .plain { background: none; border: 0; color: inherit; font: inherit; cursor: pointer; }
  .grid { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: 3px; }
  .dow { text-align: center; font-size: 0.8rem; }
  .cell { position: relative; display: flex; flex-direction: column; align-items: center; gap: 1px; padding: 5px 2px; min-height: 58px;
    border-radius: 8px; border: 2px solid transparent; background: color-mix(in srgb, var(--surface-2) 60%, transparent); color: inherit; font: inherit; cursor: pointer; overflow: hidden; }
  .cell.out { opacity: 0.55; }
  .cell.sel { border-color: var(--primary); }
  .cell.hol::before { content: ''; position: absolute; top: 0; left: 20%; right: 20%; height: 3px; border-radius: 2px; background: var(--err, #e53935); }
  .dn { font-size: 0.82rem; }
  .dn.today { background: var(--primary); color: var(--on-primary, #000); border-radius: 10px; padding: 0 6px; font-weight: 700; }
  .v { font-size: 0.7rem; white-space: nowrap; }
  .pad { padding: 0 12px; }
</style>
