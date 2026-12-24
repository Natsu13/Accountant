<script lang="ts" module>
  import type { IconName } from './Icon.svelte'
  /** Názvy a popisy dlaždic (WidgetType). */
  export const WIDGET_TYPES: [string, string, string, number, number][] = [
    ['TOTAL', 'Celkem peněz', 'Součet účtů v přehledu', 4, 1],
    ['ACCOUNT', 'Účet', 'Zůstatek jednoho účtu', 2, 1],
    ['ACCOUNTS', 'Seznam účtů', 'Účty v přehledu se zůstatky', 4, 3],
    ['PIE_CATEGORIES', 'Výdaje podle kategorií', 'Koláč nebo sloupce za období', 4, 3],
    ['PIE_INCOME_EXPENSE', 'Příjmy a výdaje', 'Koláč nebo sloupce za období', 2, 3],
    ['PIE_ACCOUNTS', 'Rozložení peněz', 'Koláč nebo sloupce zůstatků účtů', 4, 3],
    ['FORECAST', 'Výhled zůstatku', 'Graf předpokládaného součtu na dny dopředu', 4, 2],
    ['PENDING', 'Čeká na potvrzení', 'Plánované pohyby k potvrzení a nadcházející', 4, 2],
    ['NOTE', 'Poznámka', 'Hodnoty z poznámky s výpočty', 4, 2],
    ['DEBTS', 'Dluhy', 'Kdo mi dluží a komu dlužím', 2, 2],
    ['RECENT', 'Poslední pohyby', 'Nejnovější pohyby', 4, 3],
    ['MONTHLY', 'Po měsících', 'Sloupcový graf příjmů a výdajů po měsících', 4, 3],
    ['NOTE_TEXT', 'Poznámka s čísly', 'Celá poznámka s dosazenými hodnotami místo proměnných', 4, 3],
    ['NEXT_PAYMENT', 'Nejbližší platba', 'Nejbližší nadcházející plánovaná platba a pár dalších', 2, 2],
    ['NOTE_VALUE', 'Hodnota z poznámky', 'Jedna vybraná hodnota z poznámky velkým písmem', 2, 1],
    ['BUDGETS', 'Rozpočty', 'Čerpání měsíčních rozpočtů kategorií', 4, 2],
    ['GOALS', 'Spořicí cíle', 'Pokrok spořicích cílů', 4, 2],
    ['DEBTS_DUE', 'Očekávané splátky', 'Dluhy se splatností: po splatnosti, dnes a nejbližší (všichni nebo jeden člověk)', 2, 2],
    ['DAILY', 'Dnes můžeš utratit', 'Kolik vychází na den do výplaty po plánovaných platbách a rezervě', 2, 2],
    ['VOUCHERS', 'Poukazy a karty', 'Platné poukazy a věrnostní karty, klepnutím se ukáže kód', 4, 2],
    ['INV_OPEN', 'Neuhrazené faktury', 'Kolik čeká na úhradu a kolik je po splatnosti', 2, 2],
    ['INV_DUE', 'Splatnost faktur', 'Faktury po splatnosti a ty, které brzy budou splatné', 4, 2],
    ['INV_BILLED', 'Vyfakturováno', 'Součet vystavených faktur za období a srovnání s předchozím', 2, 2],
    ['INV_MONTHLY', 'Fakturace po měsících', 'Sloupce: vyfakturováno a uhrazeno po měsících', 4, 3],
    ['INV_CLIENTS', 'Odběratelé', 'Koláč nebo sloupce: komu jsi kolik vyfakturoval', 4, 3],
    ['INV_TURNOVER', 'Obrat a limit', 'Letošní obrat podle DUZP proti limitu (DPH, paušál)', 4, 1],
    ['INV_RECENT', 'Poslední faktury', 'Nejnovější faktury se stavem', 4, 3],
    ['TRIP_LEFT', 'Zbývá z výletu', 'Zbytek rozpočtu v obou měnách a kolik je utraceno', 4, 2],
    ['TRIP_TODAY', 'Dnes na výletě', 'Denní částka bez toho, co už dnes padlo', 2, 2],
    ['TRIP_COUNTDOWN', 'Odpočet výletu', 'Za kolik dní začíná, kolikátý je den, po návratu souhrn', 2, 2],
    ['TRIP_CONVERT', 'Rychlý převod', 'Cena v místní měně hned v korunách a kolik je to z denní částky', 4, 2],
    ['TRIP_RATE', 'Kurz měny', 'Kurz ČNB, změna za týden a graf', 4, 2],
    ['TRIP_SPENDING', 'Výdaje výletu', 'Poslední pohyby výletu v obou měnách', 4, 3],
    ['TRIP_CATEGORIES', 'Za co výlet', 'Útrata výletu podle kategorií', 4, 3],
    ['TRIP_DAYS', 'Útrata po dnech', 'Sloupec za každý den výletu a denní limit', 4, 3],
    ['TRIP_DEBTS', 'Dluhy z výletu', 'Kdo ti za výlet dluží a kolik zbývá', 4, 2]
  ]
  /** Výchozí rozložení bez uložených dlaždic (DashboardDao.seedIfEmpty); zapíše se až při první úpravě. */
  export const DEFAULT_WIDGETS: [string, number, number][] = [['TOTAL', 4, 1], ['PENDING', 4, 2], ['PIE_CATEGORIES', 4, 3], ['FORECAST', 4, 2], ['ACCOUNTS', 4, 3], ['RECENT', 4, 3]]
  export const BOARD_KEY = 'accountant.board'
  /** Výchozí dlaždice nového přehledu fakturace (WidgetType.INVOICE_PRESET). */
  export const INVOICE_PRESET = ['INV_OPEN', 'INV_BILLED', 'INV_TURNOVER', 'INV_DUE', 'INV_MONTHLY', 'INV_CLIENTS', 'INV_RECENT']
  export const DEFAULT_BOARD = 'Přehled'
  /** Přehled (záložka) dlaždice: config.board, bez něj výchozí. */
  export const boardOf = (w: { config: Record<string, string> }) => w.config.board || DEFAULT_BOARD
  export const LABEL: Record<string, string> = Object.fromEntries(WIDGET_TYPES.map((t) => [t[0], t[1]]))
  export const TYPE_ICON: Record<string, IconName> = {
    TOTAL: 'bank', ACCOUNT: 'wallet', ACCOUNTS: 'wallet', PIE_CATEGORIES: 'pie', PIE_INCOME_EXPENSE: 'pie', PIE_ACCOUNTS: 'pie', FORECAST: 'showChart',
    PENDING: 'repeat', NEXT_PAYMENT: 'event', DEBTS_DUE: 'alarm', BUDGETS: 'payments', DAILY: 'today', VOUCHERS: 'payments', GOALS: 'flag', NOTE: 'calculate', NOTE_TEXT: 'calculate',
    NOTE_VALUE: 'calculate', DEBTS: 'people', RECENT: 'history', MONTHLY: 'barChart',
    INV_OPEN: 'payments', INV_DUE: 'alarm', INV_BILLED: 'payments', INV_MONTHLY: 'barChart', INV_CLIENTS: 'people', INV_TURNOVER: 'chart', INV_RECENT: 'file',
    TRIP_LEFT: 'payments', TRIP_TODAY: 'today', TRIP_COUNTDOWN: 'event', TRIP_CONVERT: 'swap', TRIP_RATE: 'showChart', TRIP_SPENDING: 'history', TRIP_CATEGORIES: 'pie', TRIP_DAYS: 'barChart', TRIP_DEBTS: 'people',
  }
</script>

<script lang="ts">
  import { daily } from '../lib/daily'
  import CatalogIcon from './CatalogIcon.svelte'
  import VoucherCard, { type Voucher } from './VoucherCard.svelte'
  import Icon from './Icon.svelte'
  // Jedna dlaždice přehledu (WidgetTile v HomeScreen).
  import { app, go } from '../lib/state.svelte'
  import { PERIOD_LABEL, periodRange, type Account, type Period, type Tx, type Widget } from '../lib/finance'
  import { Dec } from '../lib/decimal'
  import { formatAmount, formatMoney, fromMinor } from '../lib/money'
  import { convert, evaluateDocument, toJs } from '../lib/calc'
  import { dayOfMs, fromEpochDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { occurrences, type Occ } from '../lib/plans'
  import OccRow from './OccRow.svelte'
  import { css, foldSlices, plural, type Slice } from '../lib/ui'
  import Donut from './Donut.svelte'
  import Columns from './Columns.svelte'
  import TxRow from './TxRow.svelte'
  import TripTile from './TripTile.svelte'

  const TX_TILES = new Set(['PIE_CATEGORIES', 'PIE_INCOME_EXPENSE', 'MONTHLY', 'RECENT'])
  let voucher = $state<string | null>(null)
  const NO_HEADER = new Set(['TOTAL', 'ACCOUNT', 'NOTE_VALUE', 'INV_BILLED', 'INV_TURNOVER', 'DAILY'])

  let { w, preview = false }: { w: Widget; preview?: boolean } = $props()
  let isTrip = $derived(w.type.startsWith('TRIP_'))
  let fin = $derived(app.fin!)
  let sc = $derived(scope(w))
  let ids = $derived(new Set(sc.list.map((a) => a.uid)))
  let hero = $derived(w.type === 'TOTAL')
  let s = $derived(app.settings!)
  let rates = $derived(app.rates)
  let cur = $derived(s.defaultCurrency)
  let dc = $derived(s.decimalComma)
  const fmt = (n: number) => formatAmount(Dec.parse(n.toFixed(2)), cur, dc)
  const toCur = (minor: number, from: string): number | null => { try { return convert(fromMinor(minor, from), from, cur, rates).toNumber() } catch { return null } }

  function scope(w: Widget): { list: Account[]; kind: 'overview' | 'all' | 'ids'; label: string } {
    const sc = w.config.accounts ?? (TX_TILES.has(w.type) ? 'all' : 'overview')
    if (sc === 'all') return { list: fin.accounts.filter((a) => !a.archived), kind: 'all', label: 'Všechny účty' }
    if (sc.startsWith('uids:')) {
      const ids = new Set(sc.slice(5).split(','))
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

  // --- plány, výhled, rozpočty, cíle, splátky (HomeScreen: PENDING, NEXT_PAYMENT, FORECAST, BUDGETS, GOALS, DEBTS_DUE)
  const T = toEpochDay(today())
  const ratesFn = (c: string) => app.rates(c)?.toPlain() ?? null
  const touches = (o: Occ, ids: Set<string>) => {
    const p = fin.planned.find((x) => x.uid === o.planUid)
    return !!p && ((!!p.accountId && ids.has(p.accountId)) || (p.kind === 'TRANSFER' && ids.has(p.f.toAccountId as string)))
  }
  let occYear = $derived(fin && (w.type === 'PENDING' || w.type === 'NEXT_PAYMENT') ? occurrences(T - 365, T + 180) : [])
  function pending(ids: Set<string>): Occ[] {
    const occ = occYear.filter((o) => o.date <= T + 7 && touches(o, ids))
    return [...occ.filter((o) => o.status === 'DUE' || o.status === 'OVERDUE'), ...occ.filter((o) => o.date > T && !o.confirmedTxUid && !o.skipped)]
  }
  function nextPayments(ids: Set<string>): Occ[] {
    return occYear.filter((o) => {
      const p = fin.planned.find((x) => x.uid === o.planUid)
      return !!p && p.kind === 'EXPENSE' && !!p.accountId && ids.has(p.accountId) && !o.confirmedTxUid && !o.skipped && o.windowEnd >= T && o.date >= T
    }).sort((a, b) => a.date - b.date)
  }
  const inDays = (o: Occ) => { const d = o.date - T; return d <= 0 ? 'dnes' : d === 1 ? 'zítra' : d < 5 ? `za ${d} dny` : `za ${d} dní` }
  const planOf = (o: Occ) => fin.planned.find((x) => x.uid === o.planUid)!
  const occCur = (o: Occ) => { const p = planOf(o); return (p.accountId && fin.accountById.get(p.accountId)?.currency) || cur }
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
  function spark(w: Widget, ids: Set<string>) {
    const f = fin.model.forecast([...ids], Number(w.config.days) || 30, w.config.spend || 'NONE', toJs(app.ctx!), cur, s.budgetStartDay || 1)
    const v = f.values, n = v.length, lo = Math.min(...v), hi = Math.max(...v), W = 400, H = 100
    const y = (x: number) => H - 4 - ((x - lo) / Math.max(1, hi - lo)) * (H - 8)
    return { f, n, W, H, path: v.map((x, i) => `${i ? 'L' : 'M'}${((i / Math.max(1, n - 1)) * W).toFixed(1)},${y(x).toFixed(1)}`).join('') }
  }
  let budgetRows = $derived.by(() => { if (w.type !== 'BUDGETS') return [];  const m = fin.model.budgetMonth(s.budgetStartDay || 1); return [...fin.model.budgets(m[0], m[1], ratesFn, s.budgetStartDay || 1)] })
  let goalRows = $derived(fin && app.vault!.all('goals').filter((g) => !Number(g.fields.archived ?? 0))
    .sort((a, b) => Number(a.fields.sortOrder ?? 0) - Number(b.fields.sortOrder ?? 0)))
  let goalProgress = $derived(new Map([...fin.model.goals(ratesFn)].map((p) => [p.goalUid, p])))
  const budgetColor = (r: number) => (r >= 1 ? '#e53935' : r >= 0.8 ? '#fb8c00' : '#43a047')

  // --- fakturace (InvoiceTile v HomeScreen; výpočet ve sdíleném InvoiceStats)
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  let inv = $derived.by((): any => {
    if (!w.type.startsWith('INV_') || !fin) return null
    void app.vault?.version
    return JSON.parse(fin.model.invoiceTile(w.type, w.config.period ?? 'THIS_MONTH', Number(w.config.months) || 6,
      w.config.days != null && w.config.days !== '' ? Number(w.config.days) : 30, Number(w.config.limit) || 2000000, T, cur, ratesFn, dc))
  })
  const STATE_COLOR: Record<string, string> = { DRAFT: 'var(--muted)', UNPAID: 'var(--tertiary, #7c5800)', OVERDUE: 'var(--error)', PAID: 'var(--primary)', CANCELLED: 'var(--outline)' }
  const fakturCount = (n: number) => `${n} ${n === 1 ? 'faktura' : n >= 2 && n <= 4 ? 'faktury' : 'faktur'}`
</script>

<div class="tile" class:hero class:preview>
  {#if isTrip}<TripTile {w} icon={TYPE_ICON[w.type] ?? 'dashboard'} label={LABEL[w.type] ?? w.type} />{/if}
  {#if !isTrip && !NO_HEADER.has(w.type) && !(w.type === 'VOUCHERS' && w.height === 1)}
    <div class="head">
      <Icon name={TYPE_ICON[w.type] ?? 'dashboard'} size={16} />
      <span class="grow ell">{w.config.title || LABEL[w.type] || w.type}</span>
      {#if w.type === 'PIE_CATEGORIES' || w.type === 'PIE_INCOME_EXPENSE' || w.type === 'INV_CLIENTS'}<span class="badge">{PERIOD_LABEL[period(w)]}</span>{/if}
      {#if w.type === 'FORECAST'}<span class="badge">{w.config.days || 30} dní</span>{/if}
    </div>
  {/if}
  {#if !isTrip}<div class="body">
    {#if w.type === 'TOTAL'}
      {@const t = fin.total(sc.list, cur, rates)}
      <div class="small">{w.config.title || (sc.kind === 'overview' ? 'Celkem v přehledu' : `Celkem · ${sc.label}`)}</div>
      <div class="big num" class:huge={w.height > 1 && w.width >= 2}>{formatMoney(t.sum, cur, dc)}</div>
      {#if w.height > 1}<div class="small" class:err={t.missing.length}>{t.missing.length ? `Bez kurzu: ${t.missing.join(', ')}` : `${sc.list.length} ${plural(sc.list.length, 'účet', 'účty', 'účtů')}${sc.kind === 'overview' ? ' v přehledu' : ''}`}</div>{/if}
    {:else if w.type === 'ACCOUNT'}
      {@const a = fin.accountById.get(w.config.accountId)}
      {#if !a}<span class="small">Vyber účet v nastavení dlaždice</span>
      {:else}
        <div class="row"><i class="dot" style:background={css(a.color)}></i><span class="small muted ell">{w.config.title || a.name}</span></div>
        {@const other = a.currency === cur ? null : toCur(fin.balance(a.uid), a.currency)}
        <div class="big num" class:err={fin.balance(a.uid) < 0}>{formatMoney(fin.balance(a.uid), a.currency, dc)}
          {#if other != null}<span class="muted" style="font-size:.9rem;font-weight:400">≈ {fmt(other)}</span>{/if}</div>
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
      {#if !nv}<span class="small">Vyber poznámku v nastavení dlaždice</span>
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
    {:else if w.type === 'FORECAST'}
      {@const g = spark(w, ids)}
      {#if g.n}
        <button class="plain col0" onclick={() => go('/vyhled')}>
          {#if w.height >= 2}<svg viewBox="0 0 {g.W} {g.H}" preserveAspectRatio="none" class="spark"><path d={g.path} /></svg>{/if}
          <div class="row small"><span class="grow muted">Za {g.n - 1} dní</span><b class="num" class:err={g.f.values[g.n - 1] < 0}>{formatMoney(g.f.values[g.n - 1], cur, dc)}</b></div>
          {#if g.f.lowDay != null && g.f.lowValue != null}<div class="row small"><span class="grow muted">Nejníž {short(g.f.lowDay)}</span>
            <span class="num" class:err={s.totalRed != null && g.f.lowValue < s.totalRed}>{formatMoney(g.f.lowValue, cur, dc)}</span></div>{/if}
        </button>
      {:else}<span class="small muted">Žádné účty</span>{/if}
    {:else if w.type === 'PENDING'}
      {@const list = pending(ids)}
      {#if !list.length}<span class="muted">Nic nečeká ✓</span>{/if}
      <div class="scroll">{#each list as o (o.planUid + ':' + o.original)}<OccRow {o} showActions={false} onopen={() => go('/plany/' + o.planUid)} />{/each}</div>
    {:else if w.type === 'NEXT_PAYMENT'}
      {@const next = nextPayments(ids)}
      {@const narrow = w.width < 3}
      {@const more = Number(w.config.count) >= 0 && w.config.count != null && w.config.count !== '' ? Number(w.config.count) : narrow ? Math.max(0, (w.height - 2) * 2) : Math.max(0, (w.height - 1) * 3 - 1)}
      {#if !next.length}<span class="muted">Žádná platba v příštím půlroce</span>
      {:else}
        <div class="scroll">
          <button class="plain col0" onclick={() => go('/plany/' + next[0].planUid)}>
            <span class="strong ell">{planOf(next[0]).title}</span>
            {#if next[0].amount != null}<span class="big num">{formatMoney(next[0].amount, occCur(next[0]), dc)}</span>{/if}
            <span class="small" class:err={next[0].date <= T} class:muted={next[0].date > T}>{inDays(next[0])} · {short(next[0].date)}</span>
          </button>
          {#each next.slice(1, 1 + more) as o (o.planUid + ':' + o.original)}
            <button class="plain row small line" onclick={() => go('/plany/' + o.planUid)}>
              <span class="grow ell">{planOf(o).title}</span><span class="muted">{inDays(o)}</span>
              {#if !narrow && o.amount != null}<span class="num">{formatMoney(o.amount, occCur(o), dc)}</span>{/if}
            </button>
          {/each}
        </div>
      {/if}
    {:else if w.type === 'BUDGETS'}
      {#if !budgetRows.length}<span class="muted small">Žádné rozpočty – nastav je u kategorií</span>{/if}
      <button class="plain scroll col0" onclick={() => go('/rozpocty')}>
        {#each budgetRows.slice(0, Math.max(1, w.height * 2)) as b (b.categoryUid)}
          {@const r = b.limit > 0 ? b.spent / b.limit : 0}
          {@const c = fin.categoryById.get(b.categoryUid)}
          <div class="row small"><span class="grow ell">{c?.name ?? '?'}</span><span class="num">{formatMoney(b.spent, b.currency, dc)} / {formatMoney(b.limit, b.currency, dc)}</span></div>
          <div class="bar"><div style:width="{Math.min(100, r * 100)}%" style:background={budgetColor(r)}></div></div>
        {/each}
      </button>
    {:else if w.type === 'GOALS'}
      {#if !goalRows.length}<span class="muted small">Žádné spořicí cíle</span>{/if}
      <button class="plain scroll col0" onclick={() => go('/cile')}>
        {#each goalRows.slice(0, Math.max(1, w.height + Math.floor(w.height / 2))) as g (g.uid)}
          {@const p = goalProgress.get(g.uid)}
          <div class="row small"><span class="grow ell">{g.fields.name}</span><span class="num">{p ? Math.floor(p.ratio * 100) : 0} %</span></div>
          <div class="bar"><div style:width="{Math.min(100, (p?.ratio ?? 0) * 100)}%" style:background={css(Number(g.fields.color ?? 0xff43a047))}></div></div>
        {/each}
      </button>
    {:else if w.type === 'DAILY'}
      {@const r = daily()}
      <button class="plain daily" onclick={() => go('/dnes')}>
        <span class="small ell" class:err={r.bad}>{r.bad ? r.title : w.config.title || r.title}</span>
        <span class="big num" class:err={r.bad}>{r.main}</span>
        {#if w.height > 1}<span class="small muted">{r.until}</span>{/if}
      </button>
    {:else if w.type === 'VOUCHERS'}
      {@const rows = (JSON.parse(fin.model.vouchers(dc)) as Voucher[]).filter((v) => v.active)}
      {#if !rows.length}<button class="plain small muted" onclick={() => go('/poukazy')}>Přidej poukaz nebo kartu</button>{/if}
      <div class="vouchers">
        {#each rows as v (v.uid)}
          <button class="vrow" style:background={css(v.color)} style:color={v.dark ? '#000' : '#fff'} onclick={() => (voucher = v.uid)}><CatalogIcon name={v.icon} size={18} /><b class="grow ell">{v.name}</b>{#if v.value}<span class="num">{v.value.split(' z ')[0]}</span>{/if}</button>
        {/each}
      </div>
      {@const open = rows.find((v) => v.uid === voucher)}
      {#if open}<VoucherCard v={open} onclose={() => (voucher = null)} />{/if}
    {:else if w.type === 'DEBTS_DUE'}
      {@const person = fin.persons.find((x) => x.uid === w.config.personId)}
      {@const due = [...fin.model.dueEntries(person?.uid ?? null)]}
      {@const overdue = due.filter((e) => e.state === 'OVERDUE').length}
      {@const limit = Number(w.config.count) > 0 ? Number(w.config.count) : Math.max(1, w.height * 3 - 2)}
      <div class="scroll col0">
        {#if person}<span class="small muted">{person.name}</span>{/if}
        {#if !due.length}<span class="muted">Žádné očekávané splátky</span>{/if}
        {#if overdue}<b class="err small">⚠ Po splatnosti: {overdue}</b>{/if}
        {#each due.slice(0, limit) as e (e.itemUid)}
          {@const d = fin.debts.find((x) => x.uid === e.itemUid)}
          <button class="plain row small line due" class:over={e.state === 'OVERDUE'} class:today={e.state === 'TODAY'} onclick={() => go('/lide/' + (d?.personId ?? ''))}>
            <span class="grow col0"><span class="ell">{!person && d ? (fin.persons.find((x) => x.uid === d.personId)?.name ?? '') + ': ' : ''}{d?.title ?? ''}</span>
              <span class="muted" class:err={e.state === 'OVERDUE'}>{e.label}</span></span>
            <span class="num err">{formatMoney(e.remaining, d?.currency ?? cur, dc)}</span>
          </button>
        {/each}
        {#if due.length > limit}<span class="small muted">+ {due.length - limit} další</span>{/if}
      </div>
    {:else if w.type === 'INV_OPEN'}
      <button class="plain col0" onclick={() => go('/faktury')}>
        <span class="small muted">Čeká na úhradu · {inv.count}</span><span class="num strong">{inv.sum}</span>
        <span class="small" class:muted={!inv.overdueCount} class:err={inv.overdueCount}>Po splatnosti · {inv.overdueCount}</span>
        <span class="num strong" class:err={inv.overdueCount}>{inv.overdue}</span>
        {#if w.height >= 3 && inv.avgPayDays != null}<span class="small muted">Průměrně zaplaceno za {inv.avgPayDays} dní od vystavení</span>{/if}
      </button>
    {:else if w.type === 'INV_DUE'}
      {@const limit = Math.max(1, (w.height - 1) * 2)}
      <div class="scroll col0">
        {#if !inv.rows.length}<span class="muted">Nic nečeká na úhradu ✓</span>{/if}
        {#each inv.rows.slice(0, limit) as r (r.uid)}
          <button class="plain row small due tight" class:over={r.over} onclick={() => go('/faktury/' + r.uid)}>
            <span class="grow col0"><span class="ell">{r.number} · {r.client}</span><span class:muted={!r.over} class:err={r.over}>{r.label}</span></span>
            <span class="num">{r.total}</span>
          </button>
        {/each}
        {#if inv.rows.length > limit}<button class="plain small muted" onclick={() => go('/faktury')}>+ {inv.rows.length - limit} další</button>{/if}
      </div>
    {:else if w.type === 'INV_BILLED'}
      <button class="plain col0" onclick={() => go('/faktury')}>
        <span class="small muted ell"><Icon name="payments" size={14} /> {w.config.title || `Vyfakturováno · ${PERIOD_LABEL[period(w)].toLowerCase()}`}</span>
        <span class="big num" class:huge={w.height > 1 && w.width >= 2}>{inv.sum}</span>
        {#if w.height > 1}
          <span class="small muted">{fakturCount(inv.count)}</span>
          {#if inv.hasPrevious}<span class="small" class:inc={inv.up} class:err={!inv.up}>Předtím {inv.previous}{inv.pct != null ? ` (${inv.pct >= 0 ? '+' : ''}${inv.pct} %)` : ''}</span>{/if}
        {/if}
      </button>
    {:else if w.type === 'INV_MONTHLY'}
      <Columns groups={inv.groups} series={[{ label: 'Vyfakturováno', color: 0xff1e88e5 }, { label: 'Uhrazeno', color: 0xff43a047 }]} {fmt} />
    {:else if w.type === 'INV_CLIENTS'}
      {@const sl = foldSlices(inv.slices, 7, fmt)}
      <Donut slices={sl} title="Celkem" value={fmt(sl.reduce((a, x) => a + x.value, 0))} bars={w.config.style === 'bars'} />
    {:else if w.type === 'INV_TURNOVER'}
      <button class="plain col0" onclick={() => go('/faktury')}>
        <div class="row small"><span class="grow muted ell"><Icon name="chart" size={14} /> {w.config.title || `Obrat ${inv.year} · ${Math.round(inv.ratio * 100)} % limitu`}</span><b class="num">{inv.sum}</b></div>
        <div class="bar big-bar"><div style:width="{Math.min(100, inv.ratio * 100)}%" style:background={budgetColor(inv.ratio)}></div></div>
        {#if w.height > 1}<span class="small" class:muted={!inv.over} class:err={inv.over}>{inv.over ? `Limit ${inv.limit} překročen o ${inv.rest}` : `Do limitu ${inv.limit} zbývá ${inv.rest}`}</span>{/if}
      </button>
    {:else if w.type === 'INV_RECENT'}
      <div class="scroll">
        {#if !inv.rows.length}<span class="muted">Zatím žádné faktury</span>{/if}
        {#each inv.rows.slice(0, 15) as r (r.uid)}
          <button class="plain row line" onclick={() => go('/faktury/' + r.uid)}>
            <span class="grow col0"><span class="ell">{r.title}</span><span class="small muted ell">{r.client}</span></span>
            <span class="col0 right"><span class="num">{r.total}</span><span class="small" style:color={STATE_COLOR[r.state]}>{r.stateLabel}</span></span>
          </button>
        {/each}
      </div>
    {:else}
      <span class="small muted">Neznámá dlaždice {w.type}</span>
    {/if}
  </div>{/if}
</div>

<style>
  .tile { height: 100%; box-sizing: border-box; background: var(--surface); border: 1px solid var(--outline); border-radius: 18px; padding: 12px 16px; display: flex; flex-direction: column; overflow: hidden; min-width: 0; }
  .tile.hero { background: var(--primary-c); color: var(--on-primary-c); border-color: transparent; }
  .head { display: flex; align-items: center; gap: 8px; font-size: .86rem; color: var(--muted); font-weight: 600; margin-bottom: 8px; }
  .body { flex: 1; min-height: 0; display: flex; flex-direction: column; justify-content: center; }
  .big { font-size: 1.35rem; font-weight: 600; } .big.huge { font-size: 2rem; }
  .strong { font-weight: 600; font-size: 1.05rem; }
  .scroll { overflow-y: auto; flex: 1; min-height: 0; align-self: stretch; }
  .plain { background: none; border: 0; padding: 0; color: inherit; font: inherit; text-align: left; cursor: pointer; width: 100%; }
  .col0 { display: flex; flex-direction: column; min-width: 0; gap: 2px; }
  .spark { width: 100%; height: 48px; } .spark path { fill: none; stroke: var(--primary); stroke-width: 2.5; vector-effect: non-scaling-stroke; }
  .bar { height: 6px; border-radius: 3px; background: var(--surface-2); overflow: hidden; margin-bottom: 4px; }
  .bar div { height: 100%; border-radius: 3px; }
  .big-bar { height: 10px; border-radius: 5px; margin: 6px 0 2px; }
  .right { align-items: flex-end; flex: none; }
  .due { border-radius: 6px; padding: 2px 4px; } .due.over { background: color-mix(in srgb, #e53935 22%, transparent); } .due.today { background: color-mix(in srgb, #fb8c00 25%, transparent); }
  .line { padding: 4px 0; }
  .tight { line-height: 1.2; padding: 2px 4px; margin-bottom: 2px; }
  .mono { font-family: ui-monospace, Consolas, monospace; font-size: .8rem; }
  .nl { white-space: pre-wrap; }
  .small-dot { width: 8px; height: 8px; }
  .preview { pointer-events: none; }
  .daily { display: flex; flex-direction: column; align-items: flex-start; line-height: 1.2; min-width: 0; max-width: 100%; }
  .vouchers { display: flex; flex-direction: column; gap: 6px; min-width: 0; overflow: auto; }
  .vrow { display: flex; gap: 8px; border: 0; border-radius: 10px; padding: 6px 10px; font: inherit; text-align: left; cursor: pointer; min-width: 0; }
</style>
