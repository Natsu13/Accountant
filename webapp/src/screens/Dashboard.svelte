<script lang="ts">
  // Přehled: dlaždice z dashboard_widgets (mřížka 4 sloupce, stejné jako v telefonu).
  // Režim úprav: přesun tažením za úchyt (nebo šipkami), velikost tažením rohu, nastavení, smazání, přidání.
  import Icon from '../components/Icon.svelte'
  import WidgetTile, { BOARD_KEY, DEFAULT_BOARD, DEFAULT_WIDGETS as DEFAULTS, INVOICE_PRESET, LABEL, TYPE_ICON, WIDGET_TYPES, boardOf } from '../components/WidgetTile.svelte'
  import TaxDeadlines from '../components/TaxDeadlines.svelte'
  import WidgetConfig from '../components/WidgetConfig.svelte'
  import { app, go } from '../lib/state.svelte'
  import { del, fieldsOf, put } from '../lib/records'
  import type { Widget } from '../lib/finance'

  const ROW = 64, GAP = 10
  const NEEDS_CONFIG = new Set(['ACCOUNT', 'NOTE', 'NOTE_TEXT', 'NOTE_VALUE'])

  let fin = $derived(app.fin!)
  let stored = $derived(fin.widgets)
  let all = $derived<Widget[]>(stored.length ? stored : DEFAULTS.map(([type, width, height], i) => ({ uid: 'default-' + i, type, width, height, sortOrder: i, config: {} })))

  // Více přehledů (záložek): název v config.board. Nový prázdný přehled žije jen v pendingBoard, dokud nemá dlaždici.
  let selected = $state<string | null>(localStorage.getItem(BOARD_KEY))
  let pendingBoard = $state<string | null>(null)
  let boards = $derived.by(() => {
    const min = new Map<string, number>()
    for (const w of all) { const b = boardOf(w); min.set(b, Math.min(min.get(b) ?? Infinity, w.sortOrder)) }
    const l = [...min].sort((a, b) => a[1] - b[1]).map((x) => x[0])
    if (!l.length) l.push(DEFAULT_BOARD)
    if (pendingBoard && !l.includes(pendingBoard)) l.push(pendingBoard)
    return l
  })
  let board = $derived(selected && boards.includes(selected) ? selected : boards[0])
  function selectBoard(b: string) { selected = b; localStorage.setItem(BOARD_KEY, b) }
  // Termíny pro podání daní: na přehledu s nejvíc dlaždicemi faktur, když žádné nejsou, na prvním (TaxDeadlines.onBoard)
  const invoiceTiles = (b: string) => all.filter((w) => w.type.startsWith('INV_') && boardOf(w) === b).length
  let taxBoard = $derived(board === boards.reduce((a, b) => (invoiceTiles(b) > invoiceTiles(a) ? b : a)))
  app.refreshTaxYears()
  let base = $derived(all.filter((w) => boardOf(w) === board))
  const withBoard = (c: Record<string, string>, name: string) => { const x = { ...c }; if (name === DEFAULT_BOARD) delete x.board; else x.board = name; return x }
  let boardDialog = $state<{ old: string; name: string; preset: string } | null>(null)
  let confirmBoardDel = $state(false)
  const SECTIONS: [string, typeof WIDGET_TYPES][] = [['Peníze', WIDGET_TYPES.filter((t) => !/^(INV|TRIP)_/.test(t[0]))], ['Výlety', WIDGET_TYPES.filter((t) => t[0].startsWith('TRIP_'))], ['Fakturace', WIDGET_TYPES.filter((t) => t[0].startsWith('INV_'))]]
  const PRESETS: [string, string, string[]][] = [
    ['invoice', 'Fakturace', INVOICE_PRESET], ['money', 'Výdaje a účty', ['TOTAL', 'PIE_CATEGORIES', 'MONTHLY', 'BUDGETS', 'RECENT']], ['empty', 'Prázdný', []],
  ]
  let nameTaken = $derived(!!boardDialog && boardDialog.name.trim() !== boardDialog.old && boards.some((b) => b.toLowerCase() === boardDialog!.name.trim().toLowerCase()))
  function saveBoard() {
    if (!boardDialog) return
    const name = boardDialog.name.trim(), old = boardDialog.old
    if (!name || nameTaken) return
    if (old) {
      materialize()
      for (const w of stored.filter((x) => boardOf(x) === old)) save({ ...w, config: withBoard(w.config, name) })
      if (pendingBoard === old) pendingBoard = name
    } else {
      materialize()
      const types = PRESETS.find((p) => p[0] === boardDialog!.preset)?.[2] ?? []
      const start = Math.max(DEFAULTS.length - 1, ...stored.map((w) => w.sortOrder)) + 1
      if (!types.length) pendingBoard = name
      types.forEach((t, i) => {
        const d = WIDGET_TYPES.find((x) => x[0] === t)!
        put('dashboard_widgets', null, { type: t, width: d[3], height: d[4], sortOrder: start + i, config: JSON.stringify(withBoard({}, name)) })
      })
      editing = true
    }
    boardDialog = null
    selectBoard(name)
  }
  function deleteBoard() {
    if (!confirmBoardDel) { confirmBoardDel = true; setTimeout(() => (confirmBoardDel = false), 3000); return }
    confirmBoardDel = false
    for (const w of stored.filter((x) => boardOf(x) === board)) del('dashboard_widgets', w.uid)
    if (pendingBoard === board) pendingBoard = null
    selectBoard(boards.find((b) => b !== board) ?? DEFAULT_BOARD)
  }

  let editing = $state(false), adding = $state(false)
  let configuring = $state<Widget | null>(null)
  let order = $state<string[] | null>(null), dragging = $state<string | null>(null), grab = $state<string | null>(null)
  let sizes = $state<Record<string, [number, number]>>({})
  let confirmDel = $state<string | null>(null)
  let grid: HTMLDivElement

  let widgets = $derived.by(() => {
    let l = base.map((w) => (sizes[w.uid] ? { ...w, width: sizes[w.uid][0], height: sizes[w.uid][1] } : w))
    if (order) l = order.map((id) => l.find((x) => x.uid === id)).filter((x): x is Widget => !!x)
    return l
  })

  function save(w: Widget, sortOrder = w.sortOrder) {
    put('dashboard_widgets', w.uid, { ...fieldsOf('dashboard_widgets', w.uid), type: w.type, width: w.width, height: w.height, sortOrder, config: JSON.stringify(w.config) })
  }
  /** Výchozí rozložení se zapíše jako skutečné dlaždice, aby šlo upravovat (a synchronizovat). */
  function materialize() {
    if (stored.length) return
    for (const [i, [type, width, height]] of DEFAULTS.entries())
      put('dashboard_widgets', null, { type, width, height, sortOrder: i, config: '{}' })
  }
  function startEdit() { materialize(); editing = true }
  // Dlaždice přehledu si mezi sebou vymění svoje sortOrder (pořadí přehledů se tím nezmění)
  function persistOrder(ids: string[]) {
    let orders = ids.map((id) => stored.find((x) => x.uid === id)?.sortOrder ?? 0).sort((a, b) => a - b)
    if (new Set(orders).size !== orders.length) orders = orders.map((_, i) => orders[0] + i)
    ids.forEach((id, i) => { const w = stored.find((x) => x.uid === id); if (w && w.sortOrder !== orders[i]) save(w, orders[i]) })
  }
  function move(uid: string, dir: number) {
    const ids = widgets.map((w) => w.uid), i = ids.indexOf(uid), j = i + dir
    if (j < 0 || j >= ids.length) return
    ;[ids[i], ids[j]] = [ids[j], ids[i]]
    persistOrder(ids)
  }
  function add(type: string, width: number, height: number) {
    adding = false
    const config: Record<string, string> = withBoard({}, board)
    if (type === 'ACCOUNT') { const a = fin.accounts.find((x) => !x.archived); if (a) config.accountId = a.uid }
    // Za poslední dlaždici přehledu; přehledy za ním se posunou o jedno dál
    const mine = stored.filter((w) => boardOf(w) === board)
    const after = mine.length ? Math.max(...mine.map((w) => w.sortOrder)) : Math.max(-1, ...stored.map((w) => w.sortOrder))
    for (const w of stored) if (boardOf(w) !== board && w.sortOrder > after) save(w, w.sortOrder + 1)
    const sortOrder = after + 1
    const uid = put('dashboard_widgets', null, { type, width, height, sortOrder, config: JSON.stringify(config) })
    if (NEEDS_CONFIG.has(type)) configuring = { uid, type, width, height, sortOrder, config }
    setTimeout(() => document.getElementById('w-' + uid)?.scrollIntoView({ behavior: 'smooth', block: 'nearest' }), 50)
  }
  /** Uložení nastavení; při přesunu do jiného přehledu jde dlaždice na jeho konec (přehledy za ním o jedno dál). */
  function saveConfig(nw: Widget) {
    const old = stored.find((x) => x.uid === nw.uid)
    if (!old || boardOf(old) === boardOf(nw)) { save(nw); return }
    const target = stored.filter((x) => x.uid !== nw.uid && boardOf(x) === boardOf(nw))
    const order = (target.length ? Math.max(...target.map((x) => x.sortOrder)) : Math.max(...stored.map((x) => x.sortOrder))) + 1
    for (const w of stored) if (w.uid !== nw.uid && boardOf(w) !== boardOf(nw) && w.sortOrder >= order) save(w, w.sortOrder + 1)
    save(nw, order)
  }
  function remove(uid: string) {
    if (confirmDel !== uid) { confirmDel = uid; setTimeout(() => { if (confirmDel === uid) confirmDel = null }, 3000); return }
    confirmDel = null
    del('dashboard_widgets', uid)
  }

  // --- přesun tažením (HTML drag & drop, jen za úchyt)
  function dragStart(e: DragEvent, uid: string) {
    if (grab !== uid) { e.preventDefault(); return }
    order = widgets.map((w) => w.uid); dragging = uid
    e.dataTransfer!.effectAllowed = 'move'; e.dataTransfer!.setData('text/plain', uid)
  }
  function dragOver(e: DragEvent, uid: string) {
    if (!dragging || !order) return
    e.preventDefault()
    if (uid === dragging) return
    const from = order.indexOf(dragging), to = order.indexOf(uid)
    const l = [...order]; l.splice(from, 1); l.splice(to, 0, dragging); order = l
  }
  function dragEnd() {
    if (order) persistOrder(order)
    order = null; dragging = null; grab = null
  }

  // --- velikost tažením rohu (přichytává se na sloupce a řádky mřížky)
  function resizeStart(e: PointerEvent, w: Widget) {
    e.preventDefault()
    const el = e.currentTarget as HTMLElement
    el.setPointerCapture(e.pointerId)
    const cols = getComputedStyle(grid).gridTemplateColumns.split(' ').length
    const colW = (grid.clientWidth - GAP * (cols - 1)) / cols
    const x0 = e.clientX, y0 = e.clientY, w0 = w.width, h0 = w.height
    const mv = (ev: PointerEvent) => {
      // na úzké obrazovce (2 sloupce) se šířka nemění
      const nw = cols === 4 ? Math.min(4, Math.max(1, Math.round((w0 * (colW + GAP) + ev.clientX - x0) / (colW + GAP)))) : w0
      const nh = Math.min(4, Math.max(1, Math.round((h0 * (ROW + GAP) + ev.clientY - y0) / (ROW + GAP))))
      sizes[w.uid] = [nw, nh]
    }
    const up = () => {
      el.removeEventListener('pointermove', mv); el.removeEventListener('pointerup', up); el.removeEventListener('pointercancel', up)
      const sz = sizes[w.uid]
      if (sz && (sz[0] !== w.width || sz[1] !== w.height)) save({ ...w, width: sz[0], height: sz[1] })
      delete sizes[w.uid]
    }
    el.addEventListener('pointermove', mv); el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up)
  }
</script>

<div class="row wrap top">
  <h1 class="grow">{boards.length > 1 ? board : 'Přehled'}</h1>
  {#if editing}
    <button class="btn" onclick={() => (adding = true)}><Icon name="add" />Přidat dlaždici</button>
    <button class="btn primary" onclick={() => (editing = false)}><Icon name="check" />Hotovo</button>
  {:else}
    <button class="btn text" onclick={startEdit} title="Upravit přehled"><Icon name="edit" />Upravit</button>
    <button class="btn primary" onclick={() => go('/pohyby/novy')}><Icon name="add" />Pohyb</button>
  {/if}
</div>
{#if boards.length > 1 || editing}
  <div class="boards" role="tablist">
    {#each boards as b}
      <button class="chip" class:on={b === board} role="tab" aria-selected={b === board} onclick={() => selectBoard(b)}>{#if b === board}<Icon name="check" size={16} />{/if}{b}</button>
    {/each}
    {#if editing}
      <button class="chip" onclick={() => (boardDialog = { old: '', name: 'Fakturace', preset: 'invoice' })}><Icon name="add" size={16} />Nový přehled</button>
      <button class="icon-btn" title="Přejmenovat přehled" aria-label="Přejmenovat přehled" onclick={() => (boardDialog = { old: board, name: board, preset: '' })}><Icon name="edit" size={18} /></button>
      {#if boards.length > 1}<button class="btn text del-board" class:armed={confirmBoardDel} title="Smazat přehled i jeho dlaždice" onclick={deleteBoard}>
        <Icon name="delete" size={18} />{confirmBoardDel ? `Smazat „${board}“ (${base.length} dlaždic)?` : ''}</button>{/if}
    {/if}
  </div>
{/if}
{#if editing}<p class="hint small muted"><Icon name="drag" size={16} /> Přesouvej za úchyt (nebo šipkami), velikost měň tažením rohu <Icon name="resize" size={14} />, nastavení ozubeným kolem.</p>{/if}

{#if !editing && taxBoard}<TaxDeadlines />{/if}

<div class="grid" class:editing bind:this={grid} role="list">
  {#each widgets as w (w.uid)}
    <div class="cell" id="w-{w.uid}" class:dragging={dragging === w.uid} class:resizing={!!sizes[w.uid]}
      style:grid-column="span {Math.min(4, Math.max(1, w.width))}" style:height="{ROW * w.height + GAP * (w.height - 1)}px"
      draggable={editing && grab === w.uid} ondragstart={(e) => dragStart(e, w.uid)} ondragover={(e) => dragOver(e, w.uid)} ondragend={dragEnd}
      role="listitem">
      <div class="inner"><WidgetTile {w} preview={editing} /></div>
      {#if editing}
        <div class="tools">
          <button class="t handle" aria-label="Přesunout" title="Přesunout tažením" onpointerdown={() => (grab = w.uid)} onpointerup={() => { if (!dragging) grab = null }}><Icon name="drag" size={18} /></button>
          <span class="name ell"><Icon name={TYPE_ICON[w.type] ?? 'dashboard'} size={14} /> {w.config.title || LABEL[w.type] || w.type}</span>
          <button class="t" aria-label="Posunout dopředu" title="Dopředu" onclick={() => move(w.uid, -1)}><Icon name="left" size={18} /></button>
          <button class="t" aria-label="Posunout dozadu" title="Dozadu" onclick={() => move(w.uid, 1)}><Icon name="right" size={18} /></button>
          <button class="t" aria-label="Nastavení" title="Nastavení" onclick={() => (configuring = w)}><Icon name="settings" size={18} /></button>
          <button class="t del" class:armed={confirmDel === w.uid} aria-label="Smazat" title={confirmDel === w.uid ? 'Klikni znovu pro smazání' : 'Smazat'} onclick={() => remove(w.uid)}>
            <Icon name="delete" size={18} />{#if confirmDel === w.uid}<span class="small">Smazat?</span>{/if}</button>
        </div>
        <span class="size">{w.width} × {w.height}</span>
        <button class="corner" aria-label="Změnit velikost" title="Táhni pro změnu velikosti" onpointerdown={(e) => resizeStart(e, w)}><Icon name="resize" size={16} /></button>
      {/if}
    </div>
  {/each}
  {#if editing}
    <button class="addcell" onclick={() => (adding = true)}><Icon name="add" size={22} />Přidat dlaždici</button>
  {/if}
</div>
{#if !editing && !widgets.length}<p class="muted">Přehled je prázdný. Klikni na Upravit a přidej dlaždice.</p>{/if}

{#if adding}
  <div class="modal-back" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) adding = false }}>
    <div class="modal wide" role="dialog" aria-modal="true" aria-label="Přidat dlaždici">
      <div class="row"><h2 class="grow" style="margin:0">Přidat dlaždici</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => (adding = false)}><Icon name="close" /></button></div>
      <div class="typescroll">
      {#each SECTIONS as [section, types]}
      <h3 class="sec">{section}</h3>
      <div class="types">
        {#each types as [type, label, desc, width, height]}
          <button class="type" onclick={() => add(type, width, height)}>
            <span class="ti"><Icon name={TYPE_ICON[type] ?? 'dashboard'} size={22} /></span>
            <span class="col0"><b>{label}</b><span class="small muted">{desc}</span></span>
            <span class="badge">{width}×{height}</span>
          </button>
        {/each}
      </div>
      {/each}
      </div>
    </div>
  </div>
{/if}

{#if configuring}
  <WidgetConfig w={configuring} {boards} onclose={() => (configuring = null)} onsave={(nw) => { configuring = null; saveConfig(nw) }} />
{/if}

{#if boardDialog}
  {@const bd = boardDialog}
  <div class="modal-back" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) boardDialog = null }}>
    <div class="modal" role="dialog" aria-modal="true" aria-label={bd.old ? 'Přejmenovat přehled' : 'Nový přehled'}>
      <h2 style="margin-top:0">{bd.old ? 'Přejmenovat přehled' : 'Nový přehled'}</h2>
      <form class="col" style="gap:10px" onsubmit={(e) => { e.preventDefault(); saveBoard() }}>
        <label class="field"><span>Název</span>
          <!-- svelte-ignore a11y_autofocus -->
          <input class="input" bind:value={bd.name} autofocus /></label>
        {#if nameTaken}<span class="small err">Přehled s tímto názvem už je</span>{/if}
        {#if !bd.old}
          <span class="small muted">Začít s dlaždicemi</span>
          <div class="row" style="flex-wrap:wrap;gap:6px">
            {#each PRESETS as [id, label]}
              <button type="button" class="chip" class:on={bd.preset === id}
                onclick={() => { if (!bd.name.trim() || PRESETS.some((p) => p[1] === bd.name)) bd.name = id === 'empty' ? '' : label; bd.preset = id }}>{label}</button>
            {/each}
          </div>
        {/if}
        <div class="row" style="justify-content:flex-end">
          <button type="button" class="btn" onclick={() => (boardDialog = null)}>Zrušit</button>
          <button class="btn primary" disabled={!bd.name.trim() || nameTaken}><Icon name="save" />Uložit</button>
        </div>
      </form>
    </div>
  </div>
{/if}

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') { if (adding) adding = false; if (boardDialog) boardDialog = null } }} />

<style>
  .top { margin-bottom: 12px; }
  .boards { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin: -4px 0 12px; }
  .chip { display: inline-flex; align-items: center; gap: 4px; border: 1px solid var(--outline); background: var(--surface); color: var(--text);
    border-radius: 10px; padding: 6px 12px; cursor: pointer; font: inherit; font-weight: 600; font-size: .88rem; }
  .chip:hover { border-color: var(--primary); }
  .chip.on { background: var(--primary-c); color: var(--on-primary-c); border-color: transparent; }
  .del-board { color: var(--error); } .del-board.armed { background: var(--error); color: #fff; }
  .hint { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin: -4px 0 12px; }
  .grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; max-width: 1600px; }
  .cell { position: relative; min-width: 0; transition: opacity .15s; }
  .inner { height: 100%; }
  .editing .inner { outline: 2px dashed color-mix(in srgb, var(--primary) 45%, transparent); outline-offset: 2px; border-radius: 18px; }
  .editing .inner :global(.tile) { opacity: .8; }
  .cell.dragging { opacity: .35; }
  .cell.resizing .inner { outline-style: solid; outline-color: var(--primary); }
  .tools { position: absolute; top: 6px; left: 6px; right: 6px; display: flex; align-items: center; gap: 2px; padding: 3px; border-radius: 12px;
    background: color-mix(in srgb, var(--surface) 92%, transparent); box-shadow: 0 2px 10px #0003; backdrop-filter: blur(6px); z-index: 2; }
  .name { flex: 1; min-width: 0; font-size: .8rem; font-weight: 600; color: var(--muted); display: inline-flex; align-items: center; gap: 4px; }
  .t { border: 0; background: transparent; color: var(--text); border-radius: 8px; height: 30px; min-width: 30px; display: inline-flex; align-items: center; justify-content: center; gap: 4px; cursor: pointer; padding: 0 4px; flex: none; }
  .t:hover { background: var(--surface-3); }
  .handle { cursor: grab; touch-action: none; } .handle:active { cursor: grabbing; }
  .del.armed { background: var(--error); color: #fff; padding: 0 8px; }
  .size { position: absolute; left: 10px; bottom: 8px; font-size: .72rem; font-weight: 700; background: var(--primary); color: var(--on-primary); padding: 1px 7px; border-radius: 8px; z-index: 2; }
  .corner { position: absolute; right: 0; bottom: 0; width: 30px; height: 30px; border: 0; border-radius: 10px 0 18px 0; background: var(--primary); color: var(--on-primary);
    display: grid; place-items: center; cursor: nwse-resize; touch-action: none; z-index: 2; }
  .addcell { grid-column: 1 / -1; height: 64px; border: 2px dashed var(--outline); border-radius: 18px; background: transparent; color: var(--muted); display: flex; align-items: center; justify-content: center; gap: 8px; cursor: pointer; font-weight: 600; }
  .addcell:hover { border-color: var(--primary); color: var(--primary); }
  .typescroll { max-height: 65vh; overflow-y: auto; overscroll-behavior: contain; padding: 2px; }
  .types { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 8px; }
  .sec { font-size: .9rem; color: var(--primary); margin: 12px 0 6px; }
  .type { display: flex; align-items: center; gap: 12px; text-align: left; padding: 12px; border: 1px solid var(--outline); border-radius: 14px; background: var(--surface); cursor: pointer; color: var(--text); }
  .type:hover { border-color: var(--primary); background: var(--surface-2); }
  .ti { display: grid; place-items: center; width: 42px; height: 42px; border-radius: 12px; background: var(--primary-c); color: var(--on-primary-c); flex: none; }
  .col0 { display: flex; flex-direction: column; min-width: 0; flex: 1; gap: 2px; }
  @media (max-width: 700px) { .grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .cell { grid-column: span 2 !important; } }
</style>
