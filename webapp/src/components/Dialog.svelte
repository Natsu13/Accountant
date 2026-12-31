<script lang="ts">
  // Okno uprostřed s nadpisem; zavře se křížkem, klepnutím vedle nebo Esc.
  import type { Snippet } from 'svelte'
  import Icon from './Icon.svelte'
  let { title, onclose, children }: { title: string; onclose: () => void; children: Snippet } = $props()
  let box: HTMLElement
  $effect(() => { const back = document.activeElement as HTMLElement | null; (box.querySelector<HTMLElement>('[data-focus]') ?? box).focus(); return () => back?.focus?.() })
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape' && !e.defaultPrevented) onclose() }} />
<div class="modal-back" role="presentation" onpointerdown={(e) => e.target === e.currentTarget && onclose()}>
  <div class="modal" role="dialog" aria-modal="true" aria-label={title} tabindex="-1" bind:this={box}>
    <div class="row"><b class="grow title">{title}</b><button class="icon-btn" aria-label="Zavřít" onclick={onclose}><Icon name="close" size={20} /></button></div>
    {@render children()}
  </div>
</div>

<style>
  .modal { outline: none; }
  .title { font-size: 1.1rem; }
</style>
