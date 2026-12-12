<script lang="ts">
  import Pick from '../components/Pick.svelte'
  import Icon from '../components/Icon.svelte'
  // Účty (AccountsScreen + AccountDetailScreen): seskupení a řazení jako v aplikaci, součty skupin, detail s pohyby.
  import { app, go } from '../lib/state.svelte'
  import { jsonCol, type Account } from '../lib/finance'
  import { formatMoney, fromMinor, toInput } from '../lib/money'
  import { convert } from '../lib/calc'
  import { css } from '../lib/ui'
  import { setSetting } from '../lib/records'
  import TxRow from '../components/TxRow.svelte'
  import AccountEditor from './AccountEditor.svelte'
  import AdjustBalance from './AdjustBalance.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  let mode = $derived(sel === 'novy' ? 'new' : parts[3] === 'upravit' ? 'edit' : sel ? 'detail' : null)
  let showArchived = $state(false)
  let adjusting = $state(false)

  const GROUPS: Record<string, string> = { NONE: 'Bez seskupení', TYPE: 'Podle typu', CURRENCY: 'Podle měny', CUSTOM: 'Vlastní skupiny', BANK: 'Podle banky' }
  const SORTS: Record<string, string> = { CUSTOM: 'Vlastní pořadí', NAME: 'Podle názvu', BALANCE_DESC: 'Zůstatek sestupně', BALANCE_ASC: 'Zůstatek vzestupně' }

  function inDefault(a: Account): number {
    const v = fromMinor(fin.balance(a.uid), a.currency)
    try { return convert(v, a.currency, s.defaultCurrency, app.rates).toNumber() } catch { return v.toNumber() }
  }
  let active = $derived(fin.accounts.filter((a) => !a.archived))
  let sorted = $derived.by(() => {
    const l = [...active]
    if (s.accountSort === 'NAME') l.sort((a, b) => a.name.localeCompare(b.name, 'cs'))
    else if (s.accountSort === 'BALANCE_DESC') l.sort((a, b) => inDefault(b) - inDefault(a))
    else if (s.accountSort === 'BALANCE_ASC') l.sort((a, b) => inDefault(a) - inDefault(b))
    else l.sort((a, b) => a.sortOrder - b.sortOrder || a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
    return l
  })
  function bankOf(a: Account): string {
    const t = a.typeId ? fin.typeById.get(a.typeId) : undefined
    const sel = t?.fields.find((f) => f.kind === 'SELECT' && f.key === 'banka') ?? t?.fields.find((f) => f.kind === 'SELECT')
    const v = sel ? jsonCol<Record<string, string>>(a.f, 'fieldValues', {})[sel.key] : null
    return v?.trim() ? v : 'Bez banky'
  }
  function groupBy(key: (a: Account) => string, last: string | null): [string, Account[]][] {
    const m = new Map<string, Account[]>()
    for (const a of sorted) { const k = key(a); (m.get(k) ?? m.set(k, []).get(k)!).push(a) }
    return [...m].sort((x, y) => (x[0] === last ? 1 : 0) - (y[0] === last ? 1 : 0) || x[0].toLowerCase().localeCompare(y[0].toLowerCase(), 'cs'))
  }
  let groups = $derived.by((): [string, Account[]][] => {
    switch (s.accountGroup) {
      case 'NONE': return [['', sorted]]
      case 'CURRENCY': return groupBy((a) => a.currency, null)
      case 'CUSTOM': return groupBy((a) => a.groupName.trim() || 'Bez skupiny', 'Bez skupiny')
      case 'BANK': return groupBy(bankOf, 'Bez banky')
      default: return fin.types.map((t) => [t.name, sorted.filter((a) => a.typeId === t.uid)] as [string, Account[]])
    }
  })
  let nonEmpty = $derived(groups.filter((g) => g[1].length))
  const total = (l: Account[]) => fin.total(l, s.defaultCurrency, app.rates)
  let archived = $derived(fin.accounts.filter((a) => a.archived))

  let acc = $derived(sel && mode !== 'new' ? fin.accountById.get(sel) : undefined)
  let accTxs = $derived(acc ? fin.txs.filter((t) => t.accountId === acc!.uid || t.toAccountId === acc!.uid) : [])
  let accType = $derived(acc?.typeId ? fin.typeById.get(acc.typeId) : undefined)
  let values = $derived(acc ? jsonCol<Record<string, string>>(acc.f, 'fieldValues', {}) : {})
  let limit = $state(100)
</script>

<div class="split" class:editing={mode != null}>
  <section class="list col">
    <div class="row wrap">
      <h1 class="grow">Účty</h1>
      <button class="btn" onclick={() => go('/import-banky')}><Icon name="upload" />Import z banky</button>
      <button class="btn" onclick={() => go('/typy')}><Icon name="category" />Typy účtů</button>
      <button class="btn primary" onclick={() => go('/ucty/novy')}><Icon name="add" />Nový účet</button>
    </div>
    <div class="row wrap">
      <Pick wide={false} ariaLabel="Seskupení" value={s.accountGroup} onchange={(v) => setSetting('accountGroup', v)} options={Object.entries(GROUPS).map(([k, l]) => ({ value: k, label: l }))} />
      <Pick wide={false} ariaLabel="Řazení" value={s.accountSort} onchange={(v) => setSetting('accountSort', v)} options={Object.entries(SORTS).map(([k, l]) => ({ value: k, label: l }))} />
    </div>
    {#if !active.length}<p class="muted">Zatím žádný účet.</p>{/if}
    {#each nonEmpty as [name, list]}
      {#if name}
        {@const t = total(list)}
        <div class="section-title row"><span class="grow">{name}</span><span class="num">{formatMoney(t.sum, s.defaultCurrency, comma)}{t.missing.length ? ' *' : ''}</span></div>
      {/if}
      {#each list as a (a.uid)}
        <button class="list-row" class:sel={sel === a.uid} onclick={() => go('/ucty/' + a.uid)}>
          <span class="dot" style:background={css(a.color)}></span>
          <span class="grow col0"><span class="ell">{a.name}</span>
            <span class="muted small ell">@{a.alias}{a.inOverview ? '' : ' · mimo přehled'}{a.groupName && s.accountGroup !== 'CUSTOM' ? ' · ' + a.groupName : ''}</span></span>
          <span class="num" class:err={fin.balance(a.uid) < 0}>{formatMoney(fin.balance(a.uid), a.currency, comma)}</span>
        </button>
      {/each}
    {/each}
    {#if active.length}
      {@const t = total(active.filter((a) => a.inOverview))}
      <div class="card row"><span class="grow">Celkem v přehledu</span><b class="num">{formatMoney(t.sum, s.defaultCurrency, comma)}</b></div>
      {#if t.missing.length}<p class="muted small">* Bez kurzu: {t.missing.join(', ')}</p>{/if}
    {/if}
    {#if archived.length}
      <button class="btn text" onclick={() => (showArchived = !showArchived)}>{showArchived ? 'Skrýt' : 'Zobrazit'} archivované ({archived.length})</button>
      {#if showArchived}
        {#each archived as a (a.uid)}
          <button class="list-row" class:sel={sel === a.uid} onclick={() => go('/ucty/' + a.uid)}>
            <span class="dot" style:background={css(a.color)}></span><span class="grow ell muted">{a.name}</span>
            <span class="num muted">{formatMoney(fin.balance(a.uid), a.currency, comma)}</span>
          </button>
        {/each}
      {/if}
    {/if}
  </section>

  {#if mode === 'new' || mode === 'edit'}
    <section class="editor card">
      {#key sel}<AccountEditor existing={mode === 'edit' ? acc : undefined} />{/key}
    </section>
  {:else if mode === 'detail'}
    <section class="editor card col">
      {#if !acc}
        <p class="muted">Účet neexistuje.</p>
      {:else}
        <div class="row">
          <span class="dot" style:background={css(acc.color)}></span>
          <h2 class="grow ell">{acc.name}</h2>
          <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/ucty')}><Icon name="close" /></button>
        </div>
        <div class="muted small">@{acc.alias} · {accType?.name ?? 'bez typu'} · {acc.currency}{acc.archived ? ' · archivovaný' : ''}</div>
        <div class="big num" class:err={fin.balance(acc.uid) < 0}>{formatMoney(fin.balance(acc.uid), acc.currency, comma)}</div>
        {#if acc.currency !== s.defaultCurrency}
          <div class="muted small num">≈ {(() => { try { return formatMoney(fin.total([acc!], s.defaultCurrency, app.rates).sum, s.defaultCurrency, comma) } catch { return '' } })()}</div>
        {/if}
        {#if accType?.fields.length}
          <div class="col0">
            {#each accType.fields as f}
              {#if values[f.key]}<div class="row small"><span class="muted">{f.label}</span><span class="right sel-text">{values[f.key]}</span></div>{/if}
            {/each}
          </div>
        {/if}
        {#if acc.note}<p class="small">{acc.note}</p>{/if}
        <div class="muted small">Počáteční zůstatek {formatMoney(acc.initialBalance, acc.currency, comma)}</div>
        <div class="row wrap">
          <button class="btn" onclick={() => go(`/ucty/${acc!.uid}/upravit`)}><Icon name="edit" />Upravit</button>
          <button class="btn" onclick={() => (adjusting = true)}><Icon name="tune" />Opravit zůstatek</button>
          <button class="btn" onclick={() => { sessionStorage.setItem('tx.account', acc!.uid); go('/pohyby') }}>Pohyby</button>
        </div>
        {#if adjusting}<AdjustBalance account={acc} onclose={() => (adjusting = false)} />{/if}
        <div class="section-title">Pohyby ({accTxs.length})</div>
        {#if !accTxs.length}<p class="muted small">Žádné pohyby.</p>{/if}
        {#each accTxs.slice(0, limit) as t (t.uid)}
          <TxRow {t} {fin} {comma} perspective={acc.uid} onclick={() => go('/pohyby/' + t.uid)} />
        {/each}
        {#if accTxs.length > limit}<button class="btn text" onclick={() => (limit += 200)}><Icon name="expand" />Zobrazit další</button>{/if}
      {/if}
    </section>
  {/if}
</div>

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .big { font-size: 1.7rem; font-weight: 600; }
  .sel-text { user-select: all; }
</style>
