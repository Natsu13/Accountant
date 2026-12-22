<script lang="ts">
  // Záruky věcí z účtenek (WarrantiesScreen): nejdřív ty, co končí nejdřív; klepnutí otevře pohyb s účtenkou.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { formatDate } from '../lib/dates'
  import { formatMoney } from '../lib/money'

  interface Warranty { name: string; tx: string; amount: number; until: number; left: string; state: 'soon' | 'active' | 'expired' }
  let fin = $derived(app.fin!)
  let all = $derived(JSON.parse(fin.model.warranties()) as Warranty[])
  let expired = $derived(all.filter((w) => w.state === 'expired').length)
  let showExpired = $state(false)
  let list = $derived(showExpired ? all : all.filter((w) => w.state !== 'expired'))
  let txByUid = $derived(new Map(fin.txs.map((t) => [t.uid, t])))
  /** Den bez hodiny (UTC) → „22. 12. 2028“. */
  const day = (n: number) => { const d = new Date(n * 86_400_000); return `${d.getUTCDate()}. ${d.getUTCMonth() + 1}. ${d.getUTCFullYear()}` }
</script>

<section class="col wa">
  <h1>Záruky</h1>
  {#if expired === all.length}<p class="muted">Žádná platná záruka. Nastavíš ji u výdaje: v položkách účtenky klikni na množství a vyber délku záruky. Měsíc před koncem přijde upozornění do telefonu.</p>{/if}
  {#each list as w, i (i)}
    {@const t = txByUid.get(w.tx)}
    <button class="card row box {w.state}" title="Otevřít pohyb" onclick={() => go('/pohyby/' + w.tx)}>
      <span class="ic"><Icon name="shield" size={22} /></span>
      <span class="grow">
        <b>{w.name || t?.title}</b>
        <span class="ic">Do {day(w.until)} · {w.left}</span>
        {#if t}<span class="muted small">{t.title} · {formatDate(t.timestamp)} · {formatMoney(w.amount, fin.currencyOf(t), app.settings!.decimalComma)}</span>{/if}
      </span>
      {#if t?.receiptImage}<span class="muted" title="Má účtenku"><Icon name="image" /></span>{/if}
    </button>
  {/each}
  {#if expired}
    <div><button class="btn" onclick={() => (showExpired = !showExpired)}><Icon name={showExpired ? 'hide' : 'show'} />{showExpired ? 'Schovat prošlé' : `Zobrazit prošlé (${expired})`}</button></div>
  {/if}
</section>

<style>
  .wa { max-width: 720px; }
  .box { padding: 14px; gap: 12px; text-align: left; font: inherit; color: inherit; cursor: pointer; width: 100%; }
  .box .grow { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
  .ic { color: var(--primary); }
  .soon .ic { color: var(--error); }
  .expired { opacity: .6; }
  .expired .ic { color: inherit; }
</style>
