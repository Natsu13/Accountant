<script lang="ts">
  // Pole pro částku s kalkulačkou (ui/AmountField.kt): výraz, měna, @id; výsledek pod polem.
  import { app } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import Pick from './Pick.svelte'
  // s [currencies] je výběr měny přímo v poli vpravo
  let { value = $bindable(), currency, label, allowNegative = false, hint = 'Lze psát výpočet: 120 + 3 * 45, 50 EUR, @ucet', currencies = null, oncurrency }:
    { value: string; currency: string; label: string; allowNegative?: boolean; hint?: string; currencies?: string[] | null; oncurrency?: (c: string) => void } = $props()
  let ev = $derived(app.ctx ? evaluateAmount(value, currency, app.ctx) : { minor: null, text: null, error: null })
  let negative = $derived(!allowNegative && (ev.minor ?? 0) < 0)
  let isPlain = $derived(/^\s*-?[\d\s]*([.,]\d*)?\s*$/.test(value))
</script>

{#snippet info()}
  {#if ev.error}<span class="hint err">{ev.error}</span>
  {:else if negative}<span class="hint err">Částka nesmí být záporná</span>
  {:else if ev.text && !isPlain}<span class="hint">= <b>{ev.text}</b></span>
  {:else if hint}<span class="hint">{hint}</span>{/if}
{/snippet}

{#if currencies}
  <div class="field">
    <span>{label}</span>
    <div class="joined" class:bad={!!ev.error || negative}>
      <input class="input num" aria-label={label} bind:value inputmode="decimal" autocomplete="off" />
      <Pick options={[...new Set([...currencies, currency])].map((c) => ({ value: c, label: c }))} value={currency} onchange={(c) => oncurrency?.(c)} wide={false} ariaLabel="Měna" />
    </div>
    {@render info()}
  </div>
{:else}
<label class="field">
  <span>{label} ({currency})</span>
  <input class="input num" class:bad={!!ev.error || negative} bind:value inputmode="decimal" autocomplete="off" />
  {@render info()}
</label>
{/if}
