<script lang="ts" module>
  import type { Finance, Account } from '../lib/finance'
  /** Účty podle rozsahu (AccountScope): overview | all | uids:a,b. */
  export function scopeAccounts(fin: Finance, scope: string): Account[] {
    if (scope === 'all') return fin.accounts.filter((a) => !a.archived)
    if (scope.startsWith('uids:')) { const s = new Set(scope.slice(5).split(',')); return fin.accounts.filter((a) => s.has(a.uid)) }
    return fin.accounts.filter((a) => a.inOverview && !a.archived)
  }
</script>

<script lang="ts">
  import Icon from './Icon.svelte'
  import Popup from './Popup.svelte'
  // Pole „Účty“ (AccountScopePicker): v přehledu / všechny / vybrané zaškrtnutím.
  import { app } from '../lib/state.svelte'
  import { css } from '../lib/ui'
  let { value, onchange, label = 'Účty' }: { value: string; onchange: (v: string) => void; label?: string } = $props()
  let fin = $derived(app.fin!)
  let open = $state(false)
  let anchor: HTMLButtonElement | undefined = $state()
  let picked = $derived(value.startsWith('uids:') ? new Set(value.slice(5).split(',').filter(Boolean)) : new Set<string>())
  let text = $derived.by(() => {
    if (value === 'all') return 'Všechny účty'
    if (!value.startsWith('uids:')) return 'Všechny v přehledu'
    const l = scopeAccounts(fin, value)
    return !l.length ? 'Žádný účet' : l.length <= 2 ? l.map((a) => a.name).join(', ') : `${l.length} účty`
  })
  function toggle(uid: string) {
    const s = new Set(picked)
    if (s.has(uid)) s.delete(uid); else s.add(uid)
    onchange(s.size ? 'uids:' + [...s].join(',') : 'overview')
  }
</script>

<div class="field">
  <span>{label}</span>
  <button type="button" class="input pickbtn" class:open bind:this={anchor} aria-haspopup="dialog" aria-expanded={open} onclick={() => (open = !open)}>
    <span class="grow ell">{text}</span><span class="chev"><Icon name="expand" size={20} /></span></button>
  {#if open && anchor}
    <Popup {anchor} onclose={() => (open = false)} label={label}>
      <label class="switch"><input type="radio" checked={value === 'overview' || (!value.startsWith('uids:') && value !== 'all')} onchange={() => onchange('overview')} /> Všechny v přehledu</label>
      <label class="switch"><input type="radio" checked={value === 'all'} onchange={() => onchange('all')} /> Všechny účty</label>
      <div class="muted small">nebo vybrané:</div>
      {#each fin.accounts.filter((a) => !a.archived) as a (a.uid)}
        <label class="switch"><input type="checkbox" checked={picked.has(a.uid)} onchange={() => toggle(a.uid)} />
          <span class="dot" style:background={css(a.color)}></span>{a.name} <span class="muted small">{a.currency}</span></label>
      {/each}
      <button class="btn" onclick={() => (open = false)}><Icon name="check" />Hotovo</button>
    </Popup>
  {/if}
</div>

<style>
  /* Stejné jako Pick.svelte */
  .pickbtn { display: flex; align-items: center; gap: 8px; text-align: left; cursor: pointer; min-height: 40px; }
  .pickbtn:hover { border-color: var(--muted); }
  .pickbtn.open { outline: 2px solid var(--primary); outline-offset: -1px; border-color: transparent; }
  .chev { display: inline-flex; color: var(--muted); transition: transform .18s; margin-right: -4px; }
  .open .chev { transform: rotate(180deg); }
</style>
