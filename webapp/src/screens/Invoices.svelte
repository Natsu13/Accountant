<script lang="ts">
  // Faktury (InvoicesScreen, InvoiceDetailScreen): seznam se součty a filtry, detail s dokumentem a QR platbou.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { invoiceDetail, invoiceList, qrDataUri, STATE_LABEL, STATE_ORDER, todayEpoch, type InvoiceRow, type InvoiceState } from '../lib/invoices'
  import Pick from '../components/Pick.svelte'
  import { createPublic, publicLink, revokePublic, setPublicExpiry, uploadPublic } from '../lib/invoicePublic'
  import { formatMoney } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, toEpochDay } from '../lib/dates'
  import { matchesQuery } from '../lib/ui'
  import { del, fieldsOf, put, suggestAlias } from '../lib/records'
  import InvoiceEditor from './InvoiceEditor.svelte'

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let parts = $derived(app.route.split('/'))
  // /faktury/nova[/odběratel] · /faktury/<uid> · /faktury/<uid>/upravit
  let creating = $derived(parts[2] === 'nova')
  let sel = $derived(!creating && parts[2] ? parts[2] : null)
  let editing = $derived(creating || (!!sel && parts[3] === 'upravit'))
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
  let confirm = $state<'cancel' | 'unlock' | 'pay' | 'unpay' | 'remind' | 'repeat' | null>(null)
  $effect(() => { sel; confirm = null })
  function setFields(extra: Record<string, unknown>, uid = sel!) { put('invoices', uid, { ...fieldsOf('invoices', uid), ...extra }); confirm = null }
  const iso = (e: number) => isoDay(fromEpochDay(e))
  const ep = (v: string) => { const [y, m, dd] = v.split('-').map(Number); return toEpochDay({ y, m, d: dd }) }
  let f = $derived(sel && fin ? fieldsOf('invoices', sel) : {})
  let isCredit = $derived(d?.kind === 'CREDIT_NOTE')

  // ---------- nalezené platby (seznam i detail) ----------
  type Match = { invoiceUid: string; number: string; txUid: string; line: string; byVs: boolean; day: number }
  let matches = $derived(JSON.parse(fin.model.invoiceMatches(comma)) as Match[])
  let myMatches = $derived(matches.filter((m) => m.invoiceUid === sel))
  const pair = (m: Match) => setFields({ paidDate: m.day, paymentTxId: m.txUid }, m.invoiceUid)

  // ---------- úhrada ----------
  type PayInfo = { totalText: string; currency: string; accounts: { uid: string; name: string }[]; account: string | null; txUid: string | null; txLine: string | null }
  let pay = $derived(sel && d && d.status === 'ISSUED' ? JSON.parse(fin.model.invoicePayInfo(sel, comma) ?? 'null') as PayInfo | null : null)
  let payDay = $state(''), payRecord = $state(true), payAccount = $state<string | null>(null), payCategory = $state<string | null>(null)
  const categoryOpts = $derived([{ value: null as string | null, label: 'Bez kategorie', color: 0xff9e9e9e },
    ...fin.categoryTree('INCOME').map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: !!c.parentId }))])
  function openPay() {
    const last = localStorage.getItem('inv.payAccount')
    payDay = iso(todayEpoch())
    payAccount = pay!.account ?? pay!.accounts.find((a) => a.uid === last)?.uid ?? pay!.accounts[0]?.uid ?? null
    const lc = localStorage.getItem('inv.payCategory')
    payCategory = categoryOpts.some((o) => o.value === lc) ? lc : null
    payRecord = localStorage.getItem('inv.payRecord') !== '0' && !!payAccount
    confirm = 'pay'
  }
  function savePay() {
    const day = ep(payDay)
    let txId: string | null = null
    if (payRecord && payAccount) {
      const tx = fin.model.invoicePayTx(sel!, payAccount, payCategory, day, suggestAlias(`faktura_${d!.number}`), comma)
      if (tx) txId = put('transactions', null, JSON.parse(tx))
      localStorage.setItem('inv.payAccount', payAccount); localStorage.setItem('inv.payCategory', payCategory ?? '')
    }
    localStorage.setItem('inv.payRecord', payRecord ? '1' : '0')
    setFields({ paidDate: day, paymentTxId: txId })
  }
  function unpay(deleteTx: boolean) {
    if (deleteTx && pay?.txUid) del('transactions', pay.txUid)
    setFields({ paidDate: null, paymentTxId: null })
  }

  // ---------- upomínka ----------
  let rTo = $state(''), rSubject = $state(''), rBody = $state(''), rCopied = $state(false)
  function openRemind() {
    const link = f.publicId && f.publicKey && app.session ? `${app.session.server.replace(/\/$/, '')}/f/${f.publicId}#${f.publicKey}` : null
    const r = JSON.parse(fin.model.invoiceReminder(sel!, todayEpoch(), comma, link)!) as { to: string; subject: string; body: string }
    rTo = r.to; rSubject = r.subject; rBody = r.body; rCopied = false
    confirm = 'remind'
  }
  function sendRemind() {
    location.href = `mailto:${encodeURIComponent(rTo)}?subject=${encodeURIComponent(rSubject)}&body=${encodeURIComponent(rBody)}`
    setFields({ reminderDate: todayEpoch() })
  }
  async function copyRemind() { await navigator.clipboard.writeText(rBody); rCopied = true }

  // ---------- dobropis, kopie, ISDOC ----------
  function newDraft(json: string | null | undefined) {
    if (!json) return
    const r = JSON.parse(json) as { invoice: Record<string, unknown>; items: Record<string, unknown>[] }
    const id = put('invoices', null, { ...r.invoice, locked: 0 })
    r.items.forEach((it) => put('invoice_items', null, { ...it, invoiceId: id }))
    go(`/faktury/${id}/upravit`)
  }
  function isdoc() {
    const r = fin.model.invoiceIsdoc(sel!, todayEpoch(), comma)
    if (!r) return
    const { name, xml } = JSON.parse(r) as { name: string; xml: string }
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([xml], { type: 'application/xml' }))
    a.download = name; a.click(); URL.revokeObjectURL(a.href)
  }

  // ---------- opakování ----------
  type RepeatInfo = { on: boolean; text: string; intervals: { months: number; label: string }[]; plans: { uid: string; title: string }[]; nextDefault: number; untilDefault: number }
  let rep = $derived(sel && d && d.status === 'ISSUED' && !isCredit ? JSON.parse(fin.model.invoiceRepeatInfo(sel) ?? 'null') as RepeatInfo | null : null)
  let byPlan = $state(false), months = $state(1), next = $state(''), plan = $state<string | null>(null), daysBefore = $state('7')
  let limited = $state(false), until = $state(''), issueRep = $state(false)
  function openRepeat() {
    byPlan = f.repeatPlannedId != null
    months = Number(f.repeatMonths) > 0 ? Number(f.repeatMonths) : 1
    next = iso(Number(f.repeatMonths) > 0 && f.repeatNext != null ? Number(f.repeatNext) : rep!.nextDefault)
    plan = (f.repeatPlannedId as string | null) ?? rep!.plans[0]?.uid ?? null
    daysBefore = String(f.repeatDaysBefore ?? 7)
    limited = f.repeatUntil != null; until = iso(f.repeatUntil != null ? Number(f.repeatUntil) : rep!.untilDefault)
    issueRep = !!Number(f.repeatIssue ?? 0)
    confirm = 'repeat'
  }
  function saveRepeat() {
    const end = limited ? ep(until) : null
    if (byPlan) setFields({ repeatMonths: 0, repeatPlannedId: plan, repeatDaysBefore: Number(daysBefore) || 7,
      repeatNext: f.repeatPlannedId === plan && f.repeatNext != null ? f.repeatNext : todayEpoch(), repeatUntil: end, repeatIssue: issueRep ? 1 : 0 })
    else setFields({ repeatMonths: months, repeatNext: ep(next), repeatPlannedId: null, repeatUntil: end, repeatIssue: issueRep ? 1 : 0 })
  }
  // ---------- odkaz na web ----------
  let link = $derived(d && d.status !== 'DRAFT' ? publicLink(f) : null)
  let linkBusy = $state(false), linkMsg = $state<string | null>(null), linkQr = $state(false), confirmRevoke = $state(false)
  $effect(() => { sel; linkMsg = null; linkQr = false; confirmRevoke = false })
  async function linkRun(job: () => Promise<unknown>, done: string) {
    linkBusy = true; linkMsg = null
    try { await job(); linkMsg = done } catch (e) { linkMsg = 'Nepodařilo se: ' + (e instanceof Error ? e.message : String(e)) } finally { linkBusy = false }
  }
  async function copyLink() { await navigator.clipboard.writeText(link!); linkMsg = 'Odkaz zkopírován.' }
  // změněná faktura (úhrada, storno, úprava) se na webu aktualizuje sama, jako po synchronizaci v aplikaci
  $effect(() => {
    if (!d || !link || linkBusy) return
    const uid = d.uid
    const t = setTimeout(() => uploadPublic(fin, uid, comma, false).catch(() => {}), 800)
    return () => clearTimeout(t)
  })

  const repeatOff = () => setFields({ repeatMonths: 0, repeatNext: null, repeatUntil: null, repeatIssue: 0, repeatPlannedId: null })
</script>

<div class="split inv" class:editing={!!sel || creating}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Faktury</h1>
      <button class="icon-btn" title="Odběratelé" aria-label="Odběratelé" onclick={() => go('/odberatele')}><Icon name="people" /></button>
      <button class="icon-btn" title="Exportovat faktury" aria-label="Exportovat faktury" onclick={() => go('/faktury-export')}><Icon name="download" /></button>
      <button class="icon-btn" title="Importovat faktury" aria-label="Importovat faktury" onclick={() => go('/faktury-import')}><Icon name="upload" /></button>
      <button class="icon-btn" title="Nastavení fakturace" aria-label="Nastavení fakturace" onclick={() => go('/faktury-nastaveni')}><Icon name="settings" /></button>
      {#if hasSupplier}<button class="btn primary" onclick={() => go('/faktury/nova')}><Icon name="add" />Faktura</button>{/if}</div>
    {#if !hasSupplier}
      <p class="muted">Než vystavíš první fakturu, vyplň svoje údaje (dodavatele), účet pro platbu a číselnou řadu.</p>
      <button class="btn primary" onclick={() => go('/faktury-nastaveni')}><Icon name="settings" />Nastavení fakturace</button>
    {/if}
    {#if open.length || refunds.length}
      <div class="card tot col">
        {#if open.length}<b>Neuhrazeno: {sums(open)} ({open.length})</b>{/if}
        {#if overdue.length}<span class="err">Po splatnosti: {sums(overdue)} ({overdue.length})</span>{/if}
        {#if refunds.length}<span>K vrácení z dobropisů: {sums(refunds)} ({refunds.length})</span>{/if}
      </div>
    {/if}
    {#if matches.length}
      <div class="card tot col">
        <b>{matches.length === 1 ? 'Nalezená platba' : `Nalezené platby (${matches.length})`}</b>
        {#each matches as m (m.invoiceUid)}
          <div class="row"><span class="grow col0"><span>Faktura {m.number}</span><span class="small">{m.line}</span>
            <span class="small" class:muted={!m.byVs} class:okc={m.byVs}>{m.byVs ? 'Sedí částka i variabilní symbol' : 'Sedí částka a jméno, VS v platbě není'}</span></span>
            <button class="btn text" onclick={() => pair(m)}><Icon name="check" />Spárovat</button></div>
        {/each}
        {#if matches.length > 1 && matches.every((m) => m.byVs)}<button class="btn" onclick={() => matches.forEach(pair)}><Icon name="check" />Spárovat vše</button>{/if}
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
          <span class="small muted ell">{r.status === 'DRAFT' ? 'Koncept' : r.number} · {r.state === 'PAID' && r.paidDate != null ? 'uhrazeno ' + day(r.paidDate) : 'splatnost ' + day(r.dueDate)}{r.locked ? ' · 🔒' : ''}</span>
          {#if r.label}<span class="lbl"><Icon name="flag" size={12} />{r.label}</span>{/if}
        </span>
        <span class="col0 right-al">
          <span class="num"><b>{r.totalText}</b></span>
          <span class="st st-{r.state}">{r.stateLabel}</span>
        </span>
      </button>
    {/each}
  </section>

  {#if editing}
    <section class="editor card col">
      {#key app.route}<InvoiceEditor uid={sel} clientUid={creating ? parts[3] ?? null : null} />{/key}
    </section>
  {:else if sel}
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
          {#if d.status === 'DRAFT'}<button class="btn primary" onclick={() => go(`/faktury/${d!.uid}/upravit`)}><Icon name="edit" />Upravit a vystavit</button>{/if}
          {#if d.status === 'ISSUED' && !isCredit && d.paidDate == null}<button class="btn primary" onclick={openPay}><Icon name="check" />Uhrazeno</button>{/if}
          {#if d.state === 'OVERDUE'}<button class="btn" onclick={openRemind}><Icon name="alarm" />Upomínka</button>{/if}
          <button class="btn" class:primary={d.status !== 'DRAFT' && (isCredit || d.paidDate != null)} onclick={print}><Icon name="download" />PDF / tisk</button>
          {#if d.qrImage}<button class="btn" onclick={() => (showQr = !showQr)}><Icon name="payments" />{showQr ? 'Skrýt QR' : 'QR platba'}</button>{/if}
        </div>
        <div class="actions">
          {#if d.status === 'ISSUED' && !d.locked}<button class="btn text" onclick={() => go(`/faktury/${d!.uid}/upravit`)}><Icon name="edit" />Upravit</button>{/if}
          {#if d.status === 'ISSUED'}
            {#if d.locked}<button class="btn text" onclick={() => (confirm = 'unlock')}><Icon name="lock" />Odemknout</button>
            {:else}<button class="btn text" onclick={() => setFields({ locked: 1 })}><Icon name="lock" />Zamknout</button>{/if}
          {/if}
          {#if d.status === 'ISSUED' && d.paidDate == null && !d.locked}<button class="btn text danger-t" onclick={() => (confirm = 'cancel')}><Icon name="close" />Stornovat</button>{/if}
          {#if d.paidDate != null && !isCredit}<button class="btn text" onclick={() => (confirm = 'unpay')}><Icon name="undo" />Zrušit úhradu</button>{/if}
          {#if d.status === 'ISSUED' && d.state !== 'OVERDUE' && d.paidDate == null && !isCredit}<button class="btn text" onclick={openRemind}><Icon name="alarm" />Upomínka</button>{/if}
          <button class="btn text" onclick={() => newDraft(fin.model.invoiceDuplicate(sel!, todayEpoch()))}><Icon name="copy" />Kopie</button>
          {#if d.status === 'ISSUED' && !isCredit}<button class="btn text" onclick={() => newDraft(fin.model.invoiceCreditNote(sel!, todayEpoch()))}><Icon name="undo" />Dobropis</button>{/if}
          {#if d.status === 'ISSUED'}<button class="btn text" onclick={isdoc}><Icon name="file" />ISDOC</button>{/if}
          {#if d.relatedUid}<button class="btn text" onclick={() => go('/faktury/' + d!.relatedUid)}><Icon name="open" />Původní faktura</button>{/if}
        </div>
        {#if confirm === 'unlock'}
          <div class="banner col"><span>Faktura {d.number} půjde znovu upravit. Pokud už ji odběratel má, změny mu pošli novým PDF nebo ji oprav dobropisem.</span>
            <div class="row"><button class="btn primary" onclick={() => setFields({ locked: 0 })}><Icon name="lock" />Odemknout</button>
              <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zrušit</button></div></div>
        {:else if confirm === 'cancel'}
          <div class="banner err col"><span>Faktura {d.number} zůstane v evidenci jako stornovaná (číslo se nepoužije znovu). Pokud už ji odběratel dostal a zaúčtoval, vystav raději dobropis.</span>
            <div class="row"><button class="btn danger" onclick={() => setFields({ status: 'CANCELLED' })}><Icon name="close" />Stornovat</button>
              <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zrušit</button></div></div>
        {/if}
        {#if confirm === 'pay' && pay}
          <div class="banner col">
            <b>Faktura uhrazena</b>
            <label class="field"><span>Datum úhrady</span><input class="input" type="date" bind:value={payDay} /></label>
            {#if !pay.accounts.length}<span class="small">Příjem nejde zapsat: žádný účet v měně {pay.currency}.</span>
            {:else}
              <label class="switch"><input type="checkbox" bind:checked={payRecord} /> Zapsat příjem {pay.totalText}</label>
              {#if payRecord}
                <Pick label="Na účet" options={pay.accounts.map((a) => ({ value: a.uid, label: a.name }))} value={payAccount} onchange={(v) => (payAccount = v)} />
                <Pick label="Kategorie" options={categoryOpts} value={payCategory} onchange={(v) => (payCategory = v)} />
              {/if}
            {/if}
            <div class="row"><button class="btn primary" disabled={!payDay} onclick={savePay}><Icon name="save" />Uložit</button>
              <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zrušit</button></div>
          </div>
        {:else if confirm === 'unpay'}
          <div class="banner col"><span>Faktura bude znovu čekat na úhradu.{pay?.txLine ? ' Navázaný příjem: ' + pay.txLine : ''}</span>
            <div class="row wrap">{#if pay?.txUid}<button class="btn danger" onclick={() => unpay(true)}><Icon name="delete" />Zrušit a smazat příjem</button>{/if}
              <button class="btn" onclick={() => unpay(false)}><Icon name="undo" />{pay?.txUid ? 'Zrušit, příjem nechat' : 'Zrušit úhradu'}</button>
              <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zpět</button></div></div>
        {:else if confirm === 'remind'}
          <div class="banner col">
            <b>Upomínka</b>
            <label class="field"><span>Komu</span><input class="input" type="email" bind:value={rTo} /></label>
            <label class="field"><span>Předmět</span><input class="input" bind:value={rSubject} /></label>
            <label class="field"><span>Text</span><textarea class="input" rows="10" bind:value={rBody}></textarea></label>
            <span class="small muted">Výchozí text upravíš v Nastavení fakturace → Upomínky. Odesláním se otevře poštovní program a u faktury se poznamená datum upomínky.</span>
            <div class="row wrap"><button class="btn primary" onclick={sendRemind}><Icon name="upload" />Otevřít v e-mailu</button>
              <button class="btn" onclick={copyRemind}><Icon name="copy" />{rCopied ? 'Zkopírováno' : 'Kopírovat text'}</button>
              <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zrušit</button></div>
          </div>
        {/if}
        {#if d.status === 'ISSUED' && d.paidDate == null}
          {#each myMatches as m (m.txUid)}
            <div class="banner col"><b>Nalezená platba</b><span class="small">{m.line}</span>
              <span class="small" class:okc={m.byVs}>{m.byVs ? 'Sedí částka i variabilní symbol' : 'Sedí částka a jméno, VS v platbě není'}</span>
              <div class="row"><button class="btn primary" onclick={() => pair(m)}><Icon name="check" />Spárovat</button></div></div>
          {/each}
        {/if}
        {#if rep}
          {#if confirm === 'repeat'}
            <div class="banner col">
              <b>Opakovaná faktura</b>
              <span class="small">Další faktura vznikne jako kopie této (položky, odběratel, odstup splatnosti) s novým datem.</span>
              <div class="chips"><button class="chip" class:on={!byPlan} onclick={() => (byPlan = false)}>Interval</button>
                <button class="chip" class:on={byPlan} onclick={() => (byPlan = true)}>Plánovaný příjem</button></div>
              {#if !byPlan}
                <Pick label="Interval" options={rep.intervals.map((x) => ({ value: String(x.months), label: x.label }))} value={String(months)}
                  onchange={(v) => { months = Number(v); next = iso(fin.model.addMonths(d!.issueDate, months)) }} />
                <label class="field"><span>Další vystavení</span><input class="input" type="date" bind:value={next} /></label>
              {:else if !rep.plans.length}
                <span class="err small">Nemáš žádný plánovaný příjem. Založ ho v Plánech (třeba nájem nebo měsíční paušál).</span>
              {:else}
                <Pick label="Plánovaný příjem" options={rep.plans.map((p) => ({ value: p.uid, label: p.title }))} value={plan} onchange={(v) => (plan = v)} />
                <label class="field"><span>Vystavit dní před platbou</span><input class="input" inputmode="numeric" value={daysBefore}
                  oninput={(e) => (daysBefore = e.currentTarget.value.replace(/\D/g, '').slice(0, 3))} /></label>
                <span class="small muted">Splatnost faktury = den plánované platby. Když platbu v plánu potvrdíš, faktura se označí jako uhrazená.</span>
              {/if}
              <label class="switch"><input type="checkbox" bind:checked={limited} /> Omezit do data</label>
              {#if limited}<label class="field"><span>Naposledy</span><input class="input" type="date" bind:value={until} /></label>{/if}
              <label class="switch"><input type="checkbox" bind:checked={issueRep} /> Rovnou vystavit ({issueRep ? 'dostane číslo z řady' : 'vznikne koncept ke kontrole'})</label>
              <span class="small muted">Nové faktury vytváří aplikace v telefonu (po synchronizaci), aby je dvě zařízení nevystavila dvakrát.</span>
              <div class="row wrap"><button class="btn primary" disabled={byPlan && !plan} onclick={saveRepeat}><Icon name="save" />Uložit</button>
                {#if rep.on}<button class="btn" onclick={repeatOff}><Icon name="close" />Vypnout</button>{/if}
                <button class="btn" onclick={() => (confirm = null)}><Icon name="close" />Zrušit</button></div>
            </div>
          {:else}
            <div class="row rep"><Icon name="repeat" size={18} /><span class="grow small">{rep.text}</span>
              <button class="btn text" onclick={openRepeat}><Icon name="edit" />{rep.on ? 'Upravit' : 'Nastavit'}</button></div>
          {/if}
        {/if}
        {#if d.status !== 'DRAFT'}
          <div class="col pub">
            <b class="small sect">Odkaz na web</b>
            {#if !link}
              <span class="small muted">Odběratel uvidí fakturu v prohlížeči i s aktuálním stavem (uhrazeno, stornováno). Faktura je zašifrovaná klíčem,
                který je jen v odkazu, server ji přečíst neumí.</span>
              <div class="row"><button class="btn" disabled={linkBusy} onclick={() => linkRun(() => createPublic(fin, sel!, comma), 'Odkaz vytvořen.')}><Icon name="open" />Vytvořit odkaz</button></div>
            {:else}
              <a class="small link" href={link} target="_blank" rel="noopener">{link}</a>
              <div class="row wrap">
                <button class="btn" onclick={copyLink}><Icon name="copy" />Kopírovat</button>
                <button class="btn" onclick={() => (linkQr = !linkQr)}><Icon name="payments" />{linkQr ? 'Skrýt QR' : 'QR kód'}</button>
                <button class="btn" disabled={linkBusy} onclick={() => linkRun(() => uploadPublic(fin, sel!, comma, true), 'Na webu je aktuální verze.')}><Icon name="sync" />Aktualizovat</button>
                <button class="btn text danger-t" disabled={linkBusy} onclick={() => (confirmRevoke = true)}><Icon name="close" />Zrušit odkaz</button>
              </div>
              {#if linkQr}<div class="qr"><img src={qrDataUri(link)} alt="QR kód odkazu" width="200" height="200" /><span class="small muted">Odkaz na fakturu</span></div>{/if}
              <div class="row">
                {#if f.publicExpires == null}
                  <span class="grow small">Platí bez omezení</span>
                  <button class="btn text" disabled={linkBusy} onclick={() => linkRun(() => setPublicExpiry(fin, sel!, todayEpoch() + 30, comma), 'Platnost nastavena.')}><Icon name="event" />Omezit platnost</button>
                {:else}
                  <label class="field grow"><span>Platí do</span><input class="input" type="date" value={iso(Number(f.publicExpires))} disabled={linkBusy}
                    onchange={(e) => e.currentTarget.value && linkRun(() => setPublicExpiry(fin, sel!, ep(e.currentTarget.value), comma), 'Platnost nastavena.')} /></label>
                  <button class="btn text" disabled={linkBusy} onclick={() => linkRun(() => setPublicExpiry(fin, sel!, null, comma), 'Platnost bez omezení.')}>Bez omezení</button>
                {/if}
              </div>
              {#if confirmRevoke}
                <div class="banner err col"><span>Faktura z webu zmizí a starý odkaz přestane fungovat. Nový odkaz bude mít jinou adresu.</span>
                  <div class="row"><button class="btn danger" onclick={() => { confirmRevoke = false; linkRun(() => revokePublic(sel!), 'Odkaz zrušen.') }}><Icon name="close" />Zrušit odkaz</button>
                    <button class="btn" onclick={() => (confirmRevoke = false)}>Zpět</button></div></div>
              {/if}
            {/if}
            {#if linkMsg}<span class="small okc">{linkMsg}</span>{/if}
          </div>
        {/if}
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
  .actions { display: flex; flex-wrap: wrap; gap: 2px; margin: -6px 0 0 -10px; }
  .danger-t { color: var(--error); }
  .okc { color: var(--primary); }
  .rep { gap: 8px; color: var(--muted); }
  .pub { gap: 6px; }
  .sect { color: var(--primary); }
  .link { word-break: break-all; }
</style>
