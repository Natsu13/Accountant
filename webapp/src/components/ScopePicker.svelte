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
  // Pole „Účty“ (AccountScopePicker): v přehledu / všechny / vybrané zaškrtnutím.
  import { app } from '../lib/state.svelte'
  import { css } from '../lib/ui'
  let { value, onchange, label = 'Účty' }: { value: string; onchange: (v: string) => void; label?: string } = $props()
  let fin = $derived(app.fin!)
  let open = $state(false)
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
  <button class="input pickbtn" onclick={() => (open = !open)}>{text} ▾</button>
  {#if open}
    <div class="card col menu">
      <label class="switch"><input type="radio" checked={value === 'overview' || (!value.startsWith('uids:') && value !== 'all')} onchange={() => onchange('overview')} /> Všechny v přehledu</label>
      <label class="switch"><input type="radio" checked={value === 'all'} onchange={() => onchange('all')} /> Všechny účty</label>
      <div class="muted small">nebo vybrané:</div>
      {#each fin.accounts.filter((a) => !a.archived) as a (a.uid)}
        <label class="switch"><input type="checkbox" checked={picked.has(a.uid)} onchange={() => toggle(a.uid)} />
          <span class="dot" style:background={css(a.color)}></span>{a.name} <span class="muted small">{a.currency}</span></label>
      {/each}
      <button class="btn" onclick={() => (open = false)}><Icon name="check" />Hotovo</button>
    </div>
  {/if}
</div>

<style>
  .pickbtn { text-align: left; cursor: pointer; }
  .menu { padding: 10px; gap: 6px; }
</style>
