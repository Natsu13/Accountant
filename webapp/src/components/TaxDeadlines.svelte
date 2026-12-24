<script lang="ts">
  // Do kdy podat přiznání a přehledy (TaxDeadlines ve sdíleném modulu). Bez [year] karta na přehledu: loňský rok, jde skrýt.
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { todayEpoch } from '../lib/invoices'
  import Icon from './Icon.svelte'

  interface Data { supplier: string; year: number; hidden: boolean; items: { id: string; label: string; date: string; left: string; late: boolean; progress: number; done: boolean }[] }
  let { supplier = null, year = 0 }: { supplier?: string | null; year?: number } = $props()
  let model = $derived(app.fin!.model)
  let r = $derived.by((): Data | null => { const j = model.taxDeadlines(supplier, year, todayEpoch(), app.taxYears); return j ? JSON.parse(j) : null })
  function set(key: string, value: string) {
    const f = fieldsOf('invoice_suppliers', r!.supplier)
    put('invoice_suppliers', r!.supplier, { ...f, taxData: model.taxReturnSet(String(f.taxData ?? ''), key, value, r!.year) })
  }
</script>

{#if r}
  <section class="card col box" aria-label="Termíny pro podání">
    <div class="row">
      <h3 class="grow">Termíny pro podání za rok {r.year}</h3>
      {#if !year}<button class="btn" onclick={() => go('/priznani')}><Icon name="file" />Vyplnit</button>
        <button class="icon-btn" title="Skrýt pro tento rok" aria-label="Skrýt termíny pro tento rok" onclick={() => set('terminySkryt', '1')}><Icon name="close" /></button>
      {:else if r.hidden}<button class="btn" onclick={() => set('terminySkryt', '')}><Icon name="add" />Ukázat na přehledu</button>{/if}
    </div>
    <div class="items">
      {#each r.items as x (x.id)}
        <div class="item" class:done={x.done}>
          <div class="row"><span class="grow">{x.label}</span><b class="nowrap" class:err={x.late}>{x.left}</b></div>
          {#if !x.done}<div class="bar" role="progressbar" aria-label={x.label} aria-valuenow={Math.round(x.progress * 100)} aria-valuemin="0" aria-valuemax="100"><div class:late={x.late} style:width="{x.progress * 100}%"></div></div>{/if}
          <div class="row"><span class="muted small grow">do {x.date}</span>
            <button class="chip" class:on={x.done} aria-pressed={x.done} onclick={() => set('podano.' + x.id, x.done ? '' : '1')}>{#if x.done}<Icon name="check" size={16} />Podáno{:else}Mám podáno{/if}</button></div>
        </div>
      {/each}
    </div>
  </section>
{/if}

<style>
  .box { padding: 14px 16px; gap: 10px; margin-bottom: 10px; }
  h3 { color: var(--primary); }
  .items { display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 12px 24px; }
  .item { display: flex; flex-direction: column; gap: 6px; }
  .done > .row:first-child { opacity: .65; }
  .bar { height: 8px; border-radius: 4px; background: var(--surface-3); overflow: hidden; }
  .bar div { height: 100%; border-radius: 4px; background: var(--primary); }
  .bar .late { background: var(--error); }
</style>
