<script lang="ts">
  // Vyskakovací okénko u tlačítka [anchor]. Je „fixed“, takže ho neořízne rolovací panel; vždy se vejde do okna a drží se tlačítka i při rolování.
  // Zavře se klepnutím vedle nebo Esc.
  import { onMount, type Snippet } from 'svelte'
  let { anchor, onclose, width = 0, label, children }:
    { anchor: HTMLElement; onclose: () => void; width?: number; label: string; children: Snippet } = $props()
  let el: HTMLDivElement
  let pos = $state('visibility:hidden;top:0;left:0')

  function place() {
    const r = anchor.getBoundingClientRect(), w = Math.min(width || Math.max(240, Math.min(r.width, 380)), innerWidth - 16)
    el.style.width = w + 'px'
    const h = Math.min(el.scrollHeight + 2, innerHeight - 16), below = r.bottom + 6
    const top = below + h <= innerHeight - 8 ? below : r.top - 6 - h >= 8 ? r.top - 6 - h : Math.max(8, innerHeight - 8 - h)
    pos = `top:${top}px;left:${Math.max(8, Math.min(r.left, innerWidth - w - 8))}px;width:${w}px`
  }
  onMount(() => {
    place()
    const o = new ResizeObserver(place)
    for (const c of el.children) o.observe(c)
    el.focus({ preventScroll: true })
    return () => o.disconnect()
  })
  function outside(e: Event) { const t = e.target as Node; if (!el.contains(t) && !anchor.contains(t)) onclose() }
  function key(e: KeyboardEvent) { if (e.key === 'Escape') { e.stopPropagation(); e.preventDefault(); onclose(); anchor.focus() } }
</script>

<svelte:window onpointerdowncapture={outside} onscrollcapture={(e) => { if (!el.contains(e.target as Node)) place() }} onresize={place} onkeydowncapture={key} />

<div class="popup" role="dialog" aria-label={label} tabindex="-1" bind:this={el} style={pos}><div class="in">{@render children()}</div></div>

<style>
  .popup { position: fixed; z-index: 100; box-sizing: border-box; max-height: calc(100dvh - 16px); overflow-y: auto; overscroll-behavior: contain; background: var(--surface); color: var(--text);
    border: 1px solid var(--outline); border-radius: 16px; box-shadow: 0 12px 32px #0006; outline: none; animation: pop .12s ease-out; }
  .in { padding: 14px; display: flex; flex-direction: column; gap: 12px; min-width: 0; }
  @keyframes pop { from { opacity: 0; transform: translateY(-4px) scale(.98); } }
</style>
