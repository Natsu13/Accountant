<script lang="ts">
  // Osobní inflace (InflationScreen): zdražení vlastního nákupu z účtenek proti předchozímu období a proti ČSÚ.
  import { app } from '../../lib/state.svelte'
  import { loadCsu, savedCsu } from '../../lib/inflation'
  interface Row { key: string; name: string; pct: number; pctText: string; prices: string }
  interface Result { periods: [number, string][]; pct?: number; pctText?: string; summary?: string; notes: string[]; official: [string, string][]; items: Row[] }
  let period = $state(0)
  let csu = $state(savedCsu())
  loadCsu().then((x) => (csu = x))
  let r = $derived(JSON.parse(app.fin!.model.inflation(period, app.settings!.defaultCurrency, csu.yearly, csu.rolling, app.settings!.decimalComma)) as Result)
  const CLASS = (v: number) => (v > 0 ? 'err' : v < 0 ? 'inc' : 'muted')
</script>

{#if r.periods.length > 1}
  <div class="chips">{#each r.periods as [p, l] (p)}<button class="chip" class:on={p === period} onclick={() => (period = p)}>{l}</button>{/each}</div>
{/if}
<div class="card col box">
  <span class="small muted">Tvůj nákup</span>
  {#if r.pctText}<b class="big num">{r.pctText}</b><span>{r.summary}</span>{/if}
  {#each r.official as [l, v] (l)}<div class="row"><span class="grow">{l}</span><b class="num">{v}</b></div>{/each}
  {#each r.notes as n (n)}<span class="small muted">{n}</span>{/each}
</div>
{#if r.items.length}
  <div class="section-title">Výrobky od největšího zdražení</div>
  <div class="cards">
    {#each r.items as i (i.key + i.prices)}
      <div class="row half item"><span class="grow col0"><span class="ell">{i.name}</span><span class="small muted">{i.prices}</span></span>
        <b class="num {CLASS(i.pct)}">{i.pctText}</b></div>
    {/each}
  </div>
{/if}

<style>
  .box { gap: 6px; max-width: 720px; }
  .big { font-size: 1.8rem; }
  .cards { --min: 380px; gap: 0 14px; }
  .item { padding: 7px 12px; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
</style>
