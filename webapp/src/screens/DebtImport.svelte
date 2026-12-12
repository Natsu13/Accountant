<script lang="ts">
  // Import dluhů osoby z CSV (DebtImportScreen) a seznam importů s vrácením (DebtImportsScreen).
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import DropZone from '../components/DropZone.svelte'
  import { app, go } from '../lib/state.svelte'
  import { K } from '../lib/shared'
  import { fieldsOf, put } from '../lib/records'
  import { formatMoney, ALL_CURRENCIES } from '../lib/money'
  import { formatDate, formatDateTime, formatDay, fromEpochDay, msOfDay } from '../lib/dates'
  import { DIRECTION_LABEL, deleteDebtItem, type Direction } from '../lib/debts'
  import { columnOptions, DATE_FORMATS, decode, DELIMITERS, delimiterLabel, detectDelimiter, ENCODINGS, looksLikeHeader, notCsv, parseTable, type Encoding } from '../lib/csvimport'

  let { personUid, tab: startTab }: { personUid: string; tab: 'new' | 'list' } = $props()

  interface Mapping { dateCol: number; amountCol: number; titleCol: number; noteCol: number; currencyCol: number; paidCol: number; skipRows: number
    dateFormat: string; signMode: string; defaultCurrency: string; extraNote: string }
  interface Row { line: number; status: 'OK' | 'ERROR' | 'DUPLICATE' | 'EMPTY'; errors: string[]; cells: string[]; date: number | null; amount: number | null
    currency: string; title: string; note: string; paid: boolean }
  const SIGN: [string, string][] = [['PLUS_DEBT', '+ dluh, − splátka'], ['MINUS_DEBT', '− dluh, + splátka'], ['ALL_DEBT', 'Vše jsou dluhy (znaménko se ignoruje)']]
  const STATUS: Record<string, string> = { OK: 'OK', ERROR: 'Chyby', DUPLICATE: 'Duplicity' }

  let fin = $derived(app.fin!)
  let dc = $derived(app.settings!.decimalComma)
  let person = $derived(fin.persons.find((p) => p.uid === personUid))
  let tab = $state<'new' | 'list'>(untrack(() => startTab))
  const direction: Direction = 'OWED_TO_ME'

  let fileName = $state(''), bytes = $state<Uint8Array | null>(null), error = $state<string | null>(null)
  let encoding = $state<Encoding>('AUTO'), delimiter = $state('')
  let text = $derived(bytes ? decode(bytes, encoding) : '')
  let delim = $derived(delimiter || (text ? detectDelimiter(text) : ';'))
  let table = $derived<string[][]>(text ? parseTable(text, delim) : [])
  let tableJson = $derived(JSON.stringify(table))
  let mapping = $state<Mapping | null>(null)
  let rows = $derived<Row[]>(mapping && table.length ? JSON.parse(fin.model.debtCsvRows(tableJson, JSON.stringify(mapping), personUid)) : [])
  let ok = $derived(rows.filter((r) => r.status === 'OK'))
  let errs = $derived(rows.filter((r) => r.status === 'ERROR'))
  let dups = $derived(rows.filter((r) => r.status === 'DUPLICATE'))
  let filter = $state<'ALL' | 'OK' | 'ERROR' | 'DUPLICATE'>('ALL'), showAll = $state(false)
  let shown = $derived(filter === 'ALL' ? rows.filter((r) => r.status !== 'EMPTY') : rows.filter((r) => r.status === filter))
  let confirm = $state(false), doneMsg = $state<string | null>(null)
  const money = (v: number, c: string) => formatMoney(v, c, dc)
  const nItems = (n: number) => `${n} ${n === 1 ? 'položku' : n >= 2 && n <= 4 ? 'položky' : 'položek'}`
  function sumBy(debt: boolean) {
    const by = new Map<string, number>()
    for (const r of ok) if ((r.amount! > 0) === debt) by.set(r.currency, (by.get(r.currency) ?? 0) + Math.abs(r.amount!))
    return [...by].map(([c, v]) => money(v, c)).join(' + ') || '0'
  }

  function guess(skipRows: number) {
    const base = mapping ?? { defaultCurrency: app.settings!.defaultCurrency, extraNote: '' }
    mapping = JSON.parse(K.debtCsvGuess(tableJson, JSON.stringify({ ...base, skipRows })))
  }
  const set = (k: keyof Mapping, v: unknown) => { mapping = { ...mapping!, [k]: v } }

  async function pickFile([f]: File[]) {
    error = null; doneMsg = null
    if (f.size > 5_000_000) { error = 'Soubor je moc velký (max. 5 MB).'; return }
    const b = new Uint8Array(await f.arrayBuffer())
    if (notCsv(b)) { error = `„${f.name}“ není textový CSV soubor. Z Excelu ho ulož jako „CSV (oddělený středníkem)“.`; return }
    fileName = f.name; bytes = b; encoding = 'AUTO'; delimiter = ''; mapping = null
    queueMicrotask(() => guess(looksLikeHeader(table) ? 1 : 0))
  }

  // FinanceRepository.importDebtItems: záznam importu, položky na něj odkážou, do historie „Přidáno … · import z …“
  function doImport() {
    confirm = false
    const m = fin.model, list = [...ok]  // po prvním zápisu by se řádky přepočítaly (už jako duplicity)
    const imp = put('debt_imports', null, { personId: personUid, direction, fileName, storedPath: null, itemCount: list.length, timestamp: Date.now(), undoneAt: null, undoneCount: 0 })
    for (const r of list) {
      const f = { personId: personUid, direction, title: r.title, amount: r.amount, currency: r.currency, timestamp: msOfDay(fromEpochDay(r.date!)) + 12 * 3600_000,
        note: r.note, paid: r.paid && r.amount! > 0 ? 1 : 0, relatedItemId: null, expression: '', receiptImage: null, dueDate: null, tags: '', importId: imp }
      const id = put('debt_items', null, f)
      put('debt_history', null, { personId: personUid, itemId: id, direction, action: 'CREATED', itemTitle: r.title,
        details: m.debtDescribe(id, JSON.stringify(f), '[]', dc) + ` · import z ${fileName}`, timestamp: Date.now() })
    }
    doneMsg = `Přidáno ${nItems(list.length)} z „${fileName}“.`
    bytes = null; mapping = null; tab = 'list'
  }

  // ---------- importy ----------
  // fin = závislost na změnách trezoru (vault.all sám reaktivní není)
  let imports = $derived(fin && app.vault!.all('debt_imports').filter((r) => r.fields.personId === personUid).sort((a, b) => Number(b.fields.timestamp) - Number(a.fields.timestamp)))
  const itemsOf = (impUid: string) => fin.debts.filter((d) => d.f.importId === impUid)
  let openImp = $state<string | null>(null), undo = $state<string | null>(null)
  function doUndo(uid: string) {
    const items = itemsOf(uid)
    for (const d of items) deleteDebtItem(d.uid)
    put('debt_imports', uid, { ...fieldsOf('debt_imports', uid), undoneAt: Date.now(), undoneCount: items.length })
    undo = null
  }
</script>

<div class="col page">
  <div class="row wrap">
    <button class="icon-btn" aria-label="Zpět" onclick={() => go('/lide/' + personUid)}><Icon name="back" /></button>
    <h1 class="grow">Import dluhů – {person?.name ?? ''}</h1>
    <div class="seg">
      <button class:on={tab === 'new'} onclick={() => (tab = 'new')}><Icon name="upload" size={16} />Nový import</button>
      <button class:on={tab === 'list'} onclick={() => (tab = 'list')}><Icon name="history" size={16} />Importy ({imports.length})</button>
    </div>
  </div>
  {#if doneMsg}<div class="banner ok">{doneMsg}</div>{/if}

  {#if tab === 'list'}
    {#if !imports.length}<p class="muted">Zatím žádný import.</p>{/if}
    {#each imports as imp (imp.uid)}
      {@const items = itemsOf(imp.uid)}
      {@const f = imp.fields}
      <div class="card col imp">
        <div class="row"><Icon name="upload" /><b class="grow ell">{f.fileName}</b>
          {#if f.undoneAt}<span class="chip">vráceno</span>{/if}</div>
        <span class="small muted">{formatDateTime(Number(f.timestamp))} · {DIRECTION_LABEL[f.direction as Direction] ?? ''} · {nItems(Number(f.itemCount))}
          {#if f.undoneAt} · vráceno {formatDateTime(Number(f.undoneAt))} (smazáno {Number(f.undoneCount ?? 0)}){:else if items.length < Number(f.itemCount)} · zbývá {items.length}{/if}</span>
        <div class="row wrap">
          {#if items.length}<button class="btn text" onclick={() => (openImp = openImp === imp.uid ? null : imp.uid)}><Icon name="expand" />{openImp === imp.uid ? 'Skrýt položky' : `Položky (${items.length})`}</button>{/if}
          {#if !f.undoneAt && items.length}<button class="btn text danger" onclick={() => (undo = imp.uid)}><Icon name="undo" />Vrátit</button>{/if}
        </div>
        {#if openImp === imp.uid}
          {#each items as d (d.uid)}
            <button class="irow plain" onclick={() => go(`/lide/${personUid}/polozka/${d.uid}`)}>
              <span class="small muted">{formatDate(Number(d.f.timestamp))}</span><span class="grow ell">{d.title}</span>
              <b class="num">{money(d.amount, d.currency)}</b></button>
          {/each}
        {/if}
        {#if undo === imp.uid}
          <div class="confirm col"><b>Vrátit import?</b>
            <span>Smaže se {nItems(items.length)} z tohoto importu (i ty, které jsi mezitím upravil). Do historie se zapíše smazání.</span>
            <div class="row"><button class="btn danger" onclick={() => doUndo(imp.uid)}><Icon name="delete" />Vrátit</button>
              <button class="btn" onclick={() => (undo = null)}><Icon name="close" />Zrušit</button></div></div>
        {/if}
      </div>
    {/each}

  {:else if !mapping}
    <div class="card col">
      <div class="section-title">Kam se importuje</div>
      <div class="seg"><button class="on">{DIRECTION_LABEL.OWED_TO_ME}</button><button disabled>{DIRECTION_LABEL.I_OWE} (zatím ne)</button></div>
      <DropZone accept=".csv,.txt,text/csv,text/plain" label="Nahrát CSV s dluhy" hint="Datum, částka, název; volitelně poznámka, měna, zaplaceno" onfiles={pickFile} />
      {#if error}<div class="banner err">{error}</div>{/if}
      <p class="small muted">Sloupce vybereš v dalším kroku a uvidíš náhled. Soubor se jen přečte v prohlížeči, nikam se neukládá.</p>
    </div>

  {:else}
    <div class="card col summary" class:bad={errs.length > 0}>
      <span class="small">{fileName} → {person?.name} ({DIRECTION_LABEL[direction]})</span>
      <b class="big">{!ok.length ? 'Není co importovat' : `Připraveno ${nItems(ok.length)}`}</b>
      {#if ok.length}
        {@const debts = ok.filter((r) => r.amount! > 0).length}
        <span>Dluhy: {debts} ({sumBy(true)}) · Splátky: {ok.length - debts} ({sumBy(false)})</span>
        <span>Období: {formatDay(fromEpochDay(Math.min(...ok.map((r) => r.date!))))} – {formatDay(fromEpochDay(Math.max(...ok.map((r) => r.date!))))}</span>
      {/if}
      {#if dups.length}<span>Už u osoby jsou (stejné datum, částka a název): {dups.length}</span>{/if}
      {#if errs.length}<b class="err">Řádky s chybou ({errs.length}) se přeskočí – oprav je v souboru nebo uprav nastavení.</b>{/if}
      <span class="small muted">Řádků v souboru: {table.length}, sloupců: {Math.max(0, ...table.map((r) => r.length))}, oddělovač: {delimiterLabel(delim)}</span>
    </div>
    <div class="cols">
      <div class="col">
        <div class="seg">
          {#each [['ALL', 'Vše', rows.filter((r) => r.status !== 'EMPTY').length], ['OK', STATUS.OK, ok.length], ['ERROR', STATUS.ERROR, errs.length], ['DUPLICATE', STATUS.DUPLICATE, dups.length]] as [k, l, n]}
            <button class:on={filter === k} onclick={() => { filter = k as typeof filter; showAll = false }}>{l} {n}</button>
          {/each}
        </div>
        <div class="card list">
          {#each shown.slice(0, showAll ? shown.length : 12) as r (r.line)}
            <div class="crow" class:dim={r.status === 'DUPLICATE'}>
              <span class="ln small muted">ř. {r.line}</span>
              {#if r.status === 'ERROR'}
                <span class="grow col0"><b class="err small">{r.errors.join('; ')}</b><span class="small muted ell">{r.cells.filter((c) => c.trim()).join(' | ')}</span></span>
              {:else}
                <span class="grow col0"><span class="ell">{r.title}{#if r.paid} <span class="chip small">zaplaceno</span>{/if}</span>
                  <span class="small muted ell">{r.date != null ? formatDay(fromEpochDay(r.date)) : ''}{r.amount! < 0 ? ' · splátka' : ''}{r.status === 'DUPLICATE' ? ' · už existuje' : ''}{r.note ? ' · ' + r.note : ''}</span></span>
                <b class="num" class:inc={r.amount! < 0}>{money(Math.abs(r.amount!), r.currency)}</b>
              {/if}
            </div>
          {:else}<p class="muted small">Žádné řádky</p>{/each}
          {#if shown.length > 12 && !showAll}<button class="btn text" onclick={() => (showAll = true)}>Zobrazit všech {shown.length} řádků</button>{/if}
        </div>
      </div>
      <div class="col">
        <div class="section-title">Sloupce</div>
        <Pick label="Datum *" value={mapping.dateCol} onchange={(v) => set('dateCol', v)} options={columnOptions(table, mapping.skipRows, false)} />
        <Pick label="Částka *" value={mapping.amountCol} onchange={(v) => set('amountCol', v)} options={columnOptions(table, mapping.skipRows, false)} />
        <Pick label="Název (za co)" value={mapping.titleCol} onchange={(v) => set('titleCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Poznámka" value={mapping.noteCol} onchange={(v) => set('noteCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Měna" value={mapping.currencyCol} onchange={(v) => set('currencyCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Zaplaceno (ano / x / 1)" value={mapping.paidCol} onchange={(v) => set('paidCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <div class="section-title">Formát</div>
        <Pick label="Znaménko částky" value={mapping.signMode} onchange={(v) => set('signMode', v)} options={SIGN.map(([value, label]) => ({ value, label }))} />
        <Pick label="Formát data" value={mapping.dateFormat} onchange={(v) => set('dateFormat', v)} options={DATE_FORMATS.map(([value, label]) => ({ value, label }))} />
        <Pick label="Měna, když u částky není" value={mapping.defaultCurrency} onchange={(v) => set('defaultCurrency', v)} options={ALL_CURRENCIES.map((c) => ({ value: c, label: c }))} />
        <Pick label="Přeskočit řádky na začátku (záhlaví)" value={mapping.skipRows} onchange={(v) => guess(v)}
          options={Array.from({ length: 11 }, (_, n) => ({ value: n, label: n === 0 ? 'Žádné' : n === 1 ? '1 řádek (záhlaví)' : `${n} řádky` }))} />
        <div class="row">
          <div class="grow"><Pick label="Oddělovač" value={delimiter} onchange={(v) => (delimiter = v)} options={DELIMITERS.map(([value, label]) => ({ value, label }))} /></div>
          <div class="grow"><Pick label="Kódování" value={encoding} onchange={(v) => (encoding = v)} options={ENCODINGS.map(([value, label]) => ({ value, label }))} /></div>
        </div>
        <label class="field"><span>Připsat do poznámky (nepovinné)</span><input class="input" value={mapping.extraNote} oninput={(e) => set('extraNote', e.currentTarget.value)} /></label>
        <div class="row">
          <button class="btn" onclick={() => { mapping = null; bytes = null }}><Icon name="close" />Jiný soubor</button>
          <button class="btn primary grow" disabled={!ok.length} onclick={() => (confirm = true)}><Icon name="upload" />Importovat {nItems(ok.length)}</button>
        </div>
        {#if confirm}
          <div class="confirm col"><b>Importovat {nItems(ok.length)}?</b>
            <span>K osobě {person?.name} ({DIRECTION_LABEL[direction]}) se přidá {nItems(ok.length)}{errs.length ? `, ${errs.length} řádků s chybou se přeskočí` : ''}.
              Každou jde pak upravit nebo smazat; v historii budou označené jako import.</span>
            <div class="row"><button class="btn primary" onclick={doImport}><Icon name="check" />Importovat</button>
              <button class="btn" onclick={() => (confirm = false)}><Icon name="close" />Zrušit</button></div></div>
        {/if}
      </div>
    </div>
  {/if}
</div>

<style>
  .page { max-width: 1100px; gap: 14px; }
  .summary { gap: 4px; background: var(--primary-c); color: var(--on-primary-c); border-color: transparent; }
  .summary.bad { background: color-mix(in srgb, var(--error) 18%, var(--surface)); color: var(--text); }
  .big { font-size: 1.15rem; }
  .cols { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(280px, 1fr); gap: 16px; align-items: start; }
  .list { padding: 6px 10px; }
  .crow, .irow { display: flex; align-items: center; gap: 10px; padding: 7px 2px; border-bottom: 1px solid var(--outline); width: 100%; }
  .crow:last-child { border-bottom: 0; }
  .dim { opacity: .55; }
  .ln { width: 44px; flex: none; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .plain { background: none; border: 0; color: inherit; font: inherit; text-align: left; cursor: pointer; }
  .imp { gap: 6px; }
  .confirm { padding: 12px; border-radius: 12px; background: var(--surface-2); gap: 8px; }
  @media (max-width: 860px) { .cols { grid-template-columns: 1fr; } }
</style>
