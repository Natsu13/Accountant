<script lang="ts">
  // Energie a zálohy (MetersScreen + MeterEditScreen): odečty a odhad přeplatku nebo nedoplatku.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { formatDay, fromEpochDay, isoDay, parseDay, toEpochDay, today } from '../lib/dates'
  import { del, fieldsOf, put } from '../lib/records'
  import Icon from '../components/Icon.svelte'
  import AmountField from '../components/AmountField.svelte'
  import Pick from '../components/Pick.svelte'

  interface Row { uid: string; name: string; kind: string; unit: string; archived: boolean; headline?: [string, string]; bad: boolean; rows: [string, string][]; note: string; readings: { uid: string; day: number; value: string; usage: string | null }[] }
  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let list = $derived(JSON.parse(fin.model.meters(comma)) as Row[])
  let kinds = $derived(JSON.parse(fin.model.meterKinds()) as [string, string, string, number, string][])
  let existing = $derived(sel && sel !== 'novy' && list.some((l) => l.uid === sel) ? fieldsOf('meters', sel) : null)
  let currency = $derived(String(existing?.currency ?? s.defaultCurrency))

  let adding = $state<string | null>(null), day = $state(''), value = $state(''), all = $state<string | null>(null)
  let read = $derived(fin.model.parseNumber(value) ?? null)
  /** Poslední dřívější stav – menší číslo znamená překlep nebo nový měřič. */
  let last = $derived.by(() => {
    const d = parseDay(day)
    if (!adding || !d) return null
    const l = app.vault!.all('meter_readings').filter((r) => r.fields.meterId === adding && Number(r.fields.day) <= toEpochDay(d))
    return l.length ? l.reduce((a, b) => (Number(b.fields.day) >= Number(a.fields.day) ? b : a)).fields : null
  })
  function saveReading() {
    const d = parseDay(day)
    if (read == null || !d) return
    put('meter_readings', null, { meterId: adding, day: toEpochDay(d), value: read })
    adding = null
  }

  let kind = $state('ELECTRICITY'), name = $state(''), price = $state(''), factor = $state('1'), fixed = $state(''), advance = $state(''), start = $state('')
  let note = $state(''), archived = $state(false), error = $state<string | null>(null), sure = $state(false)
  let k = $derived(kinds.find((x) => x[0] === kind) ?? kinds[0])
  $effect(() => {
    const _ = sel, has = !!existing
    untrack(() => {
      const f = has ? existing : null, cur = String(f?.currency ?? s.defaultCurrency), num = (v: unknown) => fin.model.formatNumber(Number(v), comma)
      kind = String(f?.kind ?? 'ELECTRICITY'); name = String(f?.name ?? ''); price = f ? num(f.price) : ''; factor = num(f?.factor ?? 1)
      fixed = Number(f?.fixed) ? toInput(Number(f!.fixed), cur, comma) : ''; advance = Number(f?.advance) ? toInput(Number(f!.advance), cur, comma) : ''
      start = isoDay(f ? fromEpochDay(Number(f.periodStart)) : { ...today(), m: 1, d: 1 }); note = String(f?.note ?? ''); archived = Boolean(Number(f?.archived ?? 0)); error = null; sure = false
    })
  })
  function save() {
    const opt = (t: string) => { const v = t.trim() ? evaluateAmount(t, currency, app.ctx!).minor : 0; return v != null && v >= 0 ? v : null }
    const p = fin.model.parseNumber(price), f = fin.model.parseNumber(factor), fx = opt(fixed), adv = opt(advance), d = parseDay(start)
    error = p == null ? `Zadej cenu za ${k[4]}` : !f ? 'Přepočet musí být větší než nula' : fx == null || adv == null ? 'Částka není platná' : !d ? 'Neplatné datum' : null
    if (error) return
    const uid = put('meters', existing ? sel : null, { ...existing, name: name.trim() || k[1], kind, unit: k[2], currency, price: p, factor: f, fixed: fx, advance: adv, periodStart: toEpochDay(d!),
      note: note.trim(), archived: archived ? 1 : 0, sortOrder: existing?.sortOrder ?? list.length, createdAt: existing?.createdAt ?? Date.now() })
    go('/energie/' + uid)
  }
  function remove() {
    if (!sure) { sure = true; return }
    for (const r of app.vault!.all('meter_readings')) if (r.fields.meterId === sel) del('meter_readings', r.uid)
    del('meters', sel!); go('/energie')
  }
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Energie a zálohy</h1><button class="btn primary" onclick={() => go('/energie/novy')}><Icon name="add" />Nový měřič</button></div>
    {#if !list.length}<p class="muted">Zatím žádný měřič. Přidej elektřinu, plyn nebo vodu s cenou a zálohou z faktury a občas opiš stav. Uvidíš, jestli tě při vyúčtování čeká přeplatek nebo nedoplatek.</p>{/if}
    {#each list as m (m.uid)}
      <div class="card col facts" class:sel={sel === m.uid}>
        <button class="plain col facts" onclick={() => go('/energie/' + m.uid)}>
          <b class="ell">{m.name === m.kind ? m.name : `${m.name} · ${m.kind}`}</b>
          {#if m.headline}<span class="muted small">{m.headline[0]}</span><b class="big" class:err={m.bad}>{m.headline[1]}</b>{/if}
          {#each m.rows as [a, b] (a)}<span class="fact"><span class="muted">{a}</span><b class="num">{b}</b></span>{/each}
          <span class="muted small">{m.note}</span>
          {#if m.archived}<span class="small muted">Archivováno</span>{/if}
        </button>
        {#each m.readings.slice(0, all === m.uid ? undefined : 2) as r (r.uid)}
          <div class="row"><span class="grow">{formatDay(fromEpochDay(r.day))}: {r.value}{#if r.usage}<br /><span class="muted small">{r.usage}</span>{/if}</span>
            <button class="icon-btn" aria-label="Smazat odečet" onclick={() => del('meter_readings', r.uid)}><Icon name="close" /></button></div>
        {/each}
        {#if m.readings.length > 2}<button class="btn text" onclick={() => (all = all === m.uid ? null : m.uid)}>{all === m.uid ? 'Jen poslední' : `Všechny odečty (${m.readings.length})`}</button>{/if}
        {#if adding === m.uid}
          <label class="field"><span>Datum</span><input class="input" type="date" bind:value={day} /></label>
          <label class="field"><span>Stav ({m.unit})</span><input class="input" inputmode="decimal" bind:value /></label>
          {#if last}<span class="small" class:err={read != null && read < Number(last.value)}>{read != null && read < Number(last.value) ? `Je to míň než ${fin.model.formatNumber(Number(last.value), comma)} minule. Ulož jen, když se měřič vyměnil.` : `Minule ${fin.model.formatNumber(Number(last.value), comma)} ${m.unit}`}</span>{/if}
          <div class="row"><button class="btn primary" disabled={read == null || !parseDay(day)} onclick={saveReading}><Icon name="save" />Uložit</button><button class="btn" onclick={() => (adding = null)}><Icon name="close" />Zrušit</button></div>
        {:else if !m.archived}<div class="row"><button class="btn primary" onclick={() => { day = isoDay(today()); value = ''; adding = m.uid }}><Icon name="add" />Zapsat odečet</button></div>{/if}
      </div>
    {/each}
  </section>

  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit měřič' : 'Nový měřič'}</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/energie')}><Icon name="close" /></button></div>
      <Pick label="Co se měří" value={kind} onchange={(v) => { kind = v; factor = fin.model.formatNumber(kinds.find((x) => x[0] === v)![3], comma) }} options={kinds.map((x) => ({ value: x[0], label: x[1] }))} />
      <label class="field"><span>Název (nepovinný, např. Chata)</span><input class="input" bind:value={name} /></label>
      <label class="field"><span>Cena za {k[4]} včetně DPH ({currency})</span><input class="input" inputmode="decimal" bind:value={price} /></label>
      <span class="muted small">Z poslední faktury, i s distribucí.</span>
      {#if k[4] !== k[2]}<label class="field"><span>Kolik {k[4]} je v 1 {k[2]}</span><input class="input" inputmode="decimal" bind:value={factor} /></label>{/if}
      <AmountField bind:value={fixed} {currency} label="Stálé platby za měsíc" hint="Jistič, paušál, … (nepovinné)" />
      <AmountField bind:value={advance} {currency} label="Záloha za měsíc" hint="Kolik platíš teď" />
      <label class="field"><span>Začátek zúčtovacího období</span><input class="input" type="date" bind:value={start} /></label>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={remove}><Icon name="delete" />{sure ? 'Opravdu smazat' : 'Smazat'}</button>{/if}</div>
    </section>
  {/if}
</div>

<style>
  .sel { outline: 2px solid var(--primary); }
  .big { font-size: 1.3rem; overflow-wrap: anywhere; }
</style>
