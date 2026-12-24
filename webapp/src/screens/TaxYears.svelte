<script lang="ts">
  // Daňové roky (jen správce): částky, vzorce a šablony souborů pro každý rok. Uložené jsou na serveru, aplikace a web si je stáhnou (TaxYear ve sdíleném modulu).
  import { TaxTools as Tools } from 'accountant-shared'
  import DropZone from '../components/DropZone.svelte'
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import TaxPalette, { type PaletteItem } from '../components/TaxPalette.svelte'
  import { app } from '../lib/state.svelte'
  import { ApiError } from '../lib/api'
  import { formatDateTime } from '../lib/dates'
  import { compareSchema, readSchema, type SchemaDiff } from '../lib/taxSchema'

  const TaxTools = Tools.getInstance()
  interface Def { name: string; label: string; group: string; formula: string; kind: 'AMOUNT' | 'STEP' | 'VAT' }
  interface Extra { name: string; label: string; formula: string; show: string; vat: boolean }
  interface Field { name: string; label: string; type: string; hint: string; options: string; vat: boolean }
  interface Check { file: string; formula: string; text: string }
  interface OwnFile { id: string; label: string; fileName: string; template: string }
  interface Data { formulas: Record<string, string>; extras: Extra[]; fields: Field[]; checks: Check[]; templates: Record<string, string>; files: OwnFile[]; closed: string[]; note: string; deadlines: Record<string, string> }
  interface Saved { year: number; data: Partial<Data> | null; draft: Partial<Data> | null; updated: number }
  interface Preview { values: Record<string, { text: string; error: string | null }>; files: { id: string; label: string; text: string; error: string | null }[]; errors: string[] }

  const info = JSON.parse(TaxTools.info()) as { year: number; defs: Def[]; inputs: { name: string; label: string; list: string; vat: boolean }[]; functions: [string, string][]; files: [string, string][]; templates: Record<string, string> }
  const TYPES = [['TEXT', 'Text'], ['MONEY', 'Částka'], ['NUMBER', 'Číslo'], ['BOOL', 'Ano / ne'], ['CHOICE', 'Výběr']].map(([value, label]) => ({ value, label }))
  const WHERE = [['', 'Neukazovat'], ['dpf', 'Daň z příjmů'], ['cssz', 'Pojistné ČSSZ'], ['zp', 'Zdravotní pojištění'], ['dph', 'Přiznání k DPH']].map(([value, label]) => ({ value, label }))
  const SCHEMA: Record<string, string> = Object.fromEntries([['dpf', 'dpfdp7'], ['dph', 'dphdp3'], ['kh', 'dphkh1']].map(([k, f]) => [k, `https://adisspr.mfcr.cz/adis/jepo/schema/${f}_epo2.xsd`]))

  const full = (d: Partial<Data> | null | undefined): Data => {
    const o = <T,>(v: unknown, e: T) => (v && typeof v === 'object' && Array.isArray(v) === Array.isArray(e) ? structuredClone(v) as T : e)
    return { formulas: o(d?.formulas, {}), extras: o(d?.extras, []), fields: o(d?.fields, []), checks: o(d?.checks, []), templates: o(d?.templates, {}), files: o(d?.files, []), closed: o(d?.closed, []), note: d?.note ?? '', deadlines: o(d?.deadlines, {}) }
  }

  let api = $derived(app.session!.api)
  let saved = $state.raw<Saved[]>([]), loaded = $state(false)
  let year = $state(info.year)
  let d = $state<Data>(full(null))
  let clean = $state('') // uložená podoba, podle ní se pozná změna
  let tab = $state<'castky' | 'vypocet' | 'vlastni' | 'soubory'>('castky')
  let error = $state<string | null>(null), notice = $state<string | null>(null), busy = $state(false), confirmDel = $state(false)
  let changed = $derived(JSON.stringify(d) !== clean)
  let row = $derived(saved.find((s) => s.year === year))
  let years = $derived([...new Set([info.year, ...saved.map((s) => s.year), year])].sort((a, b) => b - a))
  const stateOf = (y: number) => { const s = saved.find((x) => x.year === y); return !s ? (y === info.year ? 'zabudovaný' : 'nový') : s.draft ? (s.data ? 'rozepsaná změna' : 'rozepsaný') : 'zveřejněný' }

  const errText = (e: unknown) => e instanceof ApiError ? (e.status === 404 ? 'Server daňové roky ještě neumí, nejdřív ho aktualizuj.' : e.message) : e instanceof TypeError ? 'Server není dostupný.' : e instanceof Error ? e.message : String(e)
  async function load() {
    try { saved = (await api.adminTaxYears()).years; loaded = true } catch (e) { error = errText(e) }
  }
  function open(y: number, data?: Data) {
    const s = saved.find((x) => x.year === y)
    year = y; d = data ?? full(s?.draft ?? s?.data); clean = data ? '' : JSON.stringify(d); confirmDel = false; error = null; diff = null
  }
  load().then(() => open(saved.length ? Math.max(...saved.map((s) => s.year)) : info.year))

  function pickYear(y: number) {
    if (changed && !confirm('Máš neuložené změny. Zahodit je?')) return
    notice = null; open(y)
  }
  /** Další rok vychází z posledního: vyhlášená mzda se posune a soubory počkají, až je správce projde. */
  function addYear() {
    if (changed && !confirm('Máš neuložené změny. Zahodit je?')) return
    const last = Math.max(info.year, ...saved.map((s) => s.year)), s = saved.find((x) => x.year === last)
    const next = full(s?.draft ?? s?.data)
    const wage = next.formulas.mzdaPristi ?? info.defs.find((x) => x.name === 'mzdaPristi')!.formula
    next.formulas = { ...next.formulas, mzda: wage, mzdaPristi: wage }
    next.deadlines = {}
    next.closed = [...new Set([...next.closed, 'dpf', 'cssz', ...next.files.map((f) => f.id)])]
    next.note = `Výpočet za rok ${last + 1} je zatím podle pravidel roku ${last}.`
    open(last + 1, next); tab = 'castky'
    notice = `Rok ${last + 1} je připravený podle roku ${last}. Projdi částky a doplň průměrnou mzdu pro rok ${last + 2}, až ji vláda vyhlásí.`
  }
  async function act(fn: () => Promise<unknown>, done: string) {
    busy = true; error = null; notice = null
    try { await fn(); await load(); await app.refreshTaxYears(true); notice = done } catch (e) { error = errText(e) } finally { busy = false }
  }
  const save = (publish: boolean) => act(async () => { const s = JSON.stringify(d); await api.adminTaxYearPut(year, JSON.parse(s), publish); clean = s },
    publish ? `Rok ${year} je zveřejněný. Web i aplikace si ho stáhnou samy.` : 'Uloženo jako rozepsané, uživatelé to zatím nevidí.')
  const remove = () => act(async () => { await api.adminTaxYearDelete(year) }, year === info.year ? 'Úpravy jsou smazané, platí zabudovaná pravidla.' : `Rok ${year} je smazaný.`).then(() => { if (!error) { const n = notice; open(info.year); notice = n } })

  // ---------- náhled: přepočítá se chvíli po poslední změně ----------
  let who = $state<'main' | 'side' | 'own'>('main')
  let p = $state.raw<Preview>({ values: {}, files: [], errors: [] })
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  let hasOwn = $derived(!!app.vault?.all('invoice_suppliers').length)
  $effect(() => {
    const s = JSON.stringify(d), y = year, w = who
    const t = setTimeout(() => {
      try { p = JSON.parse(w === 'own' ? app.fin!.model.taxYearPreview(null, y, s, rates, app.settings!.decimalComma) : TaxTools.preview(y, s, w === 'side')) }
      catch (e) { p = { values: {}, files: [], errors: ['Náhled se nepovedl: ' + (e instanceof Error ? e.message : String(e))] } }
    }, 250)
    return () => clearTimeout(t)
  })
  const nice = (s: string) => /^-?\d+(\.\d+)?$/.test(s) ? s.replace(/^(-?\d+)/, (n) => n.replace(/\B(?=(\d{3})+$)/g, '\u00a0')).replace('.', ',') : s === 'A' ? 'ano' : s === '' ? 'nic' : s

  // ---------- vzorce ----------
  const setFormula = (x: Def, v: string) => { if (v.trim() === x.formula || !v.trim()) delete d.formulas[x.name]; else d.formulas[x.name] = v }
  const grouped = (kinds: string[]) => { const m = new Map<string, Def[]>(); for (const x of info.defs) if (kinds.includes(x.kind)) m.set(x.group, [...(m.get(x.group) ?? []), x]); return [...m] }
  const amounts = grouped(['AMOUNT']), steps = grouped(['STEP', 'VAT'])

  let dates = $derived(JSON.parse(TaxTools.deadlines(year)) as [string, string, string][])

  // Kam se vloží údaj kliknutím: poslední pole se vzorcem nebo šablonou
  let target: HTMLInputElement | HTMLTextAreaElement | null = null
  function remember(e: FocusEvent) { const t = e.target; if ((t instanceof HTMLInputElement || t instanceof HTMLTextAreaElement) && t.dataset.formula !== undefined) target = t }
  function insert(text: string) {
    if (!target?.isConnected) { notice = 'Nejdřív klikni do vzorce nebo šablony, kam to má přijít.'; return }
    target.focus(); target.setRangeText(text, target.selectionStart ?? target.value.length, target.selectionEnd ?? target.value.length, 'end')
    target.dispatchEvent(new Event('input', { bubbles: true }))
  }
  /** Údaje pro přiznání a pojistné, nebo pro DPH; [braces] = do šablony ve složených závorkách. */
  function items(vat: boolean | null, braces: boolean): PaletteItem[] {
    const w = (s: string) => (braces ? `{${s}}` : s), val = (n: string) => (p.values[n] && !p.values[n].error ? nice(p.values[n].text) : undefined)
    const inputs = info.inputs.filter((i) => vat === null ? !i.vat : i.vat === vat)
    const head = vat ? 'Údaje pro DPH' : 'Vyplněné údaje'
    const own = [...d.fields.filter((f) => vat === null || f.vat === vat).map((f) => ({ text: w(f.name), label: f.label || f.name, group: 'Vlastní' })),
      ...d.extras.filter((x) => vat === null || x.vat === vat).map((x) => ({ text: w(x.name), label: x.label || x.name, value: val(x.name), group: 'Vlastní' }))].filter((x) => x.text !== w(''))
    return [...own, ...info.defs.filter((x) => (x.kind === 'VAT') === !!vat).map((x) => ({ text: w(x.name), label: x.label, value: val(x.name), group: x.group })),
      ...inputs.filter((i) => !i.list).map((i) => ({ text: w(i.name), label: i.label, group: head })),
      ...inputs.filter((i) => i.list).map((i) => ({ text: w(i.name), label: i.label, group: i.list === 'deti' ? 'Dítě (v pro="deti")' : `${i.label.split(':')[0]} (v pro="${i.list}")` })),
      ...info.functions.map(([f, label]) => ({ text: w(f), label, group: 'Funkce' }))]
  }

  // ---------- soubory ----------
  let file = $state('dpf')
  let own = $derived(d.files.find((f) => f.id === file))
  let fileList = $derived([...info.files.map(([value, label]) => ({ value, label })), ...d.files.filter((f) => f.id).map((f) => ({ value: f.id, label: f.label || f.id }))])
  $effect(() => { if (!fileList.some((f) => f.value === file)) file = 'dpf' })
  let template = $derived(own ? own.template : d.templates[file] ?? info.templates[file] ?? '')
  let vatFile = $derived(file === 'dph' || file === 'kh')
  function setTemplate(v: string) { diff = null; if (own) own.template = v; else if (v === info.templates[file] || !v.trim()) delete d.templates[file]; else d.templates[file] = v }
  const setClosed = (id: string, on: boolean) => { d.closed = on ? [...d.closed.filter((x) => x !== id), id] : d.closed.filter((x) => x !== id) }
  let result = $derived(p.files.find((f) => f.id === file))
  let checkFiles = $derived([...fileList, { value: 'zp', label: 'Podklad pro zdravotní pojišťovnu' }])

  let diff = $state.raw<(SchemaDiff & { name: string }) | null>(null)
  async function compare(files: File[]) {
    error = null
    try {
      const cols = TaxTools.columns(template)
      if (!cols) throw new Error('Nejdřív oprav chybu v šabloně.')
      diff = { name: files[0].name, ...compareSchema(JSON.parse(cols), readSchema(new DOMParser().parseFromString(await files[0].text(), 'text/xml'))) }
    } catch (e) { diff = null; error = errText(e) }
  }
  function download(name: string, text: string) {
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([text], { type: 'text/xml' })); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 10_000)
  }
</script>

{#snippet value(name: string)}
  {@const v = p.values[name]}
  {#if v?.error}<span class="err small">{v.error}</span>{:else if v}<span class="res num" title="Výsledek na zvolených údajích">{nice(v.text)}</span>{/if}
{/snippet}

{#snippet defs(list: [string, Def[]][])}
  {#each list as [g, l] (g)}
    <div class="card col box">
      <h3>{g}</h3>
      {#if g === 'Mzdy'}<p class="muted small">Tyhle tři částky se mění každý rok a většina ostatních se z nich dopočítá sama. Průměrnou mzdu pro pojistné vyhlašuje vláda nařízením obvykle na podzim, najdeš ji i na webu
        <a href="https://www.cssz.cz/osvc" target="_blank" rel="noreferrer">ČSSZ</a> mezi částkami pro OSVČ.</p>{/if}
      {#each l as x (x.name)}
        <div class="def" class:over={d.formulas[x.name] !== undefined}>
          <label for="f-{x.name}"><span>{x.label}</span><code>{x.name}</code></label>
          <span class="edit"><input id="f-{x.name}" class="input mono" data-formula class:bad={!!p.values[x.name]?.error} autocomplete="off" spellcheck="false" value={d.formulas[x.name] ?? x.formula} oninput={(e) => setFormula(x, e.currentTarget.value)} />
            {#if d.formulas[x.name] !== undefined}<button class="icon-btn" title="Vrátit původní: {x.formula}" aria-label="Vrátit původní" onclick={() => delete d.formulas[x.name]}><Icon name="history" size={18} /></button>{/if}</span>
          {@render value(x.name)}
        </div>
      {/each}
    </div>
  {/each}
{/snippet}

<div class="col" onfocusin={remember}>
  <p class="muted small">Pravidla pro výpočet daní a pojistného a soubory pro úřady. Nový rok nebo změnu zákona upravíš tady a aplikace i web si ji stáhnou, nová verze není potřeba.</p>
  <div class="row wrap">
    <div class="chips grow">
      {#each years as y (y)}<button class="chip" class:on={y === year} onclick={() => pickYear(y)}>{y}<span class="small">{stateOf(y)}</span></button>{/each}
    </div>
    <button class="btn" disabled={!loaded || busy} onclick={addYear}><Icon name="add" />Přidat rok</button>
  </div>
  {#if error}<p class="err">{error}</p>{/if}
  {#if notice}<p class="inc small">{notice}</p>{/if}

  <div class="card col box">
    <div class="row wrap">
      <b class="grow title">Rok {year}: {changed ? 'neuložené změny' : stateOf(year)}{#if row}<span class="muted small upd">uloženo {formatDateTime(row.updated * 1000)}</span>{/if}</b>
      <button class="btn" disabled={!loaded || busy || !changed} onclick={() => save(false)}><Icon name="save" />Uložit rozepsané</button>
      <button class="btn primary" disabled={!loaded || busy || p.errors.length > 0 || (!changed && !row?.draft)} onclick={() => save(true)}><Icon name="upload" />Zveřejnit</button>
      {#if row}<button class="btn danger" disabled={busy} onclick={() => (confirmDel = !confirmDel)}><Icon name="delete" />Smazat</button>{/if}
    </div>
    {#if confirmDel}<div class="row wrap"><span class="grow">{year === info.year ? 'Smazat úpravy a vrátit se k zabudovaným pravidlům?' : `Smazat rok ${year}? Lidem zmizí z nabídky, jejich vyplněné údaje zůstanou.`}</span>
      <button class="btn" onclick={() => (confirmDel = false)}>Zrušit</button><button class="btn danger" disabled={busy} onclick={remove}><Icon name="delete" />Smazat</button></div>{/if}
    {#if p.errors.length}<div class="col errs"><b class="err">Než půjde rok zveřejnit, oprav:</b>{#each p.errors as e (e)}<span class="err small">{e}</span>{/each}</div>{/if}
    <label class="field"><span>Poznámka u výpočtu daně</span><textarea class="input" rows="2" bind:value={d.note} placeholder="Prázdné = zabudovaný text"></textarea></label>
    <div class="row wrap"><span class="small muted">Náhled počítat na</span>
      <div class="seg who"><button title="Vymyšlená osoba s hlavní činností" class:on={who === 'main'} onclick={() => (who = 'main')}>Hlavní činnost</button><button title="Vymyšlená osoba s vedlejší činností" class:on={who === 'side'} onclick={() => (who = 'side')}>Vedlejší činnost</button>{#if hasOwn}<button class:on={who === 'own'} onclick={() => (who = 'own')}>Moje údaje</button>{/if}</div></div>
  </div>

  <div class="seg tabs2">
    <button class:on={tab === 'castky'} onclick={() => (tab = 'castky')}>Částky</button><button class:on={tab === 'vypocet'} onclick={() => (tab = 'vypocet')}>Výpočet</button>
    <button class:on={tab === 'vlastni'} onclick={() => (tab = 'vlastni')}>Vlastní údaje</button><button class:on={tab === 'soubory'} onclick={() => (tab = 'soubory')}>Soubory XML</button>
  </div>

  {#if tab === 'castky'}
    <div class="card col box">
      <h3>Termíny pro podání</h3>
      <p class="muted small">Kdy se podává za rok {year} elektronicky. Data se počítají sama i s víkendy a svátky, změň je, jen když se změní zákon.</p>
      {#each dates as [id, label, normal] (id)}
        <div class="def" class:over={!!d.deadlines[id]}>
          <label for="t-{id}"><span>{label}</span></label>
          <span class="edit"><input id="t-{id}" class="input" type="date" value={d.deadlines[id] ?? normal} onchange={(e) => { const v = e.currentTarget.value; if (!v || v === normal) { delete d.deadlines[id]; e.currentTarget.value = normal } else d.deadlines[id] = v }} />
            {#if d.deadlines[id]}<button class="icon-btn" title="Vrátit původní" aria-label="Vrátit původní termín" onclick={() => delete d.deadlines[id]}><Icon name="history" size={18} /></button>{/if}</span>
        </div>
      {/each}
    </div>
    {@render defs(amounts)}
  {:else}
    <div class="two">
      <div class="col main">
        {#if tab === 'vypocet'}
          <p class="muted small">Jednotlivé kroky výpočtu. Měň je jen při změně zákona. Údaje přetáhni ze seznamu, nebo klikni do vzorce a pak na údaj.</p>
          {@render defs(steps)}
        {:else if tab === 'vlastni'}
          <div class="card col box">
            <h3>Pole ve formuláři</h3>
            <p class="muted small">Údaj, který člověk vyplní sám, třeba pro novou kolonku ve formuláři úřadu.</p>
            {#each d.fields as f, i (i)}
              <div class="own">
                <label class="field"><span>Popis</span><input class="input" bind:value={f.label} /></label>
                <label class="field"><span>Název do vzorců</span><input class="input mono" autocomplete="off" spellcheck="false" bind:value={f.name} /></label>
                <Pick label="Druh" options={TYPES} value={f.type} onchange={(v) => (f.type = v)} />
                <label class="field"><span>Nápověda</span><input class="input" bind:value={f.hint} /></label>
                {#if f.type === 'CHOICE'}<label class="field wide"><span>Možnosti, každá na řádek jako hodnota=text</span><textarea class="input" rows="3" bind:value={f.options}></textarea></label>{/if}
                <label class="switch"><input type="checkbox" bind:checked={f.vat} />Patří k DPH</label>
                <button class="btn danger" onclick={() => d.fields.splice(i, 1)}><Icon name="delete" />Smazat</button>
              </div>
            {/each}
            <div><button class="btn" onclick={() => d.fields.push({ name: '', label: '', type: 'MONEY', hint: '', options: '', vat: false })}><Icon name="add" />Přidat pole</button></div>
          </div>
          <div class="card col box">
            <h3>Vzorce</h3>
            <p class="muted small">Vlastní výpočet, který pak použiješ v jiných vzorcích nebo v souboru.</p>
            {#each d.extras as x, i (i)}
              <div class="own">
                <label class="field"><span>Popis</span><input class="input" bind:value={x.label} /></label>
                <label class="field"><span>Název do vzorců</span><input class="input mono" autocomplete="off" spellcheck="false" bind:value={x.name} /></label>
                <label class="field wide"><span>Vzorec</span><input class="input mono" data-formula autocomplete="off" spellcheck="false" bind:value={x.formula} /></label>
                <Pick label="Ukázat ve výpočtu" options={WHERE} value={x.show} onchange={(v) => (x.show = v)} />
                <label class="switch"><input type="checkbox" bind:checked={x.vat} />Patří k DPH</label>
                {@render value(x.name)}
                <button class="btn danger" onclick={() => d.extras.splice(i, 1)}><Icon name="delete" />Smazat</button>
              </div>
            {/each}
            <div><button class="btn" onclick={() => d.extras.push({ name: '', label: '', formula: '', show: '', vat: false })}><Icon name="add" />Přidat vzorec</button></div>
          </div>
          <div class="card col box">
            <h3>Kontroly</h3>
            <p class="muted small">Když podmínka platí, ukáže se text a soubor nejde vytvořit.</p>
            {#each d.checks as c, i (i)}
              <div class="own">
                <Pick label="Soubor" options={checkFiles} value={c.file} onchange={(v) => (c.file = v)} />
                <label class="field"><span>Podmínka</span><input class="input mono" data-formula autocomplete="off" spellcheck="false" bind:value={c.formula} /></label>
                <label class="field wide"><span>Text</span><input class="input" bind:value={c.text} /></label>
                <button class="btn danger" onclick={() => d.checks.splice(i, 1)}><Icon name="delete" />Smazat</button>
              </div>
            {/each}
            <div><button class="btn" onclick={() => d.checks.push({ file: 'dpf', formula: '', text: '' })}><Icon name="add" />Přidat kontrolu</button></div>
          </div>
          <div class="card col box">
            <h3>Další soubory</h3>
            <p class="muted small">Soubor navíc v Přiznání a pojištění, třeba kdyby zdravotní pojišťovna začala brát XML. Šablonu upravíš v záložce Soubory XML.</p>
            {#each d.files as f, i (i)}
              <div class="own">
                <label class="field"><span>Popis</span><input class="input" bind:value={f.label} /></label>
                <label class="field"><span>Označení (malá písmena)</span><input class="input mono" autocomplete="off" spellcheck="false" bind:value={f.id} /></label>
                <label class="field"><span>Název souboru</span><input class="input mono" autocomplete="off" spellcheck="false" bind:value={f.fileName} /></label>
                <button class="btn danger" onclick={() => d.files.splice(i, 1)}><Icon name="delete" />Smazat</button>
              </div>
            {/each}
            <div><button class="btn" onclick={() => d.files.push({ id: 'soubor', label: 'Nový soubor', fileName: 'soubor-{rok}.xml', template: '<?xml version="1.0" encoding="UTF-8"?>\n<Soubor rok="{rok}">\n</Soubor>\n' })}><Icon name="add" />Přidat soubor</button></div>
          </div>
        {:else}
          <div class="card col box">
            <Pick label="Soubor" options={fileList} value={file} onchange={(v) => { file = v; diff = null; target = null }} />
            <label class="switch"><input type="checkbox" checked={!d.closed.includes(file)} onchange={(e) => setClosed(file, !e.currentTarget.checked)} /><span>Hotový pro rok {year}<span class="muted small hint2">Dokud je vypnutý, lidé uvidí výpočet, ale soubor nevytvoří.</span></span></label>
            <textarea class="input mono code" data-formula rows="22" wrap="off" spellcheck="false" autocomplete="off" aria-label="Šablona" value={template} oninput={(e) => setTemplate(e.currentTarget.value)}></textarea>
            {#if result?.error}<span class="err">{result.error}</span>{/if}
            <div class="row wrap">
              {#if !own && d.templates[file] !== undefined}<button class="btn" onclick={() => { delete d.templates[file]; diff = null }}><Icon name="history" />Vrátit zabudovanou</button>{/if}
              {#if result && !result.error}<button class="btn" onclick={() => download(`nahled-${file}-${year}.xml`, result!.text)}><Icon name="download" />Stáhnout náhled</button>{/if}
            </div>
            <details><summary>Jak se šablona píše</summary>
              <ul class="small">
                <li><code>{'{dan}'}</code> vloží údaj, uvnitř může být i celý vzorec. Přetáhni ho ze seznamu na místo mezi uvozovky.</li>
                <li>Když je údaj prázdný, celá kolonka se vynechá. <code>{'{!dan}'}</code> ji nechá prázdnou.</li>
                <li><code>pokud="{'{hlavni>0}'}"</code> v prvku ho ukáže, jen když podmínka platí.</li>
                <li><code>pro="deti"</code> zopakuje prvek pro každé dítě. U kontrolního hlášení jsou to seznamy a1, a2, a4, a5, b1, b2 a b3.</li>
                <li>Poznámky <code>{'<!-- -->'}</code> se do souboru nedostanou.</li>
              </ul></details>
          </div>
          <div class="card col box">
            <h3>Nový formulář úřadu</h3>
            <p class="muted small">Stáhni schéma (XSD){#if SCHEMA[file]} z <a href={SCHEMA[file]} target="_blank" rel="noreferrer">finanční správy</a>. Když úřad vydá formulář s novým číslem, změní se i číslo v adrese{:else} z webu úřadu, u ČSSZ je mezi podklady pro vývojáře{/if}
              a nahraj ho sem. Uvidíš, co v šabloně chybí a co úřad už nezná.</p>
            <DropZone accept=".xsd,.xml" compact label="Porovnat se schématem" onfiles={compare} />
            {#if diff}
              {#if !diff.unknown.length && !diff.missing.length}<span class="inc">Šablona sedí se schématem {diff.name}.</span>{/if}
              {#if diff.unknown.length}<b class="err">Úřad nezná, smaž nebo přejmenuj</b>{#each diff.unknown as u (u)}<code class="err">{u}</code>{/each}{/if}
              {#if diff.missing.length}<b class="err">Povinné a v šabloně chybí</b>{#each diff.missing as m (m.element + m.column)}<span class="small"><code>&lt;{m.element}&gt; {m.column}</code> {m.doc}</span>{/each}{/if}
              {#if diff.unused.length}<details><summary>Nepovinné, šablona je nevyplňuje ({diff.unused.length})</summary>
                {#each diff.unused as m (m.element + m.column)}<p class="small"><code>{m.column ? `<${m.element}> ${m.column}` : `<${m.element}>`}</code> {m.doc}</p>{/each}</details>{/if}
            {/if}
          </div>
          {#if result && !result.error}<details class="card box"><summary>Náhled výsledku</summary><pre>{result.text}</pre></details>{/if}
        {/if}
      </div>
      <aside class="card side">
        {#if tab === 'soubory'}{#key vatFile}<TaxPalette items={items(vatFile, true)} oninsert={insert} />{/key}
        {:else}<TaxPalette items={[...items(false, false), ...items(true, false).filter((i) => i.group !== 'Funkce' && i.group !== 'Vlastní').map((i) => ({ ...i, group: i.group.includes('DPH') ? i.group : `DPH: ${i.group}` })), ...d.extras.filter((x) => x.vat && x.name).map((x) => ({ text: x.name, label: x.label, group: 'Výpočet DPH' }))].filter((x, i, l) => l.findIndex((y) => y.text === x.text && y.group === x.group) === i)} oninsert={insert} />{/if}
      </aside>
    </div>
  {/if}
</div>

<style>
  .box { padding: 14px 16px; gap: 10px; }
  .box h3 { color: var(--primary); }
  .box p { margin: 0; }
  .chip span { opacity: .75; }
  .title { flex: 1 1 220px; }
  .upd { font-weight: 400; margin-left: 8px; display: inline-block; }
  .mono, code { font-family: ui-monospace, monospace; font-size: .84rem; }
  .def { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(70px, auto); gap: 4px 12px; align-items: center; padding: 4px 0; }
  .def + .def { border-top: 1px solid var(--outline); }
  .def label { display: flex; flex-direction: column; min-width: 0; font-size: .9rem; }
  .def code { color: var(--muted); font-size: .76rem; }
  .def.over label span { font-weight: 700; }
  .edit { display: flex; align-items: center; gap: 4px; min-width: 0; }
  .res { text-align: right; overflow: hidden; text-overflow: ellipsis; }
  .two { display: grid; grid-template-columns: minmax(0, 1fr) 300px; gap: 14px; align-items: start; }
  .side { position: sticky; top: 0; padding: 12px; }
  .own { display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap: 10px; align-items: end; padding: 12px; border-radius: 12px; background: var(--surface-2); }
  .own .wide { grid-column: 1 / -1; }
  .own .btn { justify-self: start; }
  .code { min-height: 320px; line-height: 1.5; white-space: pre; overflow: auto; font-size: .8rem; }
  .hint2 { display: block; }
  summary { cursor: pointer; color: var(--primary); }
  ul { margin: 8px 0 0; padding-left: 20px; display: grid; gap: 4px; }
  pre { overflow: auto; max-height: 60vh; font-size: .78rem; margin: 10px 0 0; }
  .errs { gap: 4px; padding: 10px 12px; border-radius: 10px; border: 1px solid var(--error); }
  .who { max-width: 100%; }
  .who button { flex: 1 0 auto; white-space: nowrap; padding: 8px 14px; }
  .tabs2 button { white-space: nowrap; }
  @container (max-width: 820px) {
    .two { grid-template-columns: minmax(0, 1fr); }
    .side { position: static; }
    .def { grid-template-columns: minmax(0, 1fr) auto; }
    .def .edit { grid-column: 1 / -1; grid-row: 2; }
  }
  @container (max-width: 480px) { .who button { padding: 8px 5px; font-size: .78rem; } .who button { flex-shrink: 1; } .tabs2 { border-radius: 12px; } .tabs2 button { padding: 8px 4px; font-size: .8rem; white-space: normal; } }
</style>
