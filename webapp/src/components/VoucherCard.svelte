<script lang="ts" module>
  export interface Voucher { uid: string; name: string; color: number; dark: boolean; icon: string; note: string; value: string | null; validity: string | null; active: boolean; soon: boolean; code: string; format: string }
</script>

<script lang="ts">
  // Poukaz jako karta přes celou obrazovku pro pokladnu: kód na bílém podkladu, hodnota, platnost a útrata.
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { fieldsOf, put } from '../lib/records'
  import { css } from '../lib/ui'
  import { codeSvg } from '../lib/barcode'
  import Icon from './Icon.svelte'
  import CatalogIcon from './CatalogIcon.svelte'
  import AmountField from './AmountField.svelte'
  let { v, onclose }: { v: Voucher; onclose: () => void } = $props()
  let svg = $derived(v.code ? codeSvg(app.fin!.model, v.format, v.code) : null)
  let f = $derived(fieldsOf('vouchers', v.uid))
  let left = $derived(Number(f.remaining ?? 0)), cur = $derived(String(f.currency))
  let spending = $state(false), expr = $state('')
  let a = $derived(expr.trim() ? evaluateAmount(expr, cur, app.ctx!).minor : null)
  /** Zavřením karty [v] zmizí, proto uid předem. */
  function edit() { const uid = v.uid; onclose(); go('/poukazy/' + uid) }
  function spend() { if (a == null || a <= 0 || a > left) return; put('vouchers', v.uid, { ...f, remaining: left - a }); spending = false }
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') onclose() }} />
<div class="back" role="dialog" aria-modal="true" aria-label={v.name}>
  <div class="face col" style:background={css(v.color)} style:color={v.dark ? '#000' : '#fff'}>
    <div class="row"><CatalogIcon name={v.icon} size={30} /><b class="grow title">{v.name}</b><button class="icon-btn x" aria-label="Zavřít" onclick={onclose}><Icon name="close" /></button></div>
    {#if v.value}<b class="val">{v.value}</b>{/if}
    {#if v.validity}<span>{v.validity}</span>{/if}
    {#if v.code}
      <div class="code">
        {#if svg}<svg viewBox="0 0 {svg.w} {svg.h}" class:linear={svg.linear} preserveAspectRatio={svg.linear ? 'none' : 'xMidYMid'} shape-rendering="crispEdges" role="img" aria-label="Kód karty"><path d={svg.path} fill="#000" /></svg>{/if}
        <b>{v.code}</b>
        {#if !svg}<span class="small">Obrázek tohohle druhu kódu umí ukázat jen aplikace v telefonu.</span>{/if}
      </div>
    {/if}
    {#if v.note}<span class="note">{v.note}</span>{/if}
    {#if spending}
      <div class="card col form">
        <AmountField bind:value={expr} currency={cur} label="Kolik jsi utratil(a)?" />
        {#if a != null && a > left}<span class="err small">Tolik na poukazu není.</span>{/if}
        <div class="row wrap"><button class="btn primary" disabled={a == null || a <= 0 || a > left} onclick={spend}><Icon name="save" />Uložit</button>
          <button class="btn" onclick={() => (expr = toInput(left, cur, app.settings!.decimalComma))}><Icon name="check" />Všechno</button>
          <button class="btn" onclick={() => (spending = false)}><Icon name="close" />Zrušit</button></div>
      </div>
    {:else}
      <div class="row wrap">{#if left > 0}<button class="btn primary" onclick={() => { expr = ''; spending = true }}><Icon name="payments" />Utratit</button>{/if}
        <button class="btn" onclick={edit}><Icon name="edit" />Upravit</button></div>
    {/if}
  </div>
</div>

<style>
  .back { position: fixed; inset: 0; z-index: 100; background: rgb(0 0 0 / 0.6); display: grid; place-items: center; padding: 16px; overflow: auto; }
  .face { width: min(440px, 100%); border-radius: 20px; padding: 20px; gap: 10px; box-sizing: border-box; min-width: 0; }
  .title { font-size: 1.3rem; overflow-wrap: anywhere; min-width: 0; }
  .val { font-size: 1.7rem; overflow-wrap: anywhere; }
  .x { color: inherit; }
  .code { background: #fff; color: #000; border-radius: 14px; padding: 18px 8px; display: flex; flex-direction: column; align-items: center; gap: 10px; text-align: center; }
  .code b { font-size: 1.15rem; overflow-wrap: anywhere; }
  svg { width: 75%; }
  svg.linear { width: 100%; height: 110px; }
  .note { overflow-wrap: anywhere; }
  .form { color: var(--text); }
</style>
