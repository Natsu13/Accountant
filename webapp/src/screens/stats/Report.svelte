<script lang="ts">
  // Měsíční přehled jako HTML ze sdíleného MonthlyReport.
  import { app } from '../../lib/state.svelte'
  import { toJs } from '../../lib/calc'
  import HtmlReport from './HtmlReport.svelte'
  import MonthNav from './MonthNav.svelte'
  const start = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1)
  // /statistiky/mesic/2026-11 = rovnou daný měsíc (z uzávěrky)
  const fromRoute = /^(\d{4})-(\d{2})$/.exec(app.route.split('/')[3] ?? '')
  let y = $state(fromRoute ? +fromRoute[1] : start[0]), m = $state(fromRoute ? +fromRoute[2] : start[1])
  let s = $derived(app.settings!)
  let html = $derived(app.fin!.model.monthlyReport(y, m, s.budgetStartDay || 1, toJs(app.ctx!), s.defaultCurrency, s.decimalComma))
</script>

<HtmlReport {html} title="Měsíční přehled" file={`prehled-${y}-${String(m).padStart(2, '0')}.html`}><MonthNav bind:y bind:m /></HtmlReport>
