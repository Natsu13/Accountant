<script lang="ts">
  // Tok peněz (Sankey) ze sdíleného MoneyFlow: uzly ve sloupcích, pruhy podle částky; klik na uzel = odkud a kam.
  import { app } from '../../lib/state.svelte'
  import { formatMoney } from '../../lib/money'
  import { css } from '../../lib/ui'
  import MonthNav from './MonthNav.svelte'
  const start = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1)
  let y = $state(start[0]), m = $state(start[1])
  let mode = $state<'ACCOUNTS' | 'CATEGORIES'>('ACCOUNTS')
  let selected = $state<string | null>(null)
  let s = $derived(app.settings!)
  const rates = (c: string) => app.rates(c)?.toPlain() ?? null
  const W = 900
  let probe = $derived(app.fin!.model.flow(y, m, s.budgetStartDay || 1, mode, rates, s.defaultCurrency, W, 400, 10, 8))
  let H = $derived.by(() => { const c = new Map<number, number>(); for (const n of probe.nodes) c.set(n.column, (c.get(n.column) ?? 0) + 1); return Math.max(320, Math.max(0, ...c.values()) * 44 + 40) })
  let g = $derived(app.fin!.model.flow(y, m, s.budgetStartDay || 1, mode, rates, s.defaultCurrency, W, H, 10, 8))
  let byId = $derived(new Map(g.nodes.map((n) => [n.id, n])))
  let sel = $derived(selected && byId.has(selected) ? byId.get(selected)! : null)
  const money = (v: number) => formatMoney(v, s.defaultCurrency, s.decimalComma)
  const band = (b: { x0: number; y0: number; x1: number; y1: number; w: number }) => {
    const mx = (b.x0 + b.x1) / 2
    return `M${b.x0},${b.y0}C${mx},${b.y0} ${mx},${b.y1} ${b.x1},${b.y1}L${b.x1},${b.y1 + b.w}C${mx},${b.y1 + b.w} ${mx},${b.y0 + b.w} ${b.x0},${b.y0 + b.w}Z`
  }
  let last = $derived(g.columns - 1)
  let ins = $derived(sel ? g.links.filter((l) => l.to === sel.id).sort((a, b) => b.value - a.value) : [])
  let outs = $derived(sel ? g.links.filter((l) => l.from === sel.id).sort((a, b) => b.value - a.value) : [])
</script>

{#snippet frow(label: string, color: number, value: number, of: number)}
  <div class="row line"><i class="dot" style:background={css(color)}></i><span class="grow ell">{label}</span>
    {#if of > 0}<span class="small muted">{Math.floor((value * 100) / of)} %</span>{/if}<b class="num">{money(value)}</b></div>
{/snippet}

<div class="row wrap">
  <div class="grow"><MonthNav bind:y bind:m /></div>
  <div class="chips">
    <button class="chip" class:on={mode === 'ACCOUNTS'} onclick={() => { mode = 'ACCOUNTS'; selected = null }}>Přes účty</button>
    <button class="chip" class:on={mode === 'CATEGORIES'} onclick={() => { mode = 'CATEGORIES'; selected = null }}>Kategorie</button>
  </div>
</div>
<p>Příjmy {money(g.income)} · výdaje {money(g.expense)} · {g.income - g.expense >= 0 ? `uspořeno ${money(g.income - g.expense)}` : `z úspor ${money(g.expense - g.income)}`}</p>
{#if !g.nodes.length}
  <p class="muted">V tomhle měsíci nejsou žádné příjmy ani výdaje na účtech v přehledu.</p>
{:else}
  <svg viewBox="0 0 {W} {H}" class="sankey" role="img" aria-label="Tok peněz">
    {#each g.links as b, i (i)}
      <path d={band(b)} fill={css(b.color)} opacity={sel ? (b.from === sel.id || b.to === sel.id ? 0.6 : 0.12) : 0.35} />
    {/each}
    {#each g.nodes as n (n.id)}
      <g class="node" role="button" tabindex="0" onclick={() => (selected = selected === n.id ? null : n.id)} onkeydown={(e) => e.key === 'Enter' && (selected = selected === n.id ? null : n.id)}>
        <rect x={n.x} y={n.y} width={n.w} height={n.h} fill={css(n.color)} rx="2" />
        <text x={n.x + n.w + 4} y={n.y + n.h / 2 - 2} class="lbl" class:on={sel?.id === n.id}>{n.label}</text>
        <text x={n.x + n.w + 4} y={n.y + n.h / 2 + 12} class="val">{money(n.value)}</text>
      </g>
    {/each}
  </svg>
  <p class="small muted">Klikni na uzel pro podrobnosti.{mode === 'ACCOUNTS' ? ' Vlevo účet, kam peníze přišly, vpravo účet, ze kterého se platilo.' : ''}</p>
  {#if sel}
    <div class="section-title">{sel.label}: {money(sel.value)}</div>
    {#if ins.length}<span class="small muted">Přišlo z</span>{/if}
    {#each ins as l}{@render frow(byId.get(l.from)!.label, byId.get(l.from)!.color, l.value, sel.value)}{/each}
    {#if outs.length}<span class="small muted">Odešlo do</span>{/if}
    {#each outs as l}{@render frow(byId.get(l.to)!.label, byId.get(l.to)!.color, l.value, sel.value)}{/each}
  {:else}
    <div class="section-title">Největší výdaje</div>
    {#each g.nodes.filter((n) => n.column === last && n.id !== 'rest') as n (n.id)}{@render frow(n.label, n.color, n.value, g.expense)}{/each}
  {/if}
{/if}

<style>
  .sankey { width: 100%; max-width: 1100px; height: auto; background: var(--surface); border-radius: 12px; padding: 8px; box-sizing: border-box; }
  .node { cursor: pointer; }
  .lbl { fill: var(--text, currentColor); font-size: 13px; } .lbl.on { font-weight: 700; }
  .val { fill: var(--muted); font-size: 11px; }
  .line { max-width: 640px; }
</style>
