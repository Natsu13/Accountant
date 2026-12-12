<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Ceny z položek pohybů (Prices): hledání výrobku, souhrn, srovnání obchodů, jednotlivé nákupy.
  import { app, go } from '../../lib/state.svelte'
  import { formatMoney } from '../../lib/money'
  import { formatDay, fromEpochDay } from '../../lib/dates'
  import type { JsPricePoint } from '../../lib/shared'
  let query = $state(sessionStorage.getItem('pr.q') ?? '')
  let detail = $state<{ q: string; exact: boolean } | null>(null)
  $effect(() => sessionStorage.setItem('pr.q', query))
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let products = $derived([...fin.model.priceProducts(query)])
  let found = $derived(query.trim() ? [...fin.model.pricePoints(query, false)] : [])
  const per = (p: JsPricePoint) => (p.unit ? ` /${p.unit}` : '')
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
  const dmy = (d: number) => formatDay(fromEpochDay(d))
  let list = $derived(detail ? [...fin.model.pricePoints(detail.q, detail.exact)] : [])
  let shops = $derived(detail ? [...fin.model.priceShops(detail.q, detail.exact)] : [])
  const qty = (p: JsPricePoint) => (p.quantity ? ` · ${String(p.quantity).replace('.', comma ? ',' : '.')} ${p.itemUnit ?? 'ks'}` : '')
</script>

{#if detail && list.length}
  {@const last = list[0]}
  {@const cur = last.currency}
  <div class="row"><button class="btn" onclick={() => (detail = null)}><Icon name="back" />Zpět</button><h2 class="grow ell">{detail.exact ? last.name : `„${detail.q}“`}</h2></div>
  <div class="card col sum">
    <span>Naposledy <b>{formatMoney(last.price, last.currency, comma)}{per(last)}</b> · {last.shop} · {dmy(last.day)}</span>
    <span class="small muted">Nejlevněji {formatMoney(Math.min(...list.map((p) => p.price)), cur, comma)} · nejdráž {formatMoney(Math.max(...list.map((p) => p.price)), cur, comma)} · {list.length}× koupeno</span>
  </div>
  {#if shops.length > 1}
    <div class="section-title">Obchody (od nejlevnějšího)</div>
    {#each shops as sp}
      <div class="row line"><span class="grow col0"><b>{sp.shop}</b>
        <span class="small muted">{sp.count}× · nejlevněji {formatMoney(sp.min, sp.last.currency, comma)} · průměr {formatMoney(sp.avg, sp.last.currency, comma)}</span></span>
        <span class="num">{formatMoney(sp.last.price, sp.last.currency, comma)}{per(sp.last)}</span></div>
    {/each}
  {/if}
  <div class="section-title">Nákupy</div>
  {#each list as p}
    <button class="list-row" onclick={() => go('/pohyby/' + p.txUid)}>
      <span class="grow col0"><span class="ell">{p.name}</span><span class="small muted">{p.shop} · {dmy(p.day)}{qty(p)}</span></span>
      <span class="col0 right"><span class="num">{formatMoney(p.price, p.currency, comma)}{per(p)}</span>
        {#if p.unit}<span class="small muted num">{formatMoney(p.lineAmount, p.currency, comma)}</span>{/if}</span>
    </button>
  {/each}
{:else}
  <label class="field narrow"><span>Hledat položku (např. mléko, máslo)</span><input class="input" bind:value={query} /></label>
  {#if !fin.model.priceCount()}
    <p class="muted">Zatím žádné položky. Rozepiš výdaj na položky (nebo naskenuj účtenku v telefonu) – pak tu půjde hledat a srovnávat ceny.</p>
  {:else if !products.length}<p class="muted">Nic nenalezeno.</p>
  {:else}
    {#if query.trim() && products.length > 1}
      <button class="list-row" onclick={() => (detail = { q: query, exact: false })}>
        <span class="grow col0"><b>Srovnat vše pro „{query.trim()}“</b>
          <span class="small muted">{found.length} nákupů · {products.length} názvů · {new Set(found.map((p) => p.shop.toLowerCase())).size} obchodů</span></span>
      </button>
    {/if}
    {#each products as p (p.key)}
      <button class="list-row" onclick={() => (detail = { q: p.key, exact: true })}>
        <span class="grow col0"><span class="ell">{p.name}</span>
          <span class="small muted ell">{p.count}× · {p.shops.join(', ')}{p.min !== p.max ? ` · ${formatMoney(p.min, p.last.currency, comma)} – ${formatMoney(p.max, p.last.currency, comma)}` : ''} · naposledy {p.last.shop} {short(p.last.day)}</span></span>
        <span class="num">{formatMoney(p.last.price, p.last.currency, comma)}{per(p.last)}</span>
      </button>
    {/each}
  {/if}
{/if}

<style>
  .narrow { max-width: 520px; }
  .col0 { display: flex; flex-direction: column; min-width: 0; text-align: left; }
  .right { text-align: right; align-items: flex-end; }
  .sum { padding: 12px; gap: 4px; max-width: 720px; }
  .line { max-width: 720px; padding: 6px 0; }
</style>
