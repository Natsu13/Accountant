<script lang="ts">
  // Najít účtenku podle kódu (ReceiptSearchScreen): kód napsat nebo přečíst z fotky; ukáže fotku, platby, dluhy a položky.
  import Icon from '../components/Icon.svelte'
  import TxRow from '../components/TxRow.svelte'
  import { app, go } from '../lib/state.svelte'
  import { canReadCodes, codeMatches, readCodes, receiptIndex, type ReceiptHit } from '../lib/receipts'
  import { formatMoney } from '../lib/money'

  // /uctenka/<fotka> = rovnou jedna účtenka (z hledání v celé aplikaci)
  let file = $derived(decodeURIComponent(app.route.split('/')[2] ?? ''))
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let query = $state(sessionStorage.getItem('rcpt.q') ?? '')
  $effect(() => sessionStorage.setItem('rcpt.q', query))

  let index = $state<ReceiptHit[] | null>(null), loading = $state<string | null>(null), message = $state<string | null>(null)
  let fileCount = $derived(fin && app.vault!.all('files').length)
  $effect(() => {
    void fileCount
    loading = 'Načítám uložené účtenky…'
    receiptIndex(app.vault!, (d, n) => (loading = `Načítám uložené účtenky ${d}/${n}`))
      .then((x) => (index = x)).catch((e) => (message = 'Účtenky nejde načíst: ' + (e as Error).message)).finally(() => (loading = null))
  })
  let results = $derived(index && file ? index.filter((h) => h.image === file) : index && query.trim() ? index.filter((h) => h.meta.code?.value && codeMatches(h.meta.code.value, query)) : null)
  let withCode = $derived(index?.filter((h) => h.meta.code?.value).length ?? 0)

  let scanning = $state(false)
  async function scan(f: File | undefined) {
    if (!f) return
    scanning = true; message = null
    try {
      const codes = await readCodes(f)
      if (codes == null) message = 'Tenhle prohlížeč neumí číst kódy z obrázku – napiš kód ručně.'
      else if (!codes.length) message = 'Na obrázku se nenašel žádný kód. Vyfoť ho zblízka a ostře.'
      else query = codes.find((c) => index?.some((h) => h.meta.code?.value && codeMatches(h.meta.code.value, c))) ?? codes[0]
    } catch (e) { message = 'Nepovedlo se: ' + (e as Error).message } finally { scanning = false }
  }

  // fotky výsledků
  let urls = $state<Record<string, string>>({})
  $effect(() => {
    for (const h of results ?? []) if (!(h.image in urls)) {
      urls[h.image] = ''
      app.vault!.loadFile(h.image).then((d) => { if (d) urls[h.image] = URL.createObjectURL(new Blob([d as BlobPart], { type: 'image/jpeg' })) })
    }
  })
  let open = $state<Record<string, boolean>>({})
  const amount = (v: string) => { const n = Number(v); const t = Number.isFinite(n) ? n.toFixed(2) : v; return comma ? t.replace('.', ',') : t }
  const personName = (id: string | null) => fin.persons.find((p) => p.uid === id)?.name ?? 'Bez osoby'
</script>

<div class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go(file ? '/hledat' : '/pohyby')}><Icon name="back" /></button><h1 class="grow">{file ? 'Účtenka' : 'Najít účtenku'}</h1></div>
  {#if !file}
  <p class="muted">Napiš nebo vyfoť čárový či QR kód z papírové účtenky a najde se uložená fotka, platby a dluhy, ke kterým patří.</p>
  <div class="row wrap">
    <input class="input grow" placeholder="Kód z účtenky" bind:value={query} inputmode="text" autocomplete="off" />
    {#if canReadCodes()}
      <label class="btn" class:disabled={scanning}><Icon name="image" />{scanning ? 'Čtu kód…' : 'Kód z fotky'}
        <input type="file" accept="image/*" capture="environment" hidden onchange={(e) => { scan(e.currentTarget.files?.[0]); e.currentTarget.value = '' }} /></label>
    {/if}
  </div>
  {/if}
  {#if loading}<p class="small muted">{loading}</p>{:else if index && !file}<p class="small muted">Uložených účtenek s kódem: {withCode}{#if !canReadCodes()}{' '}· čtení kódu z fotky tenhle prohlížeč neumí (funguje v Chrome na Androidu a macOS){/if}</p>{/if}
  {#if message}<p class="err">{message}</p>{/if}

  {#if results && !results.length && !loading}
    <p>{#if file}Fotka účtenky tu už není.{:else}Účtenka s tímhle kódem není uložená. (Kód se ukládá při čtení účtenky v telefonu – starší účtenky ho mít nemusí, pomůže u nich „Přečíst znovu“.){/if}</p>
  {/if}
  {#each results ?? [] as h (h.image)}
    {@const txs = fin.txs.filter((t) => t.receiptImage === h.image)}
    {@const debts = fin.debts.filter((d) => d.f.receiptImage === h.image)}
    <div class="card col">
      <b>{h.meta.shop || 'Účtenka'}{h.meta.total ? ` · ${amount(h.meta.total)}` : ''}</b>
      <span class="small muted">{h.image} · kód {h.meta.code?.value}{h.meta.code?.format ? ` (${h.meta.code.format})` : ''}</span>
      {#if urls[h.image]}<img src={urls[h.image]} alt="Účtenka" class="photo" />{/if}
      <div class="section-title">{txs.length ? 'Platby' : 'Platby: u žádné není'}</div>
      {#each txs as t (t.uid)}<TxRow {t} {fin} {comma} onclick={() => go('/pohyby/' + t.uid)} />{/each}
      {#if debts.length}
        <div class="section-title">Dluhy (lidé)</div>
        {#each debts as d (d.uid)}
          <button class="list-row" onclick={() => go(`/lide/${d.personId}/polozka/${d.uid}`)}>
            <span class="grow col0"><span>{d.title || 'Dluh'}</span><span class="small muted">{personName(d.personId)} · {d.direction === 'OWED_TO_ME' ? 'dluží mně' : 'dlužím já'}</span></span>
            <span class="col0 end"><b>{formatMoney(d.amount, d.currency, comma)}</b>
              <span class="small" class:inc={!!d.f.paid} class:err={!d.f.paid}>{d.f.paid ? '✓ Zaplaceno' : 'Nezaplaceno'}</span></span>
          </button>
        {/each}
      {/if}
      {#if h.meta.items?.length}
        <div><button class="btn text" onclick={() => (open[h.image] = !open[h.image])}>{open[h.image] ? 'Skrýt položky účtenky' : `Zobrazit položky účtenky (${h.meta.items.length})`}</button></div>
        {#if open[h.image]}{#each h.meta.items as it, i (i)}<div class="row item"><span class="grow">{it.name}</span><span class="num">{amount(it.amount)}</span></div>{/each}{/if}
      {/if}
    </div>
  {/each}
</div>

<style>
  .page { max-width: 1200px; gap: 12px; }
  .photo { max-width: 100%; max-height: 420px; object-fit: contain; align-self: flex-start; border-radius: 8px; }
  .col0 { display: flex; flex-direction: column; min-width: 0; }
  .end { align-items: flex-end; }
  .item { font-size: .92rem; padding: 2px 4px; }
  label.btn.disabled { opacity: .5; pointer-events: none; }
</style>
