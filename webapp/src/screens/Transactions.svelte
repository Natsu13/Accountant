<script lang="ts">
  // Pohyby (TransactionsScreen): účet, hledání, filtry (typ, období, kategorie, štítek, s účtenkou), součty, seskupení po dnech.
  import { app, go } from '../lib/state.svelte'
  import { PERIOD_LABEL, TX_KIND_LABEL, hasTag, periodRange, type Period, type TxKind } from '../lib/finance'
  import { formatMoney, toInput } from '../lib/money'
  import { dayOfMs, formatLongDay, isoDay } from '../lib/dates'
  import { matchesQuery } from '../lib/ui'
  import Pick from '../components/Pick.svelte'
  import TxRow from '../components/TxRow.svelte'
  import TxEditor from './TxEditor.svelte'

  const ss = sessionStorage
  let account = $state<string | null>(ss.getItem('tx.account'))
  let query = $state(ss.getItem('tx.q') ?? '')
  let kind = $state<TxKind | null>((ss.getItem('tx.kind') as TxKind) || null)
  let categoryId = $state<string | null>(ss.getItem('tx.cat'))
  let tag = $state<string | null>(ss.getItem('tx.tag'))
  let period = $state<Period | null>((ss.getItem('tx.period') as Period) || null)
  let withReceipt = $state(ss.getItem('tx.rcpt') === '1')
  let showFilters = $state(false)
  $effect(() => {
    const set = (k: string, v: string | null) => (v ? ss.setItem(k, v) : ss.removeItem(k))
    set('tx.account', account); set('tx.q', query); set('tx.kind', kind); set('tx.cat', categoryId); set('tx.tag', tag); set('tx.period', period); set('tx.rcpt', withReceipt ? '1' : null)
  })

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let editing = $derived(sel != null)

  let catIds = $derived(categoryId ? new Set([categoryId, ...fin.categories.filter((c) => c.parentId === categoryId).map((c) => c.uid)]) : null)
  let range = $derived(period ? periodRange(period) : null)
  let byAccount = $derived(account ? fin.txs.filter((t) => t.accountId === account || t.toAccountId === account) : fin.txs)
  let txs = $derived(byAccount.filter((t) =>
    (!kind || t.kind === kind) && (!catIds || (t.categoryId != null && catIds.has(t.categoryId))) && (!tag || hasTag(t.tags, tag)) &&
    (!range || (t.timestamp >= range[0] && t.timestamp < range[1])) && (!withReceipt || !!t.receiptImage || t.attachments.length > 0) &&
    matchesQuery(query, t.title, t.note, t.tags, t.alias, t.expression, t.categoryId ? fin.categoryById.get(t.categoryId)?.name : null,
      t.accountId ? fin.accountById.get(t.accountId)?.name : null, toInput(t.amount, fin.currencyOf(t), comma))))
  let active = $derived([kind, categoryId, tag, period, withReceipt || null].filter((x) => x != null).length)
  let groups = $derived.by(() => {
    const out: { day: string; label: string; list: typeof txs }[] = []
    for (const t of txs) {
      const d = dayOfMs(t.timestamp), k = isoDay(d)
      if (out.at(-1)?.day !== k) out.push({ day: k, label: formatLongDay(d), list: [] })
      out.at(-1)!.list.push(t)
    }
    return out
  })
  let sums = $derived.by(() => {
    const m = new Map<string, number>()
    for (const t of txs) if (t.kind === 'EXPENSE' || t.kind === 'INCOME') { const k = `${t.kind}|${fin.currencyOf(t)}`; m.set(k, (m.get(k) ?? 0) + t.amount) }
    return [...m].map(([k, v]) => { const [kd, c] = k.split('|'); return (kd === 'EXPENSE' ? 'výdaje ' : 'příjmy ') + formatMoney(v, c, comma) }).join(' · ')
  })
  let tagCounts = $derived(fin.allTags())
  let limit = $state(300)

  const accountOpts = $derived([{ value: null as string | null, label: 'Všechny účty', icon: '▤' }, ...fin.accounts.map((a) => ({ value: a.uid as string | null, label: a.name, color: a.color }))])
  const catOpts = $derived([{ value: null as string | null, label: 'Všechny kategorie', icon: '★' },
    ...[...fin.categoryTree('EXPENSE'), ...fin.categoryTree('INCOME')].map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: !!c.parentId, sub: c.kind === 'INCOME' ? 'příjem' : '' }))])
  function clear() { kind = null; categoryId = null; tag = null; period = null; withReceipt = false }
</script>

<div class="split" class:editing>
  <section class="list col">
    <div class="row wrap">
      <h1 class="grow">Pohyby</h1>
      <button class="btn primary" onclick={() => go('/pohyby/novy')}>+ Nový pohyb</button>
    </div>
    <Pick options={accountOpts} value={account} onchange={(v) => (account = v)} />
    <div class="row">
      <input class="input grow" placeholder="Hledat" bind:value={query} title="Hledá v názvu, poznámce, štítcích, kategorii, účtu, ID a částce (např. „970“)." />
      <button class="btn" class:primary={active > 0} onclick={() => (showFilters = !showFilters)}>Filtry{active ? ` (${active})` : ''}</button>
    </div>
    {#if showFilters || active > 0}
      <div class="col card filters">
        <div class="chips">
          <button class="chip" class:on={!kind} onclick={() => (kind = null)}>Vše</button>
          {#each ['EXPENSE', 'INCOME', 'TRANSFER'] as k}<button class="chip" class:on={kind === k} onclick={() => (kind = k as TxKind)}>{TX_KIND_LABEL[k as TxKind]}</button>{/each}
        </div>
        <div class="chips">
          <button class="chip" class:on={!period} onclick={() => (period = null)}>Kdykoli</button>
          {#each ['THIS_MONTH', 'LAST_MONTH', 'LAST_30', 'THIS_YEAR'] as p}<button class="chip" class:on={period === p} onclick={() => (period = p as Period)}>{PERIOD_LABEL[p as Period]}</button>{/each}
        </div>
        <Pick options={catOpts} value={categoryId} onchange={(v) => (categoryId = v)} />
        {#if tagCounts.length}
          <div class="chips">{#each tagCounts.slice(0, 20) as t}<button class="chip" class:on={tag === t} onclick={() => (tag = tag === t ? null : t)}>#{t}</button>{/each}</div>
        {/if}
        <div class="chips"><button class="chip" class:on={withReceipt} onclick={() => (withReceipt = !withReceipt)}>Jen s účtenkou / přílohou</button>
          {#if active}<button class="btn text right" onclick={clear}>Zrušit filtry</button>{/if}</div>
      </div>
    {/if}
    {#if query.trim() || active > 0}
      <div class="muted small">Nalezeno {txs.length} z {byAccount.length}{sums ? ` · ${sums}` : ''}</div>
    {/if}
    {#if !txs.length}<p class="muted">{byAccount.length ? 'Nic neodpovídá hledání a filtrům.' : 'Žádné pohyby.'}</p>{/if}
    <div>
      {#each groups as g, gi}
        {#if gi < limit}
          <div class="section-title">{g.label}</div>
          {#each g.list as t (t.uid)}
            <TxRow {t} {fin} {comma} perspective={account} selected={sel === t.uid} showDate={false} onclick={() => go('/pohyby/' + t.uid)} />
          {/each}
        {/if}
      {/each}
      {#if groups.length > limit}<button class="btn" onclick={() => (limit += 300)}>Načíst starší</button>{/if}
    </div>
  </section>
  {#if editing}
    <section class="editor card">
      {#key sel}
        <TxEditor uid={sel === 'novy' ? null : sel} presetAccount={account} onDone={(id) => go(id && sel !== 'novy' ? '/pohyby' : '/pohyby')} />
      {/key}
    </section>
  {/if}
</div>

<style>
  .split { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; align-items: start; }
  .split.editing { grid-template-columns: minmax(0, 1fr) minmax(360px, 520px); }
  .editor { position: sticky; top: 60px; max-height: calc(100vh - 76px); overflow-y: auto; }
  .filters { padding: 12px; }
  @media (max-width: 900px) {
    .split.editing { grid-template-columns: 1fr; }
    .split.editing .list { display: none; }
    .editor { position: static; max-height: none; }
  }
</style>
