<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Přepínání rozpočtového měsíce (dopředu nejvýš do aktuálního).
  import { app } from '../../lib/state.svelte'
  let { y = $bindable(), m = $bindable(), wide = false }: { y: number; m: number; wide?: boolean } = $props()
  const cur = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1)
  let atEnd = $derived(y * 12 + m >= cur[0] * 12 + cur[1])
  const shift = (n: number) => { const i = y * 12 + m - 1 + n; y = Math.floor(i / 12); m = (i % 12) + 1 }
  let name = $derived(app.fin!.model.monthName(y, m))
</script>

<div class="row nav" class:wide>
  <button class="btn" onclick={() => shift(-1)} aria-label="Předchozí měsíc"><Icon name="left" /></button>
  <b class="grow center">{name[0].toUpperCase() + name.slice(1)}</b>
  <button class="btn" onclick={() => shift(1)} disabled={atEnd} aria-label="Další měsíc"><Icon name="right" /></button>
</div>

<style>.nav { max-width: 520px; } .nav.wide { max-width: none; } .center { text-align: center; }</style>
