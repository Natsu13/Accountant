<script lang="ts">
  // Hlavní menu. Vlevo úzké (ikona nad textem) nebo roztažené (ikona a text vedle), na mobilu lišta dole.
  // Co se nevejde na výšku nebo je schované v editoru, je pod „Více“.
  import { isOn, loadLayout, navUi, SETTINGS, type Page } from '../lib/nav.svelte'
  import Icon from './Icon.svelte'
  import { openAlerts } from '../lib/unusual'
  import NavEditor from './NavEditor.svelte'

  let { page }: { page: string } = $props()

  const MINI = 88, MIN = 176, MAX = 320, SNAP = 132, MOBILE_ITEMS = 4
  let winW = $state(innerWidth), winH = $state(innerHeight)
  let mobile = $derived(winW <= 640)
  let canWide = $derived(winW > 860)

  // --- šířka (jen tento prohlížeč)
  const clamp = (w: number) => Math.min(MAX, Math.max(MIN, w))
  let width = $state(clamp(Number(localStorage.getItem('navWidth')) || 216))
  let open = $state(localStorage.getItem('navOpen') === '1')
  let resizing = $state(false)
  let wide = $derived(open && canWide && !mobile)
  function setOpen(on: boolean) { open = on; localStorage.setItem('navOpen', on ? '1' : '0') }
  function resizeStart(e: PointerEvent) {
    if (e.button) return
    e.preventDefault(); (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId); resizing = true; closeMore()
  }
  function resizeMove(e: PointerEvent) {
    if (!resizing) return
    open = e.clientX >= SNAP
    if (open) width = clamp(e.clientX)
  }
  function resizeEnd() {
    if (!resizing) return
    resizing = false; setOpen(open); localStorage.setItem('navWidth', String(width))
  }
  function resizeKey(e: KeyboardEvent) {
    const step = e.key === 'ArrowRight' ? 16 : e.key === 'ArrowLeft' ? -16 : 0
    if (!step) return
    e.preventDefault()
    if (!open) { if (step > 0) { width = MIN; setOpen(true) } }
    else if (step < 0 && width === MIN) setOpen(false)
    else width = clamp(width + step)
    localStorage.setItem('navWidth', String(width))
  }

  // --- počet neobvyklých plateb
  let alerts = $derived(openAlerts().length)

  // --- co se vejde
  let layout = $derived(loadLayout())
  let listH = $state(0)
  let itemH = $derived(wide ? 42 : 54)
  let fits = $derived.by(() => {
    if (mobile) return MOBILE_ITEMS
    // místo vždy zbývá i na „Více“
    return Math.max(1, Math.floor((listH + 2) / (itemH + 2)) - 1)
  })
  let shown = $derived(layout.shown.slice(0, fits))
  let rest = $derived([...layout.shown.slice(fits), ...layout.hidden])
  let sheet = $derived(mobile ? [...rest, SETTINGS] : rest)
  let restOn = $derived(sheet.some((p) => isOn(page, p.path)))
  let restAlert = $derived(alerts > 0 && sheet.some((p) => p.path === '/neobvykle'))

  // --- Více: myší při najetí, klikem nebo klávesnicí zůstane otevřené
  let more = $state<'' | 'hover' | 'fixed'>('')
  let moreBtn = $state<HTMLButtonElement>(), pop = $state<HTMLElement>()
  let pos = $state({ left: 0, bottom: 0 })
  let timer: ReturnType<typeof setTimeout> | undefined
  function openMore(how: 'hover' | 'fixed') {
    clearTimeout(timer)
    const r = moreBtn!.getBoundingClientRect()
    pos = { left: r.right + 12, bottom: Math.max(8, Math.min(winH - r.bottom, winH - 8 - (sheet.length * 44 + 66))) }
    more = how
  }
  function closeMore() { clearTimeout(timer); more = '' }
  function enter(e: PointerEvent) {
    if (e.pointerType !== 'mouse' || mobile || resizing) return
    clearTimeout(timer)
    if (!more) timer = setTimeout(() => openMore('hover'), 80)
  }
  function leave() { clearTimeout(timer); if (more === 'hover') timer = setTimeout(closeMore, 220) }
  const toggleMore = () => (more === 'fixed' ? closeMore() : openMore('fixed'))
  function outside(e: PointerEvent) {
    const t = e.target as Node
    if (more && !pop?.contains(t) && !moreBtn?.contains(t)) closeMore()
  }
  function key(e: KeyboardEvent) { if (e.key === 'Escape' && more) { closeMore(); moreBtn?.focus() } }
  function edit() { closeMore(); navUi.editing = true }
</script>

<svelte:window bind:innerWidth={winW} bind:innerHeight={winH} onpointerdown={outside} onkeydown={key} onresize={closeMore} />

{#snippet link(p: Page)}
  <a href={'#' + p.path} class="item" class:on={isOn(page, p.path)} aria-current={isOn(page, p.path) ? 'page' : undefined} title={wide ? p.label : undefined} onclick={closeMore}>
    <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path d={p.icon} fill="currentColor" /></svg><span class="ell">{p.label}</span>
    {#if p.path === '/neobvykle' && alerts}<b class="badge" aria-label={`Nových: ${alerts}`}>{alerts}</b>{/if}
  </a>
{/snippet}

<nav class="rail" class:wide class:resizing style:width={mobile ? null : `${wide ? width : MINI}px`} aria-label="Hlavní menu">
  {#if !mobile}
    <div class="brand">
      {#if wide}<span class="grow ell">Accountant</span>{/if}
      {#if canWide}<button class="icon-btn" title={wide ? 'Zúžit menu' : 'Rozšířit menu'} aria-label={wide ? 'Zúžit menu' : 'Rozšířit menu'} aria-expanded={wide} onclick={() => { closeMore(); setOpen(!open) }}>
        <Icon name={wide ? 'menuOpen' : 'menu'} size={22} /></button>
      {:else}<span class="ell">Accountant</span>{/if}
    </div>
  {/if}
  <div class="items" bind:clientHeight={listH}>
    {#each shown as p (p.path)}{@render link(p)}{/each}
    <button class="item" bind:this={moreBtn} class:on={restOn} class:open={!!more} aria-expanded={!!more} onclick={toggleMore} onpointerenter={enter} onpointerleave={leave}>
      <Icon name="moreHoriz" size={22} /><span class="ell">Více</span>
      {#if restAlert}<b class="badge" aria-label={`Neobvyklých plateb: ${alerts}`}>{alerts}</b>{/if}
    </button>
  </div>
  {#if !mobile}
    <div class="foot">{@render link(SETTINGS)}</div>
    {#if canWide}
      <!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
      <div class="grip" role="separator" aria-orientation="vertical" aria-label="Šířka menu" aria-valuemin={MINI} aria-valuemax={MAX} aria-valuenow={wide ? width : MINI} tabindex="0"
        title="Tažením změníš šířku menu" onpointerdown={resizeStart} onpointermove={resizeMove} onpointerup={resizeEnd} onpointercancel={resizeEnd} onkeydown={resizeKey}></div>
    {/if}
  {/if}
</nav>

{#if more}
  {#if mobile}<div class="sheet-back"></div>{/if}
  <!-- svelte-ignore a11y_no_static_element_interactions -->
  <div class="pop" class:sheet={mobile} bind:this={pop} style:left={mobile ? null : `${pos.left}px`} style:bottom={mobile ? null : `${pos.bottom}px`}
    style:max-height={mobile ? null : `${winH - pos.bottom - 8}px`} onpointerenter={() => clearTimeout(timer)} onpointerleave={leave}>
    {#if sheet.length}<div class="grid">{#each sheet as p (p.path)}{@render link(p)}{/each}</div>
    {:else}<p class="muted small none">Všechno se vejde do menu.</p>{/if}
    <button class="item edit" onclick={edit}><Icon name="tune" size={22} /><span>Upravit menu</span></button>
  </div>
{/if}

{#if navUi.editing}<NavEditor onclose={() => (navUi.editing = false)} />{/if}

<style>
  .rail { flex: none; position: relative; display: flex; flex-direction: column; height: 100%; padding: 8px 8px 10px; gap: 6px; background: var(--surface-2); transition: width .2s cubic-bezier(.2, 0, 0, 1); }
  .rail.resizing { transition: none; }
  .brand { display: flex; align-items: center; justify-content: center; height: 40px; flex: none; font-weight: 700; font-size: .72rem; color: var(--primary); }
  .wide .brand { font-size: 1.05rem; padding: 0 2px 0 12px; }
  .brand .icon-btn { width: 40px; height: 40px; }
  .brand .icon-btn:hover { background: var(--surface-3); }
  .items { flex: 1; min-height: 0; overflow: hidden; display: flex; flex-direction: column; gap: 2px; }
  .foot { flex: none; padding-top: 6px; border-top: 1px solid var(--outline); }

  .badge { position: absolute; top: 4px; right: calc(50% - 24px); min-width: 17px; padding: 0 5px; border-radius: 9px; background: var(--error); color: var(--surface); font-size: .68rem; line-height: 17px; text-align: center; }
  .rail.wide .badge, .pop:not(.sheet) .badge { position: static; margin-left: auto; }
  .item { position: relative; display: flex; align-items: center; min-width: 0; border: 0; background: none; color: var(--muted); font: inherit; text-decoration: none; cursor: pointer; border-radius: 14px; transition: background .15s, color .15s; }
  .item:hover, .item.open { color: var(--text); background: var(--surface-3); }
  .item.on { color: var(--on-primary-c); background: var(--primary-c); font-weight: 600; }
  .item:focus-visible, .grip:focus-visible { outline: 2px solid var(--primary); outline-offset: -2px; }
  .item span { max-width: 100%; }
  .item > :global(svg) { flex: none; }
  .rail .item { flex-direction: column; justify-content: center; gap: 3px; width: 100%; height: 54px; flex-shrink: 0; padding: 0 2px; font-size: .74rem; }
  .rail.wide .item { flex-direction: row; justify-content: flex-start; gap: 12px; height: 42px; padding: 0 12px; font-size: .92rem; border-radius: 21px; }

  .grip { position: absolute; top: 0; bottom: 0; right: -4px; width: 8px; z-index: 6; cursor: col-resize; touch-action: none; }
  .grip::after { content: ''; position: absolute; inset: 0 3px; background: var(--primary); opacity: 0; transition: opacity .15s; }
  .grip:hover::after, .resizing .grip::after { opacity: 1; }

  .pop { position: fixed; z-index: 21; width: 236px; padding: 8px; overflow-y: auto; border-radius: 20px; background: var(--surface); border: 1px solid var(--outline); box-shadow: 0 12px 40px #0005; animation: slide .14s cubic-bezier(.2, 0, 0, 1); }
  @keyframes slide { from { opacity: 0; transform: translateX(-8px); } }
  .grid { display: flex; flex-direction: column; gap: 2px; }
  .pop .item { gap: 12px; width: 100%; height: 42px; padding: 0 12px; font-size: .92rem; }
  .none { margin: 8px 12px; }
  .pop .edit { margin-top: 6px; color: var(--primary); }

  @media (max-width: 640px) {
    .rail { height: auto; padding: 4px; }
    .items { flex-direction: row; gap: 0; }
    .rail .item { flex: 1; width: auto; }
    .sheet-back { position: fixed; inset: 0; background: #0005; z-index: 20; }
    .pop.sheet { left: 8px; right: 8px; bottom: 70px; width: auto; max-height: calc(100dvh - 90px); animation-name: up; }
    .sheet .grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 4px; }
    .sheet .grid .item { flex-direction: column; justify-content: center; gap: 3px; height: 58px; padding: 0 2px; font-size: .74rem; }
    .sheet .edit { justify-content: center; }
    @keyframes up { from { opacity: 0; transform: translateY(10px); } }
  }
  @media (prefers-reduced-motion: reduce) { .rail, .pop { transition: none; animation: none; } }
</style>
