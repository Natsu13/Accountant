<script lang="ts">
  // Kolik stál přepočet měn u plateb dohromady proti ČNB (rememberPayRateTotal v aplikaci).
  import { app } from '../lib/state.svelte'
  import { ratesOnDays } from '../lib/rates'

  let { uids, currency }: { uids: string[]; currency: string } = $props()
  let text = $state<string | null>(null)
  $effect(() => {
    const m = app.fin!.model, list = uids, cur = currency, comma = app.settings!.decimalComma
    const days = m.payRateDays(list)
    let live = true
    if (!days.length) { text = null; return }
    ratesOnDays(app.session!.api, days).then((at) => { if (live) text = m.payRateTotal(list, cur, at, comma) ?? null })
    return () => { live = false }
  })
</script>

{#if text}<div class="small muted">{text}</div>{/if}
