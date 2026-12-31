<script lang="ts">
  // Přehled nákupu a zápis na účet (ShoppingSummary v aplikaci).
  import Icon from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import Dialog from '../components/Dialog.svelte'
  import ShopDiscount from '../components/ShopDiscount.svelte'
  import ShopVouchers from '../components/ShopVouchers.svelte'
  import { app, go } from '../lib/state.svelte'
  import { fieldsOf, put, suggestAlias } from '../lib/records'
  import { afterTxSaved } from '../lib/repay'
  import { qrDataUri } from '../lib/invoices'
  import { css, newUid, PALETTE } from '../lib/ui'
  import { shop } from '../lib/shop.svelte'

  let fin = $derived(app.fin!), v = $derived(shop.view!), s = $derived(shop.state!)
  let title = $state(''), categoryId = $state<string | null>(null), open = $state<'discount' | 'vouchers' | null>(null), qrKey = $state<number | null>(null)
  let name = $derived(title.trim() || 'Nákup')
  let categories = $derived([{ value: null as string | null, label: 'Bez kategorie', color: 0xff9e9e9e }, ...fin.categoryTree('EXPENSE').map((c) => ({ value: c.uid as string | null, label: c.name, color: c.color, indent: !!c.parentId }))])
  let people = $derived(v.people.filter((p) => p.key !== 0 && p.total > 0))
  // u lidí z aplikace se dluh nabídne rovnou, u pouhého jména až na přání (založí se osoba)
  let debts = $state<Record<number, boolean>>({})
  const owes = (p: { key: number; uid: string | null }) => debts[p.key] ?? p.uid != null
  // telefon mohl platbu z oznámení banky zapsat dřív, nákup se s ní spojí
  let bank = $derived(shop.bank()), link = $state(true)
  let qr = $derived(qrKey != null ? shop.qr(qrKey, name) : null)
  let error = $state<string | null>(null)

  function save() {
    const debtors: Record<string, string> = {}, fresh: { key: number; name: string; uid: string }[] = []
    for (const p of people) if (owes(p)) { const uid = p.uid ?? newUid(); debtors[p.key] = uid; if (!p.uid) fresh.push({ key: p.key, name: p.name, uid }) }
    const paid = link ? bank : null, r = shop.record(debtors, paid?.uid ?? null)
    if (!r) { error = 'Nákup nejde zapsat, chybí kurz.'; return }
    for (const p of fresh) put('persons', p.uid, { alias: suggestAlias(p.name), name: p.name, color: PALETTE[(fin.persons.length * 7) % PALETTE.length] | 0, note: '', archived: 0, createdAt: Date.now() })
    const old = paid ? fieldsOf('transactions', paid.uid) : null
    const foreign = { foreignAmount: r.foreignAmount, foreignCurrency: r.foreignCurrency, foreignEstimate: r.foreignEstimate }
    const uid = put('transactions', paid?.uid, old
      ? { ...old, title: name, categoryId: categoryId ?? old.categoryId ?? null, note: [old.note, r.note].filter(Boolean).join('\n'), ...foreign }
      : { alias: suggestAlias(name), kind: 'EXPENSE', accountId: s.account, toAccountId: null, amount: r.amount, toAmount: null, categoryId, timestamp: Date.now(), title: name, note: r.note, expression: r.expression,
          ...foreign, receiptImage: null, tags: fin.model.autoTags(Date.now(), ''), attachments: '', personId: null })
    for (const i of r.items) put('transaction_items', null, { ...i, transactionId: uid, expression: '', receiptBox: null, categoryId: null, personExpression: '', warrantyMonths: null })
    afterTxSaved(uid)
    for (const [vu, left] of r.vouchers) put('vouchers', vu, { ...fieldsOf('vouchers', vu), remaining: left })
    shop.act('saved')
    app.vault!.sync()
    go('/pohyby/' + uid)
  }
</script>

<div class="col page">
  <div class="row"><button class="icon-btn" aria-label="Zpět" onclick={() => go('/nakup')}><Icon name="back" /></button><h1 class="grow">Přehled nákupu</h1></div>
  <section class="head">
    <span class="small">{v.payLabel === 'Nákup stojí' ? 'Celkem' : 'K úhradě'}</span><b class="pay num">{v.pay}</b>
    {#if v.costText}<span>{v.costText}</span>{/if}
    {#if v.saved}<span>Slevy ušetřily {v.saved}</span>{/if}
    <span class="small">{v.over ? `Na účtu chybí ${v.left}` : bank && link ? 'Platba z banky už je z účtu odečtená' : `Na účtu zbude ${v.left}`}</span>
  </section>
  <div class="row"><button class="btn grow" onclick={() => (open = 'discount')}><Icon name="flag" />{v.cartDiscount ? `Sleva ${v.cartDiscount}` : 'Sleva'}</button>
    <button class="btn grow" onclick={() => (open = 'vouchers')}><Icon name="payments" />{v.vouchers.some((x) => x.use) ? 'Poukaz ✓' : 'Poukaz'}</button></div>
  <label class="field"><span>Obchod nebo název</span><input class="input" placeholder="Nákup" maxlength="200" bind:value={title} /></label>
  <Pick label="Kategorie" options={categories} value={categoryId} onchange={(c) => (categoryId = c)} />
  {#if bank}<label class="switch card"><span class="grow"><b>Propojit s platbou z banky</b><br /><span class="small muted">{bank.text}. Z účtu se odečte jen jednou.</span></span><input type="checkbox" bind:checked={link} /></label>{/if}
  {#if people.length}
    <h2>Rozdělení</h2>
    <span class="muted">Tvoje část: {v.people[0].totalText}</span>
    {#each people as p (p.key)}
      <div class="card col"><div class="row"><span class="dot" style:background={p.color != null ? css(p.color) : 'var(--outline)'}></span><b class="grow">{p.name}</b><b class="num">{p.totalText}</b></div>
        <div class="row"><label class="switch grow"><input type="checkbox" checked={owes(p)} onchange={(e) => (debts[p.key] = e.currentTarget.checked)} />{!p.uid && owes(p) ? 'Založit osobu a zapsat dluh' : 'Zapsat dluh'}</label>
          <button class="btn" onclick={() => (qrKey = p.key)}><Icon name="payments" />QR platba</button></div></div>
    {/each}
  {/if}
  {#if v.problem || error}<p class="err">{v.problem ?? error}</p>{/if}
  <button class="btn primary" disabled={!v.canSave} onclick={save}><Icon name="check" />Hotovo, zapsat na účet</button>
</div>

{#if open === 'discount'}<ShopDiscount cart onclose={() => (open = null)} />{:else if open === 'vouchers'}<ShopVouchers onclose={() => (open = null)} />{/if}
{#if qrKey != null}
  <Dialog title={qr?.amount ?? 'QR platba'} onclose={() => (qrKey = null)}>
    {#if !qr}<p>Žádný účet nemá vyplněné číslo účtu, nebo chybí kurz.</p>
    {:else}{@const img = qrDataUri(qr.text)}{#if img}<img class="qr" src={img} alt="QR platba" />{:else}<p class="err">Kód se nepodařilo vytvořit.</p>{/if}<span class="muted">Peníze přijdou na {qr.account}.</span>{/if}
  </Dialog>
{/if}

<style>
  .page { max-width: 640px; }
  .head { background: var(--primary-c); color: var(--on-primary-c); border-radius: 22px; padding: 16px; display: flex; flex-direction: column; gap: 3px; }
  .pay { font-size: 1.9rem; overflow-wrap: anywhere; }
  h2 { margin: 0; font-size: 1rem; }
  .qr { width: min(280px, 100%); align-self: center; background: #fff; border-radius: 12px; padding: 8px; }
</style>
