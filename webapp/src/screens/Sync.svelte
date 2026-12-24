<script lang="ts">
  // Stav synchronizace a zabezpečení (SyncStatusScreen + SyncSecurityScreen) a změna hesla.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import * as C from '../lib/crypto'
  import { formatDateTime } from '../lib/dates'

  let { tab: startTab }: { tab: string } = $props()
  let tab = $derived(startTab === 'zabezpeceni' ? 'security' : 'status')

  const TABLE_LABELS: Record<string, string> = {
    account_types: 'Typ účtu', accounts: 'Účet', categories: 'Kategorie', persons: 'Osoba', notes: 'Poznámka', planned: 'Plánovaný pohyb',
    transactions: 'Pohyb', transaction_items: 'Položka pohybu', debt_imports: 'Import dluhů', debt_items: 'Dluh', debt_sub_items: 'Položka dluhu',
    debt_history: 'Historie dluhu', planned_sub_items: 'Položka plánu', planned_exceptions: 'Výjimka plánu', planned_price_changes: 'Změna ceny plánu',
    goals: 'Spořicí cíl', trips: 'Výlet nebo projekt', dashboard_widgets: 'Dlaždice přehledu', settings: 'Nastavení',
  }
  const bytes = (n: number) => n < 1024 ? `${n} B` : n < 1024 ** 2 ? `${(n / 1024).toFixed(1)} kB` : n < 1024 ** 3 ? `${(n / 1024 ** 2).toFixed(1)} MB` : `${(n / 1024 ** 3).toFixed(2)} GB`

  let s = $derived(app.session!)
  let v = $derived(app.vault!)
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  let info = $state<any>(null), account = $state<any>(null), sessions = $state<any[]>([]), logins = $state<any[]>([])
  let serverError = $state<string | null>(null)
  async function load() {
    try {
      const [i, a, ss, l] = await Promise.all([s.api.info(), s.api.account(), s.api.sessions(), s.api.logins()])
      info = i; account = a; sessions = ss.sessions ?? []; logins = l.logins ?? []; serverError = null
    } catch (e) { serverError = e instanceof Error ? e.message : String(e) }
  }
  $effect(() => { void v.lastSync; load() })
  async function revoke(id: number) { try { await s.api.revokeSession(id) } finally { load() } }
  let used = $derived(account ? (account.vaults ?? []).reduce((a: number, x: { usedBytes?: number }) => a + Number(x.usedBytes ?? 0), 0) : 0)

  // ---------- zabezpečení ----------
  let https = $derived(s.server.startsWith('https://') || (s.server === location.origin && location.protocol === 'https:'))
  let fingerprint = $derived(C.fingerprint(s.mk))
  let verify = $state<{ checked: number; encrypted: number; opened: number; sample: string | null } | null>(null)
  let verifyError = $state<string | null>(null), checking = $state(false)
  let good = $derived(!!verify && verify.checked === verify.encrypted && verify.checked === verify.opened)
  async function runCheck() {
    checking = true; verifyError = null
    try {
      const page = await s.api.changes(s.vault, 0, 50)
      const live = page.records.filter((r) => r.data)
      let enc = 0, opened = 0
      for (const r of live) {
        const d = r.data!, text = new TextDecoder('latin1').decode(d)
        if (d.length > 26 && d[0] === 1 && !text.includes('"f":') && !text.includes('"v":')) enc++
        try { C.openRecord(s.mk, s.vault, r.collection, r.uid, d); opened++ } catch { /* cizí klíč */ }
      }
      verify = { checked: live.length, encrypted: enc, opened, sample: live[0] ? C.toHex(live[0].data!.slice(0, 24)) : null }
    } catch (e) { verifyError = e instanceof Error ? e.message : String(e) }
    checking = false
  }
  $effect(() => { if (tab === 'security' && !verify && !checking) runCheck() })

  let pw = $state({ current: '', next: '', again: '' }), pwBusy = $state(false), pwMsg = $state<string | null>(null), pwErr = $state<string | null>(null)
  let pwProblem = $derived(!pw.next ? null : pw.next.length < 10 ? 'Nové heslo musí mít aspoň 10 znaků.' : pw.next !== pw.again ? 'Hesla se neshodují.' : pw.next === pw.current ? 'Nové heslo je stejné jako současné.' : null)
  async function changePassword() {
    pwBusy = true; pwErr = null; pwMsg = null
    await new Promise((r) => setTimeout(r, 30)) // ať se ukáže „Měním…“ (Argon2 chvíli trvá)
    try {
      await s.changePassword(pw.current, pw.next)
      pw = { current: '', next: '', again: '' }
      pwMsg = 'Heslo je změněné. Ostatní zařízení se odhlásila – přihlas se na nich novým heslem. Klíč pro obnovení platí dál.'
      load()
    } catch (e) { pwErr = e instanceof Error ? (e.message === 'bad_credentials' ? 'Současné heslo nesedí.' : e.message) : String(e) }
    pwBusy = false
  }
</script>

<div class="col page">
  <div class="row wrap">
    <h1 class="grow">Synchronizace</h1>
    <div class="seg views">
      <button class:on={tab === 'status'} onclick={() => go('/synchronizace')}><Icon name="sync" size={16} />Stav</button>
      <button class:on={tab === 'security'} onclick={() => go('/synchronizace/zabezpeceni')}><Icon name="lock" size={16} />Zabezpečení</button>
    </div>
  </div>

  {#if tab === 'status'}
    <div class="grid">
      <div class="card col">
        <div class="section-title">Tento prohlížeč</div>
        <div class="info"><span>Poslední synchronizace</span><b>{v.lastSync ? formatDateTime(v.lastSync) : 'zatím ne'}</b></div>
        <div class="info"><span>Čeká na odeslání</span><b>{v.pending} změn</b></div>
        <div class="info"><span>Účet</span><b>{s.email}</b></div>
        {#if v.lastError}<div class="banner err">Poslední chyba: {v.lastError}</div>{/if}
        <button class="btn" disabled={v.syncing} onclick={() => v.sync()}><span class:spin={v.syncing}><Icon name="sync" /></span>{v.syncing ? 'Synchronizuji…' : 'Synchronizovat teď'}</button>
      </div>
      <div class="card col">
        <div class="section-title">Server</div>
        <div class="info"><span>Adresa</span><b class="ell">{s.server}</b></div>
        {#if serverError}<div class="banner err">Server nedostupný: {serverError}</div>{/if}
        {#if info}
          <div class="info"><span>Verze serveru</span><b>{info.version ?? '?'}</b></div>
          <div class="info"><span>Režim</span><b>{info.mode === 'single' ? 'pro jednoho' : 'pro více lidí'}</b></div>
          <div class="info"><span>Soubory (účtenky, přílohy)</span><b>{info.files === false ? 'jen data' : 'synchronizují se'}</b></div>
          {#if info.files === false}<div class="banner">Server nepodporuje synchronizaci souborů, jen dat. Fotky účtenek a přílohy zůstanou jen v zařízení, kde vznikly.</div>{/if}
        {/if}
        {#if account}
          <div class="info"><span>Využité místo</span><b>{account.quotaBytes > 0 ? `${bytes(used)} z ${bytes(account.quotaBytes)}` : bytes(used)}</b></div>
          {#if account.quotaBytes > 0}<div class="bar"><i style:width="{Math.min(100, (used / account.quotaBytes) * 100)}%"></i></div>{/if}
          <div class="info"><span>Dvoufázové ověření</span><b>{account.totp ? 'zapnuté' : 'vypnuté'}</b></div>
        {/if}
      </div>
    </div>

    <div class="card col">
      <div class="section-title">Přihlášená zařízení</div>
      {#each sessions as x (x.id)}
        <div class="lrow">
          <Icon name={/web/i.test(x.device ?? '') ? 'open' : 'lock'} />
          <span class="grow col0"><b>{x.device ?? '?'}{x.current ? ' (toto)' : ''}</b>
            <span class="small muted">Naposledy {formatDateTime(Number(x.last_seen) * 1000)} · {x.ip ?? ''}{x.scope === 'recovery' ? ' · obnovení' : ''}</span></span>
          {#if !x.current}<button class="btn text danger" onclick={() => revoke(x.id)}><Icon name="logout" />Odhlásit</button>{/if}
        </div>
      {:else}<p class="muted small">{serverError ? 'Nelze načíst.' : 'Načítám…'}</p>{/each}
    </div>

    <div class="card col">
      <div class="row"><div class="section-title grow">Konflikty</div>
        {#if v.conflictLog.length}<button class="btn text" onclick={() => v.clearConflicts()}><Icon name="deleteSweep" />Vymazat seznam</button>{/if}</div>
      {#if !v.conflictLog.length}
        <p class="small muted">Žádné. Když dvě zařízení změní stejné pole, vyhraje novější změna a zapíše se sem.</p>
      {:else}
        {#each v.conflictLog as k, i (i)}
          <div class="conf">
            <b>{TABLE_LABELS[k.table] ?? k.table} · {formatDateTime(k.ts)}</b>
            <span class="small">Pole: {k.fields}</span>
            <span class="small">Ponecháno: <code>{k.kept}</code></span>
            <span class="small muted">Přepsáno: <code>{k.lost}</code></span>
          </div>
        {/each}
        <p class="small muted">Seznam vidí jen tento prohlížeč; aplikace v telefonu si vede vlastní.</p>
      {/if}
    </div>

    {#if logins.length}
      <details class="card">
        <summary class="section-title">Poslední přihlášení ({logins.length})</summary>
        {#each logins as l, i (i)}
          <div class="lrow small"><Icon name={l.ok ? 'check' : 'close'} size={16} /><span class="grow">{formatDateTime(Number(l.ts) * 1000)} · {l.kind ?? ''}</span><span class="muted">{l.ip ?? ''}</span></div>
        {/each}
      </details>
    {/if}

  {:else}
    <div class="card col">
      <div class="section-title">Kontrola</div>
      <div class="check"><span class="ok"><Icon name="check" /></span><span class="col0"><b>Šifrování v zařízení (end-to-end)</b>
        <span class="small muted">Každý záznam se před odesláním zašifruje (XChaCha20-Poly1305). Klíč vzniká z hesla (Argon2id) a nikdy neopustí zařízení.</span></span></div>
      <div class="check"><span class:ok={https} class:bad={!https}><Icon name={https ? 'check' : 'help'} /></span><span class="col0">
        <b>{https ? 'Šifrovaný přenos (HTTPS)' : 'Přenos bez HTTPS'}</b>
        <span class="small muted">{https ? 'Spojení se serverem je navíc šifrované a server je ověřený certifikátem.'
          : 'Jde jen v domácí síti. Data jsou zašifrovaná i tak, ale kdo vidí do sítě, pozná e-mail a kdy synchronizuješ.'}</span></span></div>
      <div class="check"><span class:ok={!checking && good} class:bad={!checking && !good}>{#if checking}<span class="spin"><Icon name="sync" /></span>{:else}<Icon name={good ? 'check' : 'help'} />{/if}</span>
        <span class="col0"><b>Data na serveru</b>
          <span class="small muted">{checking ? 'Stahuji vzorek dat ze serveru…' : verifyError ? `Kontrola selhala: ${verifyError}` : !verify ? ''
            : verify.checked === 0 ? 'Na serveru zatím nejsou žádná data.'
            : `Zkontrolováno ${verify.checked} záznamů tak, jak je server ukládá: šifrovaných ${verify.encrypted}, otevřených naším klíčem ${verify.opened}.`}</span>
          {#if verify?.sample && !checking}<span class="small muted">Ukázka začátku záznamu: <code>{verify.sample}…</code></span>{/if}</span></div>
      <div><button class="btn" disabled={checking} onclick={runCheck}><Icon name="sync" />Zkontrolovat znovu</button></div>
    </div>

    <div class="grid">
      <div class="card col">
        <div class="section-title">Otisk klíče</div>
        <p class="small muted">Na všech zařízeních jednoho účtu musí být stejný (v aplikaci: Synchronizace → Zabezpečení). Když se liší, zařízení nepoužívá stejný klíč.</p>
        <div class="fp"><Icon name="lock" /><code>{fingerprint}</code></div>
      </div>
      <div class="card col">
        <div class="section-title">Co server vidí</div>
        <b class="small"><Icon name="show" size={16} /> Vidí</b>
        <ul class="small"><li>e-mail účtu a názvy přihlášených zařízení</li><li>kolik je záznamů, jak jsou velké a kdy se změnily</li>
          <li>druh záznamu (účet, pohyb, kategorie…) a náhodné identifikátory</li><li>IP adresu při připojení</li></ul>
        <b class="small"><Icon name="hide" size={16} /> Nevidí</b>
        <ul class="small"><li>částky, názvy, kategorie, poznámky, osoby ani dluhy</li><li>účtenky a přílohy (šifrují se stejně)</li><li>heslo ani klíč pro obnovení</li></ul>
      </div>
    </div>

    <div class="card col pwcard">
      <div class="section-title">Změna hesla</div>
      <p class="small muted">Data ani klíč pro obnovení se nemění – jen se klíč trezoru znovu zabalí novým heslem. Ostatní zařízení server odhlásí.</p>
      <label class="field"><span>Současné heslo</span><input class="input" type="password" autocomplete="current-password" bind:value={pw.current} /></label>
      <label class="field"><span>Nové heslo</span><input class="input" type="password" autocomplete="new-password" bind:value={pw.next} /></label>
      <label class="field"><span>Nové heslo znovu</span><input class="input" type="password" autocomplete="new-password" bind:value={pw.again} /></label>
      {#if pwProblem}<span class="small err">{pwProblem}</span>{/if}
      {#if pwErr}<div class="banner err">{pwErr}</div>{/if}
      {#if pwMsg}<div class="banner ok">{pwMsg}</div>{/if}
      <div><button class="btn primary" disabled={pwBusy || !pw.current || !pw.next || !!pwProblem} onclick={changePassword}><Icon name="lock" />{pwBusy ? 'Měním…' : 'Změnit heslo'}</button></div>
    </div>
  {/if}
</div>

<style>
  .page { max-width: 1400px; gap: 14px; }
  .views button { flex: 1 0 auto; white-space: nowrap; padding: 8px 14px; }
  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 300px), 1fr)); gap: 14px; align-items: start; }
  .info { display: flex; justify-content: space-between; gap: 12px; padding: 4px 0; border-bottom: 1px solid var(--outline); }
  .info:last-of-type { border-bottom: 0; }
  .info span { color: var(--muted); }
  .bar { height: 6px; border-radius: 3px; background: var(--surface-3); overflow: hidden; }
  .bar i { display: block; height: 100%; background: var(--primary); }
  .lrow { display: flex; align-items: center; gap: 10px; padding: 7px 0; border-bottom: 1px solid var(--outline); }
  .lrow:last-child { border-bottom: 0; }
  .col0 { display: flex; flex-direction: column; min-width: 0; gap: 2px; }
  .conf { display: flex; flex-direction: column; gap: 2px; padding: 8px 0; border-bottom: 1px solid var(--outline); }
  code { font-family: ui-monospace, monospace; font-size: .85em; word-break: break-all; }
  .check { display: flex; gap: 12px; align-items: flex-start; padding: 6px 0; }
  .check > span:first-child { display: grid; place-items: center; width: 32px; height: 32px; border-radius: 50%; flex: none; background: var(--surface-2); }
  .ok { color: var(--primary); } .bad { color: var(--error); }
  .fp { display: flex; align-items: center; gap: 12px; padding: 14px; border-radius: 12px; background: var(--surface-2); color: var(--primary); }
  .fp code { font-size: 1rem; color: var(--text); }
  ul { margin: 2px 0 6px; padding-left: 22px; }
  .pwcard { max-width: 520px; }
  details summary { cursor: pointer; }
  .spin { display: inline-flex; animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
</style>
