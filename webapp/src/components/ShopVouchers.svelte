<script lang="ts">
  // Kterými poukazy se platí; použijí se v pořadí výběru (VoucherSheet v aplikaci).
  import Dialog from './Dialog.svelte'
  import Icon from './Icon.svelte'
  import { shop } from '../lib/shop.svelte'
  let { onclose }: { onclose: () => void } = $props()
  const toggle = (uid: string) => shop.patch((s) => (s.vouchers = s.vouchers.includes(uid) ? s.vouchers.filter((x) => x !== uid) : [...s.vouchers, uid]))
</script>

<Dialog title="Platba poukazem" {onclose}>
  {#each shop.view!.vouchers as v (v.uid)}
    <label class="switch"><input type="checkbox" checked={v.on} disabled={!v.ok && !v.on} onchange={() => toggle(v.uid)} />
      <span class="grow">{v.name}<span class="small muted sub">{!v.ok ? 'Chybí kurz' : v.use ?? (v.on ? 'Není potřeba' : '')}</span></span><b class="num">{v.value}</b></label>
  {:else}<p class="muted">Nemáš žádný platný poukaz s hodnotou. Přidáš ho v části Poukazy.</p>{/each}
  <button class="btn primary" onclick={onclose}><Icon name="check" />Hotovo</button>
</Dialog>

<style>.sub { display: block; }</style>
