<script lang="ts">
  // Množství položky nákupu: kusy, váha nebo objem (QuantityDialog v aplikaci).
  import { untrack } from 'svelte'
  import Dialog from './Dialog.svelte'
  import Icon from './Icon.svelte'
  import { shop, type Item } from '../lib/shop.svelte'
  let { onclose }: { onclose: () => void } = $props()
  const d = untrack(() => shop.state!.cart.draft)
  let unit = $state<Item['unit']>(d.unit), text = $state(String(d.quantity)), step = $state(d.step)
  let q = $derived(shop.calc.parseQuantity(text, unit) ?? null)
  let small = $derived(shop.view!.units.find((u) => u[0] === unit)![2])
  function pick(u: Item['unit']) {
    // kusy a váha nejdou převést, začne se rozumnou hodnotou
    if ((u === 'KS') !== (unit === 'KS')) text = u === 'KS' ? '1' : '100'
    unit = u
  }
  function save() {
    if (q == null) return
    shop.draft({ quantity: q, unit, step, discount: d.discount?.kind === 'PIECES' && unit !== 'KS' ? null : d.discount }); onclose()
  }
</script>

<Dialog title="Množství" {onclose}>
  <form class="col" onsubmit={(e) => { e.preventDefault(); save() }}>
    <div class="chips">{#each shop.view!.units as [u, l]}<button type="button" class="chip" class:on={unit === u} onclick={() => pick(u)}>{l}</button>{/each}</div>
    <label class="field"><span>{unit === 'KS' ? 'Počet' : `Kolik (${small})`}</span><input class="input num" class:bad={q == null} inputmode={unit === 'KS' ? 'numeric' : 'text'} data-focus bind:value={text} />
      {#if unit !== 'KS'}<span class="hint">{unit === 'L' ? 'Jde i 1,5 l' : 'Jde i 1,25 kg'}</span>{/if}</label>
    {#if unit !== 'KS'}
      <div class="chips">{#each [100, 250, 500, 1000] as n}<button type="button" class="chip" onclick={() => (text = String(n))}>{shop.calc.quantityText(n, unit)}</button>{/each}</div>
      <div class="field"><span>Tlačítka + a − mění o</span><div class="chips">{#each [1, 10, 50, 100] as n}<button type="button" class="chip" class:on={step === n} onclick={() => (step = n)}>{n} {small}</button>{/each}</div></div>
    {/if}
    <button class="btn primary" disabled={q == null}><Icon name="check" />Použít</button>
  </form>
</Dialog>
