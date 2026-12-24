<script lang="ts">
  // „Kolik můžu dnes utratit“ (DailyLimitScreen): výpočet je ve sdíleném modulu, tady účty a rezerva.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { daily } from '../lib/daily'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { fromEpochDay } from '../lib/dates'
  import { setSetting } from '../lib/records'
  import AmountField from '../components/AmountField.svelte'
  import ScopePicker from '../components/ScopePicker.svelte'

  let s = $derived(app.settings!)
  let r = $derived(daily())
  let reserve = $state(untrack(() => (Number(app.settings!.raw.dailyReserve ?? 0) ? toInput(Number(app.settings!.raw.dailyReserve), app.settings!.defaultCurrency, app.settings!.decimalComma) : '')))
  function saveReserve() {
    const v = reserve.trim() ? evaluateAmount(reserve, s.defaultCurrency, app.ctx!).minor : 0
    if (v != null && v >= 0 && v !== Number(s.raw.dailyReserve ?? 0)) setSetting('dailyReserve', v ? String(v) : '')
  }
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
</script>

<section class="col">
  <h1>Kolik můžu dnes utratit</h1>
  <div class="duo">
    <div class="col">
      <div class="card col sum">
        <span class="muted small">{r.title}</span>
        <b class="big num" class:err={r.bad}>{r.main}</b>
        <span>{r.until}</span>
        <span class="muted small">{r.hint}</span>
      </div>
      <div class="card col facts">
        {#each r.rows as [a, b] (a)}<div class="fact"><span class="muted">{a}</span><b class="num">{b}</b></div>{/each}
        {#each r.notes as n (n)}<span class="muted small">{n}</span>{/each}
      </div>
    </div>
    <div class="col">
      <div class="card col">
        <ScopePicker value={s.raw.dailyAccounts || 'overview'} onchange={(v) => setSetting('dailyAccounts', v)} label="Účty na běžnou útratu" />
        <div onfocusout={saveReserve}><AmountField bind:value={reserve} currency={s.defaultCurrency} label="Rezerva, na kterou nechceš sahat" /></div>
      </div>
      {#if r.upcoming.length}
        <div class="card col facts">
          <h3>Co se do té doby zaplatí</h3>
          {#each r.upcoming as u, i (i)}<button class="plain fact" onclick={() => go('/plany/' + u.plan)}><span>{short(u.day)} {u.title}</span><b class="num">{u.amount}</b></button>{/each}
        </div>
      {/if}
      <span class="muted small">Stejné číslo jde dát na přehled jako dlaždici „Dnes můžeš utratit“, v telefonu i jako widget na plochu.</span>
    </div>
  </div>
</section>

<style>
  .sum { gap: 4px; }
  .big { font-size: 2rem; overflow-wrap: anywhere; }
  h3 { margin: 0; font-size: 1rem; }
</style>
