<script lang="ts">
  import Icon from '../../components/Icon.svelte'
  // Opakované pohyby bez plánu (Recurring.detect): vytvořit plán z historie, nebo skrýt (jen v tomhle prohlížeči, jako v aplikaci).
  import { app, go } from '../../lib/state.svelte'
  import { formatMoney } from '../../lib/money'
  import { fromEpochDay } from '../../lib/dates'
  import { css } from '../../lib/ui'
  import { put, fieldsOf, suggestAlias } from '../../lib/records'
  import { savePlanned } from '../../lib/plans'
  import type { JsRecurring } from '../../lib/shared'
  const KEY = 'recurring.dismissed'
  let dismissed = $state<string[]>(JSON.parse(localStorage.getItem(KEY) ?? '[]'))
  $effect(() => localStorage.setItem(KEY, JSON.stringify(dismissed)))
  let fin = $derived(app.fin!)
  let comma = $derived(app.settings!.decimalComma)
  let list = $derived([...fin.model.recurring(dismissed)])
  const short = (d: number) => { const x = fromEpochDay(d); return `${x.d}. ${x.m}.` }
  function create(c: JsRecurring) {
    const uid = savePlanned(null, {
      alias: suggestAlias(c.title), title: c.title, kind: c.kind, accountId: c.accountUid, categoryId: c.categoryUid ?? null, toAccountId: null,
      followsPlanId: null, followDays: 0, amount: c.amount, expression: '', useFormula: 0, startDate: c.nextDay, recurrence: c.recurrence,
      interval: c.interval, windowDays: 0, endType: 'NEVER', endDate: null, endCount: null, reminderDays: null, note: '', active: 1,
      workdayOnly: 0, createdAt: Date.now(), pausedFrom: null, pausedUntil: null, autoConfirmFrom: null, dueDateRate: 0, tags: '',
    }, [], c.nextDay)
    for (const t of c.txUids) put('transactions', t, { ...fieldsOf('transactions', t), plannedId: uid })
    go('/plany/' + uid)
  }
</script>

<p class="muted small narrow">Pohyby, které se v historii opakují pravidelně a ještě nemají plán. Z plánu je uvidíš v kalendáři a výhledu a připomenou se.</p>
{#if !list.length}
  <p class="muted">{dismissed.length ? 'Nic dalšího jsem nenašel.' : 'Nic jsem nenašel. Stačí aspoň 3 platby se stejným názvem v pravidelném rozestupu (týden, měsíc, čtvrtletí, rok).'}</p>
{/if}
{#each list as c (c.key)}
  {@const acc = fin.accountById.get(c.accountUid)}
  {@const cat = c.categoryUid ? fin.categoryById.get(c.categoryUid) : undefined}
  <div class="card col item">
    <div class="row"><b class="grow ell">{c.title}</b>
      <span class="num" class:inc={c.kind === 'INCOME'} class:err={c.kind === 'EXPENSE'}>{c.amountVaries ? '~' : ''}{formatMoney(c.amount, acc?.currency ?? 'CZK', comma)}</span></div>
    <span class="small">{c.periodLabel} · {c.count}× · naposledy {short(c.lastDay)} · další asi {short(c.nextDay)}</span>
    <span class="small muted row">{#if cat}<i class="dot" style:background={css(cat.color)}></i>{/if}{[acc?.name, cat?.name, c.amountVaries ? 'částka se mění' : null].filter(Boolean).join(' · ')}</span>
    <div class="row"><button class="btn primary" onclick={() => create(c)}><Icon name="add" />Vytvořit plán</button>
      <button class="btn" onclick={() => (dismissed = [...dismissed, c.key])}><Icon name="hide" />Není to pravidelné</button></div>
  </div>
{/each}
{#if dismissed.length}<button class="btn" onclick={() => (dismissed = [])}><Icon name="show" />Znovu ukázat skryté ({dismissed.length})</button>{/if}

<style>.narrow { max-width: 640px; } .item { padding: 12px; gap: 4px; max-width: 720px; }</style>
