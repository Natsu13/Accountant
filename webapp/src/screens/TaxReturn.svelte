<script lang="ts">
  // Přiznání k dani a přehled pro ČSSZ (TaxReturnScreen): formulář, výpočet i soubory dělá sdílený TaxReturn, tady se jen zobrazí a uloží.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { isoDay, today } from '../lib/dates'

  interface Field { key: string; label: string; type: 'TEXT' | 'NUMBER' | 'MONEY' | 'BOOL' | 'CHOICE'; hint: string; value: string; options: [string, string][] }
  interface Section { title: string; notes: string[]; problems: string[]; file: string; rows: { label: string; value: string; note: string; strong: boolean }[] }
  interface Form { supplier: string; suppliers: { value: string; label: string }[]; year: number; form: { title: string; note: string; fields: Field[] }[]; sections: Section[] }

  let supplier = $state<string | null>(null)
  let message = $state<string | null>(null)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let model = $derived(app.fin!.model)
  let comma = $derived(app.settings!.decimalComma)
  let r = $derived.by((): Form | null => { const j = model.taxReturnForm(supplier, rates, comma); return j ? JSON.parse(j) : null })

  function set(key: string, value: string) {
    const f = fieldsOf('invoice_suppliers', r!.supplier)
    put('invoice_suppliers', r!.supplier, { ...f, taxData: model.taxReturnSet(String(f.taxData ?? ''), key, value.trim()) })
  }
  function download(x: Section, social: boolean) {
    try {
      const a = document.createElement('a')
      a.href = URL.createObjectURL(new Blob([model.taxReturnFile(r!.supplier, social, isoDay(today()), rates, comma)], { type: 'text/xml' }))
      a.download = x.file; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 10_000)
      message = `Soubor ${x.file} je stažený. Před podáním ho zkontroluj.`
    } catch (e) { message = 'Soubor se nepovedlo vytvořit: ' + (e instanceof Error ? e.message : String(e)) }
  }
</script>

<section class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/dane')}><Icon name="back" /></button><h1 class="grow">Přiznání a ČSSZ {r?.year ?? ''}</h1></div>
  {#if !r}
    <p class="muted">Nejdřív vyplň svoje údaje v nastavení fakturace.</p>
  {:else}
    {#if r.suppliers.length > 1}<Pick label="Dodavatel" options={r.suppliers} value={r.supplier} onchange={(v) => (supplier = v)} />{/if}
    <p class="muted">Vyplň, co se tě týká. Změny se ukládají samy, nic se nikam neodesílá.</p>
    {#each r.form as g (g.title)}
      <div class="card col box">
        <h3>{g.title}</h3>
        <div class="fields">
          {#each g.fields as f (f.key)}
            {#if f.type === 'BOOL'}
              <label class="switch wide"><input type="checkbox" checked={f.value === '1'} onchange={(e) => set(f.key, e.currentTarget.checked ? '1' : '')} />
                <span>{f.label}{#if f.hint}<span class="muted small hint">{f.hint}</span>{/if}</span></label>
            {:else if f.type === 'CHOICE'}
              <Pick label={f.label} options={f.options.map(([value, label]) => ({ value, label }))} value={f.value || f.options[0][0]} onchange={(v) => set(f.key, v)} />
            {:else}
              <label class="field"><span>{f.label}</span>
                <input class="input" autocomplete="off" inputmode={f.type === 'TEXT' ? 'text' : f.type === 'MONEY' ? 'decimal' : 'numeric'} value={f.value} onchange={(e) => set(f.key, e.currentTarget.value)} />
                {#if f.hint}<span class="muted small">{f.hint}</span>{/if}</label>
            {/if}
          {/each}
        </div>
        {#if g.note}<span class="muted small">{g.note}</span>{/if}
      </div>
    {/each}
    {#each r.sections as x, i (x.file)}
      <div class="card col box">
        <h3>{x.title}</h3>
        {#each x.rows as w (w.label)}
          <div class="row"><span class="grow"><span class:strong={w.strong}>{w.label}</span>{#if w.note}<span class="muted small hint">{w.note}</span>{/if}</span>
            <span class="num" class:strong={w.strong}>{w.value}</span></div>
        {/each}
        {#each x.problems as p (p)}<span class="err">{p}</span>{/each}
        <div class="row"><button class="btn primary" disabled={x.problems.length > 0} onclick={() => download(x, i === 1)}><Icon name="download" />{i === 1 ? 'Soubor pro ČSSZ' : 'Soubor pro finanční úřad'}</button></div>
        {#each x.notes as t (t)}<span class="muted small">{t}</span>{/each}
      </div>
    {/each}
    {#if message}<p>{message}</p>{/if}
  {/if}
</section>

<style>
  .page { max-width: 720px; gap: 14px; }
  .box { padding: 14px; gap: 10px; }
  .box h3 { margin: 0; color: var(--primary); }
  .fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 12px; align-items: start; }
  .wide { grid-column: 1 / -1; }
  .hint { display: block; }
  .strong { font-weight: 700; }
  .err { color: var(--error); }
</style>
