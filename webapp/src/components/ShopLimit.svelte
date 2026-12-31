<script lang="ts">
  // Limit na nákup a od kdy upozornit (LimitDialog v aplikaci).
  import { untrack } from 'svelte'
  import Dialog from './Dialog.svelte'
  import Icon from './Icon.svelte'
  import { app } from '../lib/state.svelte'
  import { SW } from '../lib/shared'
  import { toInput } from '../lib/money'
  import { shop, type Limit } from '../lib/shop.svelte'
  let { onclose }: { onclose: () => void } = $props()
  const comma = app.settings!.decimalComma
  const start = untrack(() => shop.state!.data.limit)
  const cur = start.kind === 'AMOUNT' ? start.currency : untrack(() => shop.state!.cart.currency)
  const KINDS: [Limit['kind'], string][] = [['NONE', 'Bez limitu'], ['AMOUNT', 'Pevná částka'], ['PERCENT', 'Procenta z účtu'], ['DAILY', 'Kolik můžu dnes utratit']]
  let kind = $state(start.kind), warn = $state(start.warn)
  let amount = $state(start.kind === 'AMOUNT' ? toInput(start.value, cur, comma) : ''), percent = $state(start.kind === 'PERCENT' ? SW.rateText(start.value, comma).replace(/\s*%$/, '') : '10')
  let value = $derived.by((): Limit | null => {
    if (kind === 'NONE' || kind === 'DAILY') return { kind, value: 0, currency: 'CZK', warn }
    const n = kind === 'AMOUNT' ? shop.calc.price(amount, cur) : SW.parseRate(percent)
    return n != null && n > 0 ? { kind, value: n, currency: kind === 'AMOUNT' ? cur : 'CZK', warn } : null
  })
  let preview = $derived(value && kind !== 'NONE' ? shop.limitPreview(value) : null)
  function save() { if (!value) return; const l = value; shop.patch((s) => (s.data.limit = l)); onclose() }
</script>

<Dialog title="Limit na nákup" {onclose}>
  <form class="col" onsubmit={(e) => { e.preventDefault(); save() }}>
    <div class="chips">{#each KINDS as [k, l]}<button type="button" class="chip" class:on={kind === k} onclick={() => (kind = k)}>{l}</button>{/each}</div>
    {#if kind === 'AMOUNT'}<label class="field"><span>Nejvýš utratit ({cur})</span><input class="input num" inputmode="decimal" bind:value={amount} /></label>
    {:else if kind === 'PERCENT'}<label class="field"><span>Z peněz na účtu (%)</span><input class="input num" class:bad={!value} inputmode="decimal" bind:value={percent} /></label>{/if}
    {#if kind !== 'NONE'}
      {#if value}<span class="muted">{preview ? `Limit teď vychází na ${preview}.` : 'Limit nejde spočítat, chybí kurz.'}</span>{/if}
      <div class="field"><span>Upozornit od</span><div class="chips">{#each [50, 70, 80, 90] as p}<button type="button" class="chip" class:on={warn === p} onclick={() => (warn = p)}>{p} %</button>{/each}</div></div>
    {/if}
    <button class="btn primary" disabled={!value}><Icon name="check" />Použít</button>
  </form>
</Dialog>
