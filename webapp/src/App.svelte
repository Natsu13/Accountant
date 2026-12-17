<script lang="ts">
  import Icon from './components/Icon.svelte'
  import { app, go } from './lib/state.svelte'
  import { Session } from './lib/vault.svelte'
  import Login from './screens/Login.svelte'
  import Unlock from './screens/Unlock.svelte'
  import Dashboard from './screens/Dashboard.svelte'
  import Transactions from './screens/Transactions.svelte'
  import Accounts from './screens/Accounts.svelte'
  import AccountTypes from './screens/AccountTypes.svelte'
  import Categories from './screens/Categories.svelte'
  import People from './screens/People.svelte'
  import Plans from './screens/Plans.svelte'
  import Budgets from './screens/Budgets.svelte'
  import Goals from './screens/Goals.svelte'
  import Calendar from './screens/Calendar.svelte'
  import Forecast from './screens/Forecast.svelte'
  import NetWorth from './screens/NetWorth.svelte'
  import Subscriptions from './screens/Subscriptions.svelte'
  import Notes from './screens/Notes.svelte'
  import Settings from './screens/Settings.svelte'
  import Stats from './screens/Stats.svelte'
  import BankImport from './screens/BankImport.svelte'
  import Sync from './screens/Sync.svelte'
  import Rates from './screens/Rates.svelte'
  import ReceiptSearch from './screens/ReceiptSearch.svelte'
  import Admin from './screens/Admin.svelte'
  import Invoices from './screens/Invoices.svelte'
  import Clients from './screens/Clients.svelte'
  import InvoiceSettings from './screens/InvoiceSettings.svelte'
  import { ageShort, formatDateTime } from './lib/dates'
  import { applyTheme } from './lib/theme'

  // barvy podle ikony: poslední známá hned (i na přihlášení), pak ze sdíleného nastavení
  $effect(() => { const icon = app.settings?.appIcon ?? localStorage.getItem('appIcon') ?? 'DEFAULT'; localStorage.setItem('appIcon', icon); applyTheme(icon) })

  const restored = Session.restore()
  if (restored) app.start(restored)

  const pages = [
    { path: '/', label: 'Přehled', icon: 'M3 13h8V3H3zm0 8h8v-6H3zm10 0h8V11h-8zm0-18v6h8V3z' },
    { path: '/pohyby', label: 'Pohyby', icon: 'M3 6h18v2H3zm0 5h18v2H3zm0 5h12v2H3z' },
    { path: '/ucty', label: 'Účty', icon: 'M21 7H3V5h18zm0 2H3v10h18zM5 13h6v2H5z' },
    { path: '/kalendar', label: 'Kalendář', icon: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2m0 16H5V9h14zM7 11h5v5H7z' },
    { path: '/plany', label: 'Plány', icon: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2m0 16H5V10h14zm-9-8H7v3h3z' },
    { path: '/faktury', label: 'Faktury', icon: 'M19.5 3.5 18 2l-1.5 1.5L15 2l-1.5 1.5L12 2l-1.5 1.5L9 2 7.5 3.5 6 2 4.5 3.5 3 2v20l1.5-1.5L6 22l1.5-1.5L9 22l1.5-1.5L12 22l1.5-1.5L15 22l1.5-1.5L18 22l1.5-1.5L21 22V2zM19 19.09H5V4.91h14zM6 15h12v2H6zm0-4h12v2H6zm0-4h12v2H6z' },
    { path: '/rozpocty', label: 'Rozpočty', icon: 'M11 2v20a10 10 0 0 1 0-20m2 0v9h9a10 10 0 0 0-9-9m0 11v9a10 10 0 0 0 9-9z' },
    { path: '/majetek', label: 'Majetek', icon: 'm16 6 2.29 2.29-4.88 4.88-4-4L2 16.59 3.41 18l6-6 4 4 6.3-6.29L22 12V6z' },
    { path: '/cile', label: 'Cíle', icon: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20m0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16m0-14a6 6 0 1 0 0 12 6 6 0 0 0 0-12m0 10a4 4 0 1 1 0-8 4 4 0 0 1 0 8m0-6a2 2 0 1 0 0 4 2 2 0 0 0 0-4' },
    { path: '/statistiky', label: 'Statistiky', icon: 'M3 13h4v8H3zm7-6h4v14h-4zm7 3h4v11h-4zM3 3h18v2H3z' },
    { path: '/poznamky', label: 'Poznámky', icon: 'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zm2 16H8v-2h8zm0-4H8v-2h8zm-3-5V3.5L18.5 9z' },
    { path: '/kategorie', label: 'Kategorie', icon: 'M12 2 6.5 11h11zm5.5 11a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9M3 13.5h8v8H3z' },
    { path: '/lide', label: 'Lidé', icon: 'M16 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6m-8 0a3 3 0 1 0 0-6 3 3 0 0 0 0 6m0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5C15 14.17 10.33 13 8 13m8 0c-.29 0-.62.02-.97.05C16.19 13.89 17 15.02 17 16.5V19h6v-2.5c0-2.33-4.67-3.5-7-3.5' },
    { path: '/nastaveni', label: 'Nastavení', icon: 'M19.14 12.94a7 7 0 0 0 0-1.88l2.03-1.58-1.92-3.32-2.39.96a7 7 0 0 0-1.62-.94L14.88 3.6h-3.84l-.36 2.54a7 7 0 0 0-1.62.94l-2.39-.96-1.92 3.32 2.03 1.58a7 7 0 0 0 0 1.88l-2.03 1.58 1.92 3.32 2.39-.96c.5.38 1.04.7 1.62.94l.36 2.54h3.84l.36-2.54a7 7 0 0 0 1.62-.94l2.39.96 1.92-3.32zM12.96 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7' },
  ]
  let page = $derived(app.route.split('/')[1] ?? '')
  let more = $state(false)
  let dismissed = $state(localStorage.getItem('srvMsgHidden'))
  // čas pro štítek stáří synchronizace (na mobilu místo textu)
  let now = $state(Date.now())
  $effect(() => { const t = setInterval(() => (now = Date.now()), 1000); return () => clearInterval(t) })
  const isOn = (path: string) => ('/' + page) === path || (path === '/ucty' && (page === 'typy' || page === 'import-banky')) || (path === '/kalendar' && page === 'vyhled') || (path === '/plany' && page === 'predplatne') || (path === '/pohyby' && page === 'uctenka') || (path === '/faktury' && (page === 'odberatele' || page === 'faktury-nastaveni')) || (path === '/nastaveni' && (page === 'synchronizace' || page === 'kurzy' || page === 'sprava')) || (path === '/' && page === '')
  let v = $derived(app.vault)
  let syncTitle = $derived(v?.syncing ? 'Synchronizuji…' : v?.lastError ? `Chyba synchronizace: ${v.lastError}` : v?.lastSync ? `Synchronizováno ${formatDateTime(v.lastSync)} – synchronizovat` : 'Synchronizovat')
</script>

{#if !app.session && app.locked}
  <Unlock />
{:else if !app.session}
  <Login />
{:else}
  <div class="shell">
    <nav class="rail">
      <div class="brand">Accountant</div>
      {#each pages as p, i}
        <a href={'#' + p.path} class:on={isOn(p.path)} class:extra={i >= 4} onclick={() => (more = false)}>
          <svg viewBox="0 0 24 24" width="22" height="22"><path d={p.icon} fill="currentColor" /></svg>
          <span>{p.label}</span>
        </a>
      {/each}
      <button class="morebtn" class:on={!more && pages.slice(4).some((p) => isOn(p.path))} onclick={() => (more = !more)} aria-expanded={more}>
        <svg viewBox="0 0 24 24" width="22" height="22"><path d="M6 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4m6 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4m6 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4" fill="currentColor" /></svg>
        <span>Více</span>
      </button>
    </nav>
    {#if more}<button class="sheet-back" aria-label="Zavřít nabídku" onclick={() => (more = false)}></button>
      <div class="sheet">{#each pages.slice(4) as p}<a href={'#' + p.path} class:on={isOn(p.path)} onclick={() => (more = false)}><svg viewBox="0 0 24 24" width="22" height="22"><path d={p.icon} fill="currentColor" /></svg><span>{p.label}</span></a>{/each}</div>{/if}
    <div class="main">
      <header class="status">
        <span class="muted small ell email">{app.session.email}</span>
        <a class="right small muted statuslink ell" href="#/synchronizace" title="Stav synchronizace">
          {#if v?.syncing}Synchronizuji…
          {:else if v?.lastError}<span class="err">{v.lastError}</span>
          {:else if v?.lastSync}Synchronizováno {formatDateTime(v.lastSync)}{/if}
          {#if v && v.pending > 0} · neodesláno {v.pending}{/if}
          {#if v && v.conflictLog.length} · <span class="err">konflikty {v.conflictLog.length}</span>{/if}
        </a>
        <button class="icon-btn syncbtn" title={syncTitle} onclick={() => v?.sync()} aria-label={syncTitle}>
          <span class:spin={v?.syncing}><Icon name="sync" size={20} /></span>
          {#if !v?.syncing && v?.lastError}<span class="age bad" aria-hidden="true">✕</span>
          {:else if !v?.syncing && v?.lastSync}<span class="age" aria-hidden="true">{ageShort(v.lastSync, now)}</span>{/if}
        </button>
        <button class="btn text hb" title="Zamknout" aria-label="Zamknout" onclick={() => app.lock()}><Icon name="lock" /><span>Zamknout</span></button>
        <button class="btn text hb" title="Odhlásit" aria-label="Odhlásit" onclick={() => app.logout()}><Icon name="logout" /><span>Odhlásit</span></button>
      </header>
      {#if app.serverMessage && dismissed !== app.serverMessage.text}
        <div class="srvmsg" class:warn={app.serverMessage.level === 'warn'} role="status">
          <Icon name={app.serverMessage.level === 'warn' ? 'alarm' : 'help'} size={18} /><span class="grow">{app.serverMessage.text}</span>
          <button class="icon-btn" aria-label="Skrýt oznámení" onclick={() => { dismissed = app.serverMessage!.text; localStorage.setItem('srvMsgHidden', dismissed) }}><Icon name="close" size={18} /></button>
        </div>
      {/if}
      <main>
        {#if !app.fin || (!v?.loaded && v?.syncing)}
          <p class="muted">Načítám…</p>
        {:else if page === '' }
          <Dashboard />
        {:else if page === 'pohyby'}
          <Transactions />
        {:else if page === 'ucty'}
          <Accounts />
        {:else if page === 'typy'}
          <AccountTypes />
        {:else if page === 'kategorie'}
          <Categories />
        {:else if page === 'lide'}
          <People />
        {:else if page === 'plany'}
          <Plans />
        {:else if page === 'faktury'}
          <Invoices />
        {:else if page === 'odberatele'}
          <Clients />
        {:else if page === 'faktury-nastaveni'}
          <InvoiceSettings />
        {:else if page === 'rozpocty'}
          <Budgets />
        {:else if page === 'cile'}
          <Goals />
        {:else if page === 'kalendar'}
          <Calendar />
        {:else if page === 'vyhled'}
          <Forecast />
        {:else if page === 'majetek'}
          <NetWorth />
        {:else if page === 'predplatne'}
          <Subscriptions />
        {:else if page === 'poznamky'}
          <Notes />
        {:else if page === 'sprava'}
          {#if app.isAdmin}<Admin tab={(['uzivatele', 'pozvanky', 'prihlaseni'] as const).find((t) => t === app.route.split('/')[2]) ?? 'prehled'} />
          {:else}<p class="muted">Správa serveru je jen pro správce.</p>{/if}
        {:else if page === 'uctenka'}
          <ReceiptSearch />
        {:else if page === 'kurzy'}
          <Rates code={app.route.split('/')[2] || null} />
        {:else if page === 'synchronizace'}
          <Sync tab={app.route.split('/')[2] ?? ''} />
        {:else if page === 'nastaveni'}
          <Settings />
        {:else if page === 'statistiky'}
          <Stats />
        {:else if page === 'import-banky'}
          <BankImport />
        {:else}
          <p>Stránka neexistuje. <a href="#/" onclick={() => go('/')}>Přehled</a></p>
        {/if}
      </main>
    </div>
  </div>
{/if}

<style>
  .srvmsg { display: flex; align-items: center; gap: 10px; margin: 8px 16px 0; padding: 6px 6px 6px 14px; border-radius: 10px;
    background: color-mix(in srgb, var(--primary) 16%, var(--surface)); white-space: pre-line; }
  .srvmsg.warn { background: var(--error-c); }
  .statuslink { color: inherit; text-decoration: none; min-width: 0; }
  @media (max-width: 700px) {
    .status { padding: 4px 8px; gap: 2px; }
    .status .email { display: none; }
    .status .hb { padding: 7px 8px; } .status .hb span { display: none; }
    .status .statuslink { display: none; }
    .status .syncbtn { margin-left: auto; }
    .status .age { display: block; }
  }
  .syncbtn { position: relative; }
  .age { display: none; position: absolute; right: -2px; bottom: 0; min-width: 16px; padding: 0 4px; border-radius: 8px;
    font-size: .62rem; font-weight: 700; line-height: 15px; text-align: center; white-space: nowrap;
    background: var(--surface-3); color: var(--text); pointer-events: none; }
  .age.bad { background: var(--error); color: #fff; }
  .statuslink:hover { text-decoration: underline; }
  .shell { display: flex; height: 100vh; height: 100dvh; overflow: hidden; }
  .rail { width: 92px; flex: none; background: var(--surface-2); display: flex; flex-direction: column; align-items: stretch; padding: 10px 6px; gap: 4px; position: sticky; top: 0; height: 100vh; overflow-y: auto; }
  .brand { font-weight: 700; font-size: .72rem; text-align: center; color: var(--primary); margin-bottom: 10px; }
  .rail a { display: flex; flex-direction: column; align-items: center; gap: 3px; padding: 7px 2px; border-radius: 14px; color: var(--muted); text-decoration: none; font-size: .74rem; }
  .rail a:hover { color: var(--text); background: var(--surface-3); }
  .rail a.on, .morebtn.on, .sheet a.on { color: var(--on-primary-c); background: var(--primary-c); font-weight: 600; }
  .morebtn, .sheet-back, .sheet { display: none; }
  .morebtn { flex-direction: column; align-items: center; gap: 3px; padding: 7px 2px; border-radius: 14px; color: var(--muted); font-size: .74rem; border: 0; background: none; cursor: pointer; font-family: inherit; }
  .sheet a { display: flex; flex-direction: column; align-items: center; gap: 3px; padding: 10px 2px; border-radius: 14px; color: var(--muted); text-decoration: none; font-size: .74rem; }
  .main { flex: 1; min-width: 0; display: flex; flex-direction: column; min-height: 0; }
  .status { display: flex; align-items: center; gap: 8px; padding: 6px 16px; border-bottom: 1px solid var(--outline); position: sticky; top: 0; background: var(--bg); z-index: 5; }
  main { padding: 16px; flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; scroll-padding-top: 12px; }
  .spin { display: inline-flex; animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
  @media (max-width: 640px) {
    .shell { flex-direction: column-reverse; }
    .main { flex: 1; }
    .rail { width: 100%; height: auto; flex-direction: row; position: sticky; bottom: 0; top: auto; overflow: visible; padding: 4px; }
    .brand { display: none; }
    .rail a, .morebtn { flex: 1; min-width: 0; }
    .rail a.extra { display: none; }
    .morebtn { display: flex; }
    .sheet-back { display: block; position: fixed; inset: 0; background: #0005; border: 0; z-index: 20; }
    .sheet { display: grid; grid-template-columns: repeat(4, 1fr); gap: 4px; position: fixed; left: 8px; right: 8px; bottom: 70px; z-index: 21;
      background: var(--surface); border: 1px solid var(--outline); border-radius: 20px; padding: 10px; box-shadow: 0 8px 30px #0004; }
  }
</style>
