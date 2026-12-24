<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Rozpočty (BudgetsScreen): měsíc (s posunutým začátkem), čerpání podle kategorií, odhad na konec měsíce.
  import { app, go } from '../lib/state.svelte'
  import { formatMoney } from '../lib/money'
  import { fromEpochDay, MONTHS } from '../lib/dates'
  import { css } from '../lib/ui'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let startDay = $derived(s.budgetStartDay || 1)
  const now = (() => { const m = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1); return { y: m[0], m: m[1] } })()
  let ym = $state(now)
  const shift = (n: number) => { const i = ym.y * 12 + ym.m - 1 + n; ym = { y: Math.floor(i / 12), m: (i % 12) + 1 } }
  let rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let list = $derived([...fin.model.budgets(ym.y, ym.m, rates, startDay)])
  let label = $derived.by(() => {
    if (startDay === 1) return `${MONTHS[ym.m - 1][0].toUpperCase()}${MONTHS[ym.m - 1].slice(1)} ${ym.y}`
    const [a, b] = fin.model.budgetPeriod(ym.y, ym.m, startDay), x = fromEpochDay(a), z = fromEpochDay(b)
    return `${x.d}. ${x.m}. – ${z.d}. ${z.m}. ${z.y}`
  })
  let total = $derived(list.length && new Set(list.map((b) => b.currency)).size === 1
    ? { currency: list[0].currency, limit: list.reduce((a, b) => a + b.limit, 0), spent: list.reduce((a, b) => a + b.spent, 0), projected: list.reduce((a, b) => a + b.projected, 0) } : null)
  let without = $derived(fin.categoryTree('EXPENSE').filter((c) => !list.some((b) => b.categoryUid === c.uid)))
  const color = (r: number) => (r >= 1 ? '#e53935' : r >= 0.8 ? '#fb8c00' : '#43a047')
</script>

{#snippet row(name: string, c: number | null, b: { currency: string; limit: number; spent: number; projected: number }, uid: string | null)}
  {@const r = b.limit > 0 ? b.spent / b.limit : 0}
  <button class="list-row brow" onclick={() => uid && go('/kategorie/' + uid)} disabled={!uid}>
    <div class="row">
      {#if c != null}<span class="dot" style:background={css(c)}></span>{/if}
      <span class="grow ell">{name}</span>
      <span class="num small">{formatMoney(b.spent, b.currency, comma)} / {formatMoney(b.limit, b.currency, comma)}</span>
    </div>
    <div class="bar"><div style:width="{Math.min(100, r * 100)}%" style:background={color(r)}></div></div>
    <div class="row small">
      <span class="grow" class:err={b.limit - b.spent < 0} class:muted={b.limit - b.spent >= 0}>
        {b.limit - b.spent >= 0 ? `Zbývá ${formatMoney(b.limit - b.spent, b.currency, comma)}` : `Přečerpáno o ${formatMoney(b.spent - b.limit, b.currency, comma)}`}</span>
      <b style:color={color(r)}>{Math.floor(r * 100)} %</b>
    </div>
    {#if b.projected > b.limit && b.spent <= b.limit}<div class="small" style:color="#fb8c00">Při tomhle tempu to na konci měsíce bude {formatMoney(b.projected, b.currency, comma)}</div>{/if}
  </button>
{/snippet}

<section class="col">
  <h1>Rozpočty</h1>
  <div class="row">
    <button class="icon-btn" aria-label="Předchozí měsíc" onclick={() => shift(-1)}><Icon name="left" /></button>
    <b class="grow center">{label}</b>
    <button class="icon-btn" aria-label="Další měsíc" onclick={() => shift(1)}><Icon name="right" /></button>
  </div>
  {#if total}{@render row('Celkem', null, total, null)}<hr />{/if}
  {#if !list.length}<p class="muted">Zatím nemáš žádný rozpočet. Klikni na kategorii níže a nastav jí měsíční limit.</p>{/if}
  <div class="cards">
  {#each list as b (b.categoryUid)}
    {@const c = fin.categoryById.get(b.categoryUid)}
    {@render row(c?.name ?? '?', c?.color ?? 0, b, b.categoryUid)}
  {/each}
  </div>
  {#if without.length}
    <div class="section-title">Bez rozpočtu</div>
    <div class="cards">
    {#each without as c (c.uid)}
      <button class="list-row" onclick={() => go('/kategorie/' + c.uid)}><span class="dot" style:background={css(c.color)}></span>
        <span class="grow ell">{c.name}</span><span class="muted small">nastavit limit</span></button>
    {/each}
    </div>
  {/if}
</section>

<style>
  .cards { --min: 380px; gap: 4px 14px; }
  .cards > :global(*) { grid-column: auto; }
  .center { text-align: center; }
  .brow { flex-direction: column; align-items: stretch; gap: 4px; }
  .bar { height: 8px; border-radius: 4px; background: var(--surface-2); overflow: hidden; }
  .bar div { height: 100%; border-radius: 4px; }
  hr { border: 0; border-top: 1px solid var(--outline); width: 100%; }
</style>
