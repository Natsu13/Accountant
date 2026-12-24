<script lang="ts">
  // Přiznání k dani a přehledy pojistného (TaxReturnScreen): formulář, výpočet i soubory dělá sdílený TaxReturn, tady se jen zobrazí a uloží.
  import Icon from '../components/Icon.svelte'
  import TaxDeadlines from '../components/TaxDeadlines.svelte'
  import Pick from '../components/Pick.svelte'
  import TaxFields, { type TaxField } from '../components/TaxFields.svelte'
  import TaxFile, { type TaxFileData } from '../components/TaxFile.svelte'
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { isoDay, today } from '../lib/dates'

  interface Form { supplier: string; suppliers: { value: string; label: string }[]; year: number; years: number[]; form: { title: string; note: string; fields: TaxField[] }[]; sections: TaxFileData[] }

  app.refreshTaxYears()
  let supplier = $state<string | null>(null)
  let year = $state(0) // 0 = poslední skončený rok
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let model = $derived(app.fin!.model)
  let comma = $derived(app.settings!.decimalComma)
  let r = $derived.by((): Form | null => { const j = model.taxReturnForm(supplier, year, rates, comma, app.taxYears); return j ? JSON.parse(j) : null })

  function set(key: string, value: string) {
    const f = fieldsOf('invoice_suppliers', r!.supplier)
    put('invoice_suppliers', r!.supplier, { ...f, taxData: model.taxReturnSet(String(f.taxData ?? ''), key, value.trim(), r!.year) })
  }
</script>

<section class="cards">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/dane')}><Icon name="back" /></button><h1 class="grow">Přiznání a pojištění {r?.year ?? ''}</h1></div>
  {#if !r}
    <p class="muted">Nejdřív vyplň svoje údaje v nastavení fakturace.</p>
  {:else}
    {#if r.suppliers.length > 1}<Pick label="Dodavatel" options={r.suppliers} value={r.supplier} onchange={(v) => (supplier = v)} />{/if}
    {#if r.years.length > 1}<Pick label="Rok" options={r.years.map((y) => ({ value: y, label: String(y) }))} value={r.year} onchange={(v) => (year = v)} />{/if}
    <p class="muted">Vyplň, co se tě týká. Změny se ukládají samy, nic se nikam neodesílá.</p>
    <div><TaxDeadlines supplier={r.supplier} year={r.year} /></div>
    <div class="flow">
    {#each r.form as g (g.title)}
      <div class="card col box">
        <h3>{g.title}</h3>
        <TaxFields fields={g.fields} {set} />
        {#if g.note}<span class="muted small">{g.note}</span>{/if}
      </div>
    {/each}
    {#each r.sections as x, i (x.file)}<TaxFile {x} content={() => model.taxReturnFile(r!.supplier, r!.year, i, isoDay(today()), rates, comma, app.taxYears)} />{/each}
    </div>
  {/if}
</section>

<style>
  .box { padding: 14px; gap: 10px; }
  .box h3 { margin: 0; color: var(--primary); }
</style>
