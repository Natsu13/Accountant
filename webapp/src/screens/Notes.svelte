<script lang="ts">
  import Icon from '../components/Icon.svelte'
  import NoteEditor from '../components/NoteEditor.svelte'
  // Poznámky (NotesScreen + NoteEditScreen): počítání po řádcích (proměnné, měny, @id, $součty), připnutí, automatické ukládání.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateDocument } from '../lib/calc'
  import { formatAmount } from '../lib/money'
  import { formatDateTime } from '../lib/dates'
  import { matchesQuery } from '../lib/ui'
  import { del, fieldsOf, put } from '../lib/records'

  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let query = $state('')
  let notes = $derived([...fin.notes].sort((a, b) => Number(b.pinned) - Number(a.pinned) || Number(b.f.updatedAt ?? 0) - Number(a.f.updatedAt ?? 0))
    .filter((n) => matchesQuery(query, n.title, n.content)))

  // ---------- editor ----------
  let uid = $state<string | null>(null)
  let title = $state(''), content = $state(''), pinned = $state(false)
  let dirty = $state(false), confirmDelete = $state(false)
  $effect(() => {
    const id = sel
    untrack(() => {
      if (id && id === uid) return // právě uložená nová poznámka dostala uid – nic nenačítat
      flush()
      const n = id && id !== 'nova' ? fin.notes.find((x) => x.uid === id) : undefined
      uid = n?.uid ?? null; title = n?.title ?? ''; content = n?.content ?? ''; pinned = n?.pinned ?? false
      dirty = false; confirmDelete = false
    })
  })
  function flush() {
    if (!dirty || (!uid && !title.trim() && !content.trim())) return
    const f0 = fieldsOf('notes', uid)
    const id = put('notes', uid, { ...f0, title: title.trim(), content, pinned: pinned ? 1 : 0, createdAt: f0.createdAt ?? Date.now(), updatedAt: Date.now() })
    dirty = false
    if (!uid) { uid = id; history.replaceState(null, '', '#/poznamky/' + id); app.route = '/poznamky/' + id }
  }
  let timer: ReturnType<typeof setTimeout> | undefined
  function edit() { dirty = true; clearTimeout(timer); timer = setTimeout(flush, 600) }
  $effect(() => () => { clearTimeout(timer); flush() })

  let results = $derived(app.ctx ? evaluateDocument(content, app.ctx) : [])
  function lineText(i: number): [string, boolean] | null {
    const r = results[i]
    if (!r?.length) return null
    const ok = r.filter((st) => st.value).map((st) => formatAmount(st.value!.amount, st.value!.currency, comma))
    return ok.length ? [ok.join(' · '), false] : [r[0].error ?? 'chyba', true]
  }
  let refOptions = $derived(sel ? [...fin.model.refOptions()].map((o) => ({ token: o.token, label: o.label, group: o.group })) : [])
</script>

<div class="split notes" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Poznámky</h1><button class="btn primary" onclick={() => go('/poznamky/nova')}><Icon name="add" />Nová poznámka</button></div>
    <input class="input" placeholder="Hledat" bind:value={query} />
    {#if !fin.notes.length}<p class="muted">Zatím žádné poznámky. V poznámce můžeš počítat: vydaj = 125 Kč, dvojity = vydaj * 2, v_jenech = vydaj JPY.</p>{/if}
    {#each notes as n (n.uid)}
      <button class="list-row" class:sel={sel === n.uid} onclick={() => go('/poznamky/' + n.uid)}>
        <span class="grow col0"><span class="ell">{#if n.pinned}<Icon name="pin" size={14} />{/if}{n.title || 'Bez názvu'}</span>
          <span class="muted small ell">{n.content.split('\n').filter((l) => l.trim()).slice(0, 2).join(' · ')}</span></span>
      </button>
    {/each}
  </section>
  {#if sel}
    <section class="editor card col wide">
      <div class="row head">
        <input class="title grow" placeholder="Název poznámky" bind:value={title} oninput={edit} />
        <button class="icon-btn" class:pinned title={pinned ? 'Odepnout' : 'Připnout'} aria-label={pinned ? 'Odepnout' : 'Připnout'} onclick={() => { pinned = !pinned; edit() }}><Icon name="pin" /></button>
        <button class="icon-btn" aria-label="Zavřít" title="Zavřít" onclick={() => { flush(); go('/poznamky') }}><Icon name="close" /></button>
      </div>
      <NoteEditor value={content} {results} {comma} refs={refOptions} lineResult={lineText} onchange={(v) => { content = v; edit() }}
        placeholder={'nájem = 15 000\njídlo = 6 000\nzbyde = @bezny - nájem - jídlo'} />
      <div class="row small muted">
        <span class="grow">{dirty ? 'Ukládá se…' : uid ? 'Uloženo' + (fin.notes.find((n) => n.uid === uid)?.f.updatedAt ? ' ' + formatDateTime(Number(fin.notes.find((n) => n.uid === uid)!.f.updatedAt)) : '') : ''}</span>
        {#if uid}<button class="btn danger" onclick={() => (confirmDelete = true)}><Icon name="delete" />Smazat</button>{/if}
      </div>
      {#if confirmDelete && uid}
        <div class="banner err col"><span>Poznámka „{title || 'Bez názvu'}“ se smaže.</span>
          <div class="row"><button class="btn danger" onclick={() => { clearTimeout(timer); dirty = false; del('notes', uid!); go('/poznamky') }}><Icon name="delete" />Smazat</button>
            <button class="btn" onclick={() => (confirmDelete = false)}><Icon name="close" />Zrušit</button></div></div>
      {/if}
    </section>
  {/if}
</div>

<style>
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .notes.split.editing { grid-template-columns: minmax(220px, 300px) minmax(0, 1fr); }
  .wide { height: calc(100dvh - 92px); max-height: none; display: flex; flex-direction: column; gap: 10px; overflow: hidden; }
  .head { gap: 4px; }
  .title { border: 0; outline: 0; background: transparent; font-size: 1.35rem; font-weight: 600; color: var(--text); padding: 4px 2px; min-width: 0; }
  .title::placeholder { color: var(--muted); }
  .pinned { color: var(--primary); }
  .list-row :global(svg) { vertical-align: -2px; margin-right: 4px; color: var(--primary); }
  @media (max-width: 900px) { .notes.split.editing { grid-template-columns: 1fr; } .wide { height: calc(100dvh - 150px); } }
</style>
