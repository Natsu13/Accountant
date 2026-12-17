<script lang="ts">
  // Předplatné (SubscriptionsScreen): opakované výdaje za měsíc a rok, zdražení za poslední rok a podíly lidí.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { toJs } from '../lib/calc'
  import { formatMoney } from '../lib/money'
  import { css } from '../lib/ui'

  interface Row { uid: string; title: string; amount: number; monthly: number; yearly: number; yearAgo: number | null; others: number; perYear: number
    shares: { alias: string; monthly: number }[] }
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let cur = $derived(s.defaultCurrency)
  let rows = $derived(JSON.parse(fin.model.subscriptions(toJs(app.ctx!), cur)) as Row[])
  let monthly = $derived(rows.reduce((a, r) => a + r.monthly, 0))
  let others = $derived(rows.reduce((a, r) => a + r.others, 0))
  let perPerson = $derived.by(() => {
    const m = new Map<string, number>()
    for (const r of rows) for (const sh of r.shares) m.set(sh.alias, (m.get(sh.alias) ?? 0) + sh.monthly)
    return [...m.entries()].sort((a, b) => b[1] - a[1])
  })
  const money = (v: number) => formatMoney(Math.round(v), cur, s.decimalComma)
  const person = (alias: string) => fin.persons.find((p) => p.alias === alias)
  const per = (n: number) => (n >= 52 ? 'týdně' : n >= 12 ? 'měsíčně' : n >= 4 ? 'čtvrtletně' : n >= 2 ? 'pololetně' : 'ročně')
</script>

<section class="col sub">
  <div class="row"><h1 class="grow">Předplatné</h1><button class="btn" onclick={() => go('/plany')}><Icon name="back" />Plány</button></div>
  {#if !rows.length}
    <p class="muted">Žádné opakované výdaje. Předplatné je každý aktivní opakovaný plán výdaje.</p>
  {:else}
    <div class="card col box">
      <span class="muted small">Měsíčně celkem</span>
      <b class="big num">{money(monthly)}</b>
      <span>Ročně {money(monthly * 12)}</span>
      {#if others}<span class="muted small">Z toho platí ostatní {money(others)} měsíčně · ty {money(monthly - others)}</span>{/if}
    </div>
    {#each rows as r (r.uid)}
      <button class="card list-row it" onclick={() => go('/plany/' + r.uid)}>
        <span class="grow col0"><b class="ell">{r.title}</b>
          <span class="muted small">{money(r.amount)} {per(r.perYear)} · ročně {money(r.yearly)}</span>
          {#if r.yearAgo != null && r.yearAgo !== r.amount}
            <span class="small" class:err={r.amount > r.yearAgo} class:inc={r.amount < r.yearAgo}>
              {r.amount > r.yearAgo ? 'Zdražení' : 'Zlevnění'} za rok: {money(r.yearAgo)} → {money(r.amount)}</span>
          {/if}
          {#if r.shares.length}<span class="muted small">Podíly: {r.shares.map((x) => `${person(x.alias)?.name ?? x.alias} ${money(x.monthly)}/měs.`).join(', ')}</span>{/if}
        </span>
        <b class="num">{money(r.monthly)}<small class="muted"> /měs.</small></b>
      </button>
    {/each}
    {#if perPerson.length}
      <div class="section-title">Kdo se podílí</div>
      <div class="card col box">
        {#each perPerson as [alias, v]}
          {@const p = person(alias)}
          <div class="row"><span class="dot" style="background:{css(p?.color)}"></span><span class="grow">{p?.name ?? alias}</span><b class="num">{money(v)}/měs.</b></div>
        {/each}
      </div>
    {/if}
  {/if}
</section>

<style>
  .sub { max-width: 900px; }
  .box { padding: 14px; gap: 4px; }
  .big { font-size: 1.8rem; }
  .it { text-align: left; width: 100%; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .dot { width: 12px; height: 12px; border-radius: 50%; flex: none; }
</style>
