<script lang="ts">
  // Nastavení dlaždice přehledu (ConfigDialog v HomeScreen) se živým náhledem.
  import { app } from '../lib/state.svelte'
  import { PERIOD_LABEL, type Widget } from '../lib/finance'
  import { evaluateDocument } from '../lib/calc'
  import { ALL_CURRENCIES, formatAmount } from '../lib/money'
  import Icon from './Icon.svelte'
  import Pick from './Pick.svelte'
  import ScopePicker from './ScopePicker.svelte'
  import WidgetTile, { DEFAULT_BOARD, LABEL, TYPE_ICON, boardOf } from './WidgetTile.svelte'

  let { w, boards = [], onsave, onclose }: { w: Widget; boards?: string[]; onsave: (w: Widget) => void; onclose: () => void } = $props()

  const BALANCE = new Set(['TOTAL', 'ACCOUNTS', 'PIE_ACCOUNTS', 'FORECAST', 'PENDING', 'NEXT_PAYMENT'])
  const TX = new Set(['PIE_CATEGORIES', 'PIE_INCOME_EXPENSE', 'MONTHLY', 'RECENT'])
  const SPEND: Record<string, string> = { NONE: 'Jen plánované pohyby', AVERAGE: '+ běžná útrata (průměr 3 měsíců)', BUDGET: '+ běžná útrata podle rozpočtů' }
  const ROW = 64, GAP = 10

  let fin = $derived(app.fin!)
  // svelte-ignore state_referenced_locally
  let d = $state<Widget>({ ...w, config: { ...w.config } })
  const c = (k: string, v: string | null) => { if (v == null || v === '') delete d.config[k]; else d.config[k] = v }
  const opt = <T,>(pairs: [T, string][]) => pairs.map(([value, label]) => ({ value, label }))
  const range = (n: number) => Array.from({ length: n }, (_, i) => i + 1)

  let notes = $derived(fin.notes)
  let noteOpts = $derived.by(() => {
    const n = notes.find((x) => x.uid === d.config.noteId)
    if (!n || !app.ctx) return []
    const lines = n.content.split('\n'), m = new Map<string, { value: string; label: string }>()
    evaluateDocument(n.content, app.ctx).forEach((r, i) => r.forEach((st) => {
      if (!st.value) return
      const key = st.name ?? `#${i}`
      m.set(key, { value: key, label: `${st.name ?? lines[i].trim().slice(0, 40)} = ${formatAmount(st.value.amount, st.value.currency, app.settings!.decimalComma)}` })
    }))
    return [...m.values()]
  })
  $effect(() => { if (d.type === 'NOTE_VALUE' && noteOpts.length && !noteOpts.some((o) => o.value === d.config.value)) d.config.value = noteOpts[0].value })

  function save() {
    const t = (d.config.title ?? '').trim()
    c('title', t || null)
    onsave($state.snapshot(d) as Widget)
  }
  function key(e: KeyboardEvent) { if (e.key === 'Escape') onclose() }
</script>

<svelte:window onkeydown={key} />

<div class="modal-back" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) onclose() }}>
  <div class="modal wide" role="dialog" aria-modal="true" aria-label="Nastavení dlaždice">
    <div class="row mh"><Icon name={TYPE_ICON[d.type] ?? 'dashboard'} size={22} /><h2 class="grow">{LABEL[d.type] ?? d.type}</h2>
      <button class="icon-btn" aria-label="Zavřít" onclick={onclose}><Icon name="close" /></button></div>
    <div class="cols">
      <div class="col form">
        <label class="field"><span>Vlastní nadpis (nepovinné)</span>
          <input class="input" value={d.config.title ?? ''} oninput={(e) => (d.config.title = e.currentTarget.value)} placeholder={LABEL[d.type]} /></label>
        {#if boards.length > 1}
          <Pick label="Přehled" value={boardOf(d)} onchange={(v) => c('board', v === DEFAULT_BOARD ? null : v)} options={boards.map((b) => ({ value: b, label: b }))} />
        {/if}
        {#if BALANCE.has(d.type) || TX.has(d.type)}
          <ScopePicker value={d.config.accounts ?? (TX.has(d.type) ? 'all' : 'overview')} onchange={(v) => c('accounts', v)} />
        {/if}
        {#if d.type === 'TRIP_RATE'}
          <Pick label="Měna" value={d.config.currency ?? ''} onchange={(v) => c('currency', v)}
            options={[{ value: '', label: 'Podle výletu' }, ...(app.rateTable ? Object.keys(app.rateTable.rates).sort() : ALL_CURRENCIES.filter((x) => x !== 'CZK')).map((x) => ({ value: x, label: x }))]} />
        {:else if d.type.startsWith('TRIP_')}
          <Pick label="Výlet" value={d.config.tripId ?? ''} onchange={(v) => c('tripId', v)}
            options={[{ value: '', label: 'Právě probíhající nebo nejbližší' }, ...app.vault!.all('trips').map((t) => ({ value: t.uid, label: String(t.fields.name), color: Number(t.fields.color) }))]} />
          {#if d.type === 'TRIP_CATEGORIES'}
            <Pick label="Zobrazení" value={d.config.style === 'bars' ? 'bars' : 'pie'} onchange={(v) => c('style', v)} options={opt([['pie', 'Koláč'], ['bars', 'Sloupce']])} />
          {/if}
        {:else if d.type === 'ACCOUNT'}
          <Pick label="Účet" value={d.config.accountId ?? ''} onchange={(v) => c('accountId', v)} placeholder="Vyber účet"
            options={fin.accounts.filter((a) => !a.archived).map((a) => ({ value: a.uid, label: a.name, color: a.color }))} />
        {:else if d.type === 'NOTE' || d.type === 'NOTE_TEXT' || d.type === 'NOTE_VALUE'}
          {#if !notes.length}<p class="muted small">Nejdřív vytvoř poznámku (Poznámky).</p>
          {:else}
            <Pick label="Poznámka" value={d.config.noteId ?? ''} placeholder="Vyber poznámku"
              onchange={(v) => { c('noteId', v); if (d.type === 'NOTE_VALUE') c('value', null) }}
              options={notes.map((n) => ({ value: n.uid, label: n.title || 'Bez názvu' }))} />
            {#if d.type === 'NOTE_VALUE' && d.config.noteId}
              {#if !noteOpts.length}<p class="muted small">Poznámka nemá žádnou spočítanou hodnotu.</p>
              {:else}<Pick label="Hodnota" value={d.config.value ?? ''} onchange={(v) => c('value', v)} options={noteOpts} />{/if}
            {/if}
          {/if}
        {:else if d.type === 'PIE_CATEGORIES' || d.type === 'PIE_INCOME_EXPENSE'}
          <Pick label="Období" value={d.config.period ?? 'THIS_MONTH'} onchange={(v) => c('period', v)} options={opt(Object.entries(PERIOD_LABEL) as [string, string][])} />
          {#if d.type === 'PIE_CATEGORIES'}
            <Pick label="Co zobrazit" value={d.config.kind === 'INCOME' ? 'INCOME' : 'EXPENSE'} onchange={(v) => c('kind', v)} options={opt([['EXPENSE', 'Výdaje'], ['INCOME', 'Příjmy']])} />
          {/if}
          <Pick label="Zobrazení" value={d.config.style === 'bars' ? 'bars' : 'pie'} onchange={(v) => c('style', v)} options={opt([['pie', 'Koláč'], ['bars', 'Sloupce']])} />
        {:else if d.type === 'PIE_ACCOUNTS'}
          <Pick label="Zobrazení" value={d.config.style === 'bars' ? 'bars' : 'pie'} onchange={(v) => c('style', v)} options={opt([['pie', 'Koláč'], ['bars', 'Sloupce']])} />
        {:else if d.type === 'MONTHLY'}
          <Pick label="Měsíců zpět" value={d.config.months ?? '6'} onchange={(v) => c('months', v)} options={[3, 6, 12, 24].map((m) => ({ value: String(m), label: `${m} měsíců` }))} />
          <Pick label="Co zobrazit" value={d.config.kind ?? 'BOTH'} onchange={(v) => c('kind', v)} options={opt([['BOTH', 'Příjmy i výdaje'], ['EXPENSE', 'Výdaje'], ['INCOME', 'Příjmy']])} />
        {:else if d.type === 'NEXT_PAYMENT'}
          <Pick label="Kolik dalších plateb ukázat" value={d.config.count ?? '-1'} onchange={(v) => c('count', v)}
            options={[-1, 0, 1, 2, 3, 4, 5, 6, 8, 10].map((n) => ({ value: String(n), label: n < 0 ? 'Podle velikosti dlaždice' : n === 0 ? 'Jen nejbližší' : `Nejvýš ${n}` }))} />
        {:else if d.type === 'DEBTS_DUE'}
          <Pick label="Čí dluhy" value={d.config.personId ?? ''} onchange={(v) => c('personId', v)}
            options={[{ value: '', label: 'Všichni' }, ...fin.persons.map((p) => ({ value: p.uid, label: p.name, color: p.color }))]} />
          <Pick label="Kolik položek ukázat" value={d.config.count ?? '-1'} onchange={(v) => c('count', v)}
            options={[-1, 1, 2, 3, 4, 5, 6, 8, 10].map((n) => ({ value: String(n), label: n < 0 ? 'Podle velikosti dlaždice' : `Nejvýš ${n}` }))} />
        {:else if d.type === 'FORECAST'}
          <Pick label="Dní dopředu" value={d.config.days ?? '30'} onchange={(v) => c('days', v)} options={[7, 14, 30, 60, 90, 180, 365].map((n) => ({ value: String(n), label: `${n} dní` }))} />
          <Pick label="Počítat s" value={d.config.spend ?? 'NONE'} onchange={(v) => c('spend', v)} options={opt(Object.entries(SPEND) as [string, string][])} />
        {:else if d.type === 'INV_BILLED' || d.type === 'INV_CLIENTS'}
          <Pick label="Období" value={d.config.period ?? 'THIS_MONTH'} onchange={(v) => c('period', v)} options={opt(Object.entries(PERIOD_LABEL) as [string, string][])} />
          {#if d.type === 'INV_CLIENTS'}
            <Pick label="Zobrazení" value={d.config.style === 'bars' ? 'bars' : 'pie'} onchange={(v) => c('style', v)} options={opt([['pie', 'Koláč'], ['bars', 'Sloupce']])} />
          {/if}
        {:else if d.type === 'INV_MONTHLY'}
          <Pick label="Měsíců zpět" value={d.config.months ?? '6'} onchange={(v) => c('months', v)} options={[3, 6, 12, 24].map((m) => ({ value: String(m), label: `${m} měsíců` }))} />
        {:else if d.type === 'INV_DUE'}
          <Pick label="Splatné do" value={d.config.days ?? '30'} onchange={(v) => c('days', v)} options={[0, 7, 14, 30, 60].map((n) => ({ value: String(n), label: n === 0 ? 'Jen po splatnosti a dnes' : `${n} dní` }))} />
        {:else if d.type === 'INV_TURNOVER'}
          <Pick label="Limit obratu" value={d.config.limit ?? '2000000'} onchange={(v) => c('limit', v)}
            options={[1000000, 1500000, 2000000, 2536500].map((n) => ({ value: String(n), label: `${n.toLocaleString('cs-CZ')} Kč` }))} />
        {/if}
        <div class="row">
          <div class="grow"><Pick label="Šířka" value={d.width} onchange={(v) => (d.width = v)} options={range(4).map((n) => ({ value: n, label: `${n} ${n === 1 ? 'sloupec' : n < 5 ? 'sloupce' : 'sloupců'}` }))} /></div>
          <div class="grow"><Pick label="Výška" value={d.height} onchange={(v) => (d.height = v)} options={range(4).map((n) => ({ value: n, label: `${n} ${n === 1 ? 'řádek' : 'řádky'}` }))} /></div>
        </div>
      </div>
      <div class="col">
        <span class="small muted">Náhled</span>
        <div class="pv">
          <div style:width="{(d.width / 4) * 100}%" style:height="{ROW * d.height + GAP * (d.height - 1)}px"><WidgetTile w={d} preview /></div>
        </div>
      </div>
    </div>
    <div class="row end">
      <button class="btn" onclick={onclose}><Icon name="close" />Zrušit</button>
      <button class="btn primary" onclick={save}><Icon name="save" />Uložit</button>
    </div>
  </div>
</div>

<style>
  .mh { gap: 10px; color: var(--primary); }
  .mh h2 { margin: 0; color: var(--text); font-size: 1.2rem; }
  .cols { display: grid; grid-template-columns: minmax(260px, 1fr) minmax(0, 1.3fr); gap: 20px; align-items: start; }
  .form { gap: 10px; }
  .pv { background: var(--bg); border-radius: 16px; padding: 12px; border: 1px dashed var(--outline); }
  .end { justify-content: flex-end; margin-top: 8px; }
  @media (max-width: 760px) { .cols { grid-template-columns: 1fr; } }
</style>
