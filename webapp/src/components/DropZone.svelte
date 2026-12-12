<script lang="ts">
  // Nahrání souborů: přetažení, klik (výběr souboru) nebo vložení ze schránky (Ctrl+V, když je pole aktivní).
  import Icon from './Icon.svelte'
  let { accept = '', multiple = false, label, hint = '', busy = false, compact = false, onfiles }:
    { accept?: string; multiple?: boolean; label: string; hint?: string; busy?: boolean; compact?: boolean; onfiles: (f: File[]) => void } = $props()
  let over = $state(false)
  let input: HTMLInputElement
  const ok = (f: File) => !accept || accept.split(',').some((a) => {
    a = a.trim().toLowerCase()
    return a.startsWith('.') ? f.name.toLowerCase().endsWith(a) : a.endsWith('/*') ? f.type.startsWith(a.slice(0, -1)) : f.type === a
  })
  function take(list: FileList | File[] | null | undefined) {
    const files = [...(list ?? [])].filter(ok)
    if (files.length) onfiles(multiple ? files : files.slice(0, 1))
  }
</script>

<button type="button" class="drop" class:over class:compact class:busy disabled={busy}
  onclick={() => input.click()}
  ondragenter={(e) => { e.preventDefault(); over = true }} ondragover={(e) => { e.preventDefault(); over = true }}
  ondragleave={() => (over = false)} ondrop={(e) => { e.preventDefault(); over = false; take(e.dataTransfer?.files) }}
  onpaste={(e) => take(e.clipboardData?.files)}>
  <span class="ic"><Icon name={busy ? 'sync' : 'upload'} size={compact ? 20 : 28} /></span>
  <span class="txt">
    <b>{busy ? 'Nahrávám…' : label}</b>
    {#if !compact}<span class="small muted">{over ? 'Pusť soubor sem' : 'Přetáhni sem, klikni, nebo vlož ze schránky'}{hint ? ` · ${hint}` : ''}</span>{/if}
  </span>
</button>
<input bind:this={input} type="file" {accept} {multiple} hidden onchange={(e) => { take(e.currentTarget.files); e.currentTarget.value = '' }} />

<style>
  .drop { width: 100%; display: flex; align-items: center; gap: 14px; padding: 18px; border: 2px dashed var(--outline); border-radius: 16px;
    background: var(--surface-2); cursor: pointer; text-align: left; transition: border-color .15s, background .15s; }
  .drop.compact { padding: 10px 14px; gap: 10px; border-radius: 12px; }
  .drop:hover, .drop:focus-visible { border-color: var(--primary); outline: none; }
  .drop.over { border-color: var(--primary); background: var(--primary-c); color: var(--on-primary-c); }
  .drop:disabled { cursor: progress; opacity: .8; }
  .ic { display: grid; place-items: center; width: 48px; height: 48px; border-radius: 50%; background: var(--primary-c); color: var(--on-primary-c); flex: none; }
  .compact .ic { width: 34px; height: 34px; }
  .busy .ic :global(svg) { animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
  .txt { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
</style>
