<script lang="ts">
  // Přijaté doklady (ReceivedDocScreens): seznam, editor a import. Kontroly, párování plateb i čtení souborů dělá sdílený ReceivedDocs.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import DropZone from '../components/DropZone.svelte'
  import { app, go } from '../lib/state.svelte'
  import { del, fieldsOf, put, type Fields } from '../lib/records'
  import { formatDay, fromEpochDay, isoDay, toEpochDay } from '../lib/dates'
  import { todayEpoch } from '../lib/invoices'
  import { formatMoney } from '../lib/money'
  import { xmlFiles } from '../lib/invoiceFiles'

  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  interface Row { uid: string; supplier: string | null; partner: string; number: string; taxDate: number; paid: number | null; total: number; totalText: string }
  interface Payment { uid: string; day: number; label: string }
  interface Plan { errors: string[]; rows: { partner: string; number: string; taxDate: number; total: string; notes: string[]; skip: string | null }[] }
  const DOMESTIC = 0
  const AMOUNTS = ['base21', 'vat21', 'base12', 'vat12', 'base0'] as const

  let model = $derived(app.fin!.model)
  let comma = $derived(app.settings!.decimalComma)
  let all = $derived(JSON.parse(model.receivedList(comma)) as Row[])
  let suppliers = $derived(app.vault!.all('invoice_suppliers'))
  const yearOf = (d: number) => fromEpochDay(d).y
  let years = $derived([...new Set(all.map((r) => yearOf(r.taxDate)))].sort((a, b) => b - a))
  let chosenYear = $state<number | null>(null)
  let year = $derived(chosenYear !== null && years.includes(chosenYear) ? chosenYear : years[0])
  let list = $derived(all.filter((r) => yearOf(r.taxDate) === year))
  const sum = (l: Row[]) => formatMoney(l.reduce((s, r) => s + r.total, 0), 'CZK', comma)

  // --- import
  let files = $state.raw<string>(''), off = $state<number[]>([]), busy = $state(false), message = $state<string | null>(null)
  let plan = $derived(files ? JSON.parse(model.receivedImportPlan(files, comma)) as Plan : null)
  let chosen = $derived(plan ? plan.rows.map((_, i) => i).filter((i) => plan!.rows[i].skip === null && !off.includes(i)) : [])
  async function pick(l: File[]) {
    busy = true; message = null; off = []
    try {
      if (l.reduce((s, f) => s + f.size, 0) > 50_000_000) throw new Error('Soubor je moc velký (nejvýš 50 MB)')
      const out: [string, string][] = []
      for (const f of l) out.push(...await xmlFiles(f.name, new Uint8Array(await f.arrayBuffer())))
      files = JSON.stringify(out)
    } catch (e) { files = ''; message = e instanceof Error ? e.message : String(e) } finally { busy = false }
  }
  function saveImport() {
    const recs = JSON.parse(model.receivedImportBuild(files, chosen)) as Fields[]
    files = ''
    for (const f of recs) put('received_docs', null, f)
    message = `Uloženo dokladů: ${recs.length}.`
  }

  // --- editor
  let f = $state<Record<string, any>>({}), texts = $state<Record<string, string>>({}), percent = $state('100'), tried = $state(false), sure = $state(false)
  let loaded = ''
  $effect.pre(() => {
    if (sel === loaded) return
    loaded = sel; tried = false; sure = false
    if (!sel) return
    const old = sel === 'novy' ? {} : fieldsOf('received_docs', sel)
    f = { supplierId: suppliers[0]?.uid ?? null, kind: DOMESTIC, vatCode: '', partner: '', dic: '', ico: '', number: '', taxDate: todayEpoch(), claimDate: null, paidDate: null, transactionId: null,
      note: '', createdAt: Date.now(), ...old }
    texts = Object.fromEntries(AMOUNTS.map((k) => [k, model.receivedInput(Number(f[k] ?? 0))]))
    percent = String(f.percent ?? 100)
  })
  const kinds = $derived((JSON.parse(model.receivedKinds()) as [number, string][]).map(([value, label]) => ({ value, label })))
  let codes = $derived((JSON.parse(model.receivedCodes(Number(f.kind ?? 0))) as [string, string][]).map(([value, label]) => ({ value, label })))
  let vatCode = $derived(codes.some((c) => c.value === f.vatCode) ? f.vatCode : '')
  let payer = $derived(!!Number(suppliers.find((s) => s.uid === f.supplierId)?.fields.vatPayer ?? 0))
  let amounts = $derived(Object.fromEntries(AMOUNTS.map((k) => [k, model.receivedAmount(texts[k] ?? '') ?? null])) as Record<string, number | null>)
  let bad = $derived(AMOUNTS.some((k) => amounts[k] === null))
  let fields = $derived.by((): Fields => ({ ...f, dic: String(f.dic ?? '').replace(/\s/g, '').toUpperCase(), partner: String(f.partner ?? '').trim(), number: String(f.number ?? '').trim(),
    vatCode, claimDate: f.kind === DOMESTIC ? f.claimDate : null, percent: Number(percent) || 0, ...Object.fromEntries(AMOUNTS.map((k) => [k, amounts[k] ?? 0])) }))
  let check = $derived(sel ? JSON.parse(model.receivedCheck(JSON.stringify(fields), sel === 'novy' ? null : sel, payer, comma)) as { errors: string[]; warnings: string[]; total: string; payments: Payment[] } : null)
  let split = $derived(payer || f.kind === 1 || f.kind === 2 || !!amounts.vat21 || !!amounts.vat12)
  let linked = $derived(f.transactionId ? JSON.parse(model.receivedPayment(f.transactionId) ?? 'null') as Payment | null : null)
  let payments = $derived(check ? [...(linked ? [linked] : []), ...check.payments.filter((p) => p.uid !== linked?.uid)] : [])
  let payment = $derived(linked ? linked.uid : f.paidDate != null ? 'date' : '')

  function base(k: string, vatKey: string, rate: number, v: string) {
    const before = amounts[k], auto = before !== null && model.receivedVat(before, rate) === amounts[vatKey]
    texts[k] = v
    // dokud daň nikdo nepřepsal, počítá se ze základu
    const now = model.receivedAmount(v)
    if (auto && now != null) texts[vatKey] = model.receivedInput(model.receivedVat(now, rate))
  }
  function pay(v: string) {
    if (v === '') { f.transactionId = null; f.paidDate = null }
    else if (v === 'date') { f.transactionId = null; f.paidDate ??= f.taxDate }
    else { f.transactionId = v; f.paidDate = payments.find((p) => p.uid === v)!.day }
  }
  const iso = (d: number) => isoDay(fromEpochDay(d))
  const ep = (v: string) => { const [y, m, d] = v.split('-').map(Number); return toEpochDay({ y, m, d }) }
  function save() {
    tried = true
    if (bad || check!.errors.length) return
    put('received_docs', sel === 'novy' ? null : sel, $state.snapshot(fields) as Fields); go('/prijate')
  }
</script>

{#snippet text(label: string, k: string)}
  <label class="field"><span>{label}</span><input class="input" autocomplete="off" bind:value={f[k]} /></label>
{/snippet}
{#snippet amount(label: string, k: string, on: (v: string) => void)}
  <label class="field"><span>{label}</span><input class="input" inputmode="decimal" autocomplete="off" value={texts[k]} oninput={(e) => on(e.currentTarget.value)} /></label>
{/snippet}

<section class="col page" class:form={sel && check}>
  {#if sel && check}
    <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/prijate')}><Icon name="back" /></button><h1 class="grow">{sel === 'novy' ? 'Nový doklad' : 'Přijatý doklad'}</h1></div>
    {@render text('Dodavatel', 'partner')}
    <div class="grid2">{@render text('IČ', 'ico')}{@render text('DIČ', 'dic')}</div>
    <div class="grid2">{@render text('Číslo dokladu', 'number')}
      <label class="field"><span>Datum plnění</span><input class="input" type="date" value={iso(f.taxDate)} onchange={(e) => { if (e.currentTarget.value) f.taxDate = ep(e.currentTarget.value) }} /></label></div>
    <Pick label="Druh" options={kinds} value={Number(f.kind)} onchange={(v) => (f.kind = v)} />
    {#if codes.length && (payer || f.kind === 2)}<Pick label={f.kind === 1 ? 'Předmět plnění' : 'Co nakupuješ'} options={codes} value={vatCode} onchange={(v) => (f.vatCode = v)} />{/if}
    {#if split}
      <div class="grid2">{@render amount('Základ 21 %', 'base21', (v) => base('base21', 'vat21', 21, v))}{@render amount('Daň 21 %', 'vat21', (v) => (texts.vat21 = v))}</div>
      <div class="grid2">{@render amount('Základ 12 %', 'base12', (v) => base('base12', 'vat12', 12, v))}{@render amount('Daň 12 %', 'vat12', (v) => (texts.vat12 = v))}</div>
    {/if}
    <div class="grid2">{@render amount(split ? 'Bez daně' : 'Částka celkem', 'base0', (v) => (texts.base0 = v))}
      <label class="field"><span>Podíl pro podnikání (%)</span><input class="input" inputmode="numeric" bind:value={percent} /></label></div>
    <b>K úhradě {check.total}</b>
    <span class="muted small">Všechno v Kč, cizí měnu přepočti. Dobropis zadej s mínusem.</span>
    <Pick label="Úhrada" options={[{ value: '', label: 'Nezaplaceno' }, { value: 'date', label: 'Zaplaceno, bez pohybu v aplikaci' }, ...payments.map((p) => ({ value: p.uid, label: p.label }))]} value={payment} onchange={pay} />
    {#if payment === 'date'}<label class="field"><span>Zaplaceno dne</span><input class="input" type="date" value={iso(f.paidDate)} onchange={(e) => { if (e.currentTarget.value) f.paidDate = ep(e.currentTarget.value) }} /></label>{/if}
    {#if payer && f.kind === DOMESTIC}
      <label class="field"><span>Odpočet uplatnit k</span><input class="input" type="date" value={iso(f.claimDate ?? f.taxDate)}
        onchange={(e) => { const v = e.currentTarget.value ? ep(e.currentTarget.value) : f.taxDate; f.claimDate = v === f.taxDate ? null : v }} />
        <span class="muted small">Když doklad dostaneš až v dalším období, dej sem den, kdy ti přišel.</span></label>
    {/if}
    {#if suppliers.length > 1}<Pick label="Moje podnikání" options={suppliers.map((s) => ({ value: s.uid, label: String(s.fields.name) }))} value={f.supplierId} onchange={(v) => (f.supplierId = v)} />{/if}
    {@render text('Poznámka', 'note')}
    {#each check.warnings as w (w)}<span class="warn">{w}</span>{/each}
    {#if tried}{#if bad}<span class="err">Některá částka není číslo.</span>{/if}{#each check.errors as e (e)}<span class="err">{e}</span>{/each}{/if}
    <div class="row"><button class="btn primary" onclick={save}><Icon name="check" />Uložit</button>
      {#if sel !== 'novy'}<button class="btn danger" onclick={() => { if (!sure) { sure = true; return } del('received_docs', sel); go('/prijate') }}><Icon name="delete" />{sure ? 'Opravdu smazat' : 'Smazat'}</button>{/if}</div>
  {:else}
    <div class="row wrap"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/dane')}><Icon name="back" /></button><h1 class="grow">Přijaté doklady</h1>
      <button class="btn primary" onclick={() => go('/prijate/novy')}><Icon name="add" />Nový doklad</button></div>
    <DropZone accept=".xml,.isdoc,.isdocx,.zip" multiple label="Načíst ze souboru" hint="ISDOC, Peppol UBL nebo ZIP" compact {busy} onfiles={pick} />
    {#if message}<b>{message}</b>{/if}
    {#if plan}
      {#each plan.errors as e (e)}<span class="err">{e}</span>{/each}
      <div class="card col rows">
        {#each plan.rows as r, i (i)}
          <label class="row"><input type="checkbox" disabled={r.skip !== null} checked={r.skip === null && !off.includes(i)} onchange={() => (off = off.includes(i) ? off.filter((x) => x !== i) : [...off, i])} />
            <span class="grow c"><span>{r.partner || 'Bez dodavatele'}</span><span class="small muted">{r.number} · {formatDay(fromEpochDay(r.taxDate))}</span>
              {#if r.skip}<span class="small err">{r.skip}</span>{/if}{#each r.notes as n (n)}<span class="small">{n}</span>{/each}</span>
            <b class="num">{r.total}</b></label>
        {/each}
      </div>
      <div class="row"><button class="btn primary" disabled={!chosen.length} onclick={saveImport}><Icon name="check" />Uložit {chosen.length}</button>
        <button class="btn" onclick={() => (files = '')}><Icon name="close" />Zrušit</button></div>
    {:else if !list.length}
      <p class="muted">Sem patří faktury a účtenky, které platíš za podnikání. Počítá se z nich odpočet DPH a skutečné výdaje.</p>
    {:else}
      {#if years.length > 1}<Pick label="Rok" options={years.map((y) => ({ value: y, label: String(y) }))} value={year} onchange={(v) => (chosenYear = v)} />{/if}
      <b>Celkem {sum(list)} · nezaplaceno {sum(list.filter((r) => r.paid === null))}</b>
      <div class="card col rows">
        {#each list as r (r.uid)}
          <button class="list-row" onclick={() => go('/prijate/' + r.uid)}><span class="grow c"><span>{r.partner}</span>
            <span class="small muted">{r.number} · {formatDay(fromEpochDay(r.taxDate))} · {r.paid === null ? 'nezaplaceno' : `zaplaceno ${formatDay(fromEpochDay(r.paid))}`}</span></span><b class="num">{r.totalText}</b></button>
        {/each}
      </div>
    {/if}
  {/if}
</section>

<style>
  .page { gap: 14px; }
  .form { max-width: 1200px; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 520px), 1fr)); align-items: start; }
  .grid2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 10px; align-items: start; }
  .form > * { min-width: 0; }
  .form > .row, .form > b, .form > .muted, .form > .warn, .form > .err { grid-column: 1 / -1; }
  .rows { padding: 10px 14px; gap: 10px; }
  .c { display: flex; flex-direction: column; min-width: 0; text-align: left; }
  .err { color: var(--error); }
  .warn { color: var(--tertiary, var(--primary)); }
</style>
