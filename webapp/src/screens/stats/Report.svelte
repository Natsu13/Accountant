<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Měsíční přehled jako HTML ze sdíleného MonthlyReport: náhled, stažení, otevření v nové kartě.
  import { app } from '../../lib/state.svelte'
  import { toJs } from '../../lib/calc'
  import MonthNav from './MonthNav.svelte'
  const start = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1)
  // /statistiky/mesic/2026-11 = rovnou daný měsíc (z uzávěrky)
  const fromRoute = /^(\d{4})-(\d{2})$/.exec(app.route.split('/')[3] ?? '')
  let y = $state(fromRoute ? +fromRoute[1] : start[0]), m = $state(fromRoute ? +fromRoute[2] : start[1])
  let s = $derived(app.settings!)
  let html = $derived(app.fin!.model.monthlyReport(y, m, s.budgetStartDay || 1, toJs(app.ctx!), s.defaultCurrency, s.decimalComma))
  let file = $derived(`prehled-${y}-${String(m).padStart(2, '0')}.html`)
  const blobUrl = () => URL.createObjectURL(new Blob([html], { type: 'text/html' }))
  function download() { const a = document.createElement('a'); a.href = blobUrl(); a.download = file; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000) }
  function open() { const u = blobUrl(); window.open(u, '_blank', 'noopener'); setTimeout(() => URL.revokeObjectURL(u), 60000) }
</script>

<div class="row wrap">
  <div class="grow"><MonthNav bind:y bind:m /></div>
  <button class="btn" onclick={download}><Icon name="download" />Stáhnout</button>
  <button class="btn" onclick={open}><Icon name="open" />Otevřít v nové kartě</button>
</div>
<iframe title="Měsíční přehled" sandbox="" srcdoc={html}></iframe>

<style>iframe { width: 100%; max-width: 900px; height: 75vh; border: 1px solid var(--outline); border-radius: 12px; background: #fff; }</style>
