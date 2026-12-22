<script lang="ts">
  // Hledání napříč aplikací (SearchScreen): pohyby, položky účtenek, plány, faktury, poznámky, lidé, účty…
  import Icon from '../components/Icon.svelte'
  import type { ICONS } from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { allPages, SETTINGS } from '../lib/nav.svelte'
  import { findPlaces } from '../lib/places'
  import { canReadCodes, codeMatches, readCodes, receiptIndex, searchReceipts, type ReceiptHit } from '../lib/receipts'

  interface Hit { uid: string; parentUid: string | null; title: string; subtitle: string; snippet: string; sign: number; amount: string | null }
  interface Group { group: string; label: string; count: number; hits: Hit[] }
  const SHORT = 5, LONG = 200

  let query = $state(sessionStorage.getItem('search.q') ?? '')
  // hledá se se zpožděním, ať psaní nedrhne
  let asked = $state(sessionStorage.getItem('search.q') ?? '')
  let open = $state<string | null>(null)
  $effect(() => {
    const q = query
    sessionStorage.setItem('search.q', q)
    const t = setTimeout(() => (asked = q), 120)
    return () => clearTimeout(t)
  })
  // účtenky se stahují a dešifrují na pozadí, ostatní se hledá hned
  let receipts = $state.raw<ReceiptHit[] | null>(null)
  let fileCount = $derived(app.fin && app.vault ? app.vault.all('files').length : 0)
  $effect(() => {
    void fileCount
    if (app.vault) receiptIndex(app.vault).then((x) => (receipts = x)).catch(() => (receipts = []))
  })
  // index se připraví po vykreslení stránky, ne až při prvním písmenu
  let ready = $state.raw<unknown>(null)
  $effect(() => {
    const m = app.fin?.model, list = receipts
    if (!m) return
    const t = setTimeout(() => { m.setSearchReceipts(searchReceipts(list ?? [])); ready = [m, list] }, 30)
    return () => clearTimeout(t)
  })
  let places = $derived(findPlaces(asked, app.isAdmin, [...allPages, SETTINGS]))

  let scanning = $state(false), message = $state<string | null>(null)
  async function scan(f: File | undefined) {
    if (!f) return
    scanning = true; message = null
    try {
      const codes = await readCodes(f)
      if (!codes?.length) message = 'Na obrázku se nenašel žádný kód. Vyfoť ho zblízka a ostře.'
      else { open = null; query = codes.find((c) => receipts?.some((h) => h.meta.code?.value && codeMatches(h.meta.code.value, c))) ?? codes[0] }
    } catch (e) { message = 'Nepovedlo se: ' + (e as Error).message } finally { scanning = false }
  }

  let groups = $derived(ready && asked.trim() && app.fin ? (JSON.parse(app.fin.model.search(asked, LONG, app.settings?.decimalComma ?? true)) as Group[]) : [])

  let input = $state<HTMLInputElement>()
  $effect(() => { input?.focus(); input?.select() })

  const VIEW: Record<string, { icon: keyof typeof ICONS; to: (h: Hit) => string }> = {
    TX: { icon: 'payments', to: (h) => '/pohyby/' + h.uid },
    ITEM: { icon: 'category', to: (h) => '/pohyby/' + h.uid },
    RECEIPT: { icon: 'image', to: (h) => '/uctenka/' + encodeURIComponent(h.uid) },
    PLAN: { icon: 'repeat', to: (h) => '/plany/' + h.uid },
    INVOICE: { icon: 'file', to: (h) => '/faktury/' + h.uid },
    CLIENT: { icon: 'people', to: (h) => '/odberatele/' + h.uid },
    PERSON: { icon: 'people', to: (h) => '/lide/' + h.uid },
    DEBT: { icon: 'swap', to: (h) => `/lide/${h.parentUid}/polozka/${h.uid}` },
    NOTE: { icon: 'calculate', to: (h) => '/poznamky/' + h.uid },
    ACCOUNT: { icon: 'wallet', to: (h) => '/ucty/' + h.uid },
    CATEGORY: { icon: 'category', to: (h) => '/kategorie/' + h.uid },
    GOAL: { icon: 'flag', to: (h) => '/cile/' + h.uid },
  }
</script>

<section class="col page">
  <h1>Hledat</h1>
  <div class="field">
    <Icon name="search" size={20} />
    <input class="input" type="search" placeholder="Název, částka, poznámka, položka…" aria-label="Hledat v celé aplikaci" autocomplete="off"
      bind:this={input} bind:value={query} oninput={() => (open = null)} />
    {#if canReadCodes()}
      <label class="icon-btn" class:disabled={scanning} title="Najít účtenku podle fotky kódu" aria-label="Najít účtenku podle fotky kódu"><Icon name="image" size={20} />
        <input type="file" accept="image/*" capture="environment" hidden onchange={(e) => { scan(e.currentTarget.files?.[0]); e.currentTarget.value = '' }} /></label>
    {/if}
  </div>
  {#if message}<p class="err">{message}</p>{/if}
  {#if query.trim() && places.length}
    <div class="places">
      <h2 class="section-title">Přejít na</h2>
      <div class="tiles">
        {#each places as p (p.path)}
          <button class="tile" class:setting={p.setting} onclick={() => go(p.path)}>
            <span class="ico">{#if p.d}<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true"><path d={p.d} /></svg>{:else}<Icon name={p.icon!} size={22} />{/if}</span>
            <span class="name">{p.label}</span><span class="kind">{p.setting ? 'Nastavení' : 'Sekce'}</span>
          </button>
        {/each}
      </div>
    </div>
  {/if}
  {#if !query.trim()}
    <p class="muted">Hledá v pohybech, účtenkách a jejich položkách, plánech, fakturách, poznámkách, lidech, dluzích, účtech, kategoriích a cílech.
      Stačí začátek slova, háčky a čárky nevadí. Číslo najde i částku (třeba 89,90).
      Najde i sekce aplikace, jednotlivá nastavení a účtenku podle kódu, který je na ní vytištěný.</p>
  {:else if asked.trim() && ready && !groups.length}<p>{places.length ? 'V datech nic nenalezeno.' : 'Nic nenalezeno.'}</p>{/if}
  {#if query.trim() && !receipts}<p class="muted small">Načítám účtenky…</p>{/if}
  {#each query.trim() ? groups : [] as g (g.group)}
    {@const all = open === g.group}
    <div>
      <h2 class="section-title">{g.label} ({g.count})</h2>
      {#each g.hits.slice(0, all ? LONG : SHORT) as h, i (i)}
        <button class="list-row" onclick={() => go(VIEW[g.group].to(h))}>
          <span class="lead"><Icon name={VIEW[g.group].icon} size={20} /></span>
          <span class="grow text">
            <span class="ell">{h.title}</span>
            {#if h.subtitle}<span class="muted small ell">{h.subtitle}</span>{/if}
            {#if h.snippet}<span class="small ell">„{h.snippet}“</span>{/if}
          </span>
          {#if h.amount}<span class="num {h.sign < 0 ? 'err' : h.sign > 0 ? 'inc' : ''}">{h.sign < 0 ? '−' : h.sign > 0 ? '+' : ''}{h.amount}</span>{/if}
        </button>
      {/each}
      {#if !all && g.count > SHORT}<button class="btn text" onclick={() => (open = g.group)}>Zobrazit další ({g.count - SHORT})</button>{/if}
      {#if all && g.count > LONG}<p class="muted small">Zobrazeno prvních {LONG}. Přidej další slovo a hledání se zpřesní.</p>{/if}
    </div>
  {/each}
</section>

<style>
  .page { max-width: 820px; }
  .field { position: relative; display: flex; align-items: center; }
  .field > :global(svg) { position: absolute; left: 12px; top: 50%; transform: translateY(-50%); color: var(--muted); pointer-events: none; }
  .field .input { width: 100%; padding-left: 42px; }
  .field { gap: 6px; } .disabled { opacity: .5; pointer-events: none; }
  .places { border-bottom: 1px solid var(--outline); padding-bottom: 8px; }
  .tiles { display: flex; gap: 4px; overflow-x: auto; }
  .tile { flex: none; width: 104px; padding: 8px 4px; border: 0; border-radius: 14px; background: none; color: inherit; font: inherit; cursor: pointer;
    display: flex; flex-direction: column; align-items: center; text-align: center; }
  .tile:hover { background: var(--surface-2); }
  .ico { width: 44px; height: 44px; border-radius: 14px; display: grid; place-items: center; background: var(--primary-c); color: var(--primary); }
  .setting .ico { background: var(--surface-3); color: var(--text); }
  .name { font-size: .8rem; line-height: 1.25; margin-top: 6px; } .kind { font-size: .7rem; color: var(--muted); }
  .lead { width: 20px; flex: none; color: var(--muted); display: grid; place-items: center; }
  .text { display: flex; flex-direction: column; min-width: 0; text-align: left; }
  .num { white-space: nowrap; }
</style>
