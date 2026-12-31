<script lang="ts">
  // Nákup: kalkulačka (/nakup), seznam (/nakup/seznam) a zápis na účet (/nakup/hotovo). ShoppingScreen v aplikaci.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { shop } from '../lib/shop.svelte'
  import ShoppingCalcView from './ShoppingCalc.svelte'
  import ShoppingFinish from './ShoppingFinish.svelte'
  import ShoppingList from './ShoppingList.svelte'

  let part = $derived(app.route.split('/')[2] ?? '')
  $effect(() => { app.vault; shop.open() })
  let left = $derived(shop.view?.list.filter((e) => !e.done).length ?? 0)
</script>

{#if part === 'hotovo' && shop.state?.cart.items.length}<ShoppingFinish />
{:else}
  <div class="col page" class:narrow={part === 'seznam'}>
    <div class="row wrap"><h1 class="grow">Nákup</h1>
      <div class="seg"><button class:on={part !== 'seznam'} onclick={() => go('/nakup')}><Icon name="calculate" size={18} />Kalkulačka</button>
        <button class:on={part === 'seznam'} onclick={() => go('/nakup/seznam')}><Icon name="check" size={18} />Seznam{left ? ` (${left})` : ''}</button></div></div>
    {#if part === 'seznam'}<ShoppingList />
    {:else if !shop.loaded}<p class="muted">Načítám…</p>
    {:else if !shop.state}
      <p class="muted">Nejdřív si založ účet, ze kterého budeš platit.</p>
      <div class="row"><button class="btn primary" onclick={() => go('/ucty')}><Icon name="add" />Založit účet</button></div>
    {:else}<ShoppingCalcView />{/if}
  </div>
{/if}

<style>
  .page { max-width: 1100px; } .narrow { max-width: 760px; }
</style>
