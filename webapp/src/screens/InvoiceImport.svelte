<script lang="ts">
  // Import vydaných faktur (InvoiceImportScreen): čtení formátů a porovnání dělá sdílený InvoiceImport, tady výběr souborů, náhled a uložení.
  import Icon from '../components/Icon.svelte'
  import DropZone from '../components/DropZone.svelte'
  import { app, go } from '../lib/state.svelte'
  import { put, type Fields } from '../lib/records'
  import { newUid } from '../lib/ui'
  import { formatDay, fromEpochDay } from '../lib/dates'
  import { todayEpoch } from '../lib/invoices'
  import { xmlFiles } from '../lib/invoiceFiles'

  interface Row { number: string; kind: string; client: string; newClient: boolean; issueDate: number; paid: boolean; paidKnown: boolean; total: string
    state: 'NEW' | 'CHECK' | 'DUPLICATE' | 'SKIP'; stateLabel: string; selectable: boolean; notes: string[] }
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let hasSupplier = $derived(app.vault!.all('invoice_suppliers').length > 0)
  let files = $state.raw<[string, string][] | null>(null)
  let off = $state<number[]>([]), markPaid = $state(false), busy = $state(false), message = $state<string | null>(null)
  let json = $derived(files ? JSON.stringify(files) : '')
  let plan = $derived(json ? JSON.parse(fin.model.invoiceImportPlan(json, comma)) as { errors: string[]; rows: Row[] } : { errors: [], rows: [] })
  let chosen = $derived(plan.rows.map((_, i) => i).filter((i) => plan.rows[i].selectable && !off.includes(i)))
  let counts = $derived([...new Set(plan.rows.map((r) => r.stateLabel))].map((l) => `${l}: ${plan.rows.filter((r) => r.stateLabel === l).length}`).join(' · '))
  const count = (n: number) => `${n} ${n === 1 ? 'doklad' : n >= 2 && n <= 4 ? 'doklady' : 'dokladů'}`

  async function pick(list: File[]) {
    busy = true; message = null
    try {
      if (list.reduce((s, f) => s + f.size, 0) > 50_000_000) throw new Error('Soubor je moc velký (nejvýš 50 MB)')
      const out: [string, string][] = []
      for (const f of list) out.push(...await xmlFiles(f.name, new Uint8Array(await f.arrayBuffer())))
      files = out
      // doklady, které nesedí, se předem nezaškrtnou
      off = plan.rows.map((_, i) => i).filter((i) => plan.rows[i].state === 'CHECK')
      if (!plan.rows.length && !plan.errors.length) message = 'V souboru není žádná faktura.'
    } catch (e) { files = null; message = e instanceof Error ? e.message : String(e) } finally { busy = false }
  }
  function save() {
    const records = JSON.parse(fin.model.invoiceImportBuild(json, chosen, markPaid, todayEpoch(), newUid)) as [string, string, Fields][]
    for (const [table, uid, fields] of records) put(table, uid, fields)
    const clients = records.filter(([t]) => t === 'invoice_clients').length
    message = `Uloženo: ${count(records.filter(([t]) => t === 'invoices').length)}${clients ? `, nových odběratelů ${clients}` : ''}.`
    files = null; off = []
  }
</script>

<section class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/faktury')}><Icon name="back" /></button><h1 class="grow">Import faktur</h1></div>
  {#if !hasSupplier}
    <p>Nejdřív vyplň svoje údaje (dodavatele).</p>
    <div class="row"><button class="btn primary" onclick={() => go('/faktury-nastaveni')}><Icon name="settings" />Nastavení fakturace</button></div>
  {:else}
    <DropZone accept=".xml,.isdoc,.isdocx,.zip" multiple label="Vybrat soubory" hint="Fakturoid XML, ISDOC, Peppol UBL nebo ZIP" compact={!!files} {busy} onfiles={pick} />
    {#if !files}<p class="muted small">Převede faktury, které jsi vystavil v jiném programu. Z Fakturoidu použij Faktury → Export → Fakturoid XML, přenese i úhrady.</p>{/if}
  {/if}
  {#if message}<b>{message}</b>{/if}
  {#each plan.errors as e (e)}<span class="err">{e}</span>{/each}
  {#if plan.rows.length}
    {#if chosen.some((i) => !plan.rows[i].paidKnown)}
      <label class="switch"><input type="checkbox" bind:checked={markPaid} /> <span>Uložit jako uhrazené <span class="small muted">(soubor neříká, co je zaplacené; úhrada bude ke dni splatnosti)</span></span></label>
    {/if}
    <div class="row wrap"><span class="grow">{counts}</span>
      <button class="btn primary" disabled={!chosen.length} onclick={save}><Icon name="check" />Uložit {chosen.length}</button></div>
    <div class="card col rows">
      {#each plan.rows as r, i (i)}
        <label class="row r" class:dim={!r.selectable}>
          <input type="checkbox" disabled={!r.selectable} checked={r.selectable && !off.includes(i)} onchange={() => (off = off.includes(i) ? off.filter((x) => x !== i) : [...off, i])} />
          <span class="grow c"><span>{r.client}</span>
            <span class="small muted">{[r.kind, r.number, formatDay(fromEpochDay(r.issueDate)), r.paid ? 'uhrazená' : '', r.selectable && r.newClient ? 'nový odběratel' : ''].filter(Boolean).join(' · ')}</span>
            {#if r.state !== 'NEW'}<span class="small" class:err={r.state === 'CHECK'}>{r.stateLabel}</span>{/if}
            {#each r.notes as n (n)}<span class="small">{n}</span>{/each}</span>
          <b class="num">{r.total}</b>
        </label>
      {/each}
    </div>
  {/if}
</section>

<style>
  .page { max-width: 1000px; gap: 14px; }
  .rows { padding: 6px 14px; gap: 0; }
  .r { padding: 10px 0; gap: 12px; cursor: pointer; }
  .r + .r { border-top: 1px solid var(--outline); }
  .c { display: flex; flex-direction: column; min-width: 0; }
  .dim { opacity: .65; cursor: default; }
  .err { color: var(--error); }
</style>
