<script lang="ts">
  // Sleva na položku, nebo na celý nákup [cart] (DiscountDialog v aplikaci).
  import { untrack } from 'svelte'
  import Dialog from './Dialog.svelte'
  import Icon from './Icon.svelte'
  import { app } from '../lib/state.svelte'
  import { SW } from '../lib/shared'
  import { toInput } from '../lib/money'
  import { shop, type Discount } from '../lib/shop.svelte'
  let { cart = false, onclose }: { cart?: boolean; onclose: () => void } = $props()
  const comma = app.settings!.decimalComma
  const c = untrack(() => shop.state!.cart), v = untrack(() => shop.view!), whole = untrack(() => cart)
  const start = whole ? c.discount : c.draft.discount
  const pieces = !whole && c.draft.unit === 'KS' && c.draft.quantity > 1 ? c.draft.quantity : null
  const cur = (start?.kind === 'AMOUNT' && start.currency) || (whole ? c.currency : v.priceCurrency)
  let kind = $state<Discount['kind']>(start && (start.kind !== 'PIECES' || pieces) ? start.kind : 'PERCENT')
  let percent = $state(start?.kind === 'PERCENT' ? SW.rateText(start.value, comma).replace(/\s*%$/, '') : '')
  let amount = $state(start?.kind === 'AMOUNT' ? toInput(start.value, cur, comma) : '')
  let free = $state(start?.kind === 'PIECES' ? Math.min(start.value, pieces ?? 1) : 1)
  let value = $derived.by((): Discount | null => {
    if (kind === 'PIECES') return { kind, value: free, currency: '' }
    const n = kind === 'PERCENT' ? SW.parseRate(percent) : shop.calc.price(amount, cur)
    return n != null && n > 0 ? { kind, value: n, currency: kind === 'AMOUNT' ? cur : '' } : null
  })
  const KINDS: [Discount['kind'], string][] = [['PERCENT', 'Procenta'], ['AMOUNT', 'Částka'], ...(pieces ? [['PIECES', 'Kusy zdarma'] as [Discount['kind'], string]] : [])]
  function save(d: Discount | null) { if (whole) shop.patch((s) => (s.cart.discount = d)); else shop.draft({ discount: d }); onclose() }
</script>

<Dialog title={cart ? 'Sleva na celý nákup' : 'Sleva na položku'} {onclose}>
  <form class="col" onsubmit={(e) => { e.preventDefault(); if (value) save(value) }}>
    <div class="chips">{#each KINDS as [k, l]}<button type="button" class="chip" class:on={kind === k} onclick={() => (kind = k)}>{l}</button>{/each}</div>
    {#if kind === 'PERCENT'}
      <div class="chips">{#each [10, 15, 20, 25, 30, 50] as p}<button type="button" class="chip" onclick={() => (percent = String(p))}>{p} %</button>{/each}</div>
      <label class="field"><span>Sleva v %</span><input class="input num" class:bad={!!percent.trim() && !value} inputmode="decimal" data-focus bind:value={percent} /></label>
    {:else if kind === 'AMOUNT'}
      <label class="field"><span>{cart ? 'Sleva z celého nákupu' : 'Sleva z celé položky'} ({cur})</span><input class="input num" class:bad={!!amount.trim() && !value} inputmode="decimal" bind:value={amount} /></label>
    {:else}
      <div class="row"><span class="grow">Zdarma {free} z {pieces} ks</span><button type="button" class="btn" aria-label="Ubrat" disabled={free <= 1} onclick={() => free--}>−</button><button type="button" class="btn" aria-label="Přidat" disabled={free >= pieces!} onclick={() => free++}>+</button></div>
    {/if}
    <div class="row wrap"><button class="btn primary grow" disabled={!value}><Icon name="check" />Použít</button>
      {#if start}<button type="button" class="btn" onclick={() => save(null)}><Icon name="delete" />Zrušit slevu</button>{/if}</div>
  </form>
</Dialog>
