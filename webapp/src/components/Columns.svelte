<script lang="ts">
  // Sloupcový graf po měsících (ColumnChart).
  import { css } from '../lib/ui'
  let { groups, series, fmt, limit = null }: { groups: { label: string; values: number[] }[]; series: { label: string; color: number }[]; fmt: (n: number) => string; limit?: number | null } = $props()
  let max = $derived(Math.max(1, limit ?? 0, ...groups.flatMap((g) => g.values)))
  // Při mnoha sloupcích jen každý několikátý popisek
  let step = $derived(Math.max(1, Math.ceil(groups.length / 14)))
  let hover = $state<number | null>(null)
</script>

<div class="cc">
  <div class="legend small">{#each series as s}<span class="row" style="gap:4px"><i class="dot" style:background={css(s.color)}></i>{s.label}</span>{/each}
    {#if limit}<span>Limit {fmt(limit)} na den</span>{/if}
    {#if hover != null}<span class="right num">{groups[hover].label}: {groups[hover].values.map(fmt).join(' / ')}</span>{/if}</div>
  <div class="plot">
    {#if limit}<div class="limit" title="Limit {fmt(limit)}" style:bottom="calc(18px + (100% - 18px) * {limit / max})"></div>{/if}
    {#each groups as g, i}
      <div class="grp" role="presentation" onmouseenter={() => (hover = i)} onmouseleave={() => (hover = null)}>
        <div class="cols">{#each g.values as v, j}<div class="c" style:height="{(v / max) * 100}%" style:background={css(series[j].color)} title={fmt(v)}></div>{/each}</div>
        <span class="lbl">{i % step ? ' ' : g.label}</span>
      </div>
    {/each}
  </div>
</div>

<style>
  .cc { display: flex; flex-direction: column; height: 100%; gap: 6px; min-height: 0; }
  .legend { display: flex; gap: 12px; color: var(--muted); }
  .limit { position: absolute; left: 0; right: 0; border-top: 2px dashed var(--muted); }
  .plot { position: relative; flex: 1; display: flex; gap: 6px; align-items: stretch; min-height: 60px; }
  .grp { flex: 1; display: flex; flex-direction: column; align-items: center; min-width: 0; }
  .cols { flex: 1; width: 100%; display: flex; gap: 2px; align-items: flex-end; justify-content: center; border-bottom: 1px solid var(--outline); }
  .c { flex: 1; max-width: 18px; border-radius: 3px 3px 0 0; min-height: 1px; }
  .lbl { font-size: .7rem; color: var(--muted); margin-top: 3px; height: 15px; line-height: 15px; white-space: nowrap; }
</style>
