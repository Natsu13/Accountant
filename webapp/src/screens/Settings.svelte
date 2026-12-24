<script lang="ts">
  import Pick from '../components/Pick.svelte'
  import Icon from '../components/Icon.svelte'
  // Nastavení společná pro všechna zařízení (SharedSync.SHARED_KEYS): měna, desetinná čárka, rozpočty, kurzy, barvy kalendáře, upozornění.
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { ALL_CURRENCIES, COMMON, symbol, toInput } from '../lib/money'
  import { setSetting } from '../lib/records'
  import { navUi } from '../lib/nav.svelte'
  import AmountField from '../components/AmountField.svelte'
  import DropZone from '../components/DropZone.svelte'
  import { APP_ICONS, applyTheme, themeMode, type ThemeMode } from '../lib/theme'

  // #/nastaveni/<klíč> z hledání: odroluje na nastavení a na chvíli ho zvýrazní
  $effect(() => {
    const el = document.getElementById('set-' + app.route.split('/')[2])
    if (!el) return
    el.scrollIntoView({ block: 'center' }); el.classList.add('found')
    const t = setTimeout(() => el.classList.remove('found'), 2000)
    return () => { clearTimeout(t); el.classList.remove('found') }
  })

  // --- vzhled: barva ikony se synchronizuje (telefon ji použije pro ikonu), světlý / tmavý režim jen tady
  let mode = $state<ThemeMode>(themeMode())
  function setMode(m: ThemeMode) { mode = m; localStorage.setItem('theme', m); applyTheme(app.settings!.appIcon, m) }
  import { applyBackup, exportBackup, parseBackup, type ParsedBackup } from '../lib/backup'
  import { formatDateTime, isoDay, today } from '../lib/dates'

  // --- tento prohlížeč
  let lockMinutes = $state(String(app.lockMinutes))
  $effect(() => localStorage.setItem('lockMinutes', lockMinutes))

  // --- export zálohy (stejný ZIP jako v aplikaci: Více → Export a import)
  let exporting = $state<string | null>(null), exported = $state<string | null>(null), exportErr = $state<string | null>(null)
  async function runExport() {
    exported = null; exportErr = null; exporting = 'Připravuji data'
    try {
      const data = await exportBackup(app.vault!, (st) => app.fin!.model.backupJson(st, Date.now()), (t) => (exporting = t))
      const name = `accountant-${isoDay(today())}.zip`
      const a = document.createElement('a')
      a.href = URL.createObjectURL(new Blob([data as BlobPart], { type: 'application/zip' })); a.download = name; a.click()
      setTimeout(() => URL.revokeObjectURL(a.href), 2000)
      exported = `Staženo: ${name} (${(data.length / 1024).toFixed(0)} kB)`
    } catch (x) { exportErr = `Export selhal: ${(x as Error).message}` } finally { exporting = null }
  }

  // --- import zálohy z aplikace
  const NAMES: Record<string, string> = { accounts: 'účtů', transactions: 'pohybů', categories: 'kategorií', persons: 'lidí', debt_items: 'položek dluhů',
    planned: 'plánů', notes: 'poznámek', goals: 'cílů', trips: 'výletů', dashboard_widgets: 'dlaždic' }
  let backup = $state<ParsedBackup | null>(null), fileName = $state(''), sure = $state(false)
  let importing = $state<string | null>(null), importErr = $state<string | null>(null), imported = $state<string | null>(null)
  async function pick(f: File | undefined) {
    backup = null; importErr = null; imported = null; sure = false
    if (!f) return
    fileName = f.name
    try { backup = await parseBackup(new Uint8Array(await f.arrayBuffer())) } catch (x) { importErr = `Soubor nejde načíst: ${(x as Error).message}` }
  }
  async function runImport() {
    if (!backup) return
    importErr = null
    try {
      await applyBackup(app.vault!, backup, (t) => (importing = t), app.serverFiles)
      imported = `Obnoveno ze zálohy ${fileName}` + (!app.serverFiles && backup.images.size ? ` (bez ${backup.images.size} příloh – server nepodporuje soubory)` : '')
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

<section class="col">
  <h1>Nastavení</h1>
  <p class="muted small">Tato nastavení jsou společná pro web i aplikaci a synchronizují se.</p>

  <div class="flow">
  <div class="card col part">
  <div class="section-title">Vzhled</div>
  <div class="field" id="set-barva"><span>Barva (ikona aplikace v telefonu a barvy webu)</span>
    <div class="icons">
      {#each APP_ICONS as [key, name, color]}
        <button type="button" class="appicon" class:on={s.appIcon === key} title={name} aria-label={name} onclick={() => setSetting('appIcon', key)}
          style:background={color ?? 'conic-gradient(#e53935, #fb8c00, #fdd835, #43a047, #1e88e5, #8e24aa, #e53935)'}>
          {#if s.appIcon === key}<Icon name="check" size={20} />{/if}
        </button>
      {/each}
    </div>
    <span class="hint">{APP_ICONS.find((x) => x[0] === s.appIcon)?.[1]}{s.appIcon === 'DYNAMIC' ? ' – na webu modrá jako aplikace bez barev systému' : ''}. Telefon změní ikonu při dalším spuštění aplikace.</span>
  </div>
  <div class="field" id="set-rezim"><span>Režim (jen tento prohlížeč)</span>
    <div class="seg">
      {#each [['system', 'Podle systému', 'auto'], ['light', 'Světlý', 'light'], ['dark', 'Tmavý', 'dark']] as [k, l, ic]}
        <button type="button" class:on={mode === k} onclick={() => setMode(k as ThemeMode)}><Icon name={ic as 'auto'} />{l}</button>
      {/each}
    </div>
  </div>
  <div id="set-menu"><button class="btn" onclick={() => (navUi.editing = true)}><Icon name="tune" />Upravit menu</button></div>

  </div>
  <div class="card col part">
  <div class="section-title">Peníze</div>
  <div id="set-mena"><Pick label="Výchozí měna" value={s.defaultCurrency} onchange={(v) => setSetting('defaultCurrency', v)} options={currencies.map((c) => ({ value: c, label: `${c} (${symbol(c)})` }))} /></div>
  <div id="set-oddelovac"><Pick label="Desetinný oddělovač" value={s.raw.decimalMode ?? 'SYSTEM'} onchange={(v) => setSetting('decimalMode', v)}
    options={[{ value: 'SYSTEM', label: 'Podle systému' }, { value: 'COMMA', label: 'Čárka (12,50)' }, { value: 'DOT', label: 'Tečka (12.50)' }]} /></div>

  </div>
  <div class="card col part">
  <div id="set-kurzy" class="section-title">Kurzy</div>
  <div><button class="btn" onclick={() => go('/kurzy')}><Icon name="showChart" />Kurzovní lístek a vývoj kurzů</button></div>
  <label class="switch"><input type="checkbox" checked={s.ratesPer100} onchange={(e) => setSetting('ratesPer100', String(e.currentTarget.checked))} />
    JPY, HUF… za 100 jednotek (jako na lístku ČNB)</label>
  <label class="switch"><input type="checkbox" checked={s.raw.autoRates === 'true'} onchange={(e) => setSetting('autoRates', String(e.currentTarget.checked))} />
    Aktualizovat kurzy automaticky (v aplikaci)</label>

  </div>
  <div class="card col part">
  <div id="set-rozpocet" class="section-title">Rozpočty</div>
  <label class="field"><span>Rozpočtový měsíc začíná dnem</span>
    <Pick value={String(s.budgetStartDay)} onchange={(v) => setSetting('budgetStartDay', v)} options={Array.from({ length: 28 }, (_, i) => ({ value: String(i + 1), label: `${i + 1}.` }))} />
    <span class="hint">Např. 15, když ti 15. chodí výplata: rozpočet pak běží od 15. do 14. dalšího měsíce.</span></label>

  </div>
  <div class="card col part">
  <div id="set-upozorneni" class="section-title">Plánované pohyby</div>
  <label class="field"><span>Upozornit dní předem (výchozí)</span>
    <input class="input" inputmode="numeric" value={String(s.reminderDays)} onchange={(e) => { const n = parseInt(e.currentTarget.value); if (n >= 0) setSetting('reminderDays', String(n)) }} /></label>

  </div>
  <div class="card col part">
  <div id="set-kalendar" class="section-title">Barvy kalendáře – součet účtů</div>
  <AmountField bind:value={red} currency={s.defaultCurrency} label="Červená pod" hint="Prázdné = bez barev součtu" />
  <AmountField bind:value={green} currency={s.defaultCurrency} label="Zelená nad" hint="Mezi hranicemi přechod do oranžové" />
  <span class="muted small">Vlastní hranice jde nastavit i u každého účtu. Den se obarví podle nejhoršího z nich.</span>
  {#if err}<p class="err">{err}</p>{/if}
  <div class="row"><button class="btn primary" onclick={saveThresholds}><Icon name="save" />Uložit hranice</button>{#if saved}<span class="muted small">Uloženo</span>{/if}</div>
  <label class="switch"><input type="checkbox" checked={s.optimistic} onchange={(e) => setSetting('optimistic', String(e.currentTarget.checked))} />
    V kalendáři ukazovat i optimistický zůstatek (v závorce)</label>


  </div>
  {#if app.isAdmin}
  <div class="card col part">
    <div class="section-title">Server</div>
    <div class="row wrap"><button class="btn" onclick={() => go('/sprava')}><Icon name="settings" />Správa serveru</button>
      <button class="btn" onclick={() => go('/sprava/uzivatele')}><Icon name="people" />Uživatelé a místo</button></div>
    <p class="muted small">Jsi správce serveru: oznámení pro uživatele, registrace, kvóty, pozvánky.</p>
  </div>
  {/if}
  <div class="card col part">
  <div class="section-title">Synchronizace</div>
  <div class="row wrap"><button class="btn" onclick={() => go('/synchronizace')}><Icon name="sync" />Stav a zařízení</button>
    <button class="btn" onclick={() => go('/synchronizace/zabezpeceni')}><Icon name="lock" />Zabezpečení a změna hesla</button></div>

  </div>
  <div class="card col part">
  <div id="set-zamek" class="section-title">Tento prohlížeč</div>
  <label class="field"><span>Zamknout po nečinnosti</span>
    <Pick value={lockMinutes} onchange={(v) => (lockMinutes = v)} options={[{ value: '0', label: 'Nikdy' }, ...[1, 5, 15, 30, 60].map((m) => ({ value: String(m), label: `${m} min` }))]} />
    <span class="hint">Zamčený web zapomene klíč i data v paměti, odemkne se heslem. Platí jen pro tenhle prohlížeč.</span></label>

  </div>
  <div class="card col part">
  <div id="set-export" class="section-title">Export zálohy</div>
  <p class="muted small">ZIP se všemi daty a přílohami, stejný jako z aplikace – jde obnovit v telefonu (Více → Export a import) i tady na webu. Soubor není šifrovaný, ulož ho bezpečně.</p>
  <div class="row wrap"><button class="btn" disabled={!!exporting} onclick={runExport}><Icon name="download" />{exporting ?? 'Stáhnout zálohu'}</button>
    {#if exported}<span class="small inc">{exported}</span>{/if}</div>
  {#if exportErr}<p class="err">{exportErr}</p>{/if}

  </div>
  <div class="card col part">
  <div id="set-import" class="section-title">Import zálohy z aplikace</div>
  <p class="muted small">ZIP z aplikace (Více → Export a import), nebo starší JSON. <b>Nahradí všechna data</b> – na webu i v telefonu po synchronizaci.</p>
  <DropZone accept=".zip,.json" label="Vybrat soubor zálohy" hint="ZIP nebo JSON" busy={!!importing} onfiles={([f]) => pick(f)} />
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
  </div>
  </div>
</section>

<style>
  [id^="set-"] { border-radius: 8px; transition: background .4s, box-shadow .4s; }
  :global(.found[id^="set-"]) { background: var(--primary-c); box-shadow: 0 0 0 6px var(--primary-c); }
  .icons { display: flex; flex-wrap: wrap; gap: 10px; }
  .appicon { width: 40px; height: 40px; border-radius: 12px; border: 0; cursor: pointer; color: #fff; display: grid; place-items: center;
    box-shadow: inset 0 0 0 1px #0002; transition: transform .12s, box-shadow .12s; }
  .appicon:hover { transform: scale(1.08); }
  .appicon.on { box-shadow: 0 0 0 3px var(--bg), 0 0 0 5px var(--text); }
  .seg button { display: inline-flex; align-items: center; justify-content: center; gap: 6px; }
  .flow { --min: 420px; } .part > .section-title { padding: 0; font-size: .95rem; }
  .imp { padding: 12px; gap: 6px; }</style>
