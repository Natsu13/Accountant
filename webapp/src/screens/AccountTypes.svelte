<script lang="ts">
  import Pick from '../components/Pick.svelte'
  import Icon from '../components/Icon.svelte'
  // Typy účtů (AccountTypesScreen + AccountTypeEditScreen): název a vlastní pole (text, číslo, číslo účtu, datum, výběr).
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { slug, uniqueAlias, type AccountType, type FieldKind } from '../lib/finance'
  import { del, fieldsOf, put } from '../lib/records'

  const KINDS: Record<FieldKind, string> = { TEXT: 'Text', NUMBER: 'Číslo', ACCOUNT_NUMBER: 'Číslo účtu / IBAN', DATE: 'Datum', SELECT: 'Výběr ze seznamu' }
  let fin = $derived(app.fin!)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let existing = $derived(sel && sel !== 'novy' ? fin.typeById.get(sel) : undefined)

  interface Form { key: string | null; label: string; kind: FieldKind; options: string }
  let name = $state('')
  let fields = $state<Form[]>([])
  let error = $state<string | null>(null)
  let confirmDelete = $state(false)
  $effect(() => {
    const t = existing
    untrack(() => {
      name = t?.name ?? ''
      fields = (t?.fields ?? []).map((f) => ({ key: f.key, label: f.label, kind: f.kind, options: f.options.join('\n') }))
      error = null; confirmDelete = false
    })
  })
  let used = $derived(existing ? fin.accounts.filter((a) => a.typeId === existing!.uid).length : 0)

  function save() {
    error = !name.trim() ? 'Vyplň název' : fields.some((f) => !f.label.trim()) ? 'Každé pole musí mít název'
      : fields.some((f) => f.kind === 'SELECT' && !f.options.trim()) ? 'Pole s výběrem musí mít aspoň jednu možnost' : null
    if (error) return
    const taken = new Set(fields.map((f) => f.key).filter((k): k is string => !!k))
    const defs = fields.map((f) => {
      const key = f.key ?? uniqueAlias(slug(f.label), taken)
      taken.add(key)
      const options = f.kind === 'SELECT' ? [...new Set(f.options.split('\n').map((o) => o.trim()).filter(Boolean))] : []
      return { key, label: f.label.trim(), kind: f.kind, options }
    })
    const uid = put('account_types', existing?.uid, {
      ...fieldsOf('account_types', existing?.uid), name: name.trim(), icon: existing?.icon ?? 'other', fields: JSON.stringify(defs),
      sortOrder: existing?.sortOrder ?? Math.max(0, ...fin.types.map((t) => t.sortOrder)) + 1,
    })
    go('/typy/' + uid)
  }
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap">
      <button class="btn text" onclick={() => go('/ucty')}><Icon name="back" />Účty</button>
      <h1 class="grow">Typy účtů</h1>
      <button class="btn primary" onclick={() => go('/typy/novy')}><Icon name="add" />Nový typ</button>
    </div>
    {#each fin.types as t (t.uid)}
      <button class="list-row" class:sel={sel === t.uid} onclick={() => go('/typy/' + t.uid)}>
        <span class="grow ell">{t.name}</span>
        <span class="muted small">{t.fields.length ? t.fields.map((f) => f.label).join(', ') : 'bez vlastních polí'}</span>
      </button>
    {/each}
  </section>
  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit typ' : 'Nový typ účtu'}</h2>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/typy')}><Icon name="close" /></button></div>
      <label class="field"><span>Název</span><input class="input" bind:value={name} /></label>
      <div class="section-title">Vlastní pole</div>
      {#each fields as f, i}
        <div class="card col fieldbox">
          <div class="row">
            <input class="input grow" placeholder="Název pole" bind:value={f.label} />
            <button class="icon-btn" aria-label="Odebrat pole" onclick={() => fields.splice(i, 1)}><Icon name="close" /></button>
          </div>
          <Pick value={f.kind} onchange={(v) => (f.kind = v as FieldKind)} options={Object.entries(KINDS).map(([k, l]) => ({ value: k, label: l }))} />
          {#if f.kind === 'SELECT'}<textarea class="input" rows="3" placeholder="Možnosti (každá na nový řádek)" bind:value={f.options}></textarea>{/if}
        </div>
      {/each}
      <button class="btn" onclick={() => fields.push({ key: null, label: '', kind: 'TEXT', options: '' })}><Icon name="add" />Přidat pole</button>
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row">
        <button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
      </div>
      {#if confirmDelete && existing}
        <div class="banner err col">
          {#if used}<span>Typ „{existing.name}“ používá {used} účtů. Nejdřív jim změň typ.</span>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="check" />OK</button>
          {:else}<span>Typ „{existing.name}“ se smaže.</span>
            <div class="row"><button class="btn danger" onclick={() => { del('account_types', existing!.uid); go('/typy') }}><Icon name="delete" />Smazat</button>
              <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div>{/if}
        </div>
      {/if}
    </section>
  {/if}
</div>

<style>.fieldbox { padding: 10px; background: var(--surface-2); }</style>
