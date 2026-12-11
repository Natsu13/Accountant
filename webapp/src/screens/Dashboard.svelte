<script lang="ts">
  // Přehled: dlaždice z dashboard_widgets (stejné rozložení a nastavení jako v telefonu, mřížka 4 sloupce).
  import { app, go } from '../lib/state.svelte'
  import { PERIOD_LABEL, periodRange, type Account, type Period, type Tx, type Widget } from '../lib/finance'
  import { Dec } from '../lib/decimal'
  import { formatAmount, formatMoney, fromMinor } from '../lib/money'
  import { convert, evaluateDocument } from '../lib/calc'
  import { dayOfMs, plusMonths, today } from '../lib/dates'
  import { css, foldSlices, plural, type Slice } from '../lib/ui'
  import Donut from '../components/Donut.svelte'
  import Columns from '../components/Columns.svelte'
  import TxRow from '../components/TxRow.svelte'

  const LABEL: Record<string, string> = {
    TOTAL: 'Celkem peněz', ACCOUNT: 'Účet', ACCOUNTS: 'Seznam účtů', PIE_CATEGORIES: 'Výdaje podle kategorií', PIE_INCOME_EXPENSE: 'Příjmy a výdaje',
    PIE_ACCOUNTS: 'Rozložení peněz', FORECAST: 'Výhled zůstatku', PENDING: 'Čeká na potvrzení', NOTE: 'Poznámka', DEBTS: 'Dluhy', RECENT: 'Poslední pohyby',
    MONTHLY: 'Po měsících', NOTE_TEXT: 'Poznámka s čísly', NEXT_PAYMENT: 'Nejbližší platba', NOTE_VALUE: 'Hodnota z poznámky', BUDGETS: 'Rozpočty',
    GOALS: 'Spořicí cíle', DEBTS_DUE: 'Očekávané splátky',
  }
  const TX_TILES = new Set(['PIE_CATEGORIES', 'PIE_INCOME_EXPENSE', 'MONTHLY', 'RECENT'])
  /** Dlaždice, jejichž výpočty (plány, rozpočty, cíle, splatnosti) web zatím nemá. */
  const PENDING_PORT: Record<string, string> = { FORECAST: 'plánů', PENDING: 'plánů', NEXT_PAYMENT: 'plánů', BUDGETS: 'rozpočtů', GOALS: 'cílů', DEBTS_DUE: 'dluhů' }

  let fin = $derived(app.fin!)
  // Bez uložených dlaždic: výchozí rozložení jako DashboardDao.seedIfEmpty (jen zobrazení, nic se nezapisuje)
  const DEFAULTS: [string, number, number][] = [['TOTAL', 4, 1], ['PENDING', 4, 2], ['PIE_CATEGORIES', 4, 3], ['FORECAST', 4, 2], ['ACCOUNTS', 4, 3], ['RECENT', 4, 3]]
  let widgets = $derived<Widget[]>(fin.widgets.length ? fin.widgets : DEFAULTS.map(([type, width, height], i) => ({ uid: 'default-' + i, type, width, height, sortOrder: i, config: {} })))
  let s = $derived(app.settings!)
  let rates = $derived(app.rates)
  let cur = $derived(s.defaultCurrency)
  let dc = $derived(s.decimalComma)
  const fmt = (n: number) => formatAmount(Dec.parse(n.toFixed(2)), cur, dc)
  const toCur = (minor: number, from: string): number | null => { try { return convert(fromMinor(minor, from), from, cur, rates).toNumber() } catch { return null } }

  function scope(w: Widget): { list: Account[]; kind: 'overview' | 'all' | 'ids'; label: string } {
    const sc = w.config.accounts ?? (TX_TILES.has(w.type) ? 'all' : 'overview')
    if (sc === 'all') return { list: fin.accounts.filter((a) => !a.archived), kind: 'all', label: 'Všechny účty' }
    if (sc.startsWith('ids:')) {
      const ids = new Set(sc.slice(4).split(','))
      const list = fin.accounts.filter((a) => ids.has(a.uid))
      return { list, kind: 'ids', label: list.length <= 2 ? list.map((a) => a.name).join(', ') || 'Žádný účet' : `${list.length} vybrané účty` }
    }
    return { list: fin.accounts.filter((a) => a.inOverview && !a.archived), kind: 'overview', label: 'Všechny v přehledu' }
  }
  const inRange = (t: Tx, p: Period) => { const [a, b] = periodRange(p); return t.timestamp >= a && t.timestamp < b }
  const period = (w: Widget) => ((w.config.period as Period) in PERIOD_LABEL ? (w.config.period as Period) : 'THIS_MONTH')

  function pieCategories(w: Widget, ids: Set<string>): Slice[] {
    const kind = w.config.kind === 'INCOME' ? 'INCOME' : 'EXPENSE'
    const sums = new Map<string, number>()
    for (const t of fin.txs) if (t.kind === kind && t.accountId && ids.has(t.accountId) && inRange(t, period(w))) {
      const c = t.categoryId ? fin.categoryById.get(t.categoryId) : undefined
      const root = (c?.parentId && fin.categoryById.get(c.parentId)) || c
      const v = toCur(t.amount, fin.currencyOf(t)); if (v == null) continue
      const k = root?.uid ?? '-'
      sums.set(k, (sums.get(k) ?? 0) + v)
    }
    return foldSlices([...sums].map(([id, v]) => { const c = fin.categoryById.get(id); return { label: c?.name ?? 'Bez kategorie', value: v, color: c?.color ?? 0xff9e9e9e, text: fmt(v) } }), 7, fmt)
  }
  function incomeExpense(w: Widget, ids: Set<string>) {
    let inc = 0, exp = 0
    for (const t of fin.txs) if (t.accountId && ids.has(t.accountId) && inRange(t, period(w))) {
      const v = toCur(t.amount, fin.currencyOf(t)); if (v == null) continue
      if (t.kind === 'INCOME') inc += v; else if (t.kind === 'EXPENSE') exp += v
    }
    return { slices: [{ label: 'Příjmy', value: inc, color: 0xff43a047, text: fmt(inc) }, { label: 'Výdaje', value: exp, color: 0xffe53935, text: fmt(exp) }].filter((x) => x.value > 0), diff: fmt(inc - exp) }
  }
  function monthly(w: Widget, ids: Set<string>) {
    const months = Number(w.config.months) || 6
    const t0 = today(), first = plusMonths({ y: t0.y, m: t0.m, d: 1 }, -(months - 1))
    const keys = Array.from({ length: months }, (_, i) => plusMonths(first, i))
    const inc = new Map<string, number>(), exp = new Map<string, number>()
    for (const t of fin.txs) if (t.accountId && ids.has(t.accountId)) {
      const d = dayOfMs(t.timestamp)
      if (d.y * 12 + d.m < first.y * 12 + first.m) continue
      const v = toCur(t.amount, fin.currencyOf(t)); if (v == null) continue
      const k = `${d.y}-${d.m}`
      if (t.kind === 'INCOME') inc.set(k, (inc.get(k) ?? 0) + v); else if (t.kind === 'EXPENSE') exp.set(k, (exp.get(k) ?? 0) + v)
    }
    const kd = w.config.kind ?? 'BOTH'
    const series = [...(kd !== 'EXPENSE' ? [{ label: 'Příjmy', color: 0xff43a047 }] : []), ...(kd !== 'INCOME' ? [{ label: 'Výdaje', color: 0xffe53935 }] : [])]
    const groups = keys.map((m) => ({ label: `${m.m}/${m.y % 100}`, values: [...(kd !== 'EXPENSE' ? [inc.get(`${m.y}-${m.m}`) ?? 0] : []), ...(kd !== 'INCOME' ? [exp.get(`${m.y}-${m.m}`) ?? 0] : [])] }))
    return { series, groups }
  }
  function debtSum(dir: 'OWED_TO_ME' | 'I_OWE') {
    let sum = Dec.ZERO
    for (const d of fin.debts) if (d.direction === dir) { try { sum = sum.add(convert(fromMinor(d.amount, d.currency), d.currency, cur, rates)) } catch { /* bez kurzu */ } }
    return formatAmount(sum, cur, dc)
  }
  function noteValues(noteId: string | undefined) {
    const n = noteId ? fin.notes.find((x) => x.uid === noteId) : undefined
    if (!n || !app.ctx) return null
    const lines = n.content.split('\n')
    const res = evaluateDocument(n.content, app.ctx)
    return { note: n, lines, res }
  }
  function noteOptions(content: string) {
    const lines = content.split('\n')
    const all = evaluateDocument(content, app.ctx!).flatMap((r, i) => r.filter((st) => st.value).map((st) => ({ key: st.name ?? `#${i}`, label: st.name ?? lines[i].trim().slice(0, 40), value: st.value! })))
    const m = new Map<string, (typeof all)[number]>()
    for (const o of all) m.set(o.key, o)
    return m
  }
  const dotFor = (line: string) => {
    const a = /@([\p{L}\p{N}_]+)/u.exec(line)?.[1]
    if (!a) return null
    return fin.accounts.find((x) => x.alias === a)?.color ?? fin.persons.find((x) => x.alias === a)?.color
      ?? (() => { const p = fin.planned.find((x) => x.alias === a); return p?.categoryId ? fin.categoryById.get(p.categoryId)?.color : undefined })() ?? null
  }
  const ROW = 64, GAP = 10
</script>

<div class="row" style="margin-bottom:12px">
  <h1 class="grow">Přehled</h1>
  <button class="btn primary" onclick={() => go('/pohyby/novy')}>+ Pohyb</button>
</div>
<div class="grid">
  {#each widgets as w (w.uid)}
    {@const sc = scope(w)}
    {@const ids = new Set(sc.list.map((a) => a.uid))}
    {@const hero = w.type === 'TOTAL'}
    <div class="tile" class:hero style:grid-column="span {Math.min(4, Math.max(1, w.width))}" style:height="{ROW * w.height + GAP * (w.height - 1)}px">
      {#if w.type !== 'TOTAL' && w.type !== 'ACCOUNT' && w.type !== 'NOTE_VALUE'}
        <div class="head">
          <span class="grow ell">{w.config.title || LABEL[w.type] || w.type}</span>
          {#if w.type === 'PIE_CATEGORIES' || w.type === 'PIE_INCOME_EXPENSE'}<span class="badge">{PERIOD_LABEL[period(w)]}</span>{/if}
          {#if w.type === 'FORECAST'}<span class="badge">{w.config.days || 30} dní</span>{/if}
        </div>
      {/if}
      <div class="body">
        {#if w.type === 'TOTAL'}
          {@const t = fin.total(sc.list, cur, rates)}
          <div class="small">{w.config.title || (sc.kind === 'overview' ? 'Celkem v přehledu' : `Celkem · ${sc.label}`)}</div>
          <div class="big num" class:huge={w.height > 1 && w.width >= 2}>{formatMoney(t.sum, cur, dc)}</div>
          {#if w.height > 1}<div class="small" class:err={t.missing.length}>{t.missing.length ? `Bez kurzu: ${t.missing.join(', ')}` : `${sc.list.length} ${plural(sc.list.length, 'účet', 'účty', 'účtů')}${sc.kind === 'overview' ? ' v přehledu' : ''}`}</div>{/if}
        {:else if w.type === 'ACCOUNT'}
          {@const a = fin.accountById.get(w.config.accountId)}
          {#if !a}<span class="small">Vyber účet v nastavení dlaždice (v telefonu)</span>
          {:else}
            <div class="row"><i class="dot" style:background={css(a.color)}></i><span class="small muted ell">{w.config.title || a.name}</span></div>
            <div class="big num" class:err={fin.balance(a.uid) < 0}>{formatMoney(fin.balance(a.uid), a.currency, dc)}</div>
          {/if}
        {:else if w.type === 'ACCOUNTS'}
          <div class="scroll">
            {#each sc.list as a}
              <div class="row line"><i class="dot" style:background={css(a.color)}></i><span class="grow ell">{a.name}</span>
                <span class="num" class:err={fin.balance(a.uid) < 0}>{formatMoney(fin.balance(a.uid), a.currency, dc)}</span></div>
            {/each}
          </div>
        {:else if w.type === 'PIE_CATEGORIES'}
          {@const sl = pieCategories(w, ids)}
          <Donut slices={sl} title={w.config.kind === 'INCOME' ? 'Příjmy' : 'Výdaje'} value={fmt(sl.reduce((a, x) => a + x.value, 0))} bars={w.config.style === 'bars'} />
        {:else if w.type === 'PIE_INCOME_EXPENSE'}
          {@const ie = incomeExpense(w, ids)}
          <Donut slices={ie.slices} title="Rozdíl" value={ie.diff} />
        {:else if w.type === 'PIE_ACCOUNTS'}
          {@const sl = foldSlices(sc.list.flatMap((a) => { const v = toCur(fin.balance(a.uid), a.currency); return v == null ? [] : [{ label: a.name, value: v, color: a.color, text: fmt(v) }] }), 7, fmt)}
          <Donut slices={sl} title="Celkem" value={fmt(sl.reduce((a, x) => a + x.value, 0))} bars={w.config.style === 'bars'} />
        {:else if w.type === 'MONTHLY'}
          {@const m = monthly(w, ids)}
          <Columns groups={m.groups} series={m.series} {fmt} />
        {:else if w.type === 'DEBTS'}
          <div class="col" style="gap:2px">
            <span class="small muted">Dluží mi</span><span class="num inc strong">{debtSum('OWED_TO_ME')}</span>
            <span class="small muted">Dlužím</span><span class="num err strong">{debtSum('I_OWE')}</span>
          </div>
        {:else if w.type === 'RECENT'}
          <div class="scroll">
            {#each fin.txs.filter((t) => (t.accountId && ids.has(t.accountId)) || (t.toAccountId && ids.has(t.toAccountId))).slice(0, 12) as t (t.uid)}
              <TxRow {t} {fin} comma={dc} onclick={() => go('/pohyby/' + t.uid)} />
            {/each}
          </div>
        {:else if w.type === 'NOTE' || w.type === 'NOTE_TEXT'}
          {@const nv = noteValues(w.config.noteId)}
          {#if !nv}<span class="small">Vyber poznámku v nastavení dlaždice (v telefonu)</span>
          {:else}
            <div class="small muted">{nv.note.title}</div>
            <div class="scroll" class:mono={w.type === 'NOTE_TEXT'}>
              {#if w.type === 'NOTE'}
                {#each nv.res as r, i}{#each r.filter((st) => st.name && st.value) as st}
                  {@const c = dotFor(nv.lines[i] ?? '')}
                  <div class="row line"><i class="dot small-dot" style:background={c != null ? css(c) : 'transparent'}></i><span class="grow ell">{st.name}</span>
                    <b class="num">{formatAmount(st.value!.amount, st.value!.currency, dc)}</b></div>
                {/each}{/each}
              {:else}
                {#each nv.lines as l, i}
                  <div class="nl"><span>{l}</span>{#if nv.res[i]?.some((st) => st.value)}<b class="num"> = {nv.res[i].filter((st) => st.value).map((st) => formatAmount(st.value!.amount, st.value!.currency, dc)).join('; ')}</b>{/if}</div>
                {/each}
              {/if}
            </div>
          {/if}
        {:else if w.type === 'NOTE_VALUE'}
          {@const n = fin.notes.find((x) => x.uid === w.config.noteId)}
          {@const o = n && w.config.value ? noteOptions(n.content).get(w.config.value) : undefined}
          <div class="small muted ell">{w.config.title || o?.label || n?.title || 'Hodnota z poznámky'}</div>
          {#if !n || !w.config.value}<span class="small">Vyber poznámku a hodnotu v nastavení dlaždice</span>
          {:else if !o}<span class="small err">Hodnota „{w.config.value.replace(/^#/, '')}“ už v poznámce není</span>
          {:else}<div class="big num">{formatAmount(o.value.amount, o.value.currency, dc)}</div>{#if w.height > 1}<div class="small muted">{n.title}</div>{/if}{/if}
        {:else if PENDING_PORT[w.type]}
          <span class="small muted">Tahle dlaždice se na webu doplní spolu s obrazovkou {PENDING_PORT[w.type]}.</span>
        {:else}
          <span class="small muted">Neznámá dlaždice {w.type}</span>
        {/if}
      </div>
    </div>
  {/each}
</div>

<style>
  .grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; max-width: 1100px; }
  .tile { background: var(--surface); border: 1px solid var(--outline); border-radius: 18px; padding: 12px 16px; display: flex; flex-direction: column; overflow: hidden; min-width: 0; }
  .tile.hero { background: var(--primary-c); color: var(--on-primary-c); border-color: transparent; }
  .head { display: flex; align-items: center; gap: 8px; font-size: .86rem; color: var(--muted); font-weight: 600; margin-bottom: 8px; }
  .body { flex: 1; min-height: 0; display: flex; flex-direction: column; justify-content: center; }
  .big { font-size: 1.35rem; font-weight: 600; } .big.huge { font-size: 2rem; }
  .strong { font-weight: 600; font-size: 1.05rem; }
  .scroll { overflow-y: auto; flex: 1; min-height: 0; align-self: stretch; }
  .line { padding: 4px 0; }
  .mono { font-family: ui-monospace, Consolas, monospace; font-size: .8rem; }
  .nl { white-space: pre-wrap; }
  .small-dot { width: 8px; height: 8px; }
  @media (max-width: 700px) { .grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .tile { grid-column: span 2 !important; } }
</style>
