<script lang="ts">
  // Faktury (InvoicesScreen, InvoiceDetailScreen): seznam se součty a filtry, detail s dokumentem a QR platbou.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { invoiceDetail, invoiceList, STATE_LABEL, STATE_ORDER, type InvoiceRow, type InvoiceState } from '../lib/invoices'
  import { formatMoney } from '../lib/money'
  import { formatDay, fromEpochDay } from '../lib/dates'
  import { matchesQuery } from '../lib/ui'

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let sel = $derived(app.route.split('/')[2] || null)
  const day = (e: number) => formatDay(fromEpochDay(e))

  // ---------- seznam ----------
  let rows = $derived(invoiceList(fin, comma))
  let hasSupplier = $derived(app.vault!.all('invoice_suppliers').length > 0)
  let filter = $state<InvoiceState | null>(null)
  let labelFilter = $state<string | null>(null)
  let query = $state('')
  let labels = $derived([...new Set(rows.map((r) => r.label).filter(Boolean))].sort((a, b) => a.localeCompare(b, 'cs')))
  let shown = $derived(rows.filter((r) => (!filter || r.state === filter) && (!labelFilter || r.label === labelFilter) &&
    matchesQuery(query, r.client, r.number, r.label, r.totalText)))
  const isOpen = (r: InvoiceRow) => r.state === 'UNPAID' || r.state === 'OVERDUE'
  let open = $derived(rows.filter((r) => isOpen(r) && r.kind !== 'CREDIT_NOTE'))
  let overdue = $derived(open.filter((r) => r.state === 'OVERDUE'))
  let refunds = $derived(rows.filter((r) => isOpen(r) && r.kind === 'CREDIT_NOTE'))
  function sums(list: InvoiceRow[]) {
    const by = new Map<string, number>()
    for (const r of list) by.set(r.currency, (by.get(r.currency) ?? 0) + r.total)
    return [...by].map(([c, v]) => formatMoney(Math.abs(v), c, comma)).join(' + ')
  }

  // ---------- detail ----------
  let d = $derived(sel ? invoiceDetail(fin, sel, comma) : null)
  let frame = $state<HTMLIFrameElement>()
  let paneW = $state(600)
  let docH = $state(1123)
  const PAGE = 840
  let scale = $derived(Math.min(1, paneW / PAGE))
  // na obrazovce stránka A4 na šedém pozadí (šablona je psaná pro tisk)
  const CSS = '<style>@media screen { html { background: #e5e7eb; } body { width: 794px; min-height: 1123px; margin: 16px auto !important; background: #fff; ' +
    'padding: 53px; box-sizing: border-box; box-shadow: 0 1px 6px rgba(0,0,0,.25); } }</style>'
  let srcdoc = $derived(d ? (/<\/head>/i.test(d.html) ? d.html.replace(/<\/head>/i, CSS + '</head>') : CSS + d.html) : '')
  function fit() { const doc = frame?.contentDocument; if (doc) docH = Math.max(600, doc.documentElement.scrollHeight) }
  const print = () => frame?.contentWindow?.print()
  let showQr = $state(false)
</script>

<div class="split inv" class:editing={!!sel}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Faktury</h1></div>
    {#if !hasSupplier}
      <p class="muted">Faktury se zatím vystavují v aplikaci v telefonu (Více → Faktury). Tady se ukážou po synchronizaci.</p>
    {/if}
    {#if open.length || refunds.length}
      <div class="card tot col">
        {#if open.length}<b>Neuhrazeno: {sums(open)} ({open.length})</b>{/if}
        {#if overdue.length}<span class="err">Po splatnosti: {sums(overdue)} ({overdue.length})</span>{/if}
        {#if refunds.length}<span>K vrácení z dobropisů: {sums(refunds)} ({refunds.length})</span>{/if}
      </div>
    {/if}
    {#if rows.length}
      <input class="input" placeholder="Hledat odběratele, číslo, štítek, částku" bind:value={query} />
      <div class="chips">
        <button class="chip" class:on={!filter} onclick={() => (filter = null)}>Vše</button>
        {#each STATE_ORDER as st}
          {@const n = rows.filter((r) => r.state === st).length}
          {#if n}<button class="chip" class:on={filter === st} onclick={() => (filter = filter === st ? null : st)}>{STATE_LABEL[st]} {n}</button>{/if}
        {/each}
        {#each labels as l}<button class="chip" class:on={labelFilter === l} onclick={() => (labelFilter = labelFilter === l ? null : l)}><Icon name="flag" size={14} />{l}</button>{/each}
      </div>
    {:else if hasSupplier}<p class="muted">Zatím žádná faktura.</p>{/if}
    {#if rows.length && !shown.length}<p class="muted">Nic neodpovídá hledání a filtrům.</p>{/if}
    {#each shown as r (r.uid)}
      <button class="list-row" class:sel={sel === r.uid} onclick={() => go('/faktury/' + r.uid)}>
        <span class="grow col0">
          <span class="ell">{r.client}</span>
          <span class="small muted ell">{r.status === 'DRAFT' ? 'Koncept' : r.number} · {r.state === 'PAID' && r.paidDate != null ? 'uhrazeno ' + day(r.paidDate) : 'splatnost ' + day(r.dueDate)}{#if r.locked} · 🔒{/if}</span>
          {#if r.label}<span class="lbl"><Icon name="flag" size={12} />{r.label}</span>{/if}
        </span>
        <span class="col0 right-al">
          <span class="num"><b>{r.totalText}</b></span>
          <span class="st st-{r.state}">{r.stateLabel}</span>
        </span>
      </button>
    {/each}
  </section>

  {#if sel}
    <section class="editor card col detail">
      {#if !d}
        <div class="row"><p class="muted grow">Faktura neexistuje.</p><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/faktury')}><Icon name="close" /></button></div>
      {:else}
        <div class="row"><h2 class="grow ell">{d.title}</h2>
          <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/faktury')}><Icon name="close" /></button></div>
        <div class="head">
          <div class="row"><b class="grow ell">{d.client}</b>{#if d.locked}<span title="Zamčeno"><Icon name="lock" size={16} /></span>{/if}<span class="st st-{d.state}">{d.stateLabel}</span></div>
          <div class="big num">{d.totalText}</div>
          <div class="small muted">Vystaveno {day(d.issueDate)} · splatnost {day(d.dueDate)}{d.paidDate != null ? ' · uhrazeno ' + day(d.paidDate) : ''}{d.reminderDate != null && d.paidDate == null ? ' · upomínka ' + day(d.reminderDate) : ''}</div>
          {#if d.vatPayer}<div class="small muted">DUZP {day(d.taxDate)}</div>{/if}
        </div>
        <div class="row wrap">
          <button class="btn primary" onclick={print}><Icon name="download" />PDF / tisk</button>
          {#if d.qrImage}<button class="btn" onclick={() => (showQr = !showQr)}><Icon name="payments" />{showQr ? 'Skrýt QR' : 'QR platba'}</button>{/if}
          {#if d.relatedUid}<button class="btn text" onclick={() => go('/faktury/' + d!.relatedUid)}><Icon name="open" />Původní faktura</button>{/if}
        </div>
        {#if d.label}<span class="lbl"><Icon name="flag" size={12} />{d.label}</span>{/if}
        {#if showQr && d.qrImage}
          <div class="qr"><img src={d.qrImage} alt="QR platba" width="200" height="200" /><span class="small muted">Naskenuj v bankovní aplikaci</span></div>
        {/if}
        <div class="small">{[d.paymentMethod, d.account, d.variableSymbol ? 'VS ' + d.variableSymbol : '', d.orderNumber ? 'objednávka ' + d.orderNumber : ''].filter(Boolean).join(' · ')}</div>
        {#if d.status === 'DRAFT'}<p class="small muted">Koncept – údaje odběratele a dodavatele se zmrazí až při vystavení.</p>{/if}
        <div class="page" bind:clientWidth={paneW} style:height="{docH * scale}px">
          <!-- bez skriptů: šablona může být vlastní HTML, JavaScript v ní nesmí běžet -->
          {#key d.uid + srcdoc.length}
            <iframe bind:this={frame} title={d.title} {srcdoc} sandbox="allow-same-origin allow-modals" onload={fit}
              style:width="{PAGE}px" style:height="{docH}px" style:transform="scale({scale})"></iframe>
          {/key}
        </div>
      {/if}
    </section>
  {/if}
</div>

<style>
  .split.inv.editing { grid-template-columns: minmax(300px, 420px) minmax(0, 1fr); }
  @media (max-width: 900px) { .split.inv.editing { grid-template-columns: 1fr; } }
  .col0 { display: flex; flex-direction: column; min-width: 0; gap: 2px; }
  .right-al { align-items: flex-end; }
  .tot { padding: 10px 12px; gap: 2px; }
  .big { font-size: 1.6rem; font-weight: 700; }
  .head { display: flex; flex-direction: column; gap: 4px; padding: 12px; border-radius: 12px; background: var(--surface-2); }
  .st { font-size: .74rem; font-weight: 600; padding: 2px 8px; border-radius: 6px; white-space: nowrap; }
  .st-DRAFT { color: var(--muted); background: var(--surface-3); }
  .st-UNPAID { color: var(--warn); background: color-mix(in srgb, var(--warn) 16%, transparent); }
  .st-OVERDUE { color: var(--error); background: color-mix(in srgb, var(--error) 16%, transparent); }
  .st-PAID { color: var(--income); background: color-mix(in srgb, var(--income) 16%, transparent); }
  .st-CANCELLED { color: var(--muted); background: var(--surface-3); text-decoration: line-through; }
  .lbl { display: inline-flex; align-self: flex-start; align-items: center; gap: 4px; font-size: .74rem; padding: 1px 8px; border-radius: 8px;
    background: color-mix(in srgb, var(--primary) 12%, transparent); color: var(--primary); }
  .qr { display: flex; flex-direction: column; align-items: center; gap: 4px; padding: 12px; background: #fff; border-radius: 12px; align-self: flex-start; }
  .page { overflow: hidden; border-radius: 8px; background: #e5e7eb; }
  .page iframe { border: 0; display: block; transform-origin: 0 0; }
  .detail { max-height: none; }
</style>
