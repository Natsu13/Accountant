<script lang="ts">
  // Import výpisu z banky (BankImportScreen + BankCsvSetup): CSV z libovolné banky → nastavení sloupců s náhledem →
  // spárování s pohyby a plány (sdílený BankImport.plan) → kontrola zůstatku → zápis.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import DropZone from '../components/DropZone.svelte'
  import AmountField from '../components/AmountField.svelte'
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put } from '../lib/records'
  import { slug, uniqueAlias } from '../lib/finance'
  import { formatMoney, toInput } from '../lib/money'
  import { evaluateAmount, toJs } from '../lib/calc'
  import { dayOfMs, formatDay, fromEpochDay, msOfDay, toEpochDay } from '../lib/dates'
  import { confirmOccurrence } from '../lib/plans'
  import { afterTxSaved, syncRepayment } from '../lib/repay'
  import { css } from '../lib/ui'
  import { columnOptions, DATE_FORMATS, decode, DELIMITERS, delimiterLabel, detectDelimiter, ENCODINGS, looksLikeHeader, notCsv, parseTable, type Encoding } from '../lib/csvimport'

  interface BankRow { booked: number; executed: number; type: string; code: string; name: string; counterAccount: string; details: string[]; amount: number; fee: number; foreign: string | null; isCard: boolean }
  interface CsvRow { line: number; status: 'OK' | 'ERROR' | 'EMPTY'; errors: string[]; cells: string[]; bank?: BankRow }
  interface Mapping { dateCol: number; amountCol: number; titleCol: number; counterAccountCol: number; noteCol: number; codeCol: number; typeCol: number; feeCol: number; bookedCol: number; skipRows: number; dateFormat: string; invertSign: boolean }
  interface ImportRow { bank: BankRow; status: 'NEW' | 'PLANNED' | 'MATCHED' | 'DUPLICATE'; include: boolean; kind: string; title: string; categoryUid: string | null
    otherAccountUid: string | null; externalId: string; matchedTxUid?: string; matchedTitle?: string; planUid?: string; occOriginal?: number; occDate?: number
    /** Spárovaný pohyb byl odhad podle ČNB: oprava jeho dopadu na účet */ correction?: number; matchedTs?: number; foreignAmount?: number; foreignCurrency?: string }

  const STATUS: Record<ImportRow['status'], [string, string]> = {
    NEW: ['Nespárované – přidají se jako nové', 'add'], PLANNED: ['Potvrdí plánovanou platbu', 'event'],
    MATCHED: ['Spárované s pohybem v aplikaci', 'check'], DUPLICATE: ['Už importované – přeskočí se', 'history'],
  }

  let fin = $derived(app.fin!)
  let dc = $derived(app.settings!.decimalComma)
  let accounts = $derived(fin.accounts.filter((a) => !a.archived))
  let accountUid = $state<string | null>(null)
  let acc = $derived(accountUid ? fin.accountById.get(accountUid) : undefined)
  let cur = $derived(acc?.currency ?? app.settings!.defaultCurrency)
  const money = (v: number) => formatMoney(v, cur, dc)
  const d = (e: number) => { const x = fromEpochDay(e); return `${x.d}. ${x.m}.` }

  let step = $state<'start' | 'setup' | 'review' | 'done'>('start')
  let error = $state<string | null>(null)
  // --- soubor a nastavení CSV
  let fileName = $state(''), bytes = $state<Uint8Array | null>(null)
  let encoding = $state<Encoding>('AUTO'), delimiter = $state('')
  let text = $derived(bytes ? decode(bytes, encoding) : '')
  let delim = $derived(delimiter || (text ? detectDelimiter(text) : ';'))
  let table = $derived<string[][]>(text ? parseTable(text, delim) : [])
  let mapping = $state<Mapping | null>(null)
  let tableJson = $derived(JSON.stringify(table))
  let csvRows = $derived<CsvRow[]>(mapping && table.length ? JSON.parse(fin.model.bankCsvRows(tableJson, JSON.stringify(mapping), cur)) : [])
  let ok = $derived(csvRows.filter((r) => r.status === 'OK'))
  let errs = $derived(csvRows.filter((r) => r.status === 'ERROR'))
  let filter = $state<'ALL' | 'OK' | 'ERROR'>('ALL'), showAll = $state(false)
  let shown = $derived(filter === 'ALL' ? csvRows : filter === 'OK' ? ok : errs)
  let closing = $state('')

  function guess(skipRows: number) { mapping = JSON.parse(fin.model.bankCsvGuess(tableJson, JSON.stringify({ ...(mapping ?? {}), skipRows }))) }
  async function pickFile([f]: File[]) {
    error = null
    if (!acc) { error = 'Nejdřív vyber účet.'; return }
    if (f.size > 5_000_000) { error = 'Soubor je moc velký (max. 5 MB).'; return }
    const b = new Uint8Array(await f.arrayBuffer())
    if (notCsv(b)) { error = `„${f.name}“ není textový CSV soubor. Z Excelu ho ulož jako „CSV (oddělený středníkem)“.`; return }
    fileName = f.name; bytes = b; encoding = 'AUTO'; delimiter = ''; mapping = null
    queueMicrotask(() => { guess(looksLikeHeader(table) ? 1 : 0); step = 'setup' })
  }
  $effect(() => { void table; if (step === 'setup' && mapping && table.length) guessKeep() })
  let lastTable = ''
  function guessKeep() { if (tableJson !== lastTable) { lastTable = tableJson; guess(mapping!.skipRows) } }
  const set = (k: keyof Mapping, v: number | string | boolean) => { mapping = { ...mapping!, [k]: v } }

  // --- spárování
  let rows = $state<ImportRow[]>([])
  let fixClosing = $state(true)
  let editing = $state<number | null>(null)
  let open = $state<Record<string, boolean>>({ NEW: true, PLANNED: true, MATCHED: false, DUPLICATE: false })
  function plan() {
    rows = JSON.parse(fin.model.bankPlan(tableJson, JSON.stringify(mapping), fileName, accountUid!, toJs(app.ctx!)))
    open.MATCHED = rows.some((r) => r.correction != null) // oprava odhadu mění částku pohybu → ať je vidět
    closingMinor = closing.trim() ? evaluateAmount(closing, cur, app.ctx!).minor : null
    step = 'review'
  }
  let closingMinor = $state<number | null>(null)
  let to = $derived(rows.length ? Math.max(...rows.map((r) => r.bank.booked)) : 0)
  let from = $derived(rows.length ? Math.min(...rows.map((r) => r.bank.booked)) : 0)
  let check = $derived.by(() => {
    if (closingMinor == null || !rows.length || !accountUid) return null
    const effect = rows.filter((r) => r.include && (r.status === 'NEW' || r.status === 'PLANNED') && r.bank.booked <= to).reduce((a, r) => a + r.bank.amount, 0)
      + rows.filter((r) => r.include && r.status === 'MATCHED' && r.correction && toEpochDay(dayOfMs(r.matchedTs!)) <= to).reduce((a, r) => a + r.correction!, 0)
    const appBal = fin.model.bankAppBalance(accountUid, to) + effect
    return { statement: closingMinor, app: appBal, diff: closingMinor - appBal }
  })
  let count = $derived(rows.filter((r) => r.include && r.status !== 'DUPLICATE').length)
  let groups = $derived((['NEW', 'PLANNED', 'MATCHED', 'DUPLICATE'] as const).map((s) => [s, rows.map((r, i) => [r, i] as const).filter(([r]) => r.status === s)] as const).filter(([, l]) => l.length))
  let inc = $derived(ok.reduce((a, r) => a + Math.max(0, r.bank!.amount), 0))
  let exp = $derived(ok.reduce((a, r) => a + Math.min(0, r.bank!.amount), 0))

  const catOpts = (kind: string) => [{ value: null as string | null, label: 'Bez kategorie', color: 0xff9e9e9e },
    ...fin.categoryTree(kind === 'INCOME' ? 'INCOME' : 'EXPENSE').map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: !!c.parentId }))]
  const accOpts = $derived(accounts.filter((a) => a.uid !== accountUid).map((a) => ({ value: a.uid as string | null, label: a.name, color: a.color })))

  // --- zápis (FinanceRepository.applyBankImport)
  let done = $state(0)
  function apply() {
    if (!acc) return
    const source = `výpis CSV ${fileName} ${formatDay(fromEpochDay(from))}–${formatDay(fromEpochDay(to))}`
    const taken = new Set(fin.allAliases())
    const alias = (t: string) => { const a = uniqueAlias(slug(t) || 'x', taken); taken.add(a); return a }
    const ts = (e: number) => msOfDay(fromEpochDay(e)) + 12 * 3600_000
    // oprava podle stavu PŘED zápisem (po zápisu by se nové pohyby započítaly dvakrát)
    const fix = check && fixClosing ? check.diff : 0
    let n = 0
    for (const r of rows.filter((x) => x.include)) {
      const b = r.bank, abs = Math.abs(b.amount)
      const note = [
        b.executed !== b.booked ? `provedeno ${d(b.executed)}` : '', r.foreignAmount ? '' : b.foreign ?? '', ...b.details.slice(b.isCard ? 1 : 0),
        b.fee ? `poplatek ${money(-b.fee)}` : '', source,
      ].filter((x) => x && x.trim()).join(' · ')
      if (r.status === 'DUPLICATE') continue
      const foreign = r.foreignAmount && r.foreignCurrency ? { amount: r.foreignAmount, currency: r.foreignCurrency } : null
      if (r.status === 'MATCHED' && r.matchedTxUid) {
        // stejně jako ImportRow.applyTo: kód z banky, cizí měna a u odhadu skutečná částka
        const f = fieldsOf('transactions', r.matchedTxUid)
        put('transactions', r.matchedTxUid, { ...f, externalId: r.externalId,
          ...(foreign && f.foreignAmount == null && f.kind !== 'TRANSFER' ? { foreignAmount: foreign.amount, foreignCurrency: foreign.currency } : {}),
          ...(r.correction != null ? { amount: abs, expression: toInput(abs, cur, dc), foreignEstimate: 0 } : {}) })
        if (r.correction != null) afterTxSaved(r.matchedTxUid, String(f.alias))
      }
      else if (r.status === 'PLANNED' && r.planUid != null) confirmOccurrence({ planUid: r.planUid, original: r.occOriginal! }, abs, ts(b.booked), toInput(abs, cur, dc), note, r.externalId, foreign)
      else if (r.status === 'NEW') {
        const incoming = b.amount > 0, transfer = r.kind === 'TRANSFER' && !!r.otherAccountUid
        const kind = transfer ? 'TRANSFER' : r.kind !== 'TRANSFER' ? r.kind : incoming ? 'INCOME' : 'EXPENSE'
        const txUid = put('transactions', null, {
          alias: alias(r.title), kind,
          accountId: transfer && incoming ? r.otherAccountUid : accountUid, toAccountId: !transfer ? null : incoming ? accountUid : r.otherAccountUid,
          amount: abs, toAmount: null, categoryId: transfer ? null : r.categoryUid, timestamp: ts(b.booked), title: r.title, note,
          expression: toInput(abs, cur, dc), externalId: r.externalId, plannedId: null, occurrenceDate: null, receiptImage: null, attachments: '', tags: '',
          foreignAmount: transfer ? null : foreign?.amount ?? null, foreignCurrency: transfer ? null : foreign?.currency ?? null, foreignEstimate: 0,
          // příjem od někoho, kdo minule posílal stejný příjem → splátka jeho dluhu
          personId: kind === 'INCOME' ? fin.model.guessPayer(r.title, accountUid!) ?? null : null,
        })
        if (kind === 'INCOME' && fieldsOf('transactions', txUid).personId) syncRepayment(txUid)
      } else continue
      n++
    }
    if (fix !== 0) {
      put('transactions', null, {
        alias: alias('oprava_vypis'), kind: 'ADJUSTMENT', accountId: accountUid, toAccountId: null, amount: fix, toAmount: null, categoryId: null,
        timestamp: msOfDay(fromEpochDay(to)) + (23 * 60 + 59) * 60_000, title: 'Oprava zůstatku podle výpisu', note: source,
        expression: toInput(fix, cur, dc), externalId: null, plannedId: null, occurrenceDate: null, receiptImage: null, attachments: '', tags: '',
      })
      n++
    }
    done = n; step = 'done'
  }
</script>

<div class="col page">
  <div class="row">
    <button class="icon-btn" aria-label="Zpět" onclick={() => (step === 'review' ? (step = 'setup') : step === 'setup' ? (step = 'start') : go('/ucty'))}><Icon name="back" /></button>
    <h1 class="grow">Import výpisu z banky</h1>
  </div>
  <div class="steps small">
    {#each [['start', 'Soubor'], ['setup', 'Sloupce'], ['review', 'Spárování'], ['done', 'Hotovo']] as [k, l], i}
      <span class:on={step === k}><b>{i + 1}</b>{l}</span>
    {/each}
  </div>

  {#if step === 'start'}
    <div class="card col">
      <p>Pohyby z výpisu se spárují s tím, co už máš. Před zápisem uvidíš, co je nové, co potvrdí plánovanou platbu a jestli sedí zůstatek.</p>
      <Pick label="Účet v aplikaci" value={accountUid} onchange={(v) => (accountUid = v)} placeholder="Vyber účet"
        options={accounts.map((a) => ({ value: a.uid as string | null, label: a.name, color: a.color, sub: a.currency }))} />
      <DropZone accept=".csv,.txt,text/csv,text/plain" label="Nahrát CSV výpis" hint="CSV z libovolné banky" onfiles={pickFile} />
      {#if error}<div class="banner err">{error}</div>{/if}
      <p class="small muted">Sloupce vybereš v dalším kroku a uvidíš náhled. Soubor se jen přečte v prohlížeči, nikam se neukládá.
        PDF výpis Air Bank zatím umí jen aplikace v telefonu.</p>
    </div>

  {:else if step === 'setup' && mapping}
    {@const bad = errs.length > 0}
    <div class="card col summary" class:bad>
      <span class="small">{fileName}</span>
      <b class="big">{!ok.length ? 'Není co importovat' : bad ? `Připraveno ${ok.length} pohybů, ${errs.length} řádků s chybou` : `Vše v pořádku – ${ok.length} pohybů`}</b>
      {#if ok.length}
        <span>Příjmy <b class="inc">{money(inc)}</b> · výdaje <b>{money(exp)}</b></span>
        <span>Období: {formatDay(fromEpochDay(Math.min(...ok.map((r) => r.bank!.booked))))} – {formatDay(fromEpochDay(Math.max(...ok.map((r) => r.bank!.booked))))}</span>
      {/if}
      {#if bad}<b class="err">Chyby – nenaimportují se: řádek {errs.slice(0, 12).map((r) => r.line).join(', ')}{errs.length > 12 ? '…' : ''}</b>{/if}
      <span class="small muted">Řádků: {table.length}, sloupců: {Math.max(0, ...table.map((r) => r.length))}, oddělovač: {delimiterLabel(delim)}</span>
    </div>
    <div class="cols">
      <div class="col">
        <div class="seg">
          {#each [['ALL', 'Vše', csvRows.length], ['OK', 'OK', ok.length], ['ERROR', 'Chyby', errs.length]] as [k, l, n]}
            <button class:on={filter === k} onclick={() => { filter = k as typeof filter; showAll = false }}>{l} {n}</button>
          {/each}
        </div>
        <div class="card list">
          {#each shown.slice(0, showAll ? shown.length : 12) as r (r.line)}
            <div class="crow">
              <span class="ln small muted">ř. {r.line}</span>
              {#if r.status === 'OK'}
                <span class="grow col0"><span class="ell">{r.bank!.name || r.bank!.type}</span>
                  <span class="small muted ell">{[formatDay(fromEpochDay(r.bank!.executed)), r.bank!.type, r.bank!.counterAccount, r.bank!.details[0] ?? ''].filter(Boolean).join(' · ')}</span></span>
                <b class="num" class:inc={r.bank!.amount > 0}>{money(r.bank!.amount)}</b>
              {:else if r.status === 'ERROR'}
                <span class="grow col0"><b class="err small">{r.errors.join('; ')}</b><span class="small muted ell">{r.cells.filter((c) => c.trim()).join(' | ')}</span></span>
              {:else}<span class="grow small muted">prázdný řádek</span>{/if}
            </div>
          {:else}<p class="muted small">Žádné řádky</p>{/each}
          {#if shown.length > 12 && !showAll}<button class="btn text" onclick={() => (showAll = true)}>Zobrazit všech {shown.length} řádků</button>{/if}
        </div>
      </div>
      <div class="col">
        <div class="section-title">Sloupce</div>
        <Pick label="Datum *" value={mapping.dateCol} onchange={(v) => set('dateCol', v)} options={columnOptions(table, mapping.skipRows, false)} />
        <Pick label="Částka *" value={mapping.amountCol} onchange={(v) => set('amountCol', v)} options={columnOptions(table, mapping.skipRows, false)} />
        <Pick label="Název / protistrana" value={mapping.titleCol} onchange={(v) => set('titleCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Číslo protiúčtu (pozná převody mezi tvými účty)" value={mapping.counterAccountCol} onchange={(v) => set('counterAccountCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Poznámka / zpráva" value={mapping.noteCol} onchange={(v) => set('noteCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="ID transakce (pozná už importované)" value={mapping.codeCol} onchange={(v) => set('codeCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Typ pohybu" value={mapping.typeCol} onchange={(v) => set('typeCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Poplatek" value={mapping.feeCol} onchange={(v) => set('feeCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <Pick label="Datum zaúčtování (když je jiné)" value={mapping.bookedCol} onchange={(v) => set('bookedCol', v)} options={columnOptions(table, mapping.skipRows, true)} />
        <div class="section-title">Formát</div>
        <Pick label="Znaménko částky" value={mapping.invertSign} onchange={(v) => set('invertSign', v)} options={[{ value: false, label: '− výdaj, + příjem' }, { value: true, label: '+ výdaj, − příjem' }]} />
        <Pick label="Formát data" value={mapping.dateFormat} onchange={(v) => set('dateFormat', v)} options={DATE_FORMATS.map(([value, label]) => ({ value, label }))} />
        <Pick label="Přeskočit řádky na začátku (záhlaví)" value={mapping.skipRows} onchange={(v) => guess(v)}
          options={Array.from({ length: 11 }, (_, n) => ({ value: n, label: n === 0 ? 'Žádné' : n === 1 ? '1 řádek (záhlaví)' : `${n} řádky` }))} />
        <div class="row">
          <div class="grow"><Pick label="Oddělovač" value={delimiter} onchange={(v) => (delimiter = v)} options={DELIMITERS.map(([value, label]) => ({ value, label }))} /></div>
          <div class="grow"><Pick label="Kódování" value={encoding} onchange={(v) => (encoding = v)} options={ENCODINGS.map(([value, label]) => ({ value, label }))} /></div>
        </div>
        <AmountField bind:value={closing} currency={cur} label="Konečný zůstatek podle banky (nepovinné)" allowNegative hint="Když ho vyplníš, zkontroluje se, jestli po importu sedí." />
        <button class="btn primary" disabled={!ok.length} onclick={plan}><Icon name="right" />Pokračovat ke spárování ({ok.length})</button>
      </div>
    </div>

  {:else if step === 'review'}
    <div class="card col summary">
      <b>{acc?.name} · {formatDay(fromEpochDay(from))} – {formatDay(fromEpochDay(to))} · {rows.length} pohybů</b>
      {#if check}
        <div class="row wrap" class:err={check.diff !== 0}>
          <span class="grow">Zůstatek {formatDay(fromEpochDay(to))}: podle banky <b>{money(check.statement)}</b>, v aplikaci po importu <b>{money(check.app)}</b></span>
          {#if check.diff === 0}<b class="inc"><Icon name="check" size={16} /> sedí</b>{:else}<b>rozdíl {money(check.diff)}</b>{/if}
        </div>
        {#if check.diff !== 0}
          <label class="switch"><input type="checkbox" bind:checked={fixClosing} /> Zapsat opravu zůstatku o {money(check.diff)}</label>
          <span class="small muted">Nebo rozdíl vyřeš úpravou řádků níže (odškrtnutí, spárování).</span>
        {/if}
      {/if}
    </div>
    {#each groups as [status, list]}
      <div class="card col group">
        <button class="ghead" onclick={() => (open[status] = !open[status])}>
          <Icon name={STATUS[status][1] as 'add'} size={18} /><b class="grow">{STATUS[status][0]} ({list.length})</b>
          <span class="chev" class:up={open[status]}><Icon name="expand" /></span>
        </button>
        {#if open[status]}
          {#each list as [r, i] (i)}
            {@const cat = r.categoryUid ? fin.categoryById.get(r.categoryUid) : undefined}
            {@const other = r.otherAccountUid ? fin.accountById.get(r.otherAccountUid) : undefined}
            <div class="irow" class:off={!r.include}>
              <input type="checkbox" checked={r.include} disabled={status === 'DUPLICATE'} onchange={(e) => (rows[i].include = e.currentTarget.checked)} aria-label="Importovat" />
              <button class="plain grow col0" disabled={status === 'DUPLICATE'} onclick={() => (editing = editing === i ? null : i)}>
                <span class="ell">{r.title}</span>
                <span class="small muted ell">{d(r.bank.booked)} · {r.bank.type} ·
                  {status === 'PLANNED' ? `plán ${r.occDate != null ? d(r.occDate) : ''}` : status === 'MATCHED' ? (r.correction != null ? `opraví odhad: ${r.matchedTitle}` : `už zapsáno: ${r.matchedTitle}`) : status === 'DUPLICATE' ? 'už importováno'
                    : r.kind === 'TRANSFER' ? `převod ${r.bank.amount > 0 ? 'z' : 'na'} ${other?.name ?? '?'}` : cat?.name ?? 'bez kategorie'}</span>
              </button>
              {#if cat && status === 'NEW' && r.kind !== 'TRANSFER'}<i class="dot" style:background={css(cat.color)}></i>{/if}
              <b class="num" class:inc={r.bank.amount > 0}>{money(r.bank.amount)}</b>
            </div>
            {#if editing === i}
              <div class="edit col">
                {#if status === 'MATCHED'}
                  <button class="btn" onclick={() => { rows[i].status = 'NEW'; rows[i].kind = r.bank.amount < 0 ? 'EXPENSE' : 'INCOME' }}><Icon name="add" />Nepárovat, přidat jako nový</button>
                {/if}
                <label class="field"><span>Název</span><input class="input" value={r.title} oninput={(e) => (rows[i].title = e.currentTarget.value)} /></label>
                {#if rows[i].status === 'NEW'}
                  <div class="seg">
                    {#each [[r.bank.amount < 0 ? 'EXPENSE' : 'INCOME', r.bank.amount < 0 ? 'Výdaj' : 'Příjem'], ['TRANSFER', 'Převod']] as [k, l]}
                      <button class:on={r.kind === k} onclick={() => (rows[i].kind = k)}>{l}</button>
                    {/each}
                  </div>
                  {#if r.kind === 'TRANSFER'}
                    <Pick label={r.bank.amount > 0 ? 'Z účtu' : 'Na účet'} value={r.otherAccountUid} onchange={(v) => (rows[i].otherAccountUid = v)} options={accOpts} placeholder="Vyber účet" />
                  {:else}
                    <Pick label="Kategorie" value={r.categoryUid} onchange={(v) => (rows[i].categoryUid = v)} options={catOpts(r.kind)} />
                  {/if}
                {/if}
                {#if r.bank.details.length || r.bank.counterAccount}<span class="small muted">{[r.bank.name, r.bank.counterAccount, ...r.bank.details].filter(Boolean).join(' · ')}</span>{/if}
                <button class="btn" onclick={() => (editing = null)}><Icon name="check" />Hotovo</button>
              </div>
            {/if}
          {/each}
        {/if}
      </div>
    {/each}
    <div class="row end"><button class="btn primary" disabled={!count} onclick={apply}><Icon name="check" />Importovat ({count})</button></div>

  {:else if step === 'done'}
    <div class="card col">
      <h2>Hotovo</h2>
      <p>Zapsáno nebo upraveno {done} pohybů. Soubor s výpisem se nikam neukládá.</p>
      <div class="row"><button class="btn primary" onclick={() => go('/pohyby')}><Icon name="open" />Zobrazit pohyby</button>
        <button class="btn" onclick={() => { step = 'start'; bytes = null; rows = [] }}><Icon name="upload" />Další výpis</button></div>
    </div>
  {/if}
</div>

<style>
  .page { max-width: 1100px; gap: 14px; }
  .steps { display: flex; gap: 6px; flex-wrap: wrap; }
  .steps span { display: inline-flex; align-items: center; gap: 6px; padding: 4px 12px 4px 4px; border-radius: 20px; background: var(--surface-2); color: var(--muted); }
  .steps b { display: grid; place-items: center; width: 22px; height: 22px; border-radius: 50%; background: var(--surface-3); font-size: .75rem; }
  .steps .on { background: var(--primary-c); color: var(--on-primary-c); } .steps .on b { background: var(--primary); color: var(--on-primary); }
  .summary { gap: 4px; background: var(--primary-c); color: var(--on-primary-c); border-color: transparent; }
  .summary.bad { background: color-mix(in srgb, var(--error) 18%, var(--surface)); color: var(--text); }
  .big { font-size: 1.15rem; }
  .cols { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(280px, 1fr); gap: 16px; align-items: start; }
  .list { padding: 6px 10px; }
  .crow, .irow { display: flex; align-items: center; gap: 10px; padding: 7px 2px; border-bottom: 1px solid var(--outline); }
  .crow:last-child, .irow:last-of-type { border-bottom: 0; }
  .ln { width: 44px; flex: none; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .plain { background: none; border: 0; padding: 0; color: inherit; font: inherit; text-align: left; cursor: pointer; }
  .group { padding: 6px 12px; gap: 0; }
  .ghead { display: flex; align-items: center; gap: 8px; background: none; border: 0; color: inherit; font: inherit; padding: 8px 0; cursor: pointer; width: 100%; text-align: left; }
  .chev { display: inline-flex; transition: transform .15s; } .chev.up { transform: rotate(180deg); }
  .irow.off { opacity: .5; }
  .edit { padding: 10px; margin: 0 0 8px 50px; background: var(--surface-2); border-radius: 12px; gap: 8px; }
  .end { justify-content: flex-end; }
  @media (max-width: 860px) { .cols { grid-template-columns: 1fr; } }
</style>
