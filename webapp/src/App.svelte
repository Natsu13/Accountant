<script lang="ts">
  import Icon from './components/Icon.svelte'
  import Nav from './components/Nav.svelte'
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
  import Trips from './screens/Trips.svelte'
  import Calendar from './screens/Calendar.svelte'
  import Forecast from './screens/Forecast.svelte'
  import Taxes from './screens/Taxes.svelte'
  import TaxReturn from './screens/TaxReturn.svelte'
  import ReceivedDocs from './screens/ReceivedDocs.svelte'
  import InvoiceExport from './screens/InvoiceExport.svelte'
  import InvoiceImport from './screens/InvoiceImport.svelte'
  import MonthClose from './screens/MonthClose.svelte'
  import Unusual from './screens/Unusual.svelte'
  import DailyLimit from './screens/DailyLimit.svelte'
  import Loans from './screens/Loans.svelte'
  import Meters from './screens/Meters.svelte'
  import Vouchers from './screens/Vouchers.svelte'
  import PriceList from './screens/PriceList.svelte'
  import Shopping from './screens/Shopping.svelte'
  import VatRates from './screens/VatRates.svelte'
  import Warranties from './screens/Warranties.svelte'
  import NetWorth from './screens/NetWorth.svelte'
  import Subscriptions from './screens/Subscriptions.svelte'
  import Notes from './screens/Notes.svelte'
  import Settings from './screens/Settings.svelte'
  import Stats from './screens/Stats.svelte'
  import BankImport from './screens/BankImport.svelte'
  import Sync from './screens/Sync.svelte'
  import Rates from './screens/Rates.svelte'
  import Search from './screens/Search.svelte'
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

  let page = $derived(app.route.split('/')[1] ?? '')
  let dismissed = $state(localStorage.getItem('srvMsgHidden'))
  // čas pro štítek stáří synchronizace (na mobilu místo textu)
  let now = $state(Date.now())
  $effect(() => { const t = setInterval(() => (now = Date.now()), 1000); return () => clearInterval(t) })
  let v = $derived(app.vault)
  let syncTitle = $derived(v?.syncing ? 'Synchronizuji…' : v?.lastError ? `Chyba synchronizace: ${v.lastError}` : v?.lastSync ? `Synchronizováno ${formatDateTime(v.lastSync)} – synchronizovat` : 'Synchronizovat')
  // Ctrl+K odkudkoliv otevře hledání
  function hotkey(e: KeyboardEvent) {
    if (!app.session || !(e.ctrlKey || e.metaKey) || e.shiftKey || e.altKey || e.key.toLowerCase() !== 'k') return
    e.preventDefault(); go('/hledat')
  }
</script>

<svelte:window onkeydown={hotkey} />

{#if !app.session && app.locked}
  <Unlock />
{:else if !app.session}
  <Login />
{:else}
  <div class="shell">
    <Nav {page} />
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
        <a class="icon-btn searchbtn" class:on={page === 'hledat'} href="#/hledat" title="Hledat (Ctrl+K)" aria-label="Hledat"><Icon name="search" size={20} /></a>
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
        {:else if page === 'faktury-export'}
          <InvoiceExport />
        {:else if page === 'faktury-import'}
          <InvoiceImport />
        {:else if page === 'faktury-nastaveni'}
          <InvoiceSettings />
        {:else if page === 'rozpocty'}
          <Budgets />
        {:else if page === 'cile'}
          <Goals />
        {:else if page === 'vylety'}
          <Trips />
        {:else if page === 'kalendar'}
          <Calendar />
        {:else if page === 'vyhled'}
          <Forecast />
        {:else if page === 'majetek'}
          <NetWorth />
        {:else if page === 'uzaverka'}
          <MonthClose />
        {:else if page === 'neobvykle'}
          <Unusual />
        {:else if page === 'prijate'}
          <ReceivedDocs />
        {:else if page === 'priznani'}
          <TaxReturn />
        {:else if page === 'dane'}
          <Taxes />
        {:else if page === 'dnes'}
          <DailyLimit />
        {:else if page === 'pujcky'}
          <Loans />
        {:else if page === 'energie'}
          <Meters />
        {:else if page === 'nakup'}<Shopping />
        {:else if page === 'cenik'}<PriceList />
        {:else if page === 'dph'}<VatRates />
        {:else if page === 'poukazy'}
          <Vouchers />
        {:else if page === 'zaruky'}
          <Warranties />
        {:else if page === 'predplatne'}
          <Subscriptions />
        {:else if page === 'poznamky'}
          <Notes />
        {:else if page === 'sprava'}
          {#if app.isAdmin}<Admin tab={(['uzivatele', 'pozvanky', 'prihlaseni', 'dane'] as const).find((t) => t === app.route.split('/')[2]) ?? 'prehled'} />
          {:else}<p class="muted">Správa serveru je jen pro správce.</p>{/if}
        {:else if page === 'hledat'}
          <Search />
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
    .status .searchbtn { margin-left: auto; }
    .status .age { display: block; }
  }
  .syncbtn { position: relative; }
  .searchbtn { color: inherit; } .searchbtn.on { color: var(--primary); }
  .age { display: none; position: absolute; right: -2px; bottom: 0; min-width: 16px; padding: 0 4px; border-radius: 8px;
    font-size: .62rem; font-weight: 700; line-height: 15px; text-align: center; white-space: nowrap;
    background: var(--surface-3); color: var(--text); pointer-events: none; }
  .age.bad { background: var(--error); color: #fff; }
  .statuslink:hover { text-decoration: underline; }
  .shell { display: flex; height: 100vh; height: 100dvh; overflow: hidden; }
  .main { flex: 1; min-width: 0; display: flex; flex-direction: column; min-height: 0; }
  .status { display: flex; align-items: center; gap: 8px; padding: 6px 16px; border-bottom: 1px solid var(--outline); position: sticky; top: 0; background: var(--bg); z-index: 5; }
  main { padding: 16px; flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; scroll-padding-top: 12px; }
  .spin { display: inline-flex; animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
  @media (max-width: 640px) {
    .shell { flex-direction: column-reverse; }
    .main { flex: 1; }
  }
</style>
