<script lang="ts" module>
  export interface PaletteItem { text: string; label: string; value?: string; group: string }
</script>

<script lang="ts">
  // Údaje k vložení do vzorce nebo šablony: přetažením na místo, nebo kliknutím tam, kde je kurzor.
  let { items, oninsert }: { items: PaletteItem[]; oninsert: (text: string) => void } = $props()
  let q = $state('')
  const plain = (s: string) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
  let shown = $derived.by(() => {
    const words = plain(q).split(/\s+/).filter(Boolean)
    const l = items.filter((i) => { const t = plain(i.text + ' ' + i.label + ' ' + i.group); return words.every((w) => t.includes(w)) })
    const groups = new Map<string, PaletteItem[]>()
    for (const i of l) groups.set(i.group, [...(groups.get(i.group) ?? []), i])
    return [...groups]
  })
</script>

<div class="palette">
  <input class="input" type="search" placeholder="Hledat údaj" aria-label="Hledat údaj" bind:value={q} />
  <div class="items scroll-y">
    {#each shown as [g, l] (g)}
      <details open={q !== '' || shown.length < 3}>
        <summary>{g} <span class="muted small">{l.length}</span></summary>
        {#each l as i (i.text)}
          <!-- div, protože tlačítko ve Firefoxu nejde přetáhnout -->
          <div class="item" role="button" tabindex="0" draggable="true" title="Přetáhni na místo, nebo klikni a vloží se tam, kde je kurzor" onkeydown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); oninsert(i.text) } }}
            ondragstart={(e) => { e.dataTransfer!.setData('text/plain', i.text); e.dataTransfer!.effectAllowed = 'copy' }} onclick={() => oninsert(i.text)}>
            <span class="lab">{i.label}</span><code>{i.text}</code>{#if i.value}<span class="val">{i.value}</span>{/if}
          </div>
        {/each}
      </details>
    {:else}<p class="muted small">Nic takového tu není.</p>{/each}
  </div>
</div>

<style>
  .palette { display: flex; flex-direction: column; gap: 8px; min-width: 0; min-height: 0; }
  .items { max-height: min(62vh, 620px); }
  summary { cursor: pointer; padding: 7px 4px; font-size: .86rem; font-weight: 600; color: var(--primary); }
  .item { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 1px 8px; width: 100%; padding: 6px 8px; border-radius: 8px; cursor: grab; user-select: none; font-size: .84rem; }
  .item:hover, .item:focus-visible { background: var(--surface-2); }
  .lab { grid-column: 1 / -1; }
  code { font-family: ui-monospace, monospace; font-size: .78rem; color: var(--primary); overflow-wrap: anywhere; }
  .val { color: var(--muted); font-size: .78rem; max-width: 110px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
