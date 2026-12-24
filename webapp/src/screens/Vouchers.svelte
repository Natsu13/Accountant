<script lang="ts">
  // Poukazy a karty (VouchersScreen + VoucherEditScreen): karty v barvě, klepnutím se ukáže kód pro pokladnu.
  import { untrack } from 'svelte'
  import { app, go } from '../lib/state.svelte'
  import { evaluateAmount } from '../lib/calc'
  import { toInput } from '../lib/money'
  import { fromEpochDay, isoDay, parseDay, plusMonths, toEpochDay, today } from '../lib/dates'
  import { css, PALETTE } from '../lib/ui'
  import { del, fieldsOf, put } from '../lib/records'
  import { codeSvg } from '../lib/barcode'
  import Icon from '../components/Icon.svelte'
  import AmountField from '../components/AmountField.svelte'
  import ColorPick from '../components/ColorPick.svelte'
  import CatalogIcon from '../components/CatalogIcon.svelte'
  import IconPick from '../components/IconPick.svelte'
  import Pick from '../components/Pick.svelte'
  import VoucherCard, { type Voucher } from '../components/VoucherCard.svelte'

  let fin = $derived(app.fin!)
  let s = $derived(app.settings!)
  let comma = $derived(s.decimalComma)
  let sel = $derived(app.route.split('/')[2] ?? null)
  let list = $derived(JSON.parse(fin.model.vouchers(comma)) as Voucher[])
  let formats = $derived(JSON.parse(fin.model.barcodeFormats()) as [string, string][])
  let existing = $derived(sel && sel !== 'novy' && list.some((l) => l.uid === sel) ? fieldsOf('vouchers', sel) : null)
  let currency = $derived(String(existing?.currency ?? s.defaultCurrency))
  let shownId = $state<string | null>(null)
  let shown = $derived(list.find((v) => v.uid === shownId))

  let name = $state(''), value = $state(''), hasEnd = $state(false), end = $state(''), code = $state(''), format = $state(''), color = $state(PALETTE[5])
  const DEFAULT_ICON = 'redeem'
  let icon = $state(DEFAULT_ICON), note = $state(''), archived = $state(false), error = $state<string | null>(null), sure = $state(false)
  let shape = $derived(format || fin.model.barcodeGuess(code))
  $effect(() => {
    const _ = sel, has = !!existing
    untrack(() => {
      const f = has ? existing : null
      name = String(f?.name ?? ''); value = f?.remaining != null ? toInput(Number(f.remaining), String(f.currency), comma) : ''
      hasEnd = f?.expires != null; end = isoDay(f?.expires != null ? fromEpochDay(Number(f.expires)) : plusMonths(today(), 12))
      code = String(f?.code ?? ''); format = String(f?.format ?? ''); color = f?.color != null ? Number(f.color) : PALETTE[list.length % PALETTE.length]
      icon = String(f?.icon ?? DEFAULT_ICON); note = String(f?.note ?? ''); archived = Boolean(Number(f?.archived ?? 0)); error = null; sure = false
    })
  })
  function save() {
    const v = value.trim() ? evaluateAmount(value, currency, app.ctx!).minor : null, d = parseDay(end)
    error = !name.trim() ? 'Vyplň název' : value.trim() && (v == null || v < 0) ? 'Hodnota není platná' : hasEnd && !d ? 'Neplatné datum' : null
    if (error) return
    put('vouchers', existing ? sel : null, { ...existing, name: name.trim(), currency, initial: v == null ? null : Math.max(Number(existing?.initial ?? v), v), remaining: v,
      expires: hasEnd ? toEpochDay(d!) : null, code: code.trim(), format: code.trim() ? shape : '', color: color | 0, icon, note: note.trim(), archived: archived ? 1 : 0,
      sortOrder: existing?.sortOrder ?? list.length, createdAt: existing?.createdAt ?? Date.now() })
    go('/poukazy')
  }
</script>

<div class="split" class:editing={sel != null}>
  <section class="list col">
    <div class="row wrap"><h1 class="grow">Poukazy a karty</h1><button class="btn primary" onclick={() => go('/poukazy/novy')}><Icon name="add" />Nový poukaz</button></div>
    {#if !list.length}<p class="muted">Zatím nic. Přidej dárkový poukaz nebo věrnostní kartu. V telefonu stačí kód vyfotit a před koncem platnosti ti přijde upozornění.</p>{/if}
    <div class="grid">
      {#each list as v (v.uid)}
        <button class="face" class:off={!v.active} style:background={css(v.color)} style:color={v.dark ? '#000' : '#fff'} onclick={() => (shownId = v.uid)}>
          <span class="row"><CatalogIcon name={v.icon} /><b class="grow ell">{v.name}</b></span>
          {#if v.value}<span class="val">{v.value}</span>{/if}
          {#if v.validity}<span class="small">{v.validity}</span>{/if}
        </button>
      {/each}
    </div>
  </section>

  {#if sel}
    <section class="editor card col">
      <div class="row"><h2 class="grow">{existing ? 'Upravit poukaz' : 'Nový poukaz nebo karta'}</h2><button class="icon-btn" aria-label="Zavřít" onclick={() => go('/poukazy')}><Icon name="close" /></button></div>
      <label class="field"><span>Název (např. obchod)</span><input class="input" bind:value={name} /></label>
      <AmountField bind:value {currency} label={existing ? 'Zbývá' : 'Hodnota'} hint="U věrnostní karty nech prázdné" />
      <label class="switch"><input type="checkbox" bind:checked={hasEnd} /> Omezená platnost</label>
      {#if hasEnd}<label class="field"><span>Platí do</span><input class="input" type="date" bind:value={end} /></label>{/if}
      <label class="field"><span>Číslo nebo kód karty</span><input class="input" bind:value={code} oninput={() => (format = '')} /></label>
      {#if code.trim()}
        <Pick label="Druh kódu" value={shape} onchange={(v) => (format = v)} options={formats.map((x) => ({ value: x[0], label: x[1] }))} />
        {#if !codeSvg(fin.model, shape, code.trim())}<span class="muted small">Tenhle druh k číslu nesedí, nebo ho umí nakreslit jen aplikace. Na webu se ukáže číslo.</span>{/if}
      {/if}
      <div class="field"><span>Ikona</span><IconPick value={icon} onchange={(k) => (icon = k)} /></div>
      <div class="field"><span>Barva</span><ColorPick value={color} onchange={(c) => (color = c)} /></div>
      <label class="field"><span>Poznámka</span><textarea class="input" rows="2" bind:value={note}></textarea></label>
      {#if existing}<label class="switch"><input type="checkbox" bind:checked={archived} /> Archivovat</label>{/if}
      {#if error}<p class="err">{error}</p>{/if}
      <div class="row"><button class="btn primary grow" onclick={save}><Icon name="save" />Uložit</button>
        {#if existing}<button class="btn danger" onclick={() => { if (!sure) { sure = true; return } del('vouchers', sel!); go('/poukazy') }}><Icon name="delete" />{sure ? 'Opravdu smazat' : 'Smazat'}</button>{/if}</div>
    </section>
  {/if}
</div>
{#if shown}<VoucherCard v={shown} onclose={() => (shownId = null)} />{/if}

<style>
  .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(240px, 100%), 1fr)); gap: 12px; }
  .face { border: 0; border-radius: 16px; padding: 16px; min-height: 104px; display: flex; flex-direction: column; gap: 4px; text-align: left; font: inherit; cursor: pointer; min-width: 0; }
  .face.off { opacity: 0.5; }
  .val { font-size: 1.25rem; overflow-wrap: anywhere; }
</style>
