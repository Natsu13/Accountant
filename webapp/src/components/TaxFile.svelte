<script lang="ts" module>
  export interface TaxFileData { title: string; notes: string[]; problems: string[]; file: string; button: string; ready: boolean; rows: { label: string; value: string; note: string; strong: boolean }[] }
</script>

<script lang="ts">
  // Výpočet, co chybí, a stažení souboru pro úřad. Obsah vytvoří až [content] po kliknutí.
  import Icon from './Icon.svelte'

  let { x, content }: { x: TaxFileData; content: () => string } = $props()
  let message = $state<string | null>(null)

  function download() {
    try {
      const a = document.createElement('a')
      a.href = URL.createObjectURL(new Blob([content()], { type: x.file.endsWith('.xml') ? 'text/xml' : 'text/plain;charset=utf-8' }))
      a.download = x.file; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 10_000)
      message = `Soubor ${x.file} je stažený. Před podáním ho zkontroluj.`
    } catch (e) { message = 'Soubor se nepovedlo vytvořit: ' + (e instanceof Error ? e.message : String(e)) }
  }
</script>

<div class="card col box">
  <h3>{x.title}</h3>
  {#each x.rows as w (w.label)}
    <div class="row"><span class="grow"><span class:strong={w.strong}>{w.label}</span>{#if w.note}<span class="muted small hint">{w.note}</span>{/if}</span>
      <span class="num" class:strong={w.strong}>{w.value}</span></div>
  {/each}
  {#each x.problems as p (p)}<span class="err">{p}</span>{/each}
  <div class="row"><button class="btn primary" disabled={!x.ready} onclick={download}><Icon name="download" />{x.button}</button></div>
  {#if message}<span>{message}</span>{/if}
  {#each x.notes as t (t)}<span class="muted small">{t}</span>{/each}
</div>

<style>
  .box { padding: 14px; gap: 10px; }
  .box h3 { margin: 0; color: var(--primary); }
  .hint { display: block; }
  .strong { font-weight: 700; }
  .err { color: var(--error); }
</style>
