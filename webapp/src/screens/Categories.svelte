<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Kategorie (CategoriesScreen + CategoryEditScreen): výdaje / příjmy, dvě úrovně, barva, měsíční rozpočet.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { formatMoney, toInput } from '../lib/money'
  import { css, PALETTE } from '../lib/ui'
  import { del, fieldsOf, put } from '../lib/records'
  import Pick from '../components/Pick.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'

  type Kind = 'EXPENSE' | 'INCOME'
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let parts = $derived(app.route.split('/'))
  let sel = $derived(parts[2] ?? null)
  let existing = $derived(sel && sel !== 'novy' ? fin.categoryById.get(sel) : undefined)
  let listKind = $state<Kind>((sessionStorage.getItem('cat.kind') as Kind) || 'EXPENSE')
  $effect(() => sessionStorage.setItem('cat.kind', listKind))

  let name = $state('')
  let kind = $state<Kind>('EXPENSE')
  let parentId = $state<string | null>(null)
  let color = $state(PALETTE[0])
  let budget = $state('')
  let error = $state<string | null>(null)
  let confirmDelete = $state(false)
  $effect(() => {
    const c = existing, isNew = sel === 'novy'
    untrack(() => {
      name = c?.name ?? ''; kind = c?.kind ?? listKind; parentId = c?.parentId ?? (isNew ? null : null)
      color = c?.color ?? PALETTE[0]; error = null; confirmDelete = false
      budget = c?.budget != null ? toInput(c.budget, c.budgetCurrency ?? s.defaultCurrency, s.decimalComma) : ''
    })
  })
  let budgetCurrency = $derived(existing?.budgetCurrency ?? s.defaultCurrency)
  let hasChildren = $derived(!!existing && fin.categories.some((c) => c.parentId === existing!.uid))
  let parents = $derived(fin.categories.filter((c) => c.kind === kind && !c.parentId && c.uid !== existing?.uid))

  function save() {
    error = null
    if (!name.trim()) { error = 'Vyplň název'; return }
    let budgetMinor: number | null = null
    if (kind === 'EXPENSE' && budget.trim()) {
      budgetMinor = evaluateAmount(budget, budgetCurrency, app.ctx!).minor
      if (budgetMinor == null) { error = 'Rozpočet není platná částka'; return }
    }
    const b = budgetMinor != null && budgetMinor > 0 ? budgetMinor : null
    const uid = put('categories', existing?.uid, {
      ...fieldsOf('categories', existing?.uid), name: name.trim(), parentId: hasChildren ? null : parentId, color: color | 0, kind,
      sortOrder: existing?.sortOrder ?? 0, budget: b, budgetCurrency: b != null ? budgetCurrency : null,
    })
    listKind = kind
    go('/kategorie/' + uid)
  }

  /** repo.deleteCategory: pohyby a položky ztratí kategorii, podkategorie se přesunou nahoru. */
  function remove() {
    const id = existing!.uid
    for (const t of fin.txs) if (t.categoryId === id) put('transactions', t.uid, { ...fieldsOf('transactions', t.uid), categoryId: null })
    for (const i of fin.items) if (i.categoryId === id) put('transaction_items', i.uid, { ...fieldsOf('transaction_items', i.uid), categoryId: null })
    for (const c of fin.categories) if (c.parentId === id) put('categories', c.uid, { ...fieldsOf('categories', c.uid), parentId: null })
    del('categories', id)
    go('/kategorie')
  }
  let used = $derived(existing ? fin.txs.filter((t) => t.categoryId === existing!.uid).length : 0)
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col cats">
    <div class="row wrap">
      <h1 class="grow">Kategorie</h1>
      <button class="btn primary" onclick={() => go('/kategorie/novy')}><Icon name="add" />Nová kategorie</button>
    </div>
    <div class="seg kinds">
      <button class:on={listKind === 'EXPENSE'} onclick={() => (listKind = 'EXPENSE')}>Výdaje</button>
      <button class:on={listKind === 'INCOME'} onclick={() => (listKind = 'INCOME')}>Příjmy</button>
    </div>
    <div class="both">
      {#each [['EXPENSE', 'Výdaje'], ['INCOME', 'Příjmy']] as [Kind, string][] as [k, label] (k)}
        <div class="group" class:off={listKind !== k}>
          <h2 class="section-title">{label}</h2>
          {#each fin.categoryTree(k) as c (c.uid)}
            <button class="list-row" class:sel={sel === c.uid} class:sub={!!c.parentId} onclick={() => go('/kategorie/' + c.uid)}>
              <span class="dot" style:background={css(c.color)}></span>
              <span class="grow ell">{c.name}</span>
              {#if c.budget != null}<span class="muted small num">rozpočet {formatMoney(c.budget, c.budgetCurrency ?? s.defaultCurrency, s.decimalComma)}</span>{/if}
            </button>
          {/each}
          {#if !fin.categoryTree(k).length}<p class="muted">Žádné kategorie.</p>{/if}
        </div>
      {/each}
    </div>
  </section>
  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit kategorii' : 'Nová kategorie'}</h2>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/kategorie')}><Icon name="close" /></button></div>
      <label class="field"><span>Název</span><input class="input" bind:value={name} /></label>
      <div class="seg">
        <button class:on={kind === 'EXPENSE'} onclick={() => { kind = 'EXPENSE'; parentId = null }}>Výdaje</button>
        <button class:on={kind === 'INCOME'} onclick={() => { kind = 'INCOME'; parentId = null }}>Příjmy</button>
      </div>
      {#if hasChildren}<p class="muted small">Má podkategorie, nemůže být sama podkategorií.</p>
      {:else}
        <Pick label="Nadřazená kategorie" value={parentId} onchange={(v) => (parentId = v)}
          options={[{ value: null as string | null, label: 'Žádná (hlavní kategorie)' }, ...parents.map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color }))]} />
      {/if}
      {#if kind === 'EXPENSE'}
        <AmountField bind:value={budget} currency={budgetCurrency} label="Měsíční rozpočet (nepovinné)" hint="Prázdné = bez rozpočtu" />
      {/if}
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row">
        <button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
      </div>
      {#if confirmDelete && existing}
        <div class="banner err col">
          <span>Kategorie „{existing.name}“ se smaže.{used ? ` ${used} pohybů zůstane bez kategorie.` : ''}{hasChildren ? ' Podkategorie se stanou hlavními.' : ''}</span>
          <div class="row"><button class="btn danger" onclick={remove}><Icon name="delete" />Smazat</button><button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div>
        </div>
      {/if}
    </section>
  {/if}
</div>

<style>
  .list-row.sub { padding-left: 34px; }
  .cats { container-type: inline-size; }
  .both { display: grid; gap: 14px; align-items: start; }
  .group { display: flex; flex-direction: column; gap: 10px; min-width: 0; }
  .group .section-title { display: none; }
  .off { display: none; }
  /* Vejdou se vedle sebe: taby nejsou potřeba. */
  @container (min-width: 640px) {
    .kinds { display: none; }
    .both { grid-template-columns: 1fr 1fr; }
    .group { display: flex; }
    .group .section-title { display: block; }
  }
</style>
