<script lang="ts">
  // Hromadný export faktur (InvoiceExportScreen): výběr a obsah souborů počítá sdílený InvoiceExport, tady se jen zabalí nebo vytiskne.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { fromEpochDay, isoDay, toEpochDay, today } from '../lib/dates'
  import { qrDataUri, STATE_LABEL, STATE_ORDER, todayEpoch, type InvoiceState } from '../lib/invoices'
  import { joinDocuments } from '../lib/invoiceFiles'
  import { zip } from '../lib/zip'

  const MONTHS = ['Celý rok', 'Leden', 'Únor', 'Březen', 'Duben', 'Květen', 'Červen', 'Červenec', 'Srpen', 'Září', 'Říjen', 'Listopad', 'Prosinec', 'Vlastní od–do']
  const CUSTOM = 13
  const MIME: Record<string, string> = { XLSX: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', CSV: 'text/csv;charset=utf-8', ISDOC: 'application/zip', POHODA: 'text/xml' }
  const KINDS: [string, string][] = [['', 'Vše'], ['INVOICE', 'Faktury'], ['PROFORMA', 'Zálohové faktury'], ['CREDIT_NOTE', 'Dobropisy']]
  const DATES: [string, string][] = [['ISSUE', 'Vystavení'], ['PAID', 'Zaplacení'], ['TAX', 'Zdan. plnění']]

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  // jednotlivá PDF prohlížeč sám vytvořit neumí, ta jsou jen v aplikaci
  let formats = $derived((JSON.parse(fin.model.invoiceExportFormats()) as [string, string, string][]).filter(([f]) => f !== 'PDF_ZIP'))
  const now = today(), last = now.m === 1 ? { y: now.y - 1, m: 12 } : { y: now.y, m: now.m - 1 }
  let format = $state('PDF'), month = $state(last.m), year = $state(last.y)
  let from = $state(isoDay({ ...last, d: 1 })), to = $state(isoDay(now))
  let by = $state('ISSUE'), states = $state<InvoiceState[]>(STATE_ORDER.filter((s) => s !== 'DRAFT')), kind = $state(''), client = $state(''), lock = $state(false)
  let message = $state<string | null>(null)

  const ep = (v: string) => { const [y, m, d] = v.split('-').map(Number); return toEpochDay({ y, m, d }) }
  let range = $derived.by((): [number, number] => {
    if (month === CUSTOM) { const a = ep(from || isoDay(now)), b = ep(to || isoDay(now)); return [Math.min(a, b), Math.max(a, b)] }
    if (month === 0) return [toEpochDay({ y: year, m: 1, d: 1 }), toEpochDay({ y: year, m: 12, d: 31 })]
    return [toEpochDay({ y: year, m: month, d: 1 }), (month === 12 ? toEpochDay({ y: year + 1, m: 1, d: 1 }) : toEpochDay({ y: year, m: month + 1, d: 1 })) - 1]
  })
  let filter = $derived(JSON.stringify({ from: range[0], to: range[1], by, states, kinds: kind ? [kind] : [], clients: client ? [client] : [] }))
  let info = $derived(JSON.parse(fin.model.invoiceExportInfo(filter, format, todayEpoch(), comma)) as { uids: string[]; name: string; sums: string })
  let years = $derived.by(() => {
    const first = Math.min(year, ...app.vault!.all('invoices').map((r) => fromEpochDay(Number(r.fields.issueDate)).y))
    return Array.from({ length: now.y - first + 1 }, (_, i) => ({ value: now.y - i, label: String(now.y - i) }))
  })
  let clients = $derived([{ value: '', label: 'Všichni' }, ...app.vault!.all('invoice_clients').map((r) => ({ value: r.uid, label: String(r.fields.name) })).sort((a, b) => a.label.localeCompare(b.label, 'cs'))])
  let missingIco = $derived(format === 'POHODA' && !app.vault!.all('invoice_suppliers').some((r) => r.fields.ico))
  const count = (n: number) => `${n} ${n === 1 ? 'doklad' : n >= 2 && n <= 4 ? 'doklady' : 'dokladů'}`

  function printHtml(html: string) {
    return new Promise<void>((done) => {
      const frame = document.createElement('iframe')
      frame.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0'
      frame.onload = () => { const w = frame.contentWindow!; w.onafterprint = () => { done(); setTimeout(() => frame.remove(), 1000) }; w.focus(); w.print() }
      frame.srcdoc = html
      document.body.append(frame)
    })
  }
  async function run() {
    message = null
    const uids = info.uids, name = info.name
    try {
      const files = JSON.parse(fin.model.invoiceExport(filter, format, todayEpoch(), comma, qrDataUri)) as [string, string][]
      if (format === 'PDF') { for (const h of joinDocuments(files.map(([, h]) => h))) await printHtml(h) }
      else {
        const data = format === 'XLSX' || format === 'ISDOC' ? zip(files) : files[0][1]
        const a = document.createElement('a')
        a.href = URL.createObjectURL(new Blob([data], { type: MIME[format] })); a.download = name; a.click()
        setTimeout(() => URL.revokeObjectURL(a.href), 10_000)
      }
      if (lock) for (const u of uids) { const f = fieldsOf('invoices', u); if (f.status === 'ISSUED' && !Number(f.locked ?? 0)) put('invoices', u, { ...f, locked: 1 }) }
      message = `Hotovo: ${count(uids.length)}.${lock ? ' Vystavené faktury jsou zamčené.' : ''}`
    } catch (e) { message = 'Export se nepovedl: ' + (e instanceof Error ? e.message : String(e)) }
  }
</script>

{#snippet chips(title: string, opts: [string, string][], on: (v: string) => boolean, click: (v: string) => void)}
  <div class="col g"><span class="small muted">{title}</span>
    <div class="chips">{#each opts as [v, l] (v)}<button class="chip" class:on={on(v)} aria-pressed={on(v)} onclick={() => click(v)}>{l}</button>{/each}</div></div>
{/snippet}

<section class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/faktury')}><Icon name="back" /></button><h1 class="grow">Export faktur</h1></div>
  <div class="card col formats">
    {#each formats as [f, label, hint] (f)}
      <label class="row"><input type="radio" name="format" value={f} bind:group={format} /><span><b>{label}</b> <span class="small muted">{hint}</span></span></label>
    {/each}
    <span class="small muted">PDF se otevře v okně tisku, zvol „Uložit jako PDF“. Samostatná PDF v ZIPu umí aplikace v telefonu.</span>
  </div>
  <div class="grid2">
    <Pick label="Za" options={MONTHS.map((label, value) => ({ value, label }))} value={month} onchange={(v) => (month = v)} />
    {#if month !== CUSTOM}<Pick label="Rok" options={years} value={year} onchange={(v) => (year = v)} />{/if}
  </div>
  {#if month === CUSTOM}
    <div class="grid2"><label class="field"><span>Od</span><input class="input" type="date" bind:value={from} /></label>
      <label class="field"><span>Do</span><input class="input" type="date" bind:value={to} /></label></div>
  {/if}
  {@render chips('Podle data', DATES, (v) => v === by, (v) => (by = v))}
  <Pick label="Odběratel" options={clients} value={client} onchange={(v) => (client = v)} />
  {@render chips('Stav', STATE_ORDER.filter((s) => s !== 'DRAFT').map((s) => [s, STATE_LABEL[s]]), (v) => states.includes(v as InvoiceState),
    (v) => (states = states.includes(v as InvoiceState) ? states.filter((x) => x !== v) : [...states, v as InvoiceState]))}
  {@render chips('Doklady', KINDS, (v) => v === kind, (v) => (kind = v))}
  <label class="switch"><input type="checkbox" bind:checked={lock} /> Zamknout exportované</label>
  <b>{info.uids.length ? `${count(info.uids.length)} · ${info.sums}` : 'Výběru neodpovídá žádný doklad.'}</b>
  {#if missingIco}<span class="err">Pohoda potřebuje tvoje IČ, doplň ho v nastavení fakturace.</span>{/if}
  <div class="row"><button class="btn primary" disabled={!info.uids.length} onclick={run}><Icon name={format === 'PDF' ? 'print' : 'download'} />Exportovat</button></div>
  {#if message}<p>{message}</p>{/if}
</section>

<style>
  .page { max-width: 1000px; gap: 14px; }
  .formats { padding: 14px; gap: 10px; }
  .g { gap: 6px; }
  .err { color: var(--error); }
</style>
