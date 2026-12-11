<script lang="ts" generics="T">
  // Výběr s barevnými tečkami a odsazením (jako Dropdown / CategoryDropdown v aplikaci). Klávesnice: šipky, Enter, Esc, psaní hledá.
  import { css } from '../lib/ui'
  interface Opt { value: T; label: string; color?: number | null; indent?: boolean; sub?: string; icon?: string }
  let { label = '', options, value, onchange, placeholder = 'Vyber…', wide = true }:
    { label?: string; options: Opt[]; value: T; onchange: (v: T) => void; placeholder?: string; wide?: boolean } = $props()

  let open = $state(false)
  let q = $state('')
  let hi = $state(0)
  let box: HTMLDivElement
  let cur = $derived(options.find((o) => o.value === value))
  let shown = $derived(q ? options.filter((o) => o.label.toLowerCase().includes(q.toLowerCase())) : options)

  function pick(o: Opt) { onchange(o.value); open = false; q = '' }
  function key(e: KeyboardEvent) {
    if (!open && (e.key === 'Enter' || e.key === 'ArrowDown' || e.key === ' ')) { open = true; hi = Math.max(0, options.indexOf(cur!)); e.preventDefault(); return }
    if (!open) return
    if (e.key === 'Escape') { open = false; q = '' }
    else if (e.key === 'ArrowDown') { hi = Math.min(shown.length - 1, hi + 1); e.preventDefault() }
    else if (e.key === 'ArrowUp') { hi = Math.max(0, hi - 1); e.preventDefault() }
    else if (e.key === 'Enter') { if (shown[hi]) pick(shown[hi]); e.preventDefault() }
    else if (e.key === 'Backspace') q = q.slice(0, -1)
    else if (e.key.length === 1) { q += e.key; hi = 0 }
  }
  function outside(e: MouseEvent) { if (open && !box.contains(e.target as Node)) { open = false; q = '' } }
</script>

<svelte:window onclick={outside} />

<div class="pick field" class:wide bind:this={box}>
  {#if label}<span>{label}</span>{/if}
  <button type="button" class="input trigger" onclick={() => (open = !open)} onkeydown={key}>
    {#if cur?.color != null}<i class="dot" style:background={css(cur.color)}></i>{:else if cur?.icon}<span class="ic">{cur.icon}</span>{/if}
    <span class="grow ell">{cur ? cur.label : placeholder}</span>
    {#if q}<span class="badge">{q}</span>{/if}
    <span class="muted">▾</span>
  </button>
  {#if open}
    <div class="menu">
      {#each shown as o, i}
        <button type="button" class="opt" class:hi={i === hi} class:sel={o.value === value} class:indent={o.indent} onclick={() => pick(o)} onmouseenter={() => (hi = i)}>
          {#if o.color != null}<i class="dot" style:background={css(o.color)}></i>{:else if o.icon}<span class="ic">{o.icon}</span>{:else}<i class="dot" style:visibility="hidden"></i>{/if}
          <span class="grow ell">{o.label}</span>
          {#if o.sub}<span class="muted small">{o.sub}</span>{/if}
        </button>
      {:else}
        <div class="muted small" style="padding:8px">Nic nenalezeno</div>
      {/each}
    </div>
  {/if}
</div>

<style>
  .pick { position: relative; }
  .pick:not(.wide) { display: inline-flex; }
  .trigger { display: flex; align-items: center; gap: 8px; text-align: left; cursor: pointer; }
  .menu { position: absolute; top: 100%; left: 0; right: 0; min-width: 220px; z-index: 30; margin-top: 4px; background: var(--surface); border: 1px solid var(--outline); border-radius: 10px; box-shadow: 0 8px 24px #0003; max-height: 320px; overflow-y: auto; padding: 4px; }
  .opt { display: flex; align-items: center; gap: 8px; width: 100%; border: 0; background: transparent; padding: 7px 9px; border-radius: 7px; cursor: pointer; text-align: left; }
  .opt.hi { background: var(--surface-2); }
  .opt.sel { font-weight: 600; }
  .opt.indent { padding-left: 32px; }
  .ic { width: 12px; text-align: center; font-size: .8rem; }
</style>
