<script lang="ts">
  // Export dluhů (DebtExportScreen): HTML přehled, CSV tabulka nebo JSON data přes sdílený DebtExport; náhled a stažení.
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { parseDay, today, toEpochDay, plusMonths } from '../lib/dates'
  import { DIRECTION_LABEL } from '../lib/debts'

  let { personUid }: { personUid: string | null } = $props()
  let trip = $state<string | null>(null)
  let trips = $derived(app.fin ? app.vault!.all('trips') : [])

  type Col = { header: string; template: string }
  const FORMATS: [string, string, string][] = [['HTML', 'HTML přehled', 'text/html'], ['CSV', 'CSV tabulka', 'text/csv'], ['JSON', 'JSON data', 'application/json']]
  const PERIODS: [string, string][] = [['ALL', 'Vše'], ['THIS_YEAR', 'Letos'], ['LAST_12', 'Posledních 12 měsíců'], ['CUSTOM', 'Vlastní období']]

  let fin = $derived(app.fin!)
  let person = $state<string | null>(untrack(() => personUid))
  let direction = $state<string | null>(null)
  let format = $state('HTML')
  let period = $state('ALL'), from = $state(''), to = $state('')
  let repayments = $state(true), paid = $state(true), subItems = $state(true), notes = $state(true), archived = $state(false)
  let semicolon = $state(true), decimalComma = $state(app.settings!.decimalComma)
  // vlastní sloupce CSV se pamatují (v aplikaci SharedPreferences „debt_export“)
  const saved = (() => { try { return JSON.parse(localStorage.getItem('debtExport.columns') ?? 'null') as Col[] | null } catch { return null } })()
  let customCols = $state(localStorage.getItem('debtExport.custom') === '1')
  let columns = $state<Col[]>(saved ?? JSON.parse(app.fin!.model.debtExportDefaultColumns()))
  $effect(() => { localStorage.setItem('debtExport.custom', customCols ? '1' : '0'); localStorage.setItem('debtExport.columns', JSON.stringify(columns)) })
  const fields = app.fin!.model.debtExportFields() as string[][]
  let focusCol = $state<number | null>(null)

  let range = $derived.by(() => {
    const t = today()
    if (period === 'THIS_YEAR') return [toEpochDay({ y: t.y, m: 1, d: 1 }), null]
    if (period === 'LAST_12') return [toEpochDay(plusMonths(t, -12)), null]
    if (period === 'CUSTOM') { const a = parseDay(from), b = parseDay(to); return [a ? toEpochDay(a) : null, b ? toEpochDay(b) : null] }
    return [null, null]
  })
  let result = $derived(fin.model.debtExport(JSON.stringify({
    personUid: person, tripUid: trip, direction, from: range[0], to: range[1], includeRepayments: repayments, includePaid: paid, includeSubItems: subItems,
    includeNotes: notes, includeArchived: archived, delimiter: semicolon ? ';' : ',', decimalComma, columns: customCols ? columns : null,
  }), format) as string[])
  let count = $derived(Number(result[2]))

  function blob() {
    const mime = FORMATS.find((f) => f[0] === format)![2]
    return new Blob([result[1]], { type: mime + ';charset=utf-8' })  // CSV má BOM už ze sdíleného exportu
  }
  function download() {
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob()); a.download = result[0]; a.click()
    setTimeout(() => URL.revokeObjectURL(a.href), 1000)
  }
  function openTab() { window.open(URL.createObjectURL(blob()), '_blank') }
  function insertField(key: string) {
    const i = focusCol ?? columns.length - 1
    if (i >= 0) columns[i].template += `{${key}}`
  }
</script>

<div class="col page">
  <div class="row">
    <button class="icon-btn" aria-label="Zpět" onclick={() => go(personUid ? '/lide/' + personUid : '/lide')}><Icon name="back" /></button>
    <h1 class="grow">Export dluhů</h1>
  </div>
  <div class="cols">
    <div class="col">
      <Pick label="Osoba" value={person} onchange={(v) => (person = v)}
        options={[{ value: null as string | null, label: 'Všichni' }, ...fin.persons.map((p) => ({ value: p.uid as string | null, label: p.name, color: p.color }))]} />
      {#if trips.length}<Pick label="Výlet" value={trip} onchange={(v) => (trip = v)}
        options={[{ value: null as string | null, label: 'Všechny dluhy' }, ...trips.map((t) => ({ value: t.uid as string | null, label: String(t.fields.name), color: Number(t.fields.color) }))]} />{/if}
      <Pick label="Směr" value={direction} onchange={(v) => (direction = v)}
        options={[{ value: null as string | null, label: 'Obojí' }, { value: 'OWED_TO_ME', label: DIRECTION_LABEL.OWED_TO_ME }, { value: 'I_OWE', label: DIRECTION_LABEL.I_OWE }]} />
      <Pick label="Období" value={period} onchange={(v) => (period = v)} options={PERIODS.map(([value, label]) => ({ value, label }))} />
      {#if period === 'CUSTOM'}
        <div class="row">
          <label class="field grow"><span>Od</span><input class="input" type="date" bind:value={from} /></label>
          <label class="field grow"><span>Do</span><input class="input" type="date" bind:value={to} /></label>
        </div>
      {/if}
      <div class="section-title">Formát</div>
      <div class="seg">{#each FORMATS as [k, l]}<button class:on={format === k} onclick={() => (format = k)}>{l}</button>{/each}</div>
      <div class="section-title">Obsah</div>
      <label class="switch"><input type="checkbox" bind:checked={repayments} /> Splátky</label>
      <label class="switch"><input type="checkbox" bind:checked={paid} /> Zaplacené dluhy</label>
      <label class="switch"><input type="checkbox" bind:checked={subItems} /> Rozpis položek</label>
      <label class="switch"><input type="checkbox" bind:checked={notes} /> Poznámky</label>
      <label class="switch"><input type="checkbox" bind:checked={archived} /> Archivované osoby</label>
      {#if format === 'CSV'}
        <div class="section-title">CSV</div>
        <div class="seg"><button class:on={semicolon} onclick={() => (semicolon = true)}>Středník ; (český Excel)</button><button class:on={!semicolon} onclick={() => (semicolon = false)}>Čárka ,</button></div>
        <label class="switch"><input type="checkbox" bind:checked={decimalComma} /> Desetinná čárka</label>
        <label class="switch"><input type="checkbox" bind:checked={customCols} /> Vlastní sloupce</label>
        {#if customCols}
          {#each columns as c, i}
            <div class="row colrow">
              <input class="input head" placeholder="Nadpis" bind:value={c.header} aria-label="Nadpis sloupce {i + 1}" />
              <input class="input grow" placeholder="Obsah" bind:value={c.template} onfocus={() => (focusCol = i)} aria-label="Obsah sloupce {i + 1}" />
              <button class="icon-btn" aria-label="Nahoru" disabled={i === 0} onclick={() => columns.splice(i - 1, 2, columns[i], columns[i - 1])}><Icon name="expand" /></button>
              <button class="icon-btn" aria-label="Odebrat" onclick={() => columns.splice(i, 1)}><Icon name="close" /></button>
            </div>
          {/each}
          <div class="row wrap">
            <button class="btn" onclick={() => { columns.push({ header: '', template: '' }); focusCol = columns.length - 1 }}><Icon name="add" />Sloupec</button>
            <button class="btn text" onclick={() => (columns = JSON.parse(fin.model.debtExportDefaultColumns()))}><Icon name="restore" />Výchozí</button>
          </div>
          <div class="chips">{#each fields as [k, l]}<button class="chip" title={l} onclick={() => insertField(k)}>{'{' + k + '}'}</button>{/each}</div>
          <p class="small muted">Obsah je šablona: pole ve {'{složených závorkách}'} a libovolný text, např. „{'{datum}'} – {'{nazev}'}“. Kliknutím na pole ho vložíš do vybraného sloupce.</p>
        {/if}
      {/if}
    </div>
    <div class="col">
      <div class="row wrap">
        <span class="grow"><b>{result[0]}</b><br /><span class="small muted">{count} položek</span></span>
        <button class="btn" disabled={!count} onclick={openTab}><Icon name="open" />Otevřít</button>
        <button class="btn primary" disabled={!count} onclick={download}><Icon name="download" />Stáhnout</button>
      </div>
      <div class="section-title">Náhled</div>
      {#if !count}<p class="muted">Nic neodpovídá výběru.</p>
      {:else if format === 'HTML'}<iframe class="preview" title="Náhled exportu" sandbox="allow-scripts" srcdoc={result[1]}></iframe>
      {:else}<pre class="preview code">{result[1].slice(0, 20000)}</pre>{/if}
    </div>
  </div>
</div>

<style>
  .page { max-width: 1200px; gap: 14px; }
  .cols { display: grid; grid-template-columns: minmax(280px, 380px) minmax(0, 1fr); gap: 18px; align-items: start; }
  .preview { width: 100%; height: 70vh; border: 1px solid var(--outline); border-radius: 12px; background: #fff; }
  .code { background: var(--surface-2); padding: 12px; overflow: auto; font-size: .8rem; white-space: pre; margin: 0; }
  .colrow { gap: 6px; } .head { width: 110px; }
  .chips { display: flex; flex-wrap: wrap; gap: 4px; }
  .colrow :global(.icon-btn:nth-of-type(1) svg) { transform: rotate(180deg); }
  @media (max-width: 860px) { .cols { grid-template-columns: 1fr; } }
</style>
