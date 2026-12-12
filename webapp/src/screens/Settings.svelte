<script lang="ts">
  // Nastavení společná pro všechna zařízení (SharedSync.SHARED_KEYS): měna, desetinná čárka, rozpočty, kurzy, barvy kalendáře, upozornění.
  import { app } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { ALL_CURRENCIES, COMMON, symbol, toInput } from '../lib/money'
  import { setSetting } from '../lib/records'
  import AmountField from '../components/AmountField.svelte'
  import { applyBackup, parseBackup, type ParsedBackup } from '../lib/backup'
  import { formatDateTime } from '../lib/dates'

  // --- tento prohlížeč
  let lockMinutes = $state(String(app.lockMinutes))
  $effect(() => localStorage.setItem('lockMinutes', lockMinutes))

  // --- import zálohy z aplikace
  const NAMES: Record<string, string> = { accounts: 'účtů', transactions: 'pohybů', categories: 'kategorií', persons: 'lidí', debt_items: 'položek dluhů',
    planned: 'plánů', notes: 'poznámek', goals: 'cílů', dashboard_widgets: 'dlaždic' }
  let backup = $state<ParsedBackup | null>(null), fileName = $state(''), sure = $state(false)
  let importing = $state<string | null>(null), importErr = $state<string | null>(null), imported = $state<string | null>(null)
  async function pick(e: Event & { currentTarget: HTMLInputElement }) {
    const f = e.currentTarget.files?.[0]
    backup = null; importErr = null; imported = null; sure = false
    if (!f) return
    fileName = f.name
    try { backup = await parseBackup(new Uint8Array(await f.arrayBuffer())) } catch (x) { importErr = `Soubor nejde načíst: ${(x as Error).message}` }
  }
  async function runImport() {
    if (!backup) return
    importErr = null
    try {
      await applyBackup(app.vault!, backup, (t) => (importing = t))
      imported = `Obnoveno ze zálohy ${fileName}`
      backup = null
    } catch (x) { importErr = `Import selhal: ${(x as Error).message}` } finally { importing = null }
  }

  let s = $derived(app.settings!)
  let currencies = $derived([...new Set([...COMMON, ...ALL_CURRENCIES])])
  let red = $state(''), green = $state(''), err = $state<string | null>(null), saved = $state(false)
  $effect(() => {
    const st = app.settings!
    red = st.totalRed != null ? toInput(st.totalRed, st.defaultCurrency, st.decimalComma) : ''
    green = st.totalGreen != null ? toInput(st.totalGreen, st.defaultCurrency, st.decimalComma) : ''
  })
  function saveThresholds() {
    const r = red.trim() ? evaluateAmount(red, s.defaultCurrency, app.ctx!) : null
    const g = green.trim() ? evaluateAmount(green, s.defaultCurrency, app.ctx!) : null
    err = r?.error || g?.error ? 'Zkontroluj částky' : r?.minor != null && g?.minor != null && g.minor <= r.minor ? 'Zelená musí být nad červenou' : null
    if (err) return
    const v = app.vault!, uid = '00000000-0000-4000-8000-000000000001'
    const f = { ...(v.get('shared', uid)?.fields ?? {}) } as Record<string, unknown>
    if (r?.minor != null) f.totalRed = String(r.minor); else delete f.totalRed
    if (g?.minor != null) f.totalGreen = String(g.minor); else delete f.totalGreen
    f.thresholdsSet = 'true'
    v.put('shared', uid, f)
    saved = true; setTimeout(() => (saved = false), 1500)
  }
</script>

<section class="col narrow">
  <h1>Nastavení</h1>
  <p class="muted small">Tato nastavení jsou společná pro web i aplikaci a synchronizují se.</p>

  <div class="section-title">Peníze</div>
  <label class="field"><span>Výchozí měna</span>
    <select class="input" value={s.defaultCurrency} onchange={(e) => setSetting('defaultCurrency', e.currentTarget.value)}>
      {#each currencies as c}<option value={c}>{c} ({symbol(c)})</option>{/each}</select></label>
  <label class="field"><span>Desetinný oddělovač</span>
    <select class="input" value={s.raw.decimalMode ?? 'SYSTEM'} onchange={(e) => setSetting('decimalMode', e.currentTarget.value)}>
      <option value="SYSTEM">Podle systému</option><option value="COMMA">Čárka (12,50)</option><option value="DOT">Tečka (12.50)</option></select></label>

  <div class="section-title">Kurzy</div>
  <label class="switch"><input type="checkbox" checked={s.ratesPer100} onchange={(e) => setSetting('ratesPer100', String(e.currentTarget.checked))} />
    JPY, HUF… za 100 jednotek (jako na lístku ČNB)</label>
  <label class="switch"><input type="checkbox" checked={s.raw.autoRates === 'true'} onchange={(e) => setSetting('autoRates', String(e.currentTarget.checked))} />
    Aktualizovat kurzy automaticky (v aplikaci)</label>

  <div class="section-title">Rozpočty</div>
  <label class="field"><span>Rozpočtový měsíc začíná dnem</span>
    <select class="input" value={String(s.budgetStartDay)} onchange={(e) => setSetting('budgetStartDay', e.currentTarget.value)}>
      {#each Array.from({ length: 28 }, (_, i) => i + 1) as d}<option value={String(d)}>{d}.</option>{/each}</select>
    <span class="hint">Např. 15, když ti 15. chodí výplata: rozpočet pak běží od 15. do 14. dalšího měsíce.</span></label>

  <div class="section-title">Plánované pohyby</div>
  <label class="field"><span>Upozornit dní předem (výchozí)</span>
    <input class="input" inputmode="numeric" value={String(s.reminderDays)} onchange={(e) => { const n = parseInt(e.currentTarget.value); if (n >= 0) setSetting('reminderDays', String(n)) }} /></label>

  <div class="section-title">Barvy kalendáře – součet účtů</div>
  <AmountField bind:value={red} currency={s.defaultCurrency} label="Červená pod" hint="Prázdné = bez barev součtu" />
  <AmountField bind:value={green} currency={s.defaultCurrency} label="Zelená nad" hint="Mezi hranicemi přechod do oranžové" />
  <span class="muted small">Vlastní hranice jde nastavit i u každého účtu. Den se obarví podle nejhoršího z nich.</span>
  {#if err}<p class="err">{err}</p>{/if}
  <div class="row"><button class="btn primary" onclick={saveThresholds}>Uložit hranice</button>{#if saved}<span class="muted small">Uloženo</span>{/if}</div>
  <label class="switch"><input type="checkbox" checked={s.optimistic} onchange={(e) => setSetting('optimistic', String(e.currentTarget.checked))} />
    V kalendáři ukazovat i optimistický zůstatek (v závorce)</label>


  <div class="section-title">Tento prohlížeč</div>
  <label class="field"><span>Zamknout po nečinnosti</span>
    <select class="input" bind:value={lockMinutes}>
      <option value="0">Nikdy</option>{#each [1, 5, 15, 30, 60] as m}<option value={String(m)}>{m} min</option>{/each}</select>
    <span class="hint">Zamčený web zapomene klíč i data v paměti, odemkne se heslem. Platí jen pro tenhle prohlížeč.</span></label>

  <div class="section-title">Import zálohy z aplikace</div>
  <p class="muted small">ZIP z aplikace (Více → Export a import), nebo starší JSON. <b>Nahradí všechna data</b> – na webu i v telefonu po synchronizaci.</p>
  <input type="file" accept=".zip,.json,application/zip,application/json" onchange={pick} disabled={!!importing} />
  {#if backup}
    <div class="card col imp">
      <b>{fileName}</b>
      {#if backup.exportedAt}<span class="small muted">Vytvořeno {formatDateTime(backup.exportedAt)}</span>{/if}
      <span class="small">{Object.entries(NAMES).map(([k, l]) => `${l} ${backup!.counts[k] ?? 0}`).join(', ')}, příloh {backup.images.size}</span>
      <label class="switch"><input type="checkbox" bind:checked={sure} /> Rozumím, že se současná data smažou a nahradí zálohou</label>
      <div class="row"><button class="btn primary danger" disabled={!sure || !!importing} onclick={runImport}>{importing ?? 'Nahradit data zálohou'}</button></div>
    </div>
  {/if}
  {#if importErr}<p class="err">{importErr}</p>{/if}
  {#if imported}<p class="inc">{imported}</p>{/if}
</section>

<style>.narrow { max-width: 640px; } .imp { padding: 12px; gap: 6px; }</style>
