<script lang="ts">
  // Statistiky: měsíční a roční přehled (ReportScreen), tok peněz (FlowScreen), ceny (PriceScreens), opakované pohyby (RecurringScreen).
  import { app, go } from '../lib/state.svelte'
  import Report from './stats/Report.svelte'
  import YearReport from './stats/YearReport.svelte'
  import Flow from './stats/Flow.svelte'
  import Prices from './stats/Prices.svelte'
  import Inflation from './stats/Inflation.svelte'
  import Recurring from './stats/Recurring.svelte'
  const TABS: [string, string][] = [['mesic', 'Měsíční přehled'], ['rok', 'Roční přehled'], ['tok', 'Tok peněz'], ['ceny', 'Ceny'], ['inflace', 'Osobní inflace'], ['opakovane', 'Opakované pohyby']]
  let tab = $derived(app.route.split('/')[2] || 'mesic')
</script>

<section class="col">
  <h1>Statistiky</h1>
  <div class="chips">{#each TABS as [k, l]}<button class="chip" class:on={tab === k} onclick={() => go('/statistiky/' + k)}>{l}</button>{/each}</div>
  {#if tab === 'rok'}<YearReport />
  {:else if tab === 'tok'}<Flow />
  {:else if tab === 'ceny'}<Prices />
  {:else if tab === 'inflace'}<Inflation />
  {:else if tab === 'opakovane'}<Recurring />
  {:else}<Report />{/if}
</section>
