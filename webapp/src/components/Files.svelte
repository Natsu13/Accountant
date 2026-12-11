<script lang="ts">
  // Účtenka (fotka) a přílohy pohybu: zobrazení po dešifrování, nahrání z počítače (ui AttachmentsSection, ReceiptPreview).
  import { app } from '../lib/state.svelte'
  let { receipt = $bindable(), attachments = $bindable(), showReceipt = true }:
    { receipt: string | null; attachments: string[]; showReceipt?: boolean } = $props()

  let urls = $state<Record<string, string>>({})
  let errors = $state<Record<string, string>>({})
  let busy = $state(false)

  const mime = (n: string) => {
    const e = n.toLowerCase().split('.').pop()
    return e === 'png' ? 'image/png' : e === 'webp' ? 'image/webp' : e === 'pdf' ? 'application/pdf' : e === 'jpg' || e === 'jpeg' ? 'image/jpeg' : 'application/octet-stream'
  }
  const isImage = (n: string) => mime(n).startsWith('image/')
  const short = (n: string) => n.split('/').pop()!.replace(/^web_\d+_/, '')

  async function load(name: string) {
    if (urls[name] || errors[name]) return
    try {
      const data = await app.vault!.loadFile(name)
      if (!data) { errors[name] = 'Soubor zatím není na serveru (telefon ho ještě nenahrál)'; return }
      urls[name] = URL.createObjectURL(new Blob([data as BlobPart], { type: mime(name) }))
    } catch (e) { errors[name] = 'Soubor nejde načíst: ' + ((e as Error).message ?? e) }
  }
  $effect(() => { if (receipt && showReceipt) load(receipt) })

  function choose(accept: string): Promise<File | null> {
    return new Promise((ok) => {
      const i = document.createElement('input')
      i.type = 'file'; i.accept = accept
      i.onchange = () => ok(i.files?.[0] ?? null)
      i.click()
    })
  }
  async function upload(accept: string): Promise<string | null> {
    const f = await choose(accept)
    if (!f) return null
    busy = true
    try {
      const name = `web_${Date.now()}_${f.name.replace(/[^\w.\-]+/g, '_')}`
      const data = new Uint8Array(await f.arrayBuffer())
      await app.vault!.uploadFile(name, data)
      urls[name] = URL.createObjectURL(new Blob([data as BlobPart], { type: mime(name) }))
      return name
    } catch (e) { alert('Nahrání selhalo: ' + ((e as Error).message ?? e)); return null } finally { busy = false }
  }
  async function open(name: string) { await load(name); if (urls[name]) window.open(urls[name], '_blank') }
</script>

{#if showReceipt}
  <div class="col">
    <h3>Účtenka</h3>
    {#if receipt}
      {#if urls[receipt]}
        <button type="button" class="img" onclick={() => open(receipt!)} title="Otevřít v plné velikosti"><img src={urls[receipt]} alt="Účtenka" /></button>
      {:else if errors[receipt]}<div class="banner">{errors[receipt]}</div>
      {:else}<div class="muted small">Načítám účtenku…</div>{/if}
    {/if}
    <div class="row">
      <button type="button" class="btn" disabled={busy} onclick={async () => { const n = await upload('image/*'); if (n) receipt = n }}>{receipt ? 'Vyměnit fotku' : 'Nahrát fotku účtenky'}</button>
      {#if receipt}<button type="button" class="btn danger" onclick={() => (receipt = null)}>Odebrat</button>{/if}
    </div>
  </div>
{/if}
<div class="col">
  <h3>Přílohy</h3>
  {#each attachments as a, i}
    <div class="row">
      <span>{isImage(a) ? '🖼' : mime(a) === 'application/pdf' ? '📄' : '📎'}</span>
      <button type="button" class="btn text grow ell" style="justify-content:flex-start" onclick={() => open(a)}>{short(a)}</button>
      {#if errors[a]}<span class="err small">{errors[a]}</span>{/if}
      <button type="button" class="icon-btn" aria-label="Odebrat přílohu" onclick={() => (attachments = attachments.filter((_, j) => j !== i))}>✕</button>
    </div>
  {/each}
  <div><button type="button" class="btn" disabled={busy} onclick={async () => { const n = await upload('image/*,application/pdf'); if (n && !attachments.includes(n)) attachments = [...attachments, n] }}>{busy ? 'Nahrávám…' : '+ Přidat přílohu'}</button></div>
</div>

<style>
  .img { border: 1px solid var(--outline); border-radius: 10px; padding: 0; background: var(--surface-2); cursor: zoom-in; max-width: 100%; overflow: hidden; }
  .img img { display: block; max-width: 100%; max-height: 420px; margin: auto; }
</style>
