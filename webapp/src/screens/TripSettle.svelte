<script lang="ts">
  // Vyúčtování výletu pro jednoho člověka (TripSettleScreen): náhled, tisk do PDF a stažení stránky.
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import { app, go } from '../lib/state.svelte'
  import { qrDataUri } from '../lib/invoices'
  import type { TripRow } from '../lib/trips'

  let { trip, personUid }: { trip: TripRow; personUid: string | null } = $props()
  let fin = $derived(app.fin!)
  let people = $derived([...new Set(trip.debts.map((d) => d.person))])
  let who = $derived(personUid && people.includes(personUid) ? personUid : people[0] ?? null)
  let subItems = $state(true), notes = $state(false), account = $state<string | null>(null)
  let accounts = $derived(JSON.parse(fin.model.invoiceAccounts()) as { uid: string; name: string }[])
  let doc = $derived(who ? fin.model.tripSettlement(trip.uid, who, subItems, notes, account, qrDataUri, (c) => app.rates(c)?.toPlain() ?? null, app.settings!.decimalComma) : null)
  let frame = $state<HTMLIFrameElement>()

  function download() {
    const a = document.createElement('a')
    a.href = URL.createObjectURL(new Blob([doc![1]!], { type: 'text/html;charset=utf-8' })); a.download = doc![0]!; a.click()
    setTimeout(() => URL.revokeObjectURL(a.href), 1000)
  }
</script>

<div class="row"><h2 class="grow ell">Vyúčtování – {trip.fields.name}</h2>
  <button class="icon-btn" aria-label="Zavřít" onclick={() => go('/vylety/' + trip.uid)}><Icon name="close" /></button></div>
{#if !doc}<p class="muted">Výlet nemá žádné dluhy.</p>
{:else}
  <Pick label="Pro koho" value={who!} onchange={(v) => go(`/vylety/${trip.uid}/vyuctovani/${v}`)} options={people.map((p) => ({ value: p, label: fin.personById.get(p)?.name ?? '?' }))} />
  {#if accounts.length}<Pick label="QR platba na účet" value={account} onchange={(v) => (account = v)}
    options={[{ value: null as string | null, label: 'Bez QR platby' }, ...accounts.map((a) => ({ value: a.uid as string | null, label: a.name }))]} />{/if}
  {#if account && !doc[2]}<span class="small muted">Není co zaplatit, účet nemá IBAN nebo chybí kurz. QR platba se nepřidá.</span>{/if}
  <label class="switch"><input type="checkbox" bind:checked={subItems} /> Rozpis položek</label>
  <label class="switch"><input type="checkbox" bind:checked={notes} /> Poznámky</label>
  <div class="row"><button class="btn primary grow" onclick={() => frame?.contentWindow?.print()}><Icon name="print" />Tisk / PDF</button>
    <button class="btn grow" onclick={download}><Icon name="download" />Stáhnout stránku</button></div>
  <iframe bind:this={frame} title="Náhled vyúčtování" sandbox="allow-same-origin allow-modals" srcdoc={doc[1]}></iframe>
{/if}

<style>iframe { width: 100%; height: 65vh; border: 1px solid var(--outline); border-radius: 12px; background: #fff; }</style>
