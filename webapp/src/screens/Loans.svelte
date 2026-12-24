<script lang="ts">
  // Půjčky a hypotéka (LoansScreen + LoanEditScreen): zbývající dluh, úroky, změny a „co když zaplatím víc“.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, parseDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { css, PALETTE } from '../lib/ui'
  import { del, fieldsOf, put } from '../lib/records'
  import Icon from '../components/Icon.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'

  interface Row { uid: string; name: string; color: number; archived: boolean; done: boolean; balance: string; principal: string; ratio: number; rows: [string, string][]; events: { uid: string; day: number; text: string }[] }
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let list = $derived(JSON.parse(fin.model.loans(comma)) as Row[])
  let existing = $derived(sel && sel !== 'nova' && list.some((l) => l.uid === sel) ? fieldsOf('loans', sel) : null)
  let currency = $derived(String(existing?.currency ?? s.defaultCurrency))
  const amount = (t: string, cur: string) => (t.trim() ? evaluateAmount(t, cur, app.ctx!).minor : 0)
  const curOf = (uid: string) => String(fieldsOf('loans', uid).currency)

  // ---------- změna a „co když“ ----------
  let panel = $state<{ uid: string; what: 'change' | 'if' } | null>(null)
  let day = $state(''), extra = $state(''), rate2 = $state(''), pay2 = $state(''), more = $state(''), perr = $state<string | null>(null)
  function open(uid: string, what: 'change' | 'if') { day = isoDay(today()); extra = rate2 = pay2 = more = ''; perr = null; panel = panel?.uid === uid && panel.what === what ? null : { uid, what } }
  function saveChange(uid: string) {
    const cur = curOf(uid), a = amount(extra, cur), p = pay2.trim() ? amount(pay2, cur) : null, r = fin.model.parseNumber(rate2) ?? null, d = parseDay(day)
    perr = !d ? 'Neplatné datum' : toEpochDay(d) < Number(fieldsOf('loans', uid).startDate) ? 'Datum je před začátkem půjčky' : a == null || a < 0 ? 'Mimořádná splátka není platná'
      : rate2.trim() && r == null ? 'Sazba není platná' : pay2.trim() && !(p! > 0) ? 'Splátka není platná' : !a && r == null && p == null ? 'Vyplň aspoň jednu změnu' : null
    if (perr) return
    put('loan_events', null, { loanId: uid, day: toEpochDay(d!), amount: a, rate: r, payment: p })
    panel = null
  }
  let ifText = $derived.by(() => {
    if (panel?.what !== 'if') return ''
    const cur = curOf(panel.uid), a = amount(extra, cur), b = amount(more, cur)
    return a != null && b != null && a >= 0 && b >= 0 && (a || b) ? fin.model.loanWhatIf(panel.uid, a, b, comma) : ''
  })

  // ---------- editor ----------
  let name = $state(''), principal = $state(''), start = $state(''), rate = $state(''), payment = $state(''), payDay = $state('15'), hasFix = $state(false), fix = $state('')
  let worth = $state(true), color = $state(PALETTE[5]), note = $state(''), archived = $state(false), error = $state<string | null>(null), sure = $state(false)
  $effect(() => {
    const _ = sel, has = !!existing
    untrack(() => {
      const f = has ? existing : null, cur = String(f?.currency ?? s.defaultCurrency)
      name = String(f?.name ?? ''); principal = f ? toInput(Number(f.principal), cur, comma) : ''; payment = f ? toInput(Number(f.payment), cur, comma) : ''
      start = isoDay(f ? fromEpochDay(Number(f.startDate)) : today()); rate = f ? fin.model.formatNumber(Number(f.rate), comma) : ''; payDay = String(f?.payDay ?? 15)
      hasFix = f?.fixUntil != null; fix = isoDay(f?.fixUntil != null ? fromEpochDay(Number(f.fixUntil)) : plusMonths(today(), 36))
      worth = f ? Boolean(Number(f.inNetWorth)) : true; color = f?.color != null ? Number(f.color) : PALETTE[list.length % PALETTE.length]; note = String(f?.note ?? '')
      archived = Boolean(Number(f?.archived ?? 0)); error = null; sure = false
    })
  })
  function save() {
    const p = evaluateAmount(principal, currency, app.ctx!).minor, m = evaluateAmount(payment, currency, app.ctx!).minor
    const r = fin.model.parseNumber(rate), d = parseDay(start), fx = parseDay(fix), pd = Number(payDay)
    error = !name.trim() ? 'Vyplň název' : p == null || p <= 0 ? 'Zadej dluh' : !d ? 'Neplatné datum' : r == null || r > 100 ? 'Zadej úrok v procentech (bezúročná půjčka = 0)'
      : !Number.isInteger(pd) || pd < 1 || pd > 31 ? 'Den splátky je 1 až 31' : m == null || m <= 0 ? 'Zadej měsíční splátku' : hasFix && !fx ? 'Neplatný konec fixace' : null
    if (error) return
    const uid = put('loans', existing ? sel : null, { ...existing, name: name.trim(), currency, principal: p, startDate: toEpochDay(d!), rate: r, payment: m, payDay: pd,
      fixUntil: hasFix ? toEpochDay(fx!) : null, inNetWorth: worth ? 1 : 0, color: color | 0, note: note.trim(), archived: archived ? 1 : 0,
      sortOrder: existing?.sortOrder ?? list.length, createdAt: existing?.createdAt ?? Date.now() })
    go('/pujcky/' + uid)
  }
  function remove() {
    if (!sure) { sure = true; return }
    for (const e of app.vault!.all('loan_events')) if (e.fields.loanId === sel) del('loan_events', e.uid)
    del('loans', sel!); go('/pujcky')
  }
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Půjčky a hypotéka</h1><button class="btn primary" onclick={() => go('/pujcky/nova')}><Icon name="add" />Nová půjčka</button></div>
    {#if !list.length}<p class="muted">Zatím žádná půjčka. Přidej hypotéku nebo úvěr: stačí zbývající dluh, úrok a splátka. Uvidíš, kolik ještě dlužíš, kolik ze splátky je úrok a co udělá mimořádná splátka.</p>{/if}
    {#each list as l (l.uid)}
      <div class="card col facts" class:sel={sel === l.uid}>
        <button class="plain col facts" onclick={() => go('/pujcky/' + l.uid)}>
          <span class="row"><i class="dot" style:background={css(l.color)}></i><b class="grow ell">{l.name}</b><span class="small muted">{Math.floor(l.ratio * 100)} %</span></span>
          <b class="big">{l.done ? 'Splaceno 🎉' : 'Zbývá ' + l.balance}</b>
          <span class="bar"><span style:width="{l.ratio * 100}%" style:background={css(l.color)}></span></span>
          {#each l.rows as [a, b] (a)}<span class="fact"><span class="muted">{a}</span><b class="num">{b}</b></span>{/each}
          {#if l.archived}<span class="small muted">Archivováno</span>{/if}
        </button>
        {#each l.events as e (e.uid)}
          <div class="row small"><span class="grow">{formatDay(fromEpochDay(e.day))} · {e.text}</span><button class="icon-btn" aria-label="Smazat změnu" onclick={() => del('loan_events', e.uid)}><Icon name="close" /></button></div>
        {/each}
        {#if !l.done && !l.archived}
          <div class="row wrap"><button class="btn primary" onclick={() => open(l.uid, 'change')}><Icon name="add" />Změna</button>
            <button class="btn" onclick={() => open(l.uid, 'if')}><Icon name="calculate" />Co když</button></div>
        {/if}
        {#if panel?.uid === l.uid}
          {#if panel.what === 'change'}
            <span class="muted small">Vyplň jen to, co se změnilo. Třeba po konci fixace novou sazbu a splátku.</span>
            <label class="field"><span>Od kdy</span><input class="input" type="date" bind:value={day} /></label>
            <AmountField bind:value={extra} currency={curOf(l.uid)} label="Mimořádná splátka" hint="Navíc k běžné splátce" />
            <label class="field"><span>Nová sazba (% ročně)</span><input class="input" inputmode="decimal" bind:value={rate2} /></label>
            <AmountField bind:value={pay2} currency={curOf(l.uid)} label="Nová měsíční splátka" hint="Prázdné = stejná jako dosud" />
            {#if perr}<p class="err">{perr}</p>{/if}
            <div class="row"><button class="btn primary" onclick={() => saveChange(l.uid)}><Icon name="save" />Uložit</button><button class="btn" onclick={() => (panel = null)}><Icon name="close" />Zrušit</button></div>
          {:else}
            <AmountField bind:value={extra} currency={curOf(l.uid)} label="Jednorázově dnes" hint="Mimořádná splátka" />
            <AmountField bind:value={more} currency={curOf(l.uid)} label="Měsíčně navíc" hint="O kolik zvýšit splátku" />
            {#if ifText}<b>{ifText}</b>{/if}
            <span class="muted small">Nic se neuloží. Poplatek banky za předčasné splacení tu započítaný není.</span>
          {/if}
        {/if}
      </div>
    {/each}
  </section>

  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit půjčku' : 'Nová půjčka'}</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/pujcky')}><Icon name="close" /></button></div>
      <label class="field"><span>Název (např. Hypotéka)</span><input class="input" bind:value={name} /></label>
      <AmountField bind:value={principal} {currency} label="Dluh k datu níže" hint="U běžící půjčky opiš zůstatek z banky" />
      <label class="field"><span>K datu (počítá se odtud)</span><input class="input" type="date" bind:value={start} /></label>
      <label class="field"><span>Úrok % ročně</span><input class="input" inputmode="decimal" bind:value={rate} /></label>
      <AmountField bind:value={payment} {currency} label="Měsíční splátka" hint="Bez pojištění a poplatků" />
      <label class="field"><span>Den splátky v měsíci</span><input class="input" inputmode="numeric" bind:value={payDay} /></label>
      <label class="switch"><input type="checkbox" bind:checked={hasFix} /> Konec fixace</label>
      {#if hasFix}<label class="field"><span>Fixace do</span><input class="input" type="date" bind:value={fix} /></label>{/if}
      <label class="switch"><input type="checkbox" bind:checked={worth} /> Odečíst dluh ve Vývoji majetku</label>
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat</label>{/if}
      <span class="muted small">Samotné splátky si dál zapisuj jako pohyb nebo plán. Tady se jen počítá, kolik ještě dlužíš.</span>
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={remove}><Icon name="delete" />{sure ? 'Opravdu smazat' : 'Smazat'}</button>{/if}</div>
    </section>
  {/if}
</div>

<style>
  .sel { outline: 2px solid var(--primary); }
  .big { font-size: 1.3rem; overflow-wrap: anywhere; }
  .bar { display: block; height: 8px; border-radius: 4px; background: var(--surface-2); overflow: hidden; }
  .bar span { display: block; height: 100%; }
</style>
