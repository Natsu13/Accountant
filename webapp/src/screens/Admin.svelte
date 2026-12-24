<script lang="ts">
  // Správa serveru (jen admin): přehled, oznámení, registrace, uživatelé (místo, kvóta, blokace), pozvánky, přihlášení.
  // Obsah dat je šifrovaný – správce vidí jen čísla a e-maily.
  import Icon from '../components/Icon.svelte'
  import DeployToken from '../components/DeployToken.svelte'
  import ServerUpdate from '../components/ServerUpdate.svelte'
  import TaxYears from './TaxYears.svelte'
  import { app, go } from '../lib/state.svelte'
  import { formatDateTime } from '../lib/dates'
  import { ApiError } from '../lib/api'

  let { tab }: { tab: 'prehled' | 'uzivatele' | 'pozvanky' | 'prihlaseni' | 'dane' } = $props()
  let api = $derived(app.session!.api)

  const fix = (v: number, d: number) => { const t = v.toFixed(d); return app.settings?.decimalComma === false ? t : t.replace('.', ',') }
  const bytes = (n: number) => n < 1024 ? `${n} B` : n < 1024 ** 2 ? `${fix(n / 1024, 1)} kB` : n < 1024 ** 3 ? `${fix(n / 1024 ** 2, 1)} MB` : `${fix(n / 1024 ** 3, 2)} GB`
  const plural = (n: number, one: string, few: string, many: string) => `${n} ${n === 1 ? one : n >= 2 && n <= 4 ? few : many}`
  const ts = (s: number | null) => (s ? formatDateTime(s * 1000) : '—')
  const ago = (s: number) => {
    const d = Math.max(0, Date.now() / 1000 - s)
    return d < 3600 ? `${Math.floor(d / 60)} min` : d < 86400 ? `${Math.floor(d / 3600)} h` : `${Math.floor(d / 86400)} d ${Math.floor((d % 86400) / 3600)} h`
  }
  const errText = (e: unknown) => e instanceof ApiError ? (e.code === 'forbidden' ? 'Na tohle nemáš oprávnění.' : e.message) : e instanceof TypeError ? 'Server není dostupný.' : String(e)

  let ov = $state<any>(null), users = $state<any[]>([]), invites = $state<any[]>([]), logins = $state<any[]>([])
  let error = $state<string | null>(null), notice = $state<string | null>(null), busy = $state(false)
  async function load() {
    error = null
    try {
      if (tab === 'prehled') { ov = await api.adminOverview(); message = ov.message ?? ''; level = ov.messageLevel ?? 'info' }
      else if (tab === 'uzivatele') { ov ??= await api.adminOverview(); users = (await api.adminUsers()).users }
      else if (tab === 'pozvanky') { ov ??= await api.adminOverview(); invites = (await api.adminInvites()).invites }
      else if (tab === 'prihlaseni') logins = (await api.adminLogins()).logins
    } catch (e) { error = errText(e) }
  }
  $effect(() => { void tab; notice = null; load() })

  async function act(fn: () => Promise<unknown>, done?: string) {
    busy = true; error = null; notice = null
    try { await fn(); if (done) notice = done; await load() } catch (e) { error = errText(e) } finally { busy = false }
  }

  // ---------- přehled ----------
  let message = $state(''), level = $state('info')
  let messageChanged = $derived(message.trim() !== (ov?.message ?? '') || (message.trim() !== '' && level !== (ov?.messageLevel ?? 'info')))
  const saveMessage = () => act(async () => { await api.adminSettings({ message, messageLevel: level }); await app.refreshServer() }, message.trim() ? 'Oznámení uloženo – uvidí ho všichni po přihlášení nebo obnovení stránky.' : 'Oznámení smazáno.')
  const setRegistration = (r: string) => act(() => api.adminSettings({ registration: r }), 'Registrace změněna.')
  const setFiles = (on: boolean) => act(async () => { await api.adminSettings({ files: on }); await app.refreshServer() }, on ? 'Nahrávání souborů zapnuto.' : 'Nahrávání souborů vypnuto – synchronizují se jen data.')
  const REG: Record<string, string> = { open: 'Otevřená', invite: 'Jen s pozvánkou', closed: 'Zavřená' }

  // ---------- uživatelé ----------
  let usedTotal = $derived(users.reduce((a, u) => a + u.usedBytes, 0))
  let quotaEdit = $state<number | null>(null), quotaVal = $state('')
  function editQuota(u: any) { quotaEdit = u.id; quotaVal = u.quotaMb == null ? '' : String(u.quotaMb) }
  function saveQuota(u: any) {
    const t = quotaVal.trim()
    const q = t === '' ? -1 : Number(t)
    if (!Number.isInteger(q) || q < -1) { error = 'Kvóta: celé číslo v MB, 0 = bez limitu, prázdné = výchozí.'; return }
    quotaEdit = null
    act(() => api.adminUser(u.id, { setQuota: true, quotaMb: q }), `Kvóta pro ${u.email} změněna.`)
  }
  const quotaLabel = (u: any) => u.quotaMb == null ? `výchozí (${ov?.defaultQuotaMb ? ov.defaultQuotaMb + ' MB' : 'bez limitu'})` : u.quotaMb === 0 ? 'bez limitu' : `${u.quotaMb} MB`
  let confirmDel = $state<number | null>(null), confirmText = $state('')

  // ---------- pozvánky ----------
  let invNote = $state(''), invDays = $state('14'), newCode = $state<string | null>(null)
  async function createInvite() {
    busy = true; error = null; newCode = null
    try { newCode = (await api.adminInviteCreate(invNote, Number(invDays) || 14)).code; invNote = ''; await load() } catch (e) { error = errText(e) } finally { busy = false }
  }
  let copied = $state(false)
  async function copy(t: string) { await navigator.clipboard.writeText(t); copied = true; setTimeout(() => (copied = false), 1500) }
  const KIND: Record<string, string> = { login: 'přihlášení', register: 'registrace', recover: 'obnova hesla', refresh: 'obnovení relace', totp: 'ověřovací kód', update: 'potvrzení heslem ve správě', deploy: 'nasazení tokenem' }
</script>

<div class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/nastaveni')}><Icon name="back" /></button><h1 class="grow">Správa serveru</h1>
    <button class="icon-btn" title="Obnovit" aria-label="Obnovit" onclick={load}><Icon name="sync" /></button></div>
  <div class="seg tabs">
    <button class:on={tab === 'prehled'} onclick={() => go('/sprava')}><Icon name="dashboard" size={16} />Přehled</button>
    <button class:on={tab === 'uzivatele'} onclick={() => go('/sprava/uzivatele')}><Icon name="people" size={16} />Uživatelé</button>
    <button class:on={tab === 'pozvanky'} onclick={() => go('/sprava/pozvanky')}><Icon name="add" size={16} />Pozvánky</button>
    <button class:on={tab === 'prihlaseni'} onclick={() => go('/sprava/prihlaseni')}><Icon name="history" size={16} />Přihlášení</button>
    <button class:on={tab === 'dane'} onclick={() => go('/sprava/dane')}><Icon name="file" size={16} />Daně</button>
  </div>
  {#if error}<p class="err">{error}</p>{/if}
  {#if notice}<p class="inc small">{notice}</p>{/if}

  {#if tab === 'prehled'}
    {#if ov}
      <div class="tiles">
        <div class="card tile"><span>Uživatelé</span><b>{ov.users}</b><small>aktivních za 24 h: {ov.activeUsers24h}{ov.blockedUsers ? ` · ${ov.blockedUsers} blokovaných` : ''}</small></div>
        <div class="card tile"><span>Data uživatelů</span><b>{bytes(ov.usedBytes)}</b><small>{plural(ov.records, 'záznam', 'záznamy', 'záznamů')} · {plural(ov.blobs, 'soubor', 'soubory', 'souborů')}</small></div>
        {#if ov.diskTotal > 0}<div class="card tile"><span>Volné místo na disku</span><b>{bytes(ov.diskFree)}</b><small>z {bytes(ov.diskTotal)}</small>
          <div class="bar"><i class:warn={ov.diskFree / ov.diskTotal < 0.1} style:width="{(1 - ov.diskFree / ov.diskTotal) * 100}%"></i></div></div>{/if}
        <div class="card tile"><span>Neúspěšná přihlášení</span><b class:err={ov.failedLogins24h > 20}>{ov.failedLogins24h}</b><small>za posledních 24 h</small></div>
      </div>
      <h2 class="section-title">Nastavení</h2>
      <div class="card opts">
        <div class="setrow">
          <div class="about"><b>Registrace</b>
            {#if ov.mode === 'multi'}
              <span>{ov.registration === 'open' ? 'Účet si založí kdokoli, kdo zná adresu serveru.' : ov.registration === 'invite' ? 'Účet jde založit jen s kódem ze záložky Pozvánky.' : 'Nikdo nový se nezaregistruje.'}
                {#if ov.registration !== ov.registrationConfig} V konfiguraci je „{REG[ov.registrationConfig]}“, platí nastavení odsud.{/if}</span>
            {:else}
              <span>Víc uživatelů povolíš v konfiguraci serveru: <code>mode = "multi"</code>.</span>
            {/if}</div>
          <div class="ctl">
            {#if ov.mode === 'multi'}
              <div class="seg">{#each Object.entries(REG) as [k, l]}<button class:on={ov.registration === k} disabled={busy} onclick={() => setRegistration(k)}>{l}</button>{/each}</div>
            {:else}<span>Jen jeden vlastník</span>{/if}
          </div>
        </div>
        <div class="setrow">
          <div class="about"><b>Účtenky a přílohy</b>
            <span>{ov.files ? 'Soubory se nahrávají na server a počítají se do kvóty.' : 'Synchronizují se jen data. Už nahrané soubory zůstanou ke stažení.'}
              {#if ov.files !== ov.filesConfig} V konfiguraci je „{ov.filesConfig ? 'zapnuto' : 'vypnuto'}“, platí nastavení odsud.{/if}</span></div>
          <div class="ctl"><div class="seg"><button class:on={ov.files} disabled={busy} onclick={() => setFiles(true)}>Synchronizovat</button><button class:on={!ov.files} disabled={busy} onclick={() => setFiles(false)}>Jen data</button></div></div>
        </div>
        <div class="setrow">
          <div class="about"><b>Oznámení pro uživatele</b><span>Ukáže se nahoře na webu všem přihlášeným. Prázdné = žádné.</span></div>
          <div class="ctl">
            <textarea class="input" rows="2" maxlength="1000" bind:value={message} aria-label="Oznámení pro uživatele" placeholder="Např. V sobotu 8–10 h bude server nedostupný."></textarea>
            <div class="seg"><button class:on={level === 'info'} onclick={() => (level = 'info')}>Informace</button><button class:on={level === 'warn'} onclick={() => (level = 'warn')}>Upozornění</button></div>
            <div class="acts"><button class="btn primary" disabled={busy || !messageChanged} onclick={saveMessage}><Icon name="save" />Uložit</button></div>
          </div>
        </div>
      </div>

      <h2 class="section-title">Aktualizace</h2>
      <div class="card opts">
        <ServerUpdate />
        <DeployToken />
      </div>

      <h2 class="section-title">O serveru</h2>
      <div class="card facts">
        <dl>
          <div><dt>Název</dt><dd>{ov.name}</dd></div>
          <div><dt>Verze</dt><dd>{ov.version} (API {ov.api})</dd></div>
          <div><dt>Režim</dt><dd>{ov.mode === 'multi' ? 'víc uživatelů' : 'jeden vlastník'}</dd></div>
          <div><dt>{ov.startedIsInstall ? 'Založen' : 'Běží od'}</dt><dd title={ago(ov.started)}>{ts(ov.started)}</dd></div>
          <div><dt>Systém</dt><dd>{ov.os} · {ov.runtime ?? `Python ${ov.python}`}</dd></div>
          <div><dt>Aktivní relace</dt><dd>{ov.sessions}</dd></div>
        </dl>
        <dl>
          <div><dt>Databáze</dt><dd>{bytes(ov.dbBytes)}</dd></div>
          <div><dt>Účtenky a přílohy</dt><dd>{bytes(ov.blobBytes)}</dd></div>
          <div><dt>Výchozí kvóta</dt><dd>{ov.defaultQuotaMb ? `${ov.defaultQuotaMb} MB na uživatele` : 'bez limitu'}</dd></div>
          <div><dt>Největší soubor</dt><dd>{ov.maxUploadMb} MB</dd></div>
          <div><dt>Platné pozvánky</dt><dd>{ov.invitesOpen}</dd></div>
          <div><dt>Složka dat</dt><dd class="path" title={ov.dataDir}>{ov.dataDir}</dd></div>
        </dl>
      </div>
    {:else if !error}<p class="muted">Načítám…</p>{/if}

  {:else if tab === 'uzivatele'}
    <p class="small muted">Celkem {plural(users.length, 'uživatel', 'uživatelé', 'uživatelů')}, {bytes(usedTotal)} dat. Obsah dat je šifrovaný, vidíš jen velikost a počty.</p>
    {#each users as u (u.id)}
      {@const pct = u.quotaBytes > 0 ? Math.min(100, (u.usedBytes / u.quotaBytes) * 100) : 0}
      <div class="card col user" class:blocked={u.blocked}>
        <div class="row wrap">
          <b class="grow ell">{u.email}</b>
          {#if u.me}<span class="chip">ty</span>{/if}
          {#if u.admin}<span class="chip on">správce</span>{/if}
          {#if u.totp}<span class="chip">2FA</span>{/if}
          {#if u.blocked}<span class="chip bad">zablokovaný</span>{/if}
        </div>
        <div class="row wrap small">
          <span class="grow"><b>{bytes(u.usedBytes)}</b>{u.quotaBytes > 0 ? ` z ${bytes(u.quotaBytes)}` : ''} · {plural(u.records, 'záznam', 'záznamy', 'záznamů')} · {plural(u.blobs, 'soubor', 'soubory', 'souborů')}</span>
          <span class="muted">naposledy {u.lastSeen || u.lastLogin ? ts(Math.max(u.lastSeen ?? 0, u.lastLogin ?? 0)) : 'nikdy'} · relací {u.sessions} · od {ts(u.created)}</span>
        </div>
        {#if u.quotaBytes > 0}<div class="bar"><i class:warn={pct > 90} style:width="{pct}%"></i></div>{/if}
        {#if quotaEdit === u.id}
          <div class="row wrap">
            <input class="input qin" inputmode="numeric" bind:value={quotaVal} placeholder="výchozí" aria-label="Kvóta v MB" />
            <span class="small muted grow">MB · 0 = bez limitu · prázdné = výchozí</span>
            <button class="btn" onclick={() => (quotaEdit = null)}>Zrušit</button><button class="btn primary" onclick={() => saveQuota(u)}>Uložit</button>
          </div>
        {:else if confirmDel === u.id}
          <div class="col dang">
            <span>Smazat <b>{u.email}</b> včetně všech dat a souborů? Nejde vrátit. Napiš e-mail pro potvrzení:</span>
            <div class="row wrap"><input class="input grow" bind:value={confirmText} placeholder={u.email} />
              <button class="btn" onclick={() => (confirmDel = null)}>Zrušit</button>
              <button class="btn danger" disabled={busy || confirmText.trim() !== u.email} onclick={() => { confirmDel = null; act(() => api.adminDeleteUser(u.id), `Uživatel ${u.email} smazán.`) }}><Icon name="delete" />Smazat</button></div>
          </div>
        {:else}
          <div class="row wrap uacts">
            <button class="btn text" onclick={() => editQuota(u)}><Icon name="tune" />Kvóta: {quotaLabel(u)}</button>
            {#if !u.me}
              <button class="btn text" disabled={busy} onclick={() => act(() => api.adminUser(u.id, { blocked: !u.blocked }), u.blocked ? `${u.email} odblokován.` : `${u.email} zablokován a odhlášen.`)}><Icon name={u.blocked ? 'check' : 'lock'} />{u.blocked ? 'Odblokovat' : 'Zablokovat'}</button>
              <button class="btn text" disabled={busy} onclick={() => act(() => api.adminUser(u.id, { admin: !u.admin }), u.admin ? 'Správa odebrána.' : `${u.email} je teď správce.`)}><Icon name="settings" />{u.admin ? 'Odebrat správu' : 'Udělat správcem'}</button>
              {#if u.sessions}<button class="btn text" disabled={busy} onclick={() => act(() => api.adminLogoutUser(u.id), `${u.email} odhlášen ze všech zařízení.`)}><Icon name="logout" />Odhlásit všude</button>{/if}
              <button class="btn text danger-text" onclick={() => { confirmDel = u.id; confirmText = '' }}><Icon name="delete" />Smazat</button>
            {/if}
          </div>
        {/if}
      </div>
    {/each}

  {:else if tab === 'pozvanky'}
    <div class="card col">
      <div class="section-title">Nová pozvánka</div>
      {#if ov && ov.registration !== 'invite'}<p class="small muted">Registrace je teď „{REG[ov.registration] ?? ov.registration}“ – pozvánky se používají jen v režimu „Jen s pozvánkou“ (Přehled).</p>{/if}
      <div class="row wrap">
        <input class="input grow" bind:value={invNote} placeholder="Poznámka (pro koho)" maxlength="200" />
        <label class="row small">Platí <input class="input days" inputmode="numeric" bind:value={invDays} /> dní</label>
        <button class="btn primary" disabled={busy} onclick={createInvite}><Icon name="add" />Vytvořit</button>
      </div>
      {#if newCode}
        <div class="code"><code>{newCode}</code><button class="btn" onclick={() => copy(newCode!)}><Icon name="copy" />{copied ? 'Zkopírováno' : 'Kopírovat'}</button></div>
        <p class="small muted">Kód pošli tomu, kdo se má zaregistrovat. Server si ho neukládá čitelně – teď ho vidíš naposledy.</p>
      {/if}
    </div>
    <div class="card list">
      {#each invites as i (i.id)}
        {@const state = i.usedBy ? 'použitá' : i.expires * 1000 < Date.now() ? 'propadlá' : 'platná'}
        <div class="lrow">
          <span class="grow col0"><span>{i.note || 'Bez poznámky'}</span><span class="small muted">vytvořena {ts(i.created)} · {i.usedBy ? `použil ${i.usedBy}` : `platí do ${ts(i.expires)}`}</span></span>
          <span class="chip" class:on={state === 'platná'}>{state}</span>
          {#if !i.usedBy}<button class="icon-btn" aria-label="Smazat pozvánku" disabled={busy} onclick={() => act(() => api.adminInviteDelete(i.id), 'Pozvánka smazána.')}><Icon name="delete" size={18} /></button>{/if}
        </div>
      {:else}<p class="muted small">Žádné pozvánky.</p>{/each}
    </div>

  {:else if tab === 'dane'}
    <TaxYears />

  {:else}
    <div class="card list">
      {#each logins as l, i (i)}
        <div class="lrow small">
          <span class:ok={l.ok} class:err={!l.ok}>{l.ok ? '✓' : '✗'}</span>
          <span class="grow col0"><span>{l.email ?? 'neznámý e-mail'} · {KIND[l.kind] ?? l.kind}</span><span class="muted">{ts(l.ts)} · {l.ip}</span></span>
        </div>
      {:else}<p class="muted small">Zatím žádná přihlášení.</p>{/each}
    </div>
  {/if}
</div>

<style>
  .page { max-width: 1400px; gap: 14px; container-type: inline-size; }
  .tiles { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 12px; }
  .tile { display: flex; flex-direction: column; gap: 2px; }
  .tile span { color: var(--muted); font-size: .85rem; }
  .tile b { font-size: 1.5rem; }
  .tile small { color: var(--muted); }
  h2.section-title { padding: 10px 4px 0; margin-bottom: -6px; }
  /* Řádky nastavení: vlevo co to je, vpravo ovládání ve stejně širokém sloupci (i v ServerUpdate a DeployToken) */
  .opts { padding: 0 20px; }
  .page :global(.setrow) { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 420px); gap: 12px 32px; align-items: center; padding: 18px 0; }
  .page :global(.setrow + .setrow) { border-top: 1px solid var(--outline); }
  .page :global(.setrow p) { margin: 0; }
  .page :global(.about) { display: flex; flex-direction: column; gap: 4px; align-self: start; padding-top: 6px; }
  .page :global(.about span) { color: var(--muted); font-size: .85rem; line-height: 1.45; }
  .page :global(.ctl) { display: flex; flex-direction: column; gap: 10px; min-width: 0; }
  .page :global(.ctl .seg button) { flex: 1 1 auto; white-space: nowrap; }
  .page :global(.acts) { display: flex; justify-content: flex-end; gap: 8px; }
  .facts { display: grid; grid-template-columns: 1fr 1fr; gap: 0 40px; padding: 8px 20px; }
  dl { margin: 0; min-width: 0; }
  dl div { display: flex; justify-content: space-between; gap: 16px; padding: 9px 0; }
  dl div + div { border-top: 1px solid var(--outline); }
  dt { color: var(--muted); flex: none; }
  dd { margin: 0; text-align: right; min-width: 0; overflow-wrap: anywhere; }
  dd.path { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; direction: rtl; unicode-bidi: plaintext; }
  @container (max-width: 700px) {
    .page :global(.setrow), .facts { grid-template-columns: minmax(0, 1fr); }
    .opts, .facts { padding-inline: 16px; }
    .page :global(.about) { padding-top: 0; }
    .facts dl + dl { border-top: 1px solid var(--outline); }
  }
  code { font-family: ui-monospace, monospace; font-size: .85em; }
  .bar { height: 6px; border-radius: 3px; background: var(--surface-3); overflow: hidden; margin-top: 4px; }
  .bar i { display: block; height: 100%; background: var(--primary); }
  .bar i.warn { background: var(--error); }
  .user { gap: 6px; }
  .user.blocked { opacity: .7; }
  .uacts { margin: 0 0 -6px -10px; gap: 0; }
  .chip.bad { color: var(--error); }
  .qin { width: 110px; }
  .days { width: 60px; }
  .dang { gap: 8px; padding: 10px; border-radius: 10px; background: var(--error-c); }
  :global(.danger-text) { color: var(--error) !important; }
  .code { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; padding: 12px; border-radius: 10px; background: var(--surface-2); }
  .code code { font-size: 1.2rem; letter-spacing: .05em; color: var(--primary); }
  .list { padding: 6px 12px; }
  .lrow { display: flex; align-items: center; gap: 10px; padding: 7px 0; border-bottom: 1px solid var(--outline); }
  .lrow:last-child { border-bottom: 0; }
  .col0 { display: flex; flex-direction: column; min-width: 0; gap: 2px; }
  .ok { color: var(--primary); }
  @media (max-width: 560px) { .tabs :global(.ic) { display: none; } .tabs button { padding-inline: 4px; font-size: .85rem; } }
</style>
