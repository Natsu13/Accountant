<script lang="ts">
  // Výběr barvy z palety (ui/ColorPicker.kt).
  import { PALETTE, css } from '../lib/ui'
  let { value, onchange }: { value: number; onchange: (c: number) => void } = $props()
  const same = (a: number, b: number) => ((a ^ b) & 0xffffff) === 0
</script>

<div class="swatches">
  {#each PALETTE as c}
    <button type="button" class:on={same(c, value)} style:background={css(c)} aria-label="Barva" onclick={() => onchange(c | 0)}></button>
  {/each}
</div>
