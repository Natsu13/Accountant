<script lang="ts">
  // Nastavení fakturace (InvoiceSettingsScreen): záložky Dodavatel, Doklady, Vzhled, Platby, Upomínky; jedno uložení.
  import { untrack } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { b, del, fieldsOf, put } from '../lib/records'
  import { IT } from '../lib/shared'
  import { aresByIco, dueLabel, qrDataUri, todayEpoch } from '../lib/invoices'
  import { fromEpochDay } from '../lib/dates'

  type Tab = 'SUPPLIER' | 'DOCS' | 'LOOK' | 'PAYMENT' | 'REMINDER'
  const TABS: [Tab, string, 'people' | 'file' | 'palette' | 'bank' | 'alarm'][] = [
    ['SUPPLIER', 'Dodavatel', 'people'], ['DOCS', 'Doklady', 'file'], ['LOOK', 'Vzhled', 'palette'], ['PAYMENT', 'Platby', 'bank'], ['REMINDER', 'Upomínky', 'alarm']]
  const KINDS = [['INVOICE', 'Faktura'], ['PROFORMA', 'Zálohová faktura'], ['CREDIT_NOTE', 'Dobropis']] as const
  const CURRENCIES = ['CZK', 'EUR', 'USD', 'GBP', 'PLN', 'CHF']
  const s = (v: unknown) => (v == null ? '' : String(v))
  const n = (v: unknown) => Number(v ?? 0)

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let tab = $state<Tab>(TABS.find(([t]) => t === app.route.split('/')[2])?.[0] ?? ((sessionStorage.getItem('invset.tab') as Tab) || 'SUPPLIER'))
  $effect(() => sessionStorage.setItem('invset.tab', tab))

  // ---------- dodavatel (rozepsané údaje, ukládá jedno tlačítko) ----------
  let saved = $derived(fin && (app.vault!.all('invoice_suppliers').sort((a, b) => n(b.fields.isDefault) - n(a.fields.isDefault) || n(a.fields.sortOrder) - n(b.fields.sortOrder))[0] ?? null))
  const DEFAULTS = { name: '', ico: '', dic: '', street: '', zip: '', city: '', country: 'CZ', vatPayer: 0, registryNote: '', email: '', phone: '', web: '',
    dueDays: 14, currency: 'CZK', footer: '', defaultAccountId: null, isDefault: 1, sortOrder: 0, template: 'classic', accentColor: '#1E6FD9',
    customTemplate: '', logo: '', reminderSubject: '', reminderText: '', taxExpenses: 60, vatMonths: 1, taxTag: 'podnikání', taxData: '' }
  let f = $state<Record<string, unknown>>(untrack(() => ({ ...DEFAULTS, ...(saved?.fields ?? {}) })))
  let dueDays = $state(untrack(() => String(f.dueDays ?? 14)))
  let error = $state<string | null>(null)
  let message = $state<string | null>(null)
  let dirty = $derived.by(() => {
    if (!saved) return true
    const a: Record<string, unknown> = { ...DEFAULTS, ...saved.fields }, x: Record<string, unknown> = { ...f, dueDays: Number(dueDays) || f.dueDays }
    return [...new Set([...Object.keys(a), ...Object.keys(x)])].some((k) => s(a[k]) !== s(x[k]))
  })

  function save() {
    error = !s(f.name).trim() ? 'Vyplň jméno nebo název firmy'
      : s(f.ico) && !IT.icoValid(s(f.ico)) ? 'IČ nemá platný kontrolní součet'
      : n(f.vatPayer) && !s(f.dic).trim() ? 'Plátce DPH musí mít DIČ'
      : !/^\d+$/.test(dueDays) ? 'Zadej výchozí splatnost ve dnech' : null
    if (error) { tab = error.includes('splatnost') ? 'DOCS' : 'SUPPLIER'; return }
    const v = { ...f, name: s(f.name).trim(), ico: s(f.ico) ? s(f.ico).padStart(8, '0') : '', dueDays: Number(dueDays) }
    const uid = put('invoice_suppliers', saved?.uid, { ...fieldsOf('invoice_suppliers', saved?.uid), ...v })
    f = v
    if (!saved) {
      // nový dodavatel dostane tři výchozí řady (jako v aplikaci)
      ;[['Faktury', 'INVOICE', '{RRRR}{NNNN}'], ['Zálohové faktury', 'PROFORMA', 'Z{RRRR}{NNN}'], ['Dobropisy', 'CREDIT_NOTE', 'D{RRRR}{NNN}']]
        .forEach(([name, kind, format], i) => put('invoice_series', null, { supplierId: uid, name, kind, format, isDefault: 1, sortOrder: i }))
    }
    message = 'Uloženo'
    setTimeout(() => (message = null), 2500)
  }
  async function loadAres() {
    if (!IT.icoValid(s(f.ico))) { error = 'IČ nemá platný kontrolní součet'; return }
    error = null
    try {
      const r = await aresByIco(s(f.ico))
      if (!r) error = `IČ ${s(f.ico)} v registru ARES není`
      else f = { ...f, name: r.name, ico: r.ico, dic: s(f.dic) || r.dic, street: r.street, zip: r.zip, city: r.city, country: r.country }
    } catch (e) { error = e instanceof Error ? e.message : String(e) }
  }
  const field = (k: string) => (e: Event) => (f = { ...f, [k]: (e.currentTarget as HTMLInputElement).value })

  // ---------- řady ----------
  let series = $derived((JSON.parse(fin.model.invoiceSeriesInfo(todayEpoch())) as { uid: string; supplierUid: string; name: string; kind: string; kindLabel: string; format: string; isDefault: boolean; next: string }[])
    .filter((x) => x.supplierUid === saved?.uid))
  let sEdit = $state<{ uid: string | null; name: string; kind: string; format: string; isDefault: boolean } | null>(null)
  let sError = $state<string | null>(null)
  let sExample = $derived.by(() => { if (!sEdit) return ''; const d = fromEpochDay(todayEpoch()); return IT.numberExample(sEdit.format, d.y, d.m) })
  let sUsed = $derived(!!fin && !!sEdit?.uid && app.vault!.all('invoices').some((r) => r.fields.seriesId === sEdit!.uid))
  function saveSeries() {
    const e = sEdit!
    sError = !e.name.trim() ? 'Vyplň název' : !/\{N+\}/.test(e.format) ? 'Formát musí obsahovat pořadí, např. {NNNN}' : null
    if (sError) return
    const uid = put('invoice_series', e.uid, { ...fieldsOf('invoice_series', e.uid), supplierId: saved!.uid, name: e.name.trim(), kind: e.kind, format: e.format,
      isDefault: b(e.isDefault), sortOrder: e.uid ? n(fieldsOf('invoice_series', e.uid).sortOrder) : series.length })
    if (e.isDefault) for (const o of series) if (o.uid !== uid && o.kind === e.kind && o.isDefault) put('invoice_series', o.uid, { ...fieldsOf('invoice_series', o.uid), isDefault: 0 })
    sEdit = null
  }

  // ---------- vzhled ----------
  const templates = JSON.parse(IT.templates()) as { id: string; name: string }[]
  const colors = IT.colors()
  let tplOpts = $derived([...templates.map((t) => ({ value: t.id, label: t.name })), ...(s(f.customTemplate) ? [{ value: 'custom', label: 'Vlastní' }] : [])])
  let hex = $state(untrack(() => s(f.accentColor)))
  let previewOn = $state(false)
  let sample = $derived(previewOn ? fin.model.invoiceSample(JSON.stringify(f), todayEpoch(), comma, qrDataUri) : '')
  let frame = $state<HTMLIFrameElement>()
  let paneW = $state(600)
  let docH = $state(1123)
  const PAGE = 840
  let scale = $derived(Math.min(1, paneW / PAGE))
  const CSS = '<style>@media screen { html { background: #e5e7eb; } body { width: 794px; min-height: 1123px; margin: 16px auto !important; background: #fff; ' +
    'padding: 53px; box-sizing: border-box; box-shadow: 0 1px 6px rgba(0,0,0,.25); } }</style>'
  let srcdoc = $derived(sample ? (/<\/head>/i.test(sample) ? sample.replace(/<\/head>/i, CSS + '</head>') : CSS + sample) : '')
  function fit() { const d = frame?.contentDocument; if (d) docH = Math.max(600, d.documentElement.scrollHeight) }

  async function pickLogo(e: Event) {
    const file = (e.currentTarget as HTMLInputElement).files?.[0]
    if (!file) return
    try {
      const img = await createImageBitmap(file)
      const k = Math.min(1, 600 / img.width, 240 / img.height)
      const c = document.createElement('canvas')
      c.width = Math.round(img.width * k); c.height = Math.round(img.height * k)
      c.getContext('2d')!.drawImage(img, 0, 0, c.width, c.height)
      f = { ...f, logo: c.toDataURL('image/png') }
    } catch { message = 'Obrázek se nepodařilo načíst.' }
  }
  function downloadTemplate() {
    const html = s(f.template) === 'custom' && s(f.customTemplate) ? s(f.customTemplate) : IT.templateHtml(s(f.template))
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([IT.templateDownload(html)], { type: 'text/html' }))
    a.download = 'sablona-faktury.html'; a.click(); URL.revokeObjectURL(a.href)
  }
  async function uploadTemplate(e: Event) {
    const file = (e.currentTarget as HTMLInputElement).files?.[0]
    if (!file) return
    const text = await file.text()
    const err = text.length > 300_000 ? 'Šablona je moc velká (nejvýš 300 kB).' : IT.templateError(text)
    if (err) { message = 'Chyba v šabloně: ' + err; return }
    f = { ...f, customTemplate: text, template: 'custom' }
    message = 'Vlastní šablona nahrána a zapnutá – nezapomeň uložit.'
  }

  // ---------- platby ----------
  let accounts = $derived(JSON.parse(fin.model.invoiceAccounts()) as { uid: string; name: string; currency: string; text: string }[])
  let defaultAcc = $derived(accounts.some((a) => a.uid === f.defaultAccountId) ? s(f.defaultAccountId) : accounts[0]?.uid ?? null)

  // ---------- daně ----------
  let taxOptions = $derived((JSON.parse(fin.model.taxExpenseOptions()) as [number, string][]).map(([value, label]) => ({ value, label })))

  // ---------- upomínky ----------
  const vars = JSON.parse(IT.reminderVariables()) as [string, string][]
  let textEl = $state<HTMLTextAreaElement>()
  let reminderText = $derived(s(f.reminderText) || IT.reminderText())
  function insertVar(k: string) {
    const t = reminderText, el = textEl
    const at = el ? el.selectionStart : t.length, end = el ? el.selectionEnd : t.length
    f = { ...f, reminderText: t.slice(0, at) + `{${k}}` + t.slice(end) }
    queueMicrotask(() => { el?.focus(); el?.setSelectionRange(at + k.length + 2, at + k.length + 2) })
  }
</script>

<div class="settings col">
  <div class="row"><button class="icon-btn" aria-label="Zpět na faktury" title="Faktury" onclick={() => go('/faktury')}><Icon name="back" /></button>
    <h1 class="grow">Nastavení fakturace</h1></div>
  {#if saved}
    <div class="tabs">{#each TABS as [t, l, ic]}<button class:on={tab === t} onclick={() => (tab = t)}><Icon name={ic} />{l}</button>{/each}</div>
  {:else}
    <p class="muted">Vyplň svoje údaje (dodavatele). Po uložení přibudou výchozí číselné řady a další záložky.</p>
  {/if}

  <section class="card col pane">
    {#if tab === 'SUPPLIER' || !saved}
      <div class="row end"><label class="field grow"><span>IČ</span><input class="input" inputmode="numeric" value={s(f.ico)}
        oninput={(e) => (f = { ...f, ico: e.currentTarget.value.replace(/\D/g, '').slice(0, 8) })} /></label>
        <button class="btn" disabled={!s(f.ico)} onclick={loadAres}><Icon name="download" />Načíst z ARES</button></div>
      <label class="field"><span>Jméno / název firmy</span><input class="input" value={s(f.name)} oninput={field('name')} /></label>
      <label class="switch"><input type="checkbox" checked={!!n(f.vatPayer)} onchange={(e) => (f = { ...f, vatPayer: b(e.currentTarget.checked) })} /> Plátce DPH</label>
      <label class="field"><span>DIČ</span><input class="input" value={s(f.dic)} oninput={(e) => (f = { ...f, dic: e.currentTarget.value.toUpperCase().replace(/\s/g, '') })} /></label>
      <label class="field"><span>Ulice a číslo</span><input class="input" value={s(f.street)} oninput={field('street')} /></label>
      <div class="grid2"><label class="field"><span>PSČ</span><input class="input" value={s(f.zip)} oninput={field('zip')} /></label>
        <label class="field"><span>Město</span><input class="input" value={s(f.city)} oninput={field('city')} /></label></div>
      <label class="field"><span>Zápis v rejstříku</span><input class="input" value={s(f.registryNote)} oninput={field('registryNote')}
        placeholder="Fyzická osoba zapsaná v živnostenském rejstříku." /></label>
      <div class="grid3"><label class="field"><span>E-mail</span><input class="input" type="email" value={s(f.email)} oninput={field('email')} /></label>
        <label class="field"><span>Telefon</span><input class="input" type="tel" value={s(f.phone)} oninput={field('phone')} /></label>
        <label class="field"><span>Web</span><input class="input" value={s(f.web)} oninput={field('web')} /></label></div>
      <h3>Daně</h3>
      <Pick label="Výdaje u daně z příjmů" options={taxOptions} value={n(f.taxExpenses)} onchange={(v) => (f = { ...f, taxExpenses: v })} />
      {#if n(f.vatPayer)}<Pick label="Zdaňovací období DPH" options={[{ value: 1, label: 'Měsíc' }, { value: 3, label: 'Čtvrtletí' }]} value={n(f.vatMonths)} onchange={(v) => (f = { ...f, vatMonths: v })} />{/if}
      <label class="field"><span>Štítek pro podnikání</span><input class="input" value={s(f.taxTag)} oninput={(e) => (f = { ...f, taxTag: e.currentTarget.value.replace(/,|^#/g, '') })} />
        <span class="hint">Výdaje a příjmy bez faktury s tímhle štítkem se započítají do podkladu pro daně (menu Daně).</span></label>
    {:else if tab === 'DOCS'}
      <h3>Výchozí hodnoty</h3>
      <div class="grid2">
        <label class="field"><span>Výchozí splatnost · {dueLabel(Number(dueDays) || 0)}</span><input class="input" inputmode="numeric" value={dueDays}
          oninput={(e) => (dueDays = e.currentTarget.value.replace(/\D/g, '').slice(0, 3))} /></label>
        <Pick label="Měna" options={CURRENCIES.map((c) => ({ value: c, label: c }))} value={s(f.currency)} onchange={(v) => (f = { ...f, currency: v })} />
      </div>
      <div class="chips">{#each [1, 2, 7, 14] as p}<button class="chip" class:on={dueDays === String(p)} onclick={() => (dueDays = String(p))}>{dueLabel(p)}</button>{/each}</div>
      <label class="field"><span>Text v patičce faktury</span><textarea class="input" rows="2" value={s(f.footer)} oninput={field('footer')}></textarea></label>
      <h3>Číselné řady</h3>
      {#snippet seriesForm()}{#if sEdit}
      <div class="card col sedit">
        <div class="row"><b class="grow">{sEdit.uid ? 'Upravit řadu' : 'Nová řada'}</b><button class="icon-btn" aria-label="Zavřít" onclick={() => (sEdit = null)}><Icon name="close" /></button></div>
        <label class="field"><span>Název</span><input class="input" bind:value={sEdit.name} /></label>
        <Pick label="Druh dokladu" options={KINDS.map(([v, l]) => ({ value: v as string, label: l }))} value={sEdit.kind} onchange={(v) => (sEdit = { ...sEdit!, kind: v })} />
        <label class="field"><span>Formát čísla</span><input class="input" bind:value={sEdit.format} />
          <span class="hint">Např. {sExample} · {'{RRRR}'} rok, {'{RR}'} rok dvojmístně, {'{MM}'} měsíc, {'{NNNN}'} pořadí</span></label>
        <label class="switch"><input type="checkbox" bind:checked={sEdit.isDefault} /> Výchozí pro tento druh dokladu</label>
        {#if sError}<p class="small err">{sError}</p>{/if}
        <div class="row"><button class="btn primary" onclick={saveSeries}><Icon name="save" />Uložit</button>
          {#if sEdit.uid && !sUsed}<button class="btn danger" onclick={() => { del('invoice_series', sEdit!.uid!); sEdit = null }}><Icon name="delete" />Smazat</button>{/if}</div>
      </div>
      {/if}{/snippet}
      {#each series as sr (sr.uid)}
        {#if sEdit?.uid === sr.uid}{@render seriesForm()}{:else}
          <button class="list-row" onclick={() => { sError = null; sEdit = { uid: sr.uid, name: sr.name, kind: sr.kind, format: sr.format, isDefault: sr.isDefault } }}>
            <span class="hash">#</span><span class="grow col0"><span>{sr.name}{sr.isDefault ? ' · výchozí' : ''}</span>
              <span class="small muted">{sr.kindLabel} · {sr.format} · další {sr.next}</span></span><Icon name="edit" /></button>
        {/if}
      {/each}
      {#if sEdit && !sEdit.uid}{@render seriesForm()}{:else}
        <button class="btn text" onclick={() => { sError = null; sEdit = { uid: null, name: '', kind: 'INVOICE', format: '{RRRR}{NNNN}', isDefault: false } }}><Icon name="add" />Přidat řadu</button>
      {/if}
    {:else if tab === 'LOOK'}
      <Pick label="Šablona" options={tplOpts} value={s(f.template)} onchange={(v) => (f = { ...f, template: v })} />
      <div class="field"><span>Barva</span>
        <div class="swatches">{#each colors as c}<button style:background={c} class:on={c.toLowerCase() === s(f.accentColor).toLowerCase()} aria-label={c}
          onclick={() => { f = { ...f, accentColor: c }; hex = c }}></button>{/each}</div></div>
      <label class="field narrow"><span>Vlastní barva (#RRGGBB)</span><input class="input" class:bad={!IT.isColor(hex)} value={hex}
        oninput={(e) => { hex = e.currentTarget.value.trim(); if (IT.isColor(hex)) f = { ...f, accentColor: hex.toUpperCase() } }} /></label>
      <div class="field"><span>Logo</span>
        <div class="row wrap">{#if s(f.logo)}<img class="logo" src={s(f.logo)} alt="Logo" />{/if}
          <label class="btn"><Icon name="image" />{s(f.logo) ? 'Změnit' : 'Vybrat logo'}<input type="file" accept="image/*" hidden onchange={pickLogo} /></label>
          {#if s(f.logo)}<button class="btn text" onclick={() => (f = { ...f, logo: '' })}><Icon name="delete" />Odebrat</button>{/if}</div></div>
      <div class="row wrap">
        <button class="btn" onclick={() => (previewOn = !previewOn)}><Icon name={previewOn ? 'hide' : 'show'} />{previewOn ? 'Skrýt náhled' : 'Náhled'}</button>
        <button class="btn" onclick={downloadTemplate}><Icon name="download" />Stáhnout šablonu</button>
        <label class="btn"><Icon name="upload" />Nahrát vlastní<input type="file" accept=".html,.htm,text/html,text/plain" hidden onchange={uploadTemplate} /></label>
      </div>
      {#if s(f.customTemplate)}
        <div class="row"><span class="small grow">Vlastní šablona: {Math.floor(s(f.customTemplate).length / 1024) + 1} kB</span>
          <button class="btn text" onclick={() => (f = { ...f, customTemplate: '', template: f.template === 'custom' ? templates[0].id : f.template })}><Icon name="delete" />Smazat vlastní</button></div>
      {/if}
      <p class="small muted">Šablona je HTML s proměnnými ve složených závorkách (Mustache). Stáhni ji, uprav v libovolném editoru a nahraj zpět.
        Seznam proměnných je na začátku staženého souboru. Šablona s chybou se nepoužije a faktura dostane vestavěnou.</p>
      {#if previewOn}
        <div class="page" bind:clientWidth={paneW} style:height="{docH * scale}px">
          {#key srcdoc}<iframe bind:this={frame} title="Náhled šablony" {srcdoc} sandbox="allow-same-origin" onload={fit}
            style:width="{PAGE}px" style:height="{docH}px" style:transform="scale({scale})"></iframe>{/key}
        </div>
      {/if}
    {:else if tab === 'PAYMENT'}
      <h3>Účet na fakturách</h3>
      {#each accounts as a (a.uid)}
        <label class="list-row acc"><input type="radio" name="acc" checked={a.uid === defaultAcc} onchange={() => (f = { ...f, defaultAccountId: a.uid })} />
          <span class="grow col0"><span>{a.name} ({a.currency})</span><span class="small muted">{a.text}</span></span></label>
      {/each}
      <p class="small muted">{accounts.length ? 'Vyber výchozí účet. ' : 'Zatím žádný účet nejde použít. '}Na fakturu jde účet, jehož typ má pole druhu „Číslo účtu / IBAN“
        a to je vyplněné (např. typ Bankovní účet). IBAN se dopočítá z čísla účtu. SWIFT se vezme z pole, které se jmenuje „SWIFT“ nebo „BIC“.</p>
      <div class="row wrap"><button class="btn text" onclick={() => go('/typy')}><Icon name="tune" />Typy účtů a jejich pole</button>
        <button class="btn text" onclick={() => go('/ucty')}><Icon name="bank" />Účty</button></div>
    {:else if tab === 'REMINDER'}
      <label class="field"><span>Předmět upomínky</span><input class="input" value={s(f.reminderSubject) || IT.reminderSubject()} oninput={field('reminderSubject')} /></label>
      <label class="field"><span>Text upomínky</span><textarea class="input" rows="14" bind:this={textEl} value={reminderText} oninput={field('reminderText')}></textarea></label>
      <div class="chips">{#each vars as [k, d]}<button class="chip" title={d} onclick={() => insertVar(k)}>{'{' + k + '}'}</button>{/each}</div>
      <p class="small muted">Klepnutím vložíš proměnnou na místo kurzoru. Řádek, ve kterém jsou jen prázdné proměnné (např. bez odkazu), se vynechá.</p>
      <button class="btn text" onclick={() => (f = { ...f, reminderSubject: '', reminderText: '' })}><Icon name="restore" />Obnovit výchozí text</button>
    {/if}
    {#if error}<p class="err">{error}</p>{/if}
  </section>
  {#if dirty || message}
    <div class="savebar">{#if message}<span class="ok">{message}</span>{/if}
      {#if dirty}<button class="btn primary" onclick={save}><Icon name="save" />{saved ? 'Uložit změny' : 'Uložit dodavatele'}</button>{/if}</div>
  {/if}
</div>

<style>
  .settings { max-width: 1400px; gap: 12px; padding-bottom: 72px; }
  .tabs { display: flex; gap: 4px; flex-wrap: wrap; padding: 4px; border-radius: 24px; background: var(--surface-2); align-self: flex-start; }
  .tabs button { display: inline-flex; align-items: center; gap: 6px; border: 0; background: none; color: var(--muted); padding: 8px 14px; border-radius: 20px; cursor: pointer; font: inherit; }
  .tabs button.on { background: var(--primary-c); color: var(--on-primary-c); font-weight: 600; }
  .pane { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 520px), 1fr)); gap: 10px 14px; align-items: start; }
  .pane > :global(*) { grid-column: 1 / -1; min-width: 0; }
  .pane > :global(.field), .pane > .grid2, .pane > .grid3 { grid-column: auto; }
  .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
  .grid3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
  @media (max-width: 560px) { .grid2, .grid3 { grid-template-columns: 1fr; } }
  .end { align-items: flex-end; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  h3 { margin: 4px 0 0; font-size: .95rem; color: var(--primary); }
  .hash { font-size: 1.2rem; color: var(--muted); width: 18px; text-align: center; }
  .sedit { gap: 10px; padding: 12px; }
  .narrow { max-width: 260px; }
  .logo { max-height: 48px; max-width: 160px; background: #fff; border-radius: 6px; padding: 2px; }
  .acc { cursor: pointer; }
  .page { overflow: hidden; border-radius: 8px; background: #e5e7eb; }
  .page iframe { border: 0; display: block; transform-origin: 0 0; }
  .savebar { position: sticky; bottom: 12px; display: flex; align-items: center; justify-content: flex-end; gap: 12px; padding: 10px 14px;
    border-radius: 16px; background: var(--surface); border: 1px solid var(--outline); box-shadow: 0 6px 24px #0004; }
  .ok { color: var(--primary); }
</style>
