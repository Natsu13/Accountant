<script lang="ts">
  import Icon from '../components/Icon.svelte'
  // Oprava zůstatku (AdjustBalanceDialog): nový zůstatek → pohyb „Oprava zůstatku“ s rozdílem.
  import { untrack } from 'svelte'
  import { app } from '../lib/state.svelte'
  import type { Account } from '../lib/finance'
  import { evaluateAmount } from '../lib/calc'
  import { formatMoney, toInput } from '../lib/money'
  import { put, suggestAlias } from '../lib/records'
  import AmountField from '../components/AmountField.svelte'

  let { account, onclose, onsaved }: { account: Account; onclose: () => void; onsaved?: () => void } = $props()
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let value = $state(untrack(() => toInput(app.fin!.balance(account.uid), account.currency, app.settings!.decimalComma)))
  let ev = $derived(evaluateAmount(value, account.currency, app.ctx!))
  let diff = $derived(ev.minor == null ? null : ev.minor - fin.balance(account.uid))

  function save() {
    if (diff == null) return
    if (diff === 0) { onsaved?.(); onclose(); return }
    put('transactions', null, {
      alias: suggestAlias('oprava_' + account.alias), kind: 'ADJUSTMENT', accountId: account.uid, toAccountId: null,
      amount: diff, toAmount: null, categoryId: null, timestamp: Date.now(), title: 'Oprava zůstatku', note: '', expression: value,
      plannedId: null, occurrenceDate: null, receiptImage: null, attachments: '', tags: '', externalId: null,
    })
    onsaved?.()
    onclose()
  }
</script>

<div class="card col adj">
  <b>Opravit zůstatek</b>
  <AmountField bind:value currency={account.currency} label="Skutečný zůstatek" allowNegative />
  {#if diff != null && diff !== 0}<div class="small muted">Vznikne pohyb „Oprava zůstatku“ {diff > 0 ? '+' : ''}{formatMoney(diff, account.currency, comma)}</div>{/if}
  <div class="row"><button class="btn primary" onclick={save} disabled={ev.minor == null}><Icon name="save" />Uložit</button><button class="btn" onclick={onclose}><Icon name="close" />Zrušit</button></div>
</div>

<style>.adj { padding: 12px; background: var(--surface-2); }</style>
