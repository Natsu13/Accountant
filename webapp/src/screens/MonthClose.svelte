<script lang="ts">
  // Měsíční uzávěrka (MonthCloseScreen): pohyby bez kategorie, nepotvrzené termíny, kontrola zůstatků, rozpočty a shrnutí.
  // Uzavřené měsíce se synchronizují (nastavení closedMonths); zkontrolované účty jsou jen v tomhle prohlížeči.
  import Icon from '../components/Icon.svelte'
  import OccRow from '../components/OccRow.svelte'
  import Pick from '../components/Pick.svelte'
  import AdjustBalance from './AdjustBalance.svelte'
  import MonthNav from './stats/MonthNav.svelte'
  import { app, go } from '../lib/state.svelte'
  import { toJs } from '../lib/calc'
  import { formatDate, fromEpochDay } from '../lib/dates'
  import { formatMoney } from '../lib/money'
  import { occurrences } from '../lib/plans'
  import { fieldsOf, put, setSetting } from '../lib/records'
  import { css } from '../lib/ui'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let startDay = $derived(s.budgetStartDay || 1)
  const last = app.fin!.model.monthCloseLast(app.settings!.budgetStartDay || 1)
  // vybraný měsíc přežije odskok do pohybu nebo plánu a zpět
  const saved = /^(\d{4})-(\d{2})$/.exec(sessionStorage.getItem('mc.month') ?? '')
  let y = $state(saved ? +saved[1] : last[0]), m = $state(saved ? +saved[2] : last[1])
  let key = $derived(`${y}-${String(m).padStart(2, '0')}`)
  $effect(() => sessionStorage.setItem('mc.month', key))
  let period = $derived(fin.model.budgetPeriod(y, m, startDay))
  let running = $derived(y * 12 + m > last[0] * 12 + last[1])

  interface Close { uncategorized: { uid: string; suggest: string | null }[]; waiting: [string, number][]; income: number; expense: number; top: { uid: string | null; amount: number } | null }
  let data = $derived(JSON.parse(fin.model.monthClose(y, m, startDay, toJs(app.ctx!), s.defaultCurrency)) as Close)
  let txByUid = $derived(new Map(fin.txs.map((t) => [t.uid, t])))
  let uncategorized = $derived(data.uncategorized.map((u) => ({ t: txByUid.get(u.uid)!, suggest: u.suggest })).filter((u) => u.t))
  let suggested = $derived(uncategorized.filter((u) => u.suggest))
  let waiting = $derived.by(() => {
    const want = new Set(data.waiting.map(([p, d]) => `${p}:${d}`))
    return want.size ? occurrences(period[0], period[1]).filter((o) => want.has(`${o.planUid}:${o.original}`)) : []
  })
  let budgets = $derived([...fin.model.budgets(y, m, (c) => app.rates(c)?.toPlain() ?? null, startDay)])
  let over = $derived(budgets.filter((b) => b.spent > b.limit))
  let accounts = $derived(fin.accounts.filter((a) => a.inOverview && !a.archived))

  const store = (k: string) => `monthClose.${k}.${app.session!.vault}`
  let closedMonths = $derived((s.raw.closedMonths ?? '').split(',').filter(Boolean))
  let checkedRaw = $state(localStorage.getItem(store('checked')) ?? '')
  let closed = $derived(closedMonths.includes(key))
  let checked = $derived(checkedRaw.startsWith(key + ':') ? checkedRaw.slice(key.length + 1).split(',').filter(Boolean) : [])
  function setChecked(uid: string, on: boolean) {
    checkedRaw = `${key}:${[...checked.filter((x) => x !== uid), ...(on ? [uid] : [])].join(',')}`
    localStorage.setItem(store('checked'), checkedRaw)
  }
  function setClosed(on: boolean) {
    setSetting('closedMonths', [...closedMonths.filter((x) => x !== key), ...(on ? [key] : [])].sort().reverse().join(','))
  }

  function setCategories(list: { uid: string; cat: string }[]) {
    for (const { uid, cat } of list) put('transactions', uid, { ...fieldsOf('transactions', uid), categoryId: cat })
    app.vault!.sync()
  }
  const options = (kind: 'EXPENSE' | 'INCOME') => fin.categoryTree(kind).map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: c.parentId != null }))
  let expenseOpts = $derived(options('EXPENSE')), incomeOpts = $derived(options('INCOME'))
  const catName = (uid: string) => {
    const c = fin.categoryById.get(uid), p = c?.parentId ? fin.categoryById.get(c.parentId) : null
    return p ? `${p.name} › ${c!.name}` : c?.name ?? '?'
  }

  let adjust = $state<string | null>(null)
  let balancesDone = $derived(closed || accounts.every((a) => checked.includes(a.uid)))
  let done = $derived([!uncategorized.length, !waiting.length, balancesDone].filter(Boolean).length)
  const money = (v: number) => formatMoney(v, s.defaultCurrency, comma)
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}. ${x.y}` }
</script>

{#snippet step(title: string, ok: boolean, text: string, warn = false)}
  <div class="row step">
    <span class={ok ? 'inc' : warn ? 'warn' : 'muted'} title={ok ? 'Hotovo' : warn ? 'Upozornění' : 'Zbývá'}><Icon name={ok ? 'checkCircle' : warn ? 'warning' : 'circle'} size={24} /></span>
    <div class="grow"><b>{title}</b><div class="muted small">{text}</div></div>
  </div>
{/snippet}

<section class="col mc">
  <h1>Měsíční uzávěrka</h1>
  <div class="card head">
    <MonthNav bind:y bind:m wide />
    {#if startDay !== 1}<div class="muted small">{short(period[0])} – {short(period[1])}</div>{/if}
    <div class="bar" class:full={closed}><div style:width="{closed ? 100 : (done / 3) * 100}%"></div></div>
    <div class="muted small">{closed ? 'Měsíc je uzavřený' : running ? 'Období ještě běží, uzavřít půjde až po jeho konci' : `Hotovo ${done} ze 3 kontrol`}</div>
  </div>

  <div class="duo">
  <div class="col">
  {@render step('Pohyby bez kategorie', !uncategorized.length, uncategorized.length ? `Zbývá ${uncategorized.length} – vyber kategorii nebo potvrď návrh` : 'Všechny pohyby mají kategorii')}
  {#if suggested.length > 1}
    <div><button class="btn" onclick={() => setCategories(suggested.map((u) => ({ uid: u.t.uid, cat: u.suggest! })))}><Icon name="autoFix" />Doplnit navržené ({suggested.length})</button></div>
  {/if}
  {#each uncategorized as { t, suggest } (t.uid)}
    <div class="tx">
      <button class="open" title="Upravit pohyb" onclick={() => go('/pohyby/' + t.uid)}>
        <span class="ell">{t.title}</span>
        <span class="muted small ell">{formatDate(t.timestamp)} · {fin.accountById.get(t.accountId ?? '')?.name ?? '?'}</span>
      </button>
      <span class="num amt" class:inc={t.kind === 'INCOME'} class:err={t.kind !== 'INCOME'}>{t.kind === 'INCOME' ? '+' : '−'}{formatMoney(t.amount, fin.accountById.get(t.accountId ?? '')?.currency ?? 'CZK', comma)}</span>
      <div class="cat">
        {#if suggest}<button class="chip" title="Použít navrženou kategorii" onclick={() => setCategories([{ uid: t.uid, cat: suggest }])}><Icon name="check" size={16} />{catName(suggest)}</button>{/if}
        <Pick options={t.kind === 'INCOME' ? incomeOpts : expenseOpts} value={null as string | null} placeholder="Kategorie…" ariaLabel={`Kategorie: ${t.title}`} wide={false}
          onchange={(v) => v && setCategories([{ uid: t.uid, cat: v }])} />
      </div>
    </div>
  {/each}

  {@render step('Nepotvrzené termíny', !waiting.length, waiting.length ? `Zbývá ${waiting.length} – potvrď, posuň nebo zruš` : 'Nic nečeká na potvrzení')}
  {#each waiting as o (o.planUid + ':' + o.original)}<OccRow {o} confirmOnDate onopen={() => go('/plany/' + o.planUid)} />{/each}

  {@render step('Zůstatky účtů', balancesDone, 'Porovnej dnešní zůstatek s bankou nebo peněženkou')}
  {#if !closed}
    {#each accounts as a (a.uid)}
      {@const ok = checked.includes(a.uid)}
      <div class="row acc">
        <span class="dot" style:background={css(a.color)}></span>
        <span class="grow ell">{a.name}</span>
        <span class="num">{formatMoney(fin.balance(a.uid), a.currency, comma)}</span>
        <button class="icon-btn" title="Opravit zůstatek" aria-label={`Opravit zůstatek: ${a.name}`} onclick={() => (adjust = adjust === a.uid ? null : a.uid)}><Icon name="edit" /></button>
        <button class="chip" class:on={ok} aria-pressed={ok} aria-label={`Sedí: ${a.name}`} onclick={() => setChecked(a.uid, !ok)}><Icon name={ok ? 'checkCircle' : 'circle'} size={16} />Sedí</button>
      </div>
      {#if adjust === a.uid}<AdjustBalance account={a} onsaved={() => setChecked(a.uid, true)} onclose={() => (adjust = null)} />{/if}
    {/each}
  {/if}

  {#if budgets.length}
    {@render step('Rozpočty', !over.length, over.length ? `Překročeno: ${over.length} z ${budgets.length}` : 'Žádný rozpočet nebyl překročen', true)}
    {#each over as b (b.categoryUid)}
      <button class="list-row" onclick={() => go('/kategorie/' + b.categoryUid)}>
        <span class="dot" style:background={css(fin.categoryById.get(b.categoryUid)?.color ?? 0)}></span>
        <span class="grow ell">{fin.categoryById.get(b.categoryUid)?.name ?? '?'}</span>
        <span class="right-al"><span class="num small">{formatMoney(b.spent, b.currency, comma)} / {formatMoney(b.limit, b.currency, comma)}</span>
          <span class="err small">Přečerpáno o {formatMoney(b.spent - b.limit, b.currency, comma)}</span></span>
      </button>
    {/each}
  {/if}

  </div>
  <div class="card col sum">
    <b>Shrnutí měsíce</b>
    <div class="row"><span class="grow">Příjmy</span><span class="num">{money(data.income)}</span></div>
    <div class="row"><span class="grow">Výdaje</span><span class="num">{money(data.expense)}</span></div>
    <div class="row"><span class="grow">Bilance</span><b class="num">{data.income > data.expense ? '+' : ''}{money(data.income - data.expense)}</b></div>
    {#if data.top}<div class="row"><span class="grow">Nejvíc za: {data.top.uid ? fin.categoryById.get(data.top.uid)?.name ?? '?' : 'bez kategorie'}</span><span class="num">{money(data.top.amount)}</span></div>{/if}
    <div class="row actions">
      <button class="btn" onclick={() => go('/statistiky/mesic/' + key)}><Icon name="barChart" />Report</button>
      {#if closed}<button class="btn" onclick={() => setClosed(false)}><Icon name="undo" />Znovu otevřít</button>
      {:else}<button class="btn primary" disabled={running} onclick={() => setClosed(true)}><Icon name="check" />{done === 3 ? 'Uzavřít' : 'Uzavřít i tak'}</button>{/if}
    </div>
  </div>
  </div>
</section>

<style>
  .head { display: flex; flex-direction: column; gap: 10px; padding: 12px; text-align: center; }
  .bar { height: 6px; border-radius: 3px; background: var(--surface-3); overflow: hidden; }
  .bar.full div { background: var(--income); }
  .bar div { height: 100%; background: var(--primary); transition: width .2s; border-radius: 3px; }
  .step { gap: 12px; margin-top: 14px; }
  .warn { color: #fb8c00; }
  .tx { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 4px 12px; align-items: center; padding: 6px 12px; }
  .open { display: flex; flex-direction: column; min-width: 0; text-align: left; border: 0; background: none; padding: 0; cursor: pointer; color: inherit; font: inherit; }
  .open:hover > :first-child { text-decoration: underline; }
  .cat { grid-column: 1 / -1; display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
  .acc { padding: 2px 12px; }
  .right-al { display: flex; flex-direction: column; align-items: flex-end; }
  .sum { padding: 14px; gap: 6px; margin-top: 14px; }
  .actions { margin-top: 8px; gap: 8px; }
  .actions .btn { flex: 1; justify-content: center; }
</style>
