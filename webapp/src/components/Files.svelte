<script lang="ts">
  import Icon from './Icon.svelte'
  import DropZone from './DropZone.svelte'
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
  $effect(() => { for (const a of attachments) if (isImage(a)) load(a) })

  async function upload(f: File): Promise<string | null> {
    busy = true
    try {
      const name = `web_${Date.now()}_${f.name.replace(/[^\w.\-]+/g, '_')}`
      const data = new Uint8Array(await f.arrayBuffer())
      await app.vault!.uploadFile(name, data)
      urls[name] = URL.createObjectURL(new Blob([data as BlobPart], { type: mime(name) }))
      return name
    } catch (e) { alert('Nahrání selhalo: ' + ((e as Error).message ?? e)); return null } finally { busy = false }
  }
  async function addAttachments(files: File[]) {
    for (const f of files) { const n = await upload(f); if (n && !attachments.includes(n)) attachments = [...attachments, n] }
  }
  async function open(name: string) { await load(name); if (urls[name]) window.open(urls[name], '_blank') }
</script>

{#if !app.serverFiles}
  <div class="banner">Server nepodporuje synchronizaci souborů, jen dat – fotky účtenek a přílohy tady nahrát nejde.</div>
{/if}
{#if showReceipt}
  <div class="col">
    <h3>Účtenka</h3>
    {#if receipt}
      <div class="receipt">
        {#if urls[receipt]}
          <button type="button" class="img" onclick={() => open(receipt!)} title="Otevřít v plné velikosti"><img src={urls[receipt]} alt="Účtenka" /></button>
        {:else if errors[receipt]}<div class="banner">{errors[receipt]}</div>
        {:else}<div class="muted small">Načítám účtenku…</div>{/if}
        <button type="button" class="icon-btn over" aria-label="Odebrat účtenku" title="Odebrat účtenku" onclick={() => (receipt = null)}><Icon name="delete" /></button>
      </div>
    {/if}
    {#if app.serverFiles}<DropZone accept="image/*" label={receipt ? 'Vyměnit fotku účtenky' : 'Nahrát fotku účtenky'} hint="obrázek" compact={!!receipt} {busy}
      onfiles={async ([f]) => { const n = await upload(f); if (n) receipt = n }} />{/if}
  </div>
{/if}
<div class="col">
  <h3>Přílohy</h3>
  {#if attachments.length}
    <div class="files">
      {#each attachments as a, i}
        <div class="file">
          <button type="button" class="thumb" onclick={() => open(a)} title="Otevřít">
            {#if isImage(a) && urls[a]}<img src={urls[a]} alt="" />{:else}<Icon name={isImage(a) ? 'image' : 'file'} size={26} />{/if}
          </button>
          <button type="button" class="name ell" onclick={() => open(a)}>{short(a)}</button>
          {#if errors[a]}<span class="err small">{errors[a]}</span>{/if}
          <button type="button" class="icon-btn" aria-label="Odebrat přílohu" title="Odebrat" onclick={() => (attachments = attachments.filter((_, j) => j !== i))}><Icon name="close" /></button>
        </div>
      {/each}
    </div>
  {/if}
  {#if app.serverFiles}<DropZone accept="image/*,application/pdf" multiple label="Přidat přílohy" hint="obrázky a PDF" compact={attachments.length > 0} {busy} onfiles={addAttachments} />{/if}
</div>

<style>
  .receipt { position: relative; width: fit-content; max-width: 100%; }
  .receipt .over { position: absolute; top: 8px; right: 8px; background: var(--surface); box-shadow: 0 2px 8px #0003; }
  .img { border: 1px solid var(--outline); border-radius: 14px; padding: 0; background: var(--surface-2); cursor: zoom-in; max-width: 100%; overflow: hidden; display: block; }
  .img img { display: block; max-width: 100%; max-height: 420px; margin: auto; }
  .files { display: flex; flex-direction: column; gap: 6px; }
  .file { display: flex; align-items: center; gap: 10px; padding: 6px; border: 1px solid var(--outline); border-radius: 12px; background: var(--surface); }
  .thumb { width: 44px; height: 44px; border-radius: 8px; border: 0; background: var(--surface-3); display: grid; place-items: center; overflow: hidden; cursor: pointer; color: var(--muted); flex: none; padding: 0; }
  .thumb img { width: 100%; height: 100%; object-fit: cover; }
  .name { flex: 1; border: 0; background: none; text-align: left; cursor: pointer; padding: 0; color: var(--text); }
  .name:hover { color: var(--primary); text-decoration: underline; }
</style>
