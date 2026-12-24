<script lang="ts">
  // Výběr ikony s hledáním (IconPicker v ui/Common.kt).
  import { CATALOG } from '../lib/iconCatalog'
  import { matchesQuery } from '../lib/ui'
  import CatalogIcon from './CatalogIcon.svelte'
  import Popup from './Popup.svelte'
  let { value, onchange }: { value: string; onchange: (key: string) => void } = $props()
  let anchor: HTMLButtonElement | undefined = $state()
  let open = $state(false), query = $state('')
  let found = $derived(CATALOG.filter((x) => matchesQuery(query, x[1], x[0])))
</script>

<div><button type="button" class="btn" bind:this={anchor} aria-expanded={open} onclick={() => { open = !open; query = '' }}><CatalogIcon name={value} size={18} />Změnit ikonu</button></div>
{#if open && anchor}
  <Popup {anchor} onclose={() => (open = false)} width={380} label="Vyber ikonu">
    <input class="input" placeholder="Hledat (např. auto, jídlo)" aria-label="Hledat ikonu" bind:value={query} />
    <div class="icons">
      {#each found as x (x[0])}<button type="button" class:on={x[0] === value} title={x[1]} aria-label={x[1]} onclick={() => { onchange(x[0]); open = false }}><CatalogIcon name={x[0]} /></button>{/each}
    </div>
    {#if !found.length}<span class="muted small">Nic nenalezeno</span>{/if}
  </Popup>
{/if}

<style>
  .icons { display: grid; grid-template-columns: repeat(auto-fill, minmax(42px, 1fr)); gap: 4px; height: min(300px, 50dvh); align-content: start; overflow-y: auto; overscroll-behavior: contain; }
  .icons button { height: 42px; border: 0; border-radius: 12px; background: transparent; color: var(--text); cursor: pointer; display: grid; place-items: center; padding: 0; }
  .icons button:hover { background: var(--surface-2); }
  .icons button.on { background: var(--primary-c); color: var(--on-primary-c); }
</style>
