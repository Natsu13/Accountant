<script lang="ts">
  // Úprava faktury (InvoiceEditor v aplikaci): koncept, vystavení, úprava vystavené (nezamčené) faktury.
  // Výchozí hodnoty, číslo z řady, kontrola, součty i vystavení počítá sdílený modul (WebModel).
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import Popup from '../components/Popup.svelte'
  import { app, go } from '../lib/state.svelte'
  import { del, fieldsOf, put, type Fields } from '../lib/records'
  import { matchesQuery, newUid } from '../lib/ui'
  import { priceItems, priceRows, type PriceItem } from '../lib/pricelist.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, toEpochDay } from '../lib/dates'
  import { rateHistory } from '../lib/rates'
  import { K } from '../lib/shared'
  import { todayEpoch } from '../lib/invoices'

  let { uid = null, clientUid = null }: { uid?: string | null; clientUid?: string | null } = $props()

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  const id = untrack(() => uid) ?? newUid()
  const existing = untrack(() => (uid ? fieldsOf('invoices', uid) : null))
  const issued = existing?.status === 'ISSUED'

  const KINDS = [['INVOICE', 'Faktura'], ['PROFORMA', 'Zálohová faktura'], ['CREDIT_NOTE', 'Dobropis']] as const
  const METHODS = [['TRANSFER', 'Převodem'], ['CASH', 'Hotově'], ['CARD', 'Kartou'], ['OTHER', 'Jinak']] as const
  const VAT_MODES = [['WITHOUT_VAT', 'Ceny bez DPH'], ['WITH_VAT', 'Ceny s DPH']] as const
  const VAT_RATES = [21, 12, 0]
  const DUE_PRESETS = [1, 2, 7, 14]
  const CURRENCIES = ['CZK', 'EUR', 'USD', 'GBP', 'PLN', 'CHF']
  const dueLabel = (n: number) => (n === 1 ? '1 den' : n >= 2 && n <= 4 ? `${n} dny` : `${n} dní`)
  const day = (e: number) => formatDay(fromEpochDay(e))
  const s = (v: unknown) => (v == null ? '' : String(v))
  const n = (v: unknown) => Number(v ?? 0)

  // ---------- stav formuláře ----------
  let f = $state<Fields>(untrack(() => existing ?? JSON.parse(fin.model.invoiceNew(id, todayEpoch(), clientUid) ?? '{}')))
  interface Row { name: string; qty: string; unit: string; price: string; vat: number }
  let rows = $state<Row[]>(untrack(() => {
    const cur = s(f.currency) || 'CZK'
    const src = uid ? app.vault!.all('invoice_items').filter((r) => r.fields.invoiceId === uid).sort((a, b) => n(a.fields.sortOrder) - n(b.fields.sortOrder)) : []
    const vat0 = supplier()?.vatPayer ? 21 : 0
    return src.length ? src.map((r) => ({ name: s(r.fields.name), qty: String(n(r.fields.quantity)).replace('.', comma ? ',' : '.'), unit: s(r.fields.unit),
      price: toInput(n(r.fields.unitPrice), cur, comma), vat: n(r.fields.vatRate) })) : [{ name: '', qty: '1', unit: '', price: '', vat: vat0 }]
  }))
  // položky z ceníku podle způsobu cen a měny téhle faktury
  let priceBtn = $state<HTMLButtonElement>(), pricing = $state(false), priceQuery = $state('')
  let prices = $derived(priceItems().filter((p) => !p.archived))
  function addPrice(p: PriceItem) {
    const cur = s(f.currency) || 'CZK', r = priceRows([[p.uid, 1]], s(f.supplierId) || null, s(f.vatMode), cur)
    if (r.missing) { errors = [`Chybí kurz pro ${r.missing}, „${p.name}“ nejde přidat.`]; return }
    const it = r.items[0]
    const row: Row = { name: it.name, qty: '1', unit: it.unit, price: toInput(it.unitPrice, cur, comma), vat: it.vatRate }
    const same = rows.find((x) => x.name === row.name && x.price === row.price && x.unit === row.unit && x.vat === row.vat && x.qty.trim() !== '' && Number.isInteger(Number(x.qty)))
    if (same) same.qty = String(Number(same.qty) + 1)
    else if (rows.length === 1 && !rows[0].name.trim() && !rows[0].price.trim()) rows[0] = row
    else rows.push(row)
  }
  let editNumber = $state(untrack(() => s(f.number).trim() !== ''))
  let errors = $state<string[]>([])
  let confirmDelete = $state(false)

  function supplier() {
    const r = app.vault!.get('invoice_suppliers', s(f.supplierId)) ?? app.vault!.all('invoice_suppliers')[0]
    return r ? { uid: r.uid, name: s(r.fields.name), vatPayer: Boolean(n(r.fields.vatPayer)) } : null
  }
  let sup = $derived(supplier())
  let vatOn = $derived(!!sup?.vatPayer && f.vatMode !== 'NONE')

  // ---------- volby ----------
  let seriesOpts = $derived(app.vault!.all('invoice_series').filter((r) => r.fields.supplierId === f.supplierId && r.fields.kind === f.kind)
    .sort((a, b) => n(a.fields.sortOrder) - n(b.fields.sortOrder)).map((r) => ({ value: r.uid as string | null, label: s(r.fields.name) })))
  let clientOpts = $derived(app.vault!.all('invoice_clients').filter((r) => !n(r.fields.archived) || r.uid === f.clientId)
    .sort((a, b) => s(a.fields.name).localeCompare(s(b.fields.name), 'cs'))
    .map((r) => ({ value: r.uid as string | null, label: s(r.fields.name), sub: [r.fields.ico ? 'IČ ' + r.fields.ico : '', s(r.fields.city), s(r.fields.email)].filter(Boolean).join(' · ') })))
  let accountOpts = $derived((JSON.parse(fin.model.invoiceAccounts()) as { uid: string; name: string; currency: string; text: string }[])
    .map((a) => ({ value: a.uid as string | null, label: `${a.name} (${a.currency})`, sub: a.text })))
  let labels = $derived([...new Set(app.vault!.all('invoices').map((r) => s(r.fields.label)).filter((l) => l && l !== f.label))].sort((a, b) => a.localeCompare(b, 'cs')))

  // ---------- položky a výpočty ----------
  function parsed() {
    const cur = s(f.currency) || 'CZK'
    return rows.map((r, i) => {
      const q = Number(r.qty.replace(',', '.').replace(/\s/g, ''))
      const p = r.price.trim() && app.ctx ? evaluateAmount(r.price, cur, app.ctx) : null
      if (!r.qty.trim() || !Number.isFinite(q) || !p || p.minor == null) return null
      return { name: r.name.trim(), quantity: q, unit: r.unit.trim(), unitPrice: p.minor, vatRate: vatOn ? r.vat : 0, sortOrder: i }
    })
  }
  let items = $derived(parsed())
  let ev = $derived(JSON.parse(fin.model.invoiceEval(id, JSON.stringify(f), JSON.stringify(items.filter(Boolean)), comma)) as {
    autoNumber: string | null; numberTaken: boolean; problems: string[]; base: string; vat: string; total: string
    vatRows: { rate: number; base: string; vat: string; total: string }[]; lines: string[] })
  // součet řádku podle pořadí platných položek
  let lineText = $derived.by(() => { let k = 0; return items.map((it) => (it ? ev.lines[k++] ?? '' : '')) })

  // ---------- data ----------
  const dateVal = (k: string) => isoDay(fromEpochDay(n(f[k])))
  const fromIso = (v: string) => { const [y, m, d] = v.split('-').map(Number); return y ? toEpochDay({ y, m, d }) : null }
  function setIssue(v: string) {
    const e = fromIso(v); if (e == null) return
    const shift = e - n(f.issueDate)
    f = { ...f, issueDate: e, taxDate: f.taxDate === f.issueDate ? e : f.taxDate, dueDate: n(f.dueDate) + shift }
  }
  let dueDays = $derived(n(f.dueDate) - n(f.issueDate))
  function pickClient(c: string | null) {
    f = { ...f, clientId: c, dueDate: n(f.issueDate) + fin.model.invoiceDueDays(s(f.supplierId) || null, c) }
  }
  function setKind(k: string) {
    f = { ...f, kind: k, seriesId: sup ? fin.model.invoiceDefaultSeries(sup.uid, k) ?? null : null }
  }

  // ---------- kurz ČNB k DUZP u cizí měny ----------
  let rateInput = $state(untrack(() => (f.exchangeRate != null ? String(f.exchangeRate).replace('.', comma ? ',' : '.') : '')))
  let rateInfo = $state('')
  let rateKey = untrack(() => (f.exchangeRate != null ? `${f.currency}/${f.taxDate}` : ''))
  async function loadRate(force = false) {
    const cur = s(f.currency), d = n(f.taxDate), key = `${cur}/${d}`
    if (cur === 'CZK' || (!force && key === rateKey)) return
    rateKey = key; rateInfo = 'Načítám kurz ČNB…'
    try {
      const pts = await rateHistory(app.session!.api, cur, d - 10)
      const p = pts.filter((x) => x.day <= d).pop()
      if (s(f.currency) !== cur || n(f.taxDate) !== d) return
      if (!p) { rateInfo = 'Kurz ČNB se nepodařilo načíst – zadej ho ručně.'; return }
      f = { ...f, exchangeRate: p.rate }
      rateInput = String(p.rate).replace('.', comma ? ',' : '.')
      rateInfo = `Kurz ČNB platný ${day(p.day)}`
    } catch { rateInfo = 'Kurz ČNB se nepodařilo načíst – zadej ho ručně.' }
  }
  $effect(() => { f.currency; f.taxDate; untrack(() => loadRate()) })
  function setRate(v: string) {
    rateInput = v
    const r = Number(v.replace(',', '.').replace(/\s/g, ''))
    f = { ...f, exchangeRate: v.trim() && Number.isFinite(r) && r > 0 ? r : null }
  }

  // ---------- uložení ----------
  function save(issue: boolean) {
    const bad = items.flatMap((it, i) => (it ? [] : [`Položka ${i + 1}: chybí nebo neplatná cena či množství`]))
    let fields: Fields = { ...f }
    // číslo shodné s tím z řady = bez vlastního čísla (přidělí se až při vystavení)
    if (!issued && s(fields.number).trim() && s(fields.number).trim() === ev.autoNumber) fields.number = ''
    if (s(f.currency) !== 'CZK' && f.exchangeRate == null && issue) bad.push('Zadej kurz ČNB pro přepočet do Kč')
    const valid = items.filter(Boolean)
    errors = [...bad, ...(issue ? ev.problems : [])]
    if (errors.length) return
    if (issue) {
      const r = fin.model.invoiceIssue(id, JSON.stringify(fields), JSON.stringify(valid))
      if (!r) { errors = ['Fakturu nejde vystavit – zkontroluj údaje.']; return }
      fields = JSON.parse(r)
    }
    put('invoices', id, { ...fieldsOf('invoices', id), ...fields })
    for (const r of app.vault!.all('invoice_items').filter((r) => r.fields.invoiceId === id)) del('invoice_items', r.uid)
    valid.forEach((it) => put('invoice_items', null, { ...it!, invoiceId: id }))
    go('/faktury/' + id)
  }
  function remove() {
    for (const r of app.vault!.all('invoice_items').filter((r) => r.fields.invoiceId === id)) del('invoice_items', r.uid)
    del('invoices', id)
    go('/faktury')
  }
  const close = () => go(uid ? '/faktury/' + uid : '/faktury')
</script>

<div class="row"><h2 class="grow">{!uid ? 'Nová faktura' : issued ? 'Upravit ' + s(f.number) : 'Upravit koncept'}</h2>
  {#if uid && !issued}<button class="icon-btn" title="Smazat koncept" aria-label="Smazat koncept" onclick={() => (confirmDelete = true)}><Icon name="delete" /></button>{/if}
  <button class="icon-btn" aria-label="Zavřít" onclick={close}><Icon name="close" /></button></div>
{#if confirmDelete}
  <div class="banner err col"><span>Koncept faktury se smaže i s položkami.</span>
    <div class="row"><button class="btn danger" onclick={remove}><Icon name="delete" />Smazat</button>
      <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
{/if}
{#if !sup}
  <p class="muted">Nejdřív vyplň svoje údaje (dodavatele) v nastavení fakturace v aplikaci.</p>
{:else}
<div class="grid2">
  <Pick label="Druh" options={KINDS.map(([v, l]) => ({ value: v as string, label: l }))} value={s(f.kind)} onchange={setKind} />
  <Pick label="Řada" options={seriesOpts} value={(f.seriesId as string | null) ?? null} onchange={(v) => (f = { ...f, seriesId: v })} placeholder="Vyber řadu" />
</div>

{#if editNumber}
  <label class="field"><span>Číslo faktury</span>
    <div class="row"><input class="input grow" class:bad={ev.numberTaken} value={s(f.number)} placeholder={ev.autoNumber ?? ''} maxlength="30"
      oninput={(e) => (f = { ...f, number: e.currentTarget.value })} />
      <button class="icon-btn" title="Číslo z řady" aria-label="Číslo z řady" onclick={() => { f = { ...f, number: '' }; editNumber = false }}><Icon name="restore" /></button></div>
    <span class="hint" class:err={ev.numberTaken}>{ev.numberTaken ? 'Toto číslo už v řadě je' : 'Vlastní číslo místo čísla z řady'}</span></label>
{:else}
  <div class="row numrow"><span class="hash">#</span><span class="grow col0"><b>{ev.autoNumber ?? 'Vyber číselnou řadu'}</b>
    <span class="small muted">Číslo se přidělí při vystavení</span></span>
    <button class="btn text" onclick={() => { f = { ...f, number: ev.autoNumber ?? '' }; editNumber = true }}><Icon name="edit" />Změnit</button></div>
{/if}

<div class="row end"><div class="grow"><Pick label="Odběratel" options={clientOpts} value={(f.clientId as string | null) ?? null} onchange={pickClient} placeholder="Vyber odběratele" /></div>
  <button class="btn" title="Nový odběratel" onclick={() => go('/odberatele/novy')}><Icon name="add" />Nový</button></div>

<div class="grid2">
  <label class="field"><span>Vystaveno</span><input class="input" type="date" value={dateVal('issueDate')} onchange={(e) => setIssue(e.currentTarget.value)} /></label>
  <label class="field"><span>Splatnost · {dueLabel(dueDays)}</span><input class="input" type="date" value={dateVal('dueDate')}
    onchange={(e) => { const v = fromIso(e.currentTarget.value); if (v != null) f = { ...f, dueDate: v } }} /></label>
</div>
<div class="chips">
  {#each DUE_PRESETS as p}<button class="chip" class:on={dueDays === p} onclick={() => (f = { ...f, dueDate: n(f.issueDate) + p })}>{dueLabel(p)}</button>{/each}
</div>
{#if sup.vatPayer}
  <div class="grid2">
    <label class="field"><span>DUZP</span><input class="input" type="date" value={dateVal('taxDate')}
      onchange={(e) => { const v = fromIso(e.currentTarget.value); if (v != null) f = { ...f, taxDate: v } }} /></label>
    <Pick label="DPH" options={VAT_MODES.map(([v, l]) => ({ value: v as string, label: l }))} value={s(f.vatMode)} onchange={(v) => (f = { ...f, vatMode: v })} />
  </div>
{/if}
<div class="grid2">
  <Pick label="Měna" options={CURRENCIES.map((c) => ({ value: c, label: c }))} value={s(f.currency)} onchange={(v) => (f = { ...f, currency: v })} />
  <Pick label="Úhrada" options={METHODS.map(([v, l]) => ({ value: v as string, label: l }))} value={s(f.paymentMethod)} onchange={(v) => (f = { ...f, paymentMethod: v })} />
</div>
{#if s(f.currency) !== 'CZK'}
  <label class="field"><span>Kurz ČNB k DUZP (Kč za 1 {s(f.currency)})</span>
    <div class="row"><input class="input grow num" inputmode="decimal" value={rateInput} oninput={(e) => setRate(e.currentTarget.value)} />
      <button class="icon-btn" title="Znovu načíst kurz ČNB" aria-label="Znovu načíst kurz ČNB" onclick={() => loadRate(true)}><Icon name="sync" /></button></div>
    <span class="hint">{rateInfo || 'Na faktuře se ukáže přepočet do Kč'}</span></label>
{/if}
{#if f.paymentMethod === 'TRANSFER'}
  <Pick label="Účet pro platbu" options={accountOpts} value={(f.bankAccountId as string | null) ?? null} onchange={(v) => (f = { ...f, bankAccountId: v })} placeholder="Vyber účet" />
{/if}
<div class="grid2">
  <label class="field"><span>Variabilní symbol</span><input class="input" value={s(f.variableSymbol)} placeholder="= číslo faktury"
    oninput={(e) => (f = { ...f, variableSymbol: e.currentTarget.value.replace(/\D/g, '').slice(0, 10) })} /></label>
  <label class="field"><span>Objednávka</span><input class="input" value={s(f.orderNumber)} oninput={(e) => (f = { ...f, orderNumber: e.currentTarget.value })} /></label>
</div>
<label class="field"><span>Text před položkami</span><textarea class="input" rows="2" value={s(f.introText)} oninput={(e) => (f = { ...f, introText: e.currentTarget.value })}></textarea></label>

<h3>Položky</h3>
{#each rows as r, i}
  <div class="item card">
    <div class="row"><input class="input grow" placeholder="Položka {i + 1}" bind:value={r.name} />
      {#if rows.length > 1}<button class="icon-btn" title="Odebrat položku" aria-label="Odebrat položku" onclick={() => rows.splice(i, 1)}><Icon name="delete" /></button>{/if}</div>
    <div class="row wrap">
      <label class="field q"><span>Množství</span><input class="input num" inputmode="decimal" bind:value={r.qty} /></label>
      <label class="field u"><span>Jednotka</span><input class="input" placeholder="ks, hod" bind:value={r.unit} /></label>
      <label class="field p"><span>Cena za jednotku</span><input class="input num" class:bad={!!r.price.trim() && !items[i]} inputmode="decimal" bind:value={r.price} /></label>
      {#if vatOn}<label class="field v"><span>DPH</span><select class="input" bind:value={r.vat}>{#each VAT_RATES as v}<option value={v}>{v} %</option>{/each}</select></label>{/if}
    </div>
    {#if lineText[i]}<div class="small muted right">{lineText[i]}</div>{/if}
  </div>
{/each}
<div class="row wrap"><button class="btn text" onclick={() => rows.push({ name: '', qty: '1', unit: '', price: '', vat: vatOn ? 21 : 0 })}><Icon name="add" />Přidat položku</button>
  {#if prices.length}<button class="btn text" bind:this={priceBtn} onclick={() => { priceQuery = ''; pricing = !pricing }}><Icon name="flag" />Z ceníku</button>{/if}</div>
{#if pricing && priceBtn}
  <Popup anchor={priceBtn} onclose={() => (pricing = false)} label="Vybrat z ceníku" width={340}>
    <input class="input" type="search" placeholder="Hledat v ceníku" aria-label="Hledat v ceníku" bind:value={priceQuery} />
    <div class="prices">{#each prices.filter((p) => matchesQuery(priceQuery, p.name, p.code, p.category)) as p (p.uid)}<button class="list-row" onclick={() => addPrice(p)}><span class="grow">{p.name}</span><span class="num small">{p.priceText}</span></button>{:else}<span class="muted">Nic nenalezeno.</span>{/each}</div>
  </Popup>
{/if}

<div class="tot card">
  {#if vatOn}
    <div class="row"><span class="grow">Základ</span><span class="num">{ev.base}</span></div>
    {#each ev.vatRows as v}<div class="row small muted"><span class="grow">DPH {v.rate} % ze {v.base}</span><span class="num">{v.vat}</span></div>{/each}
  {/if}
  <div class="row"><b class="grow">Celkem k úhradě</b><b class="num">{ev.total}</b></div>
</div>

<label class="field"><span>Poznámka pod položkami</span><textarea class="input" rows="2" value={s(f.note)} oninput={(e) => (f = { ...f, note: e.currentTarget.value })}></textarea></label>
<label class="field"><span>Interní štítek</span><input class="input" value={s(f.label)} maxlength="30" oninput={(e) => (f = { ...f, label: e.currentTarget.value })} />
  <span class="hint">Jen pro tebe, na fakturu se netiskne</span></label>
{#if labels.length}<div class="chips">{#each labels as l}<button class="chip" onclick={() => (f = { ...f, label: l })}><Icon name="flag" size={14} />{l}</button>{/each}</div>{/if}

{#each errors as e}<p class="err small">{e}</p>{/each}
{#if issued}
  <button class="btn primary" onclick={() => save(true)}><Icon name="save" />Uložit změny</button>
  <p class="small muted">Faktura zůstane vystavená se stejným číslem; údaje dodavatele a odběratele se obnoví podle aktuálních. Hotovou fakturu zamkni, ať ji omylem nezměníš.</p>
{:else}
  <div class="row wrap">
    <button class="btn grow" onclick={() => save(false)}><Icon name="save" />Uložit koncept</button>
    <button class="btn primary grow" onclick={() => save(true)}><Icon name="check" />Vystavit</button>
  </div>
  <p class="small muted">Vystavením se faktuře přidělí číslo a zmrazí se údaje dodavatele i odběratele. Upravit ji jde, dokud ji nezamkneš.</p>
{/if}
{/if}

<style>
  .end { align-items: flex-end; }
  .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
  @media (max-width: 480px) { .grid2 { grid-template-columns: 1fr; } }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .numrow { align-items: center; gap: 10px; }
  .hash { font-size: 1.3rem; color: var(--muted); width: 20px; text-align: center; }
  h3 { margin: 6px 0 0; font-size: .95rem; color: var(--primary); }
  .item { display: flex; flex-direction: column; gap: 6px; padding: 10px; }
  .item .q { width: 90px; } .item .u { width: 100px; } .item .p { flex: 1; min-width: 120px; } .item .v { width: 90px; }
  .right { text-align: right; }
  .prices { max-height: 300px; overflow-y: auto; } .prices .list-row { width: 100%; }
  .tot { display: flex; flex-direction: column; gap: 4px; padding: 10px 12px; }
</style>
