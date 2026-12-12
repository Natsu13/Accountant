<script lang="ts">
  import Icon from '../components/Icon.svelte'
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
  let dirty = $state(false), confirmDelete = $state(false), refs = $state(false), refQuery = $state('')
  let area = $state<HTMLTextAreaElement | null>(null)
  $effect(() => {
    const id = sel
    untrack(() => {
      if (id && id === uid) return // právě uložená nová poznámka dostala uid – nic nenačítat
      flush()
      const n = id && id !== 'nova' ? fin.notes.find((x) => x.uid === id) : undefined
      uid = n?.uid ?? null; title = n?.title ?? ''; content = n?.content ?? ''; pinned = n?.pinned ?? false
      dirty = false; confirmDelete = false; refs = false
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
  let lines = $derived(content.split('\n'))
  let options = $derived(sel ? [...fin.model.refOptions()].filter((o) => matchesQuery(refQuery, o.token, o.label, o.group)) : [])
  function insert(token: string) {
    const a = area, pos = a?.selectionStart ?? content.length
    content = content.slice(0, pos) + token + content.slice(a?.selectionEnd ?? pos)
    refs = false; edit()
    queueMicrotask(() => { a?.focus(); a?.setSelectionRange(pos + token.length, pos + token.length) })
  }
  let scrollTop = $state(0)
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Poznámky</h1><button class="btn primary" onclick={() => go('/poznamky/nova')}><Icon name="add" />Nová poznámka</button></div>
    <input class="input" placeholder="Hledat" bind:value={query} />
    {#if !fin.notes.length}<p class="muted">Zatím žádné poznámky. V poznámce můžeš počítat: vydaj = 125 Kč, dvojity = vydaj * 2, v_jenech = vydaj JPY.</p>{/if}
    {#each notes as n (n.uid)}
      <button class="list-row" class:sel={sel === n.uid} onclick={() => go('/poznamky/' + n.uid)}>
        <span class="grow col0"><span class="ell">{n.pinned ? '📌 ' : ''}{n.title || 'Bez názvu'}</span>
          <span class="muted small ell">{n.content.split('\n').filter((l) => l.trim()).slice(0, 2).join(' · ')}</span></span>
      </button>
    {/each}
  </section>
  {#if sel}
    <section class="editor card col wide">
      <div class="row">
        <input class="input grow" placeholder="Název" bind:value={title} oninput={edit} />
        <button class="icon-btn" title={pinned ? 'Odepnout' : 'Připnout'} onclick={() => { pinned = !pinned; edit() }}>{pinned ? '📌' : '📍'}</button>
        <button class="icon-btn" title="Vložit odkaz (@účet, $součet)" onclick={() => { refQuery = ''; refs = !refs }}>@</button>
        <button class="icon-btn" aria-label="Zavřít" onclick={() => { flush(); go('/poznamky') }}><Icon name="close" /></button>
      </div>
      {#if refs}
        <div class="card col refs">
          <input class="input" placeholder="Hledat odkaz" bind:value={refQuery} />
          {#each options as o, i (o.token)}
            {#if i === 0 || options[i - 1].group !== o.group}<div class="section-title">{o.group}</div>{/if}
            <button class="list-row" onclick={() => insert(o.token)}><code>{o.token}</code><span class="grow muted small ell">{o.label}</span></button>
          {/each}
        </div>
      {/if}
      <div class="doc">
        <textarea class="input text" wrap="off" spellcheck="false" bind:this={area} bind:value={content} oninput={edit}
          onscroll={(e) => (scrollTop = e.currentTarget.scrollTop)}
          placeholder={'nájem = 15 000\njídlo = 6 000\nzbyde = @bezny - nájem - jídlo'}></textarea>
        <div class="res" style:transform="translateY({-scrollTop}px)">
          {#each lines as _, i}{@const r = lineText(i)}<div class="rl" class:err={r?.[1]} title={r?.[0] ?? ''}>{r?.[0] ?? ''}</div>{/each}
        </div>
      </div>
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
  .wide { max-height: none; }
  .refs { padding: 8px; max-height: 300px; overflow-y: auto; }
  .doc { display: grid; grid-template-columns: minmax(0, 1fr) minmax(110px, 38%); border: 1px solid var(--outline); border-radius: 10px; overflow: hidden; height: 60vh; }
  .text { border: 0; border-radius: 0; resize: none; height: 100%; font-family: ui-monospace, Consolas, monospace; font-size: 14px; line-height: 22px; padding: 8px 10px; white-space: pre; overflow: auto; }
  .res { padding: 8px 10px; border-left: 1px solid var(--outline); background: var(--surface-2); overflow: visible; }
  .rl { height: 22px; line-height: 22px; font-size: 13px; text-align: right; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-variant-numeric: tabular-nums; }
  .doc:has(.res) { position: relative; }
</style>
