<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Editor účtu (AccountEditScreen): typ a jeho vlastní pole, měna, počáteční zůstatek výrazem, barvy kalendáře, skupina.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { isValidAlias, jsonCol, slug, uniqueAlias, type Account } from '../lib/finance'
  import { evaluateAmount } from '../lib/calc'
  import { ALL_CURRENCIES, COMMON, symbol, toInput } from '../lib/money'
  import { PALETTE } from '../lib/ui'
  import { b, del, fieldsOf, put } from '../lib/records'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'

  let { existing }: { existing?: Account } = $props()
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  const e = untrack(() => existing)
  const f0 = e?.f ?? {}
  let name = $state(e?.name ?? '')
  let alias = $state(e?.alias ?? '')
  let aliasEdited = $state(!!e)
  let typeId = $state<string | null>(e?.typeId ?? untrack(() => app.fin!.types[0]?.uid ?? null))
  let currency = $state(e?.currency ?? untrack(() => app.settings!.defaultCurrency))
  let initial = $state(e ? ((f0.initialExpression as string) || toInput(e.initialBalance, e.currency, untrack(() => app.settings!.decimalComma))) : '0')
  let color = $state(e?.color ?? PALETTE[5])
  let inOverview = $state(e?.inOverview ?? true)
  const lim = (k: string) => (f0[k] == null ? '' : toInput(Number(f0[k]), e!.currency, untrack(() => app.settings!.decimalComma)))
  let redBelow = $state(lim('redBelow'))
  let greenAbove = $state(lim('greenAbove'))
  let archived = $state(e?.archived ?? false)
  let groupName = $state(e?.groupName ?? '')
  let note = $state(e?.note ?? '')
  let values = $state<Record<string, string>>({ ...jsonCol<Record<string, string>>(f0, 'fieldValues', {}) })
  let error = $state<string | null>(null)
  let aliasError = $state<string | null>(null)
  let confirmDelete = $state(false)

  $effect(() => { if (!aliasEdited) alias = uniqueAlias(slug(name) || 'ucet', untrack(() => fin.allAliases())) })
  let type = $derived(typeId ? fin.typeById.get(typeId) : undefined)
  let currencies = $derived([...new Set([...COMMON, ...ALL_CURRENCIES])])
  let groups = $derived([...new Set(fin.accounts.map((a) => a.groupName).filter((g) => g.trim() && g !== groupName.trim()))].sort())
  let ctx = $derived(app.ctx!)
  let initialEval = $derived(evaluateAmount(initial, currency, ctx))
  let txCount = $derived(e ? fin.txs.filter((t) => t.accountId === e.uid || t.toAccountId === e.uid).length : 0)

  function save() {
    aliasError = null
    error = !name.trim() ? 'Vyplň název' : !type ? 'Vyber typ účtu' : !alias.trim() ? 'Vyplň ID'
      : initialEval.error ? `Počáteční zůstatek: ${initialEval.error}`
      : evaluateAmount(redBelow, currency, ctx).error || evaluateAmount(greenAbove, currency, ctx).error ? 'Zkontroluj hranice barev' : null
    if (error) return
    if (!isValidAlias(alias)) { aliasError = 'ID smí obsahovat jen písmena, číslice a _'; return }
    if (alias !== e?.alias && fin.allAliases().has(alias)) { aliasError = `ID @${alias} už používá jiný záznam`; return }
    const keys = new Set(type!.fields.map((x) => x.key))
    const fv = Object.fromEntries(Object.entries(values).filter(([k, v]) => keys.has(k) && v.trim()))
    const uid = put('accounts', e?.uid, {
      ...fieldsOf('accounts', e?.uid),
      alias, name: name.trim(), typeId, currency, color: color | 0, icon: e?.icon ?? null,
      initialBalance: initialEval.minor ?? 0, initialExpression: initial, inOverview: b(inOverview),
      redBelow: evaluateAmount(redBelow, currency, ctx).minor, greenAbove: evaluateAmount(greenAbove, currency, ctx).minor,
      fieldValues: JSON.stringify(fv), note: note.trim(), archived: b(archived), groupName: groupName.trim(),
      sortOrder: e?.sortOrder ?? Math.max(0, ...fin.accounts.map((a) => a.sortOrder)) + 1, createdAt: (f0.createdAt as number) ?? Date.now(),
    })
    go('/ucty/' + uid)
  }

  /** Smaže účet i s pohyby (repo.deleteAccount) a jejich položkami. */
  function remove() {
    for (const t of fin.txs) if (t.accountId === e!.uid || t.toAccountId === e!.uid) {
      for (const i of fin.itemsByTx.get(t.uid) ?? []) del('transaction_items', i.uid)
      del('transactions', t.uid)
    }
    for (const g of app.vault!.all('goals')) if (g.fields.accountId === e!.uid) del('goals', g.uid)
    del('accounts', e!.uid)
    go('/ucty')
  }
</script>

<div class="col">
  <div class="row">
    <h2 class="grow">{e ? 'Upravit účet' : 'Nový účet'}</h2>
    <button class="icon-btn" aria-label="Zavřít" onclick={() => go(e ? '/ucty/' + e.uid : '/ucty')}><Icon name="close" /></button>
  </div>
  <label class="field"><span>Název</span><input class="input" bind:value={name} /></label>
  <label class="field"><span>ID pro výpočty</span>
    <input class="input" class:bad={!!aliasError} value={alias} oninput={(ev) => { alias = ev.currentTarget.value.trim(); aliasEdited = true }} />
    <span class="hint" class:err={!!aliasError}>{aliasError ?? `Ve výpočtech @${alias || '…'} = zůstatek účtu`}</span>
  </label>
  <Pick label="Typ účtu" options={fin.types.map((t) => ({ value: t.uid as string | null, label: t.name }))} value={typeId} onchange={(v) => (typeId = v)} />
  {#each type?.fields ?? [] as fd}
    {#if fd.kind === 'SELECT'}
      <label class="field"><span>{fd.label}</span>
        <Pick value={values[fd.key] ?? ''} onchange={(v) => (values[fd.key] = v)} options={[{ value: '', label: '—' }, ...fd.options.map((o) => ({ value: o, label: o }))]} /></label>
    {:else}
      <label class="field"><span>{fd.label}</span>
        <input class="input" type={fd.kind === 'DATE' ? 'date' : 'text'} inputmode={fd.kind === 'NUMBER' ? 'decimal' : undefined}
          value={values[fd.key] ?? ''} oninput={(ev) => (values[fd.key] = ev.currentTarget.value)} /></label>
    {/if}
  {/each}
  <label class="field"><span>Měna</span>
    <Pick value={currency} onchange={(v) => (currency = v)} options={currencies.map((c) => ({ value: c, label: `${c} (${symbol(c)})` }))} /></label>
  <AmountField bind:value={initial} {currency} label="Počáteční zůstatek" allowNegative />
  <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
  <label class="switch"><input type="checkbox" bind:checked={inOverview} /> Zobrazit v přehledu a kalendáři</label>
  <div class="muted small">Barvy v kalendáři (nepovinné)</div>
  <AmountField bind:value={redBelow} {currency} label="Červená pod" allowNegative hint="Prázdné = bez vlastní hranice" />
  <AmountField bind:value={greenAbove} {currency} label="Zelená nad" allowNegative hint="Mezi hranicemi přechod do oranžové" />
  {#if e}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovaný</label>{/if}
  <label class="field"><span>Skupina (nepovinné)</span><input class="input" bind:value={groupName} />
    <span class="hint">Pro seskupení v seznamu účtů, např. Spoření nebo Rodina</span></label>
  {#if groups.length}<div class="chips">{#each groups as g}<button class="chip" onclick={() => (groupName = g)}>{g}</button>{/each}</div>{/if}
  <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
  {#if error}<p class="err">{error}</p>{/if}
  <div class="row">
    <button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
    {#if e}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
  </div>
  {#if confirmDelete && e}
    <div class="banner err col">
      <span>Smaže se účet „{e.name}“{txCount ? ` i s ${txCount} pohyby` : ''}. Nejde to vrátit. Pokud ho jen nechceš vidět, zapni „Archivovaný“.</span>
      <div class="row"><button class="btn danger" onclick={remove}><Icon name="delete" />Smazat</button><button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div>
    </div>
  {/if}
</div>
