<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Roční přehled jako HTML ze sdíleného YearlyReport.
  import { app } from '../../lib/state.svelte'
  import { toJs } from '../../lib/calc'
  import HtmlReport from './HtmlReport.svelte'
  const cur = app.fin!.model.budgetMonth(app.settings!.budgetStartDay || 1)[0]
  let y = $state(cur)
  let s = $derived(app.settings!)
  let html = $derived(app.fin!.model.yearlyReport(y, s.budgetStartDay || 1, toJs(app.ctx!), s.defaultCurrency, s.decimalComma))
</script>

<HtmlReport {html} title="Roční přehled" file={`prehled-${y}.html`}>
  <div class="row nav">
    <button class="btn" onclick={() => y--} aria-label="Předchozí rok"><Icon name="left" /></button>
    <b class="grow center">{y}</b>
    <button class="btn" onclick={() => y++} disabled={y >= cur} aria-label="Další rok"><Icon name="right" /></button>
  </div>
</HtmlReport>

<style>.nav { max-width: 520px; } .center { text-align: center; }</style>
