<script lang="ts">
  // Neobvyklé platby (UnusualScreen): zdražení, stejná platba dvakrát, útrata v kategorii nad průměrem.
  import Icon from '../components/Icon.svelte'
  import { app, go } from '../lib/state.svelte'
  import { formatDate } from '../lib/dates'
  import { formatMoney } from '../lib/money'
  import { allAlerts, dismiss, dismissedKeys } from '../lib/unusual'

  let fin = $derived(app.fin!)
  let all = $derived(allAlerts())
  let hiddenKeys = $derived(dismissedKeys())
  let hidden = $derived(all.filter((a) => hiddenKeys.has(a.key)))
  let showHidden = $state(false)
  let list = $derived(showHidden ? all : all.filter((a) => !hiddenKeys.has(a.key)))
  let txByUid = $derived(new Map(fin.txs.map((t) => [t.uid, t])))
  const ICONS = { PRICE: 'chart', DUPLICATE: 'copy', CATEGORY: 'pie' } as const
</script>

<section class="col un">
  <h1>Neobvyklé platby</h1>
  {#if !list.length}<p class="muted">Nic neobvyklého. Hlídá se zdražení pravidelných plateb, stejná platba dvakrát a útrata v kategorii výrazně nad průměrem.</p>{/if}
  {#each list as a (a.key)}
    {@const off = hiddenKeys.has(a.key)}
    <div class="card col box" class:off>
      <div class="row top"><span class="warn"><Icon name={ICONS[a.kind]} size={22} /></span><div class="grow"><b>{a.title}</b><div>{a.text}</div></div></div>
      {#if a.kind === 'CATEGORY'}<span class="muted small">Největší výdaje</span>{/if}
      {#each a.txs as uid (uid)}
        {@const t = txByUid.get(uid)}
        {#if t}
          <button class="list-row" title="Otevřít pohyb" onclick={() => go('/pohyby/' + uid)}>
            <span class="grow ell">{t.title}</span><span class="muted small">{formatDate(t.timestamp)}</span>
            <span class="num">{formatMoney(t.amount, fin.accountById.get(t.accountId ?? '')?.currency ?? 'CZK', app.settings!.decimalComma)}</span>
          </button>
        {/if}
      {/each}
      <div class="row acts">
        {#if a.planUid}<button class="btn" onclick={() => go('/plany/' + a.planUid)}><Icon name="event" />Otevřít plán</button>{/if}
        {#if off}<button class="btn" onclick={() => dismiss(a.key, false)}><Icon name="undo" />Vrátit</button>
        {:else}<button class="btn primary" onclick={() => dismiss(a.key, true)}><Icon name="check" />V pořádku</button>{/if}
      </div>
    </div>
  {/each}
  {#if hidden.length}
    <div><button class="btn" onclick={() => (showHidden = !showHidden)}><Icon name={showHidden ? 'hide' : 'show'} />{showHidden ? 'Schovat vyřízené' : `Zobrazit vyřízené (${hidden.length})`}</button></div>
  {/if}
</section>

<style>
  .un { max-width: 720px; }
  .box { padding: 14px; gap: 6px; }
  .off { opacity: .6; }
  .top { gap: 12px; align-items: flex-start; }
  .warn { color: #fb8c00; }
  .acts { gap: 8px; margin-top: 4px; justify-content: flex-end; }
</style>
