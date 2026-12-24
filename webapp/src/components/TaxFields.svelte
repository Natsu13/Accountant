<script lang="ts" module>
  export interface TaxField { key: string; label: string; type: 'TEXT' | 'NUMBER' | 'MONEY' | 'BOOL' | 'CHOICE'; hint: string; value: string; options: [string, string][] }
</script>

<script lang="ts">
  // Pole formuláře pro daně (TaxReturn.Field ve sdíleném modulu).
  import Pick from './Pick.svelte'

  let { fields, set }: { fields: TaxField[]; set: (key: string, value: string) => void } = $props()
</script>

<div class="fields">
  {#each fields as f (f.key)}
    {#if f.type === 'BOOL'}
      <label class="switch wide"><input type="checkbox" checked={f.value === '1'} onchange={(e) => set(f.key, e.currentTarget.checked ? '1' : '')} />
        <span>{f.label}{#if f.hint}<span class="muted small hint">{f.hint}</span>{/if}</span></label>
    {:else if f.type === 'CHOICE'}
      <Pick label={f.label} options={f.options.map(([value, label]) => ({ value, label }))} value={f.value || f.options[0][0]} onchange={(v) => set(f.key, v)} />
    {:else}
      <label class="field"><span>{f.label}</span>
        <input class="input" autocomplete="off" inputmode={f.type === 'TEXT' ? 'text' : f.type === 'MONEY' ? 'decimal' : 'numeric'} value={f.value} onchange={(e) => set(f.key, e.currentTarget.value)} />
        {#if f.hint}<span class="muted small">{f.hint}</span>{/if}</label>
    {/if}
  {/each}
</div>

<style>
  .fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 12px; align-items: start; }
  .wide { grid-column: 1 / -1; }
  .hint { display: block; }
</style>
