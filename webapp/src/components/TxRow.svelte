<script lang="ts">
  import type { Finance, Tx } from '../lib/finance'
  import { noticeSource, parseTags } from '../lib/finance'
  import Icon from './Icon.svelte'
  import { formatMoney } from '../lib/money'
  import { formatDate } from '../lib/dates'
  import { css } from '../lib/ui'
  let { t, fin, comma, perspective = null, selected = false, onclick, showDate = true }:
    { t: Tx; fin: Finance; comma: boolean; perspective?: string | null; selected?: boolean; onclick: () => void; showDate?: boolean } = $props()
  let account = $derived(t.accountId ? fin.accountById.get(t.accountId) : undefined)
  let toAccount = $derived(t.toAccountId ? fin.accountById.get(t.toAccountId) : undefined)
  let category = $derived(t.categoryId ? fin.categoryById.get(t.categoryId) : undefined)
  let incoming = $derived(t.kind === 'TRANSFER' && perspective != null && perspective === t.toAccountId)
  let amount = $derived(incoming ? t.toAmount ?? t.amount : t.amount)
  let currency = $derived(incoming ? toAccount?.currency ?? 'CZK' : account?.currency ?? 'CZK')
  let sign = $derived(
    t.kind === 'EXPENSE' ? ['−', 'err'] : t.kind === 'INCOME' ? ['+', 'inc'] : t.kind === 'ADJUSTMENT' ? [t.amount >= 0 ? '+' : '', 'muted']
      : incoming ? ['+', 'inc'] : perspective != null ? ['−', 'err'] : ['', ''])
  let where = $derived(t.kind === 'TRANSFER' ? `${account?.name ?? '?'} → ${toAccount?.name ?? '?'}` : account?.name ?? '?')
  let auto = $derived(noticeSource(t.source)?.auto ?? false)
  let tags = $derived(parseTags(t.tags))
</script>

<div class="list-row" class:sel={selected} role="button" tabindex="0" {onclick} onkeydown={(e) => e.key === 'Enter' && onclick()}>
  {#if t.kind === 'TRANSFER'}<span class="lead">⇄</span>
  {:else if t.kind === 'ADJUSTMENT'}<span class="lead">±</span>
  {:else}<span class="lead"><i class="dot" style:background={css(category?.color ?? 0xff9e9e9e)}></i></span>{/if}
  <div class="grow">
    <div class="ell">{t.title}{#if auto}<span class="auto" title="Zapsáno automaticky z oznámení banky"> <Icon name="bolt" size={15} /></span>{/if}{#if t.receiptImage || t.attachments.length}<span class="muted small"> 📎</span>{/if}</div>
    <div class="muted small ell">{[where, category?.name, showDate ? formatDate(t.timestamp) : null, auto ? 'automaticky' : null].filter(Boolean).join(' · ')}</div>
    {#if tags.length}<div class="row wrap" style="gap:4px;margin-top:2px">{#each tags as g}<span class="tag">#{g}</span>{/each}</div>{/if}
  </div>
  <span class="num {sign[1]}">{sign[0]}{formatMoney(amount, currency, comma)}</span>
</div>

<style>.lead { width: 20px; display: grid; place-items: center; color: var(--muted); flex: none; }
  .auto { color: var(--primary); }</style>
