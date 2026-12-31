<script lang="ts" generics="T">
  // Výběr místo systémového <select> (Dropdown / CategoryDropdown v aplikaci): barevné tečky, odsazení, hledání u delších seznamů.
  // Nabídka je „fixed“, takže ji neořízne rolovací panel; nahoru se otevře, když dole není místo. Klávesnice: šipky, Enter, Esc, psaní hledá.
  import { tick } from 'svelte'
  import { css } from '../lib/ui'
  import Icon from './Icon.svelte'
  interface Opt { value: T; label: string; color?: number | null; indent?: boolean; sub?: string; icon?: string }
  // [create] = jde napsat i vlastní hodnotu, která v nabídce není; vrátí ji jako hodnotu (null = tohle napsat nejde)
  let { label = '', options, value, onchange, placeholder = 'Vyber…', wide = true, ariaLabel = '', create = null, searchHint = 'Hledat…' }:
    { label?: string; options: Opt[]; value: T; onchange: (v: T) => void; placeholder?: string; wide?: boolean; ariaLabel?: string; create?: ((text: string) => T | null) | null; searchHint?: string } = $props()

  let open = $state(false)
  let q = $state('')
  let hi = $state(0)
  let box: HTMLDivElement, trigger: HTMLButtonElement, menu: HTMLDivElement | undefined = $state()
  let pos = $state('')
  let cur = $derived(options.find((o) => o.value === value))
  let searchable = $derived(options.length > 10 || !!create)
  let own = $derived.by((): (Opt & { own?: boolean })[] => {
    const text = q.trim()
    if (!create || !text || options.some((o) => o.label.toLowerCase() === text.toLowerCase())) return []
    const v = create(text)
    return v == null ? [] : [{ value: v, label: `Přidat „${text}“`, own: true }]
  })
  let shown = $derived<(Opt & { own?: boolean })[]>(q.trim() ? [...options.filter((o) => (o.label + ' ' + (o.sub ?? '')).toLowerCase().includes(q.trim().toLowerCase())), ...own] : options)

  async function show() {
    const r = trigger.getBoundingClientRect(), below = innerHeight - r.bottom - 8, above = r.top - 8
    const h = Math.min(340, Math.max(below, above))
    const w = Math.max(r.width, 220), left = Math.min(r.left, innerWidth - w - 8)
    pos = (below >= Math.min(340, 44 * options.length + 16) || below >= above ? `top:${r.bottom + 4}px;` : `bottom:${innerHeight - r.top + 4}px;`) +
      `left:${left}px;width:${w}px;max-height:${h}px`
    hi = Math.max(0, options.indexOf(cur!))
    open = true
    await tick()
    menu?.querySelector<HTMLElement>('.opt.sel')?.scrollIntoView({ block: 'nearest' })
    if (searchable) menu?.querySelector<HTMLInputElement>('input')?.focus()
  }
  function close(focus = false) { open = false; q = ''; if (focus) trigger.focus() }
  function pick(o: Opt) { onchange(o.value); close(true) }
  function key(e: KeyboardEvent) {
    if (!open) { if (e.key === 'Enter' || e.key === 'ArrowDown' || e.key === ' ') { show(); e.preventDefault() } return }
    if (e.key === 'Escape') { close(true); e.preventDefault() }
    else if (e.key === 'Tab') close()
    else if (e.key === 'ArrowDown') { hi = Math.min(shown.length - 1, hi + 1); e.preventDefault(); scrollHi() }
    else if (e.key === 'ArrowUp') { hi = Math.max(0, hi - 1); e.preventDefault(); scrollHi() }
    else if (e.key === 'Enter') { if (shown[hi]) pick(shown[hi]); e.preventDefault() }
    else if (!searchable && e.key === 'Backspace') q = q.slice(0, -1)
    else if (!searchable && e.key.length === 1) { q += e.key; hi = 0 }
  }
  const scrollHi = () => tick().then(() => menu?.querySelectorAll<HTMLElement>('.opt')[hi]?.scrollIntoView({ block: 'nearest' }))
  function outside(e: Event) { if (open && !box.contains(e.target as Node) && !menu?.contains(e.target as Node)) close() }
  function scrolled(e: Event) { if (open && !menu?.contains(e.target as Node)) close() }
</script>

<svelte:window onpointerdown={outside} onscrollcapture={scrolled} onresize={() => close()} />

<div class="pick field" class:wide bind:this={box}>
  {#if label}<span>{label}</span>{/if}
  <button type="button" class="input trigger" class:open bind:this={trigger} onclick={() => (open ? close() : show())} onkeydown={key}
    aria-haspopup="listbox" aria-expanded={open} aria-label={ariaLabel || label || undefined}>
    {#if cur?.color != null}<i class="dot" style:background={css(cur.color)}></i>{:else if cur?.icon}<span class="ic">{cur.icon}</span>{/if}
    <span class="grow ell" class:muted={!cur}>{cur ? cur.label : placeholder}</span>
    {#if q && !searchable}<span class="badge">{q}</span>{/if}
    <span class="chev"><Icon name="expand" size={20} /></span>
  </button>
  {#if open}
    <div class="menu" role="listbox" bind:this={menu} style={pos} onkeydown={key} tabindex="-1">
      {#if searchable}
        <label class="search"><Icon name="search" size={18} /><input bind:value={q} placeholder={searchHint} maxlength="60" oninput={() => (hi = 0)} /></label>
      {/if}
      {#each shown as o, i}
        <button type="button" role="option" aria-selected={o.value === value} class="opt" class:hi={i === hi} class:sel={o.value === value} class:indent={o.indent}
          onclick={() => pick(o)} onmouseenter={() => (hi = i)}>
          {#if o.own}<Icon name="add" size={18} />{:else if o.color != null}<i class="dot" style:background={css(o.color)}></i>{:else if o.icon}<span class="ic">{o.icon}</span>{/if}
          <span class="grow ell">{o.label}</span>
          {#if o.sub}<span class="muted small">{o.sub}</span>{/if}
          {#if o.value === value}<span class="tick"><Icon name="check" size={18} /></span>{/if}
        </button>
      {:else}
        <div class="muted small" style="padding:10px">Nic nenalezeno</div>
      {/each}
    </div>
  {/if}
</div>

<style>
  .pick { position: relative; }
  .pick:not(.wide) { display: inline-flex; }
  .trigger { display: flex; align-items: center; gap: 8px; text-align: left; cursor: pointer; min-height: 40px; }
  .trigger:hover { border-color: var(--muted); }
  .trigger.open { outline: 2px solid var(--primary); outline-offset: -1px; border-color: transparent; }
  .chev { display: inline-flex; color: var(--muted); transition: transform .18s; margin-right: -4px; }
  .open .chev { transform: rotate(180deg); }
  .menu { position: fixed; z-index: 100; background: var(--surface); border: 1px solid var(--outline); border-radius: 14px;
    box-shadow: 0 12px 32px #0004; overflow-y: auto; overscroll-behavior: contain; padding: 6px; animation: pop .12s ease-out; }
  @keyframes pop { from { opacity: 0; transform: translateY(-4px) scale(.98); } }
  .search { position: sticky; top: -6px; display: flex; align-items: center; gap: 8px; padding: 8px 10px; margin: -6px -6px 6px; background: var(--surface);
    border-bottom: 1px solid var(--outline); color: var(--muted); }
  .search input { border: 0; outline: 0; background: transparent; flex: 1; min-width: 0; color: var(--text); }
  .opt { display: flex; align-items: center; gap: 10px; width: 100%; border: 0; background: transparent; padding: 9px 10px; border-radius: 9px; cursor: pointer; text-align: left; }
  .opt.hi { background: var(--surface-2); }
  .opt.sel { background: var(--primary-c); color: var(--on-primary-c); font-weight: 600; }
  .opt.indent { padding-left: 32px; }
  .tick { display: inline-flex; }
  .ic { width: 12px; text-align: center; font-size: .8rem; }
</style>
