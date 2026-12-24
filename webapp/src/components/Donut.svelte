<script lang="ts">
  // Prstencový graf s legendou (ui/Charts.kt DonutChart); klepnutím se výseč vybere.
  import { css, type Slice } from '../lib/ui'

  let { slices, title, value, bars = false }: { slices: Slice[]; title: string; value: string; bars?: boolean } = $props()
  let sel = $state<number | null>(null)
  let total = $derived(slices.reduce((a, s) => a + s.value, 0))
  let arcs = $derived.by(() => {
    let a = -Math.PI / 2
    const gap = slices.length > 1 ? 0.03 : 0
    return slices.map((s) => {
      const sweep = total > 0 ? (s.value / total) * Math.PI * 2 : 0
      const a0 = a + gap / 2, a1 = a + sweep - gap / 2
      a += sweep
      const r = 42, large = a1 - a0 > Math.PI ? 1 : 0
      const p = (t: number) => `${50 + r * Math.cos(t)} ${50 + r * Math.sin(t)}`
      return sweep >= Math.PI * 2 - 0.001 ? `M 50 8 A 42 42 0 1 1 49.99 8` : `M ${p(a0)} A ${r} ${r} 0 ${large} 1 ${p(Math.max(a0, a1))}`
    })
  })
  let max = $derived(Math.max(1, ...slices.map((s) => s.value)))
</script>

{#if !slices.length}
  <div class="muted small">Žádná data za období</div>
{:else if bars}
  <div class="bars">
    {#each slices as s}
      <div class="bar-row"><span class="ell small">{s.label}</span>
        <div class="track"><div class="fill" style:width="{(s.value / max) * 100}%" style:background={css(s.color)}></div></div>
        <span class="num small">{s.text}</span></div>
    {/each}
  </div>
{:else}
  <div class="donut">
    <svg viewBox="0 0 100 100">
      {#each arcs as d, i}
        <path {d} fill="none" stroke={css(slices[i].color)} stroke-width={sel === i ? 13 : 10} stroke-linecap="butt" role="button" tabindex="-1"
          onclick={() => (sel = sel === i ? null : i)} onkeydown={() => {}} style="cursor:pointer" />
      {/each}
      <text x="50" y="46" text-anchor="middle" class="t1">{sel != null ? slices[sel].label : title}</text>
      <text x="50" y="58" text-anchor="middle" class="t2">{sel != null ? slices[sel].text : value}</text>
    </svg>
    {#if slices.length > 1}
      <div class="legend">
        {#each slices as s, i}
          <button class="lg" class:on={sel === i} onclick={() => (sel = sel === i ? null : i)}>
            <i class="dot" style:background={css(s.color)}></i><span class="grow ell">{s.label}</span><span class="num">{s.text}</span>
          </button>
        {/each}
      </div>
    {/if}
  </div>
{/if}

<style>
  .donut { display: flex; gap: 14px; align-items: center; height: 100%; min-height: 0; }
  svg { height: 100%; max-height: 180px; max-width: 45%; aspect-ratio: 1; flex: none; }
  .t1 { font-size: 7px; fill: var(--muted); } .t2 { font-size: 8.5px; font-weight: 600; fill: var(--text); }
  .legend { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; overflow-y: auto; max-height: 100%; }
  .lg { display: flex; gap: 8px; align-items: center; border: 0; background: transparent; padding: 3px 4px; border-radius: 6px; cursor: pointer; font-size: .82rem; text-align: left; }
  .lg.on { background: var(--surface-2); font-weight: 600; }
  .bars { display: flex; flex-direction: column; gap: 6px; overflow-y: auto; }
  .bar-row { display: grid; grid-template-columns: minmax(70px, 30%) 1fr auto; gap: 8px; align-items: center; }
  .track { height: 10px; background: var(--surface-3); border-radius: 5px; overflow: hidden; }
  .fill { height: 100%; border-radius: 5px; }
</style>
