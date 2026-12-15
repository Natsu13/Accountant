<script lang="ts">
  // Veřejný odkaz na fakturu: /f/<id>#<klíč>. Klíč za # prohlížeč na server neposílá;
  // server vrací jen šifrovaná data, dešifrují se tady (stejná obálka jako v aplikaci, CryptoV1.sealPublic).
  import { init, openPublic, unb64 } from '../lib/crypto'

  type Payload = {
    v: number; title: string; number: string; supplier: string; client: string
    state: 'UNPAID' | 'OVERDUE' | 'PAID' | 'CANCELLED'; total: string; dueDate: number; paidDate?: number | null
    html: string; updated: number
  }

  const id = location.pathname.match(/\/f\/([A-Za-z0-9_-]+)\/?$/)?.[1] ?? ''
  const key = location.hash.slice(1)
  let doc = $state<Payload | null>(null)
  let error = $state<string | null>(null)
  let frame = $state<HTMLIFrameElement>()
  let height = $state(1123)

  const day = (d: number) => new Date(d * 86_400_000).toLocaleDateString('cs-CZ', { timeZone: 'UTC' })
  const todayDay = () => Math.floor((Date.now() - new Date().getTimezoneOffset() * 60_000) / 86_400_000)

  async function load() {
    if (!id || !key) { error = 'Odkaz je neúplný. Zkopíruj ho celý, i s částí za znakem #.'; return }
    try {
      const r = await fetch(new URL('../v1/public/' + id, location.href), { cache: 'no-store' })
      if (r.status === 404) { error = 'Faktura na tomto odkazu není. Odkaz byl zrušen, nebo je chybný.'; return }
      if (r.status === 410) { error = 'Platnost odkazu vypršela. Požádej dodavatele o nový.'; return }
      if (!r.ok) { error = `Server odpověděl chybou ${r.status}. Zkus to později.`; return }
      await init()
      const plain = openPublic(unb64(key), id, new Uint8Array(await r.arrayBuffer()))
      doc = JSON.parse(new TextDecoder().decode(plain))
      document.title = `${doc!.title} – ${doc!.supplier}`
    } catch {
      error = 'Fakturu se nepodařilo otevřít. Odkaz je pravděpodobně neúplný (chybí nebo je poškozená část za #).'
    }
  }
  load()

  const status = $derived.by(() => {
    if (!doc) return null
    if (doc.state === 'PAID') return { label: 'Uhrazeno' + (doc.paidDate != null ? ' ' + day(doc.paidDate) : ''), cls: 'paid' }
    if (doc.state === 'CANCELLED') return { label: 'Stornováno', cls: 'cancelled' }
    if (todayDay() > doc.dueDate) return { label: 'Po splatnosti', cls: 'overdue' }
    return { label: 'Čeká na úhradu', cls: 'open' }
  })

  function fit() {
    const d = frame?.contentDocument
    if (d) height = Math.max(400, d.documentElement.scrollHeight)
  }
  const print = () => frame?.contentWindow?.print()
</script>

<div class="pub">
  {#if error}
    <div class="card msg"><h1>Faktura</h1><p>{error}</p></div>
  {:else if !doc}
    <div class="card msg"><p>Načítám fakturu…</p></div>
  {:else}
    <header class="card">
      <div class="who">
        <div class="sup">{doc.supplier}</div>
        <h1>{doc.title}</h1>
        {#if doc.client}<div class="muted">pro {doc.client}</div>{/if}
      </div>
      <div class="sum">
        <span class="badge {status?.cls}">{status?.label}</span>
        <div class="total">{doc.total}</div>
        <div class="muted">splatnost {day(doc.dueDate)}</div>
      </div>
      <div class="actions"><button onclick={print}>Tisk / uložit PDF</button></div>
    </header>
    <div class="page">
      <!-- bez skriptů: šablona je HTML od dodavatele, JavaScript v ní nesmí běžet -->
      <iframe bind:this={frame} title={doc.title} srcdoc={doc.html} sandbox="allow-same-origin allow-modals" style="height:{height}px" onload={fit}></iframe>
    </div>
    <p class="foot muted">Faktura je zašifrovaná, klíč je jen v tomto odkazu. Aktualizováno {new Date(doc.updated).toLocaleString('cs-CZ')}.</p>
  {/if}
</div>

<style>
  :global(body) { background: #e5e7eb; margin: 0; }
  .pub { max-width: 880px; margin: 0 auto; padding: 16px; font-family: system-ui, sans-serif; color: #1f2937; }
  .card { background: #fff; border-radius: 12px; padding: 16px 20px; box-shadow: 0 1px 4px rgba(0,0,0,.12); }
  header { display: flex; flex-wrap: wrap; gap: 12px 24px; align-items: center; margin-bottom: 16px; }
  .who { flex: 1; min-width: 200px; }
  .sup { font-size: 13px; color: #6b7280; }
  h1 { font-size: 20px; margin: 2px 0; }
  .sum { text-align: right; }
  .total { font-size: 22px; font-weight: 700; margin: 4px 0 0; }
  .muted { color: #6b7280; font-size: 13px; }
  .badge { display: inline-block; padding: 3px 10px; border-radius: 12px; font-size: 13px; font-weight: 600; color: #fff; background: #2563eb; }
  .badge.paid { background: #15803d; } .badge.overdue { background: #b91c1c; } .badge.cancelled { background: #6b7280; }
  .actions { width: 100%; display: flex; justify-content: flex-end; }
  button { border: 0; background: #1f2937; color: #fff; padding: 8px 14px; border-radius: 8px; font-size: 14px; cursor: pointer; }
  .page { background: #fff; box-shadow: 0 1px 6px rgba(0,0,0,.2); padding: 40px; }
  iframe { width: 100%; border: 0; display: block; }
  .msg { text-align: center; margin-top: 15vh; }
  .foot { text-align: center; margin-top: 12px; }
  @media (max-width: 640px) { .page { padding: 12px; } .pub { padding: 8px; } }
  @media print { :global(body) { background: #fff; } }
</style>
