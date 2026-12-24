<script lang="ts">
  // Podklad pro daně (TaxScreen): příjmy a výdaje za rok, DPH na výstupu a rozpis pro kontrolní hlášení. Počítá TaxReport ve sdíleném modulu.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import TaxFields, { type TaxField } from '../components/TaxFields.svelte'
  import TaxFile, { type TaxFileData } from '../components/TaxFile.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { today } from '../lib/dates'
  import { todayEpoch } from '../lib/invoices'

  interface Row { label: string; value: string; note: string; strong: boolean; invoice: string | null; doc: string | null }
  interface Section { title: string; notes: string[]; rows: Row[] }
  interface Report { supplier: string; suppliers: { value: string; label: string }[]; periods: string[]; period: number; income: Section[]; vat: Section[]; text: string; fieldsTitle?: string; fields?: TaxField[]; files?: TaxFileData[] }

  app.refreshTaxYears()
  const thisYear = today().y
  let year = $state(thisYear)
  let period = $state(-1)
  let supplier = $state<string | null>(null)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let r = $derived.by((): Report | null => {
    const j = app.fin!.model.taxReport(supplier, year, period, rates, app.settings!.decimalComma, app.taxYears)
    return j ? JSON.parse(j) : null
  })
  function set(key: string, value: string) {
    const f = fieldsOf('invoice_suppliers', r!.supplier)
    put('invoice_suppliers', r!.supplier, { ...f, taxData: app.fin!.model.taxReturnSet(String(f.taxData ?? ''), key, value, year) })
  }
  function download() {
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([r!.text], { type: 'text/plain;charset=utf-8' }))
    a.download = `dane-${year}.txt`; a.click(); URL.revokeObjectURL(a.href)
  }
</script>

{#snippet section(x: Section)}
  <div class="card col box">
    <h3>{x.title}</h3>
    {#each x.rows as w, i (i)}
      {#snippet body()}
        <span class="grow col0"><span class:strong={w.strong}>{w.label}</span>{#if w.note}<span class="muted small">{w.note}</span>{/if}</span>
        <span class="num" class:strong={w.strong}>{w.value}</span>
      {/snippet}
      {#if w.invoice}<button class="list-row" title="Otevřít fakturu" onclick={() => go('/faktury/' + w.invoice)}>{@render body()}</button>
      {:else if w.doc}<button class="list-row" title="Otevřít doklad" onclick={() => go('/prijate/' + w.doc)}>{@render body()}</button>
      {:else}<div class="row">{@render body()}</div>{/if}
    {/each}
    {#each x.notes as t}<span class="muted small">{t}</span>{/each}
  </div>
{/snippet}

<section class="col tax">
  <div class="row wrap"><h1 class="grow">Daně a DPH</h1>
    {#if r}<button class="btn primary" onclick={() => go('/prijate')}><Icon name="file" />Přijaté doklady</button>
      <button class="btn" onclick={() => go('/priznani')}><Icon name="file" />Přiznání a pojištění</button>
      <button class="btn" onclick={download}><Icon name="download" />Stáhnout</button>{/if}
    <button class="btn" onclick={() => go('/faktury-nastaveni/SUPPLIER')}><Icon name="tune" />Nastavení</button></div>
  {#if !r}
    <p class="muted">Nejdřív vyplň svoje údaje v nastavení fakturace: jestli jsi plátce DPH a jak uplatňuješ výdaje.</p>
  {:else}
    {#if r.suppliers.length > 1}<Pick label="Dodavatel" options={r.suppliers} value={r.supplier} onchange={(v) => (supplier = v)} />{/if}
    <div class="row year"><button class="icon-btn" aria-label="Předchozí rok" onclick={() => year--}><Icon name="left" /></button><b>{year}</b>
      <button class="icon-btn" aria-label="Další rok" disabled={year >= thisYear} onclick={() => year++}><Icon name="right" /></button></div>
    {#each r.income as x (x.title)}{@render section(x)}{/each}
    {#if r.vat.length}
      <Pick label="Období DPH" options={r.periods.map((label, value) => ({ value, label }))} value={r.period} onchange={(v) => (period = v)} />
      {#each r.vat as x (x.title)}{@render section(x)}{/each}
      {#if r.fields?.length}<div class="card col box"><h3>{r.fieldsTitle}</h3><TaxFields fields={r.fields} {set} /></div>{/if}
      {#each r.files ?? [] as x, i (x.file)}<TaxFile {x} content={() => app.fin!.model.vatFile(r!.supplier, year, r!.period, i === 1, todayEpoch(), rates, app.settings!.decimalComma, app.taxYears)} />{/each}
    {/if}
  {/if}
</section>

<style>
  .tax { max-width: 720px; }
  .box { padding: 14px; gap: 8px; }
  .box h3 { margin: 0; color: var(--primary); }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .strong { font-weight: 700; }
  .year { justify-content: center; gap: 16px; font-size: 1.2rem; }
</style>
