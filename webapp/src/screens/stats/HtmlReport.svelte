<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Náhled HTML přehledu se stažením a otevřením v nové kartě; [children] = přepínání období.
  import { onDestroy, type Snippet } from 'svelte'
  let { html, file, title, children }: { html: string; file: string; title: string; children: Snippet } = $props()
  // Rám je vysoký jako obsah, posouvá se celá stránka (žádný druhý posuvník uvnitř).
  let height = $state(0)
  let watch: ResizeObserver | undefined
  function fit(e: Event) {
    const body = (e.currentTarget as HTMLIFrameElement).contentDocument?.body
    watch?.disconnect()
    if (!body) return
    // Vlastní posuvník by ubral šířku a výška by se měřila špatně
    body.ownerDocument.documentElement.style.overflow = 'hidden'
    watch = new ResizeObserver(() => { height = Math.ceil(body.getBoundingClientRect().height) })
    watch.observe(body)
  }
  onDestroy(() => watch?.disconnect())
  const blobUrl = () => URL.createObjectURL(new Blob([html], { type: 'text/html' }))
  function download() { const a = document.createElement('a'); a.href = blobUrl(); a.download = file; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000) }
  function open() { const u = blobUrl(); window.open(u, '_blank', 'noopener'); setTimeout(() => URL.revokeObjectURL(u), 60000) }
</script>

<div class="row wrap">
  <div class="period">{@render children()}</div>
  <button class="btn" onclick={download}><Icon name="download" />Stáhnout</button>
  <button class="btn" onclick={open}><Icon name="open" />Otevřít v nové kartě</button>
</div>
<!-- allow-same-origin jen kvůli změření výšky; skripty v přehledu zůstávají zakázané -->
<iframe {title} sandbox="allow-same-origin" srcdoc={html} style:height={height ? height + 'px' : null} onload={fit}></iframe>

<style>
  .period { flex: 1 1 240px; }
  iframe { display: block; box-sizing: content-box; width: calc(100% - 2px); height: 75vh; border: 1px solid var(--outline); border-radius: 12px; background: #fff; }
</style>
