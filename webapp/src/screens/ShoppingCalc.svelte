<script lang="ts">
  // Nákupní kalkulačka: částka a zůstatek nahoře, zadání položky, účtenka. Na mobilu pod sebou, součet zůstává vidět.
  import { tick } from 'svelte'
  import Icon, { type IconName } from '../components/Icon.svelte'
  import Pick from '../components/Pick.svelte'
  import Popup from '../components/Popup.svelte'
  import Dialog from '../components/Dialog.svelte'
  import ShopDiscount from '../components/ShopDiscount.svelte'
  import ShopLimit from '../components/ShopLimit.svelte'
  import ShopPeople from '../components/ShopPeople.svelte'
  import ShopQuantity from '../components/ShopQuantity.svelte'
  import ShopVouchers from '../components/ShopVouchers.svelte'
  import { app, go } from '../lib/state.svelte'
  import { ALL_CURRENCIES, COMMON, symbol, toInput } from '../lib/money'
  import { SW } from '../lib/shared'
  import { codeSvg } from '../lib/barcode'
  import { shop } from '../lib/shop.svelte'

  let s = $derived(shop.state!), v = $derived(shop.view!), d = $derived(s.cart.draft)
  let home = $derived(app.settings!.defaultCurrency), comma = $derived(app.settings!.decimalComma)
  const curOpts = [...new Set([...COMMON, ...ALL_CURRENCIES])].map((c) => ({ value: c, label: c }))
  let accounts = $derived(app.fin!.accounts.filter((a) => !a.archived).map((a) => ({ value: a.uid, label: a.name, color: a.color })))

  let open = $state<'vat' | 'prices' | 'people' | 'quantity' | 'discount' | 'cartDiscount' | 'vouchers' | 'limit' | 'code' | 'list' | 'clear' | 'unsaved' | null>(null)
  let menu = $state(false), menuBtn = $state<HTMLButtonElement>(), amount = $state<HTMLInputElement>()
  let big = $state<{ name: string; code: string } | null>(null)
  const close = () => (open = null)

  async function commit() {
    if (!v.valid) return
    shop.act('commit'); await tick(); amount?.focus()
  }
  /** Znaménka, která na číselné klávesnici telefonu chybí; vloží se na místo kurzoru. */
  async function type(k: string) {
    const el = amount!, a = el.selectionStart ?? d.expression.length, b = el.selectionEnd ?? a
    shop.draft({ expression: d.expression.slice(0, a) + k + d.expression.slice(b) })
    await tick(); el.focus(); el.setSelectionRange(a + k.length, a + k.length)
  }
  let step = $derived(d.unit === 'KS' ? 1 : d.step)
  const quantity = (n: number) => shop.draft({ quantity: Math.max(1, Math.min(d.unit === 'KS' ? 999 : 1_000_000, n)) })

  // sazby
  let query = $state(''), rate = $state(''), recalc = $state(false)
  let countries = $derived(open === 'vat' ? (JSON.parse(shop.calc.countries(query)) as [string, string, string][]) : [])
  function openVat() { query = ''; rate = ''; recalc = false; open = 'vat' }
  let ownRate = $derived(SW.parseRate(rate) ?? null)
  // DPH ze dvou cen
  let gross = $state(''), net = $state('')
  let g = $derived(shop.calc.price(gross, v.priceCurrency) ?? null), n = $derived(shop.calc.price(net, v.priceCurrency) ?? null)
  let found = $derived(g != null && n != null ? shop.rateOf(g, n) : null)
  function openPrices() {
    const now = v.priceMinor != null ? toInput(v.priceMinor, v.priceCurrency, comma) : ''
    gross = d.withVat ? now : ''; net = d.withVat ? '' : now; open = 'prices'
  }
  let code = $state('')
  const finish = () => (v.unsaved ? (open = 'unsaved') : go('/nakup/hotovo'))
</script>

<div class="shop">
  <section class="head">
    <div class="row tools">
      <div class="grow min"><Pick options={accounts} value={s.account} onchange={(a) => shop.act('account', a)} ariaLabel="Účet" /></div>
      {#if v.foreign}<button class="chip" class:on={s.cart.showDefault} title="Ukázat i ve výchozí měně" onclick={() => shop.patch((x) => (x.cart.showDefault = !x.cart.showDefault))}>≈ {symbol(home)}</button>{/if}
      <div class="cur"><Pick options={curOpts} value={s.cart.currency} onchange={(c) => shop.act('currency', c)} ariaLabel="Měna nákupu" /></div>
      <button class="icon-btn" title="Další možnosti" aria-label="Další možnosti" bind:this={menuBtn} onclick={() => (menu = !menu)}><Icon name="more" /></button>
    </div>
    <div class="row sums">
      <div class="grow"><span class="small">{v.payLabel}</span><b class="pay num">{v.pay}</b>{#if v.payAlt}<span class="small num">{v.payAlt}</span>{/if}</div>
      <div class="rt" class:err={v.over}><span class="small">{v.over ? 'Chybí' : 'Na účtu zbude'}</span><b class="num">{v.left}</b>{#if v.leftAlt}<span class="small num">{v.leftAlt}</span>{/if}</div>
    </div>
    <div class="meter" class:over={v.over} role="img" aria-label={v.percent}><i class="next" style:width={Math.min(100, v.part + v.next) + '%'}></i><i style:width={v.part + '%'}></i></div>
    <div class="row small"><span class="grow">Teď {v.balance}</span><span>{v.percent}</span></div>
    {#if v.limit}<button class="limit {v.limitState}" onclick={() => (open = 'limit')}><Icon name={v.limitState === 'OK' ? 'flag' : 'warning'} size={16} />{v.limit}</button>{/if}
    {#if v.missing}<span class="small err">Nezapočteno, chybí kurz: {v.missing}</span>{/if}
  </section>

  <section class="entry card col">
    <div class="row wrap">
      <div class="seg"><button class:on={d.withVat} onclick={() => shop.draft({ withVat: true })}>S DPH</button><button class:on={!d.withVat} onclick={() => shop.draft({ withVat: false })}>Bez DPH</button></div>
      <button class="chip tall" onclick={openVat}>{v.flag} {v.rateText}<Icon name="expand" size={16} /></button>
      <button class="chip tall" title="Spočítat DPH ze dvou cen" aria-label="Spočítat DPH ze dvou cen" onclick={openPrices}><Icon name="calculate" size={16} /><span class="wide">Dvě ceny</span></button>
    </div>
    <form class="col" onsubmit={(e) => { e.preventDefault(); commit() }}>
      <div class="joined" class:bad={v.bad}><input class="input big num" inputmode="decimal" autocomplete="off" placeholder="0" aria-label="Cena" bind:this={amount} value={d.expression} oninput={(e) => shop.draft({ expression: e.currentTarget.value })} />
        <Pick options={curOpts} value={d.currency} onchange={(c) => shop.draft({ currency: c })} wide={false} ariaLabel="Měna ceny" /></div>
      <span class="small" class:err={v.bad} class:muted={!v.bad}>{v.info}</span>
      <div class="keys">{#each ['+', '−', '×', '÷', '%', '('] as k}<button type="button" class="chip" onpointerdown={(e) => e.preventDefault()} onclick={() => type(k === '−' ? '-' : k === '×' ? '*' : k === '÷' ? '/' : k)}>{k}</button>{/each}</div>
      <div class="row"><input class="input grow" placeholder="Název" aria-label="Název" maxlength="200" value={d.name} oninput={(e) => shop.draft({ name: e.currentTarget.value })} />
        <div class="stepper"><button type="button" aria-label="Ubrat" disabled={d.quantity <= 1} onclick={() => quantity(d.quantity - step)}>−</button>
          <button type="button" class="num" title="Množství a jednotka" onclick={() => (open = 'quantity')}>{v.quantity}</button>
          <button type="button" aria-label="Přidat kus" onclick={() => quantity(d.quantity + step)}>+</button></div></div>
      <div class="chips">
        <button type="button" class="chip" class:on={!!d.discount} onclick={() => (open = 'discount')}><Icon name="flag" size={16} />{v.discount ? `Sleva ${v.discount}` : 'Sleva'}</button>
        <button type="button" class="chip" class:on={!!v.ratio} onclick={() => (open = 'people')}><Icon name="people" size={16} />{v.ratio ? `Rozděleno ${v.ratio}` : 'Rozdělit'}</button>
        <button type="button" class="chip" class:on={!!d.code} onclick={() => { code = d.code; open = 'code' }}><Icon name="functions" size={16} />{d.code || 'Kód'}</button>
        {#if v.list.some((e) => !e.done)}<button type="button" class="chip" onclick={() => (open = 'list')}><Icon name="check" size={16} />Ze seznamu</button>{/if}
        {#if v.known}<button type="button" class="chip" onclick={() => shop.act('known')}><Icon name="history" size={16} />{v.known}</button>{/if}
      </div>
      <div class="row">
        {#if d.id}<button type="button" class="btn danger" onclick={() => shop.act('remove', String(d.id))}><Icon name="delete" />Smazat</button>
          <button type="button" class="btn" onclick={() => shop.act('cancel')}><Icon name="close" />Zrušit</button>{/if}
        <button class="btn primary grow" disabled={!v.valid}><Icon name={d.id ? 'save' : 'add'} />{d.id ? 'Uložit' : 'Přidat'}{v.valid ? ` · ${v.draftText}` : ''}</button>
      </div>
    </form>
  </section>

  <section class="receipt">
    {#if !v.lines.length}<p class="muted empty">Účtenka je prázdná. Napiš cenu a přidej ji.</p>
    {:else}
      <div class="paper">
        {#each v.lines as l (l.id)}
          <div class="line" class:sel={d.id === l.id}>
            <button onclick={() => shop.act('edit', String(l.id))}>
              <span class="two"><b>{l.name}</b><b>{l.amount}</b></span>
              <span class="two sm"><span>{l.detail}</span><span>{l.alt ?? ''}</span></span>
              {#if l.discount}<span class="sm off">{l.discount}</span>{/if}
              {#if l.over}<span class="sm err">Podíly jsou vyšší než cena</span>{/if}
              {#if l.split}<span class="sm part">{l.split}</span>{/if}
            </button>
            {#if l.code}<button class="sm code" title="Zvětšit kód" onclick={() => (big = l)}>{l.code}</button>{/if}
          </div>
        {/each}
        <div class="total">{#each v.rows as [a, b, k]}<span class="two" class:sm={k !== 'b'} class:bold={k === 'b'} class:dash={k === 'line'}><span>{a}</span><span>{b}</span></span>{/each}</div>
      </div>
      <button class="btn primary" onclick={finish}><Icon name="check" />Dokončit a zapsat</button>
    {/if}
  </section>
</div>

{#snippet entry(label: string, icon: IconName, f: () => void)}<button class="mi" onclick={() => { menu = false; f() }}><Icon name={icon} size={20} />{label}</button>{/snippet}
{#if menu && menuBtn}
  <Popup anchor={menuBtn} onclose={() => (menu = false)} label="Další možnosti" width={260}>
    <div class="menu">
      {@render entry('Sleva na celý nákup', 'flag', () => (open = 'cartDiscount'))}
      {@render entry('Zaplatit poukazem', 'payments', () => (open = 'vouchers'))}
      {@render entry('Limit na nákup', 'warning', () => (open = 'limit'))}
      {@render entry('Sazby DPH', 'functions', () => go('/dph'))}
      {#if v.lines.length}{@render entry('Vymazat nákup', 'deleteSweep', () => (open = 'clear'))}{/if}
    </div>
  </Popup>
{/if}

{#if open === 'vat'}
  <Dialog title="Sazba DPH" onclose={close}>
    <div class="chips">{#each v.rates as [r, l]}<button class="chip tall" class:on={d.rate === r} onclick={() => { shop.draft({ rate: r }); close() }}>{l}</button>{/each}</div>
    <form class="row" onsubmit={(e) => { e.preventDefault(); if (ownRate != null) { shop.draft({ rate: ownRate }); close() } }}><input class="input grow num" class:bad={!!rate.trim() && ownRate == null} inputmode="decimal" placeholder="Jiná sazba v %" aria-label="Jiná sazba" bind:value={rate} />
      <button class="btn" disabled={ownRate == null}><Icon name="check" />Použít</button></form>
    <b>Země</b>
    <input class="input" type="search" placeholder="Hledat zemi nebo měnu" aria-label="Hledat zemi" bind:value={query} />
    {#if v.lines.length}<label class="switch"><input type="checkbox" bind:checked={recalc} /> Změnit i položky v účtence</label>{/if}
    <div class="countries">{#each countries as [c, name, rates] (c)}<button class="list-row" class:sel={c === s.cart.country} onclick={() => { shop.act(recalc ? 'countryAll' : 'country', c); close() }}><span class="grow">{name}</span><span class="small muted">{rates}</span></button>{/each}</div>
  </Dialog>
{:else if open === 'prices'}
  <Dialog title="DPH ze dvou cen" onclose={close}>
    <p class="muted small">Opiš obě ceny ze štítku, sazba se dopočítá sama.</p>
    <label class="field"><span>Cena s DPH ({v.priceCurrency})</span><input class="input num" inputmode="decimal" bind:value={gross} /></label>
    <label class="field"><span>Cena bez DPH ({v.priceCurrency})</span><input class="input num" inputmode="decimal" bind:value={net} /></label>
    {#if found != null}<b class="found">DPH {SW.rateText(found, comma)}</b>{:else if g != null && n != null}<span class="err small">Cena s DPH musí být vyšší než cena bez DPH.</span>{/if}
    <button class="btn primary" disabled={found == null} onclick={() => { shop.draft({ rate: found!, expression: d.withVat ? gross : net }); close() }}><Icon name="check" />Použít</button>
  </Dialog>
{:else if open === 'code'}
  <Dialog title="Čárový kód" onclose={close}>
    <form class="col" onsubmit={(e) => { e.preventDefault(); shop.act('code', code); close() }}>
      <label class="field"><span>Číslo pod kódem</span><!-- svelte-ignore a11y_autofocus --><input class="input" inputmode="numeric" data-focus bind:value={code} /><span class="hint">U zboží, které už v nákupu bylo, se doplní název a poslední cena.</span></label>
      <button class="btn primary"><Icon name="check" />Použít</button></form>
  </Dialog>
{:else if open === 'list'}
  <Dialog title="Ze seznamu" onclose={close}>
    <div>{#each v.list.filter((e) => !e.done) as e (e.id)}<button class="list-row" onclick={async () => { shop.act('start', String(e.id)); close(); await tick(); amount?.focus() }}><span class="grow">{e.name}</span><span class="small muted">{e.quantity}</span></button>{/each}</div>
    {#if v.estimate}<b>{v.estimate}</b>{/if}
  </Dialog>
{:else if open === 'quantity'}<ShopQuantity onclose={close} />
{:else if open === 'people'}<ShopPeople onclose={close} />
{:else if open === 'discount'}<ShopDiscount onclose={close} />
{:else if open === 'cartDiscount'}<ShopDiscount cart onclose={close} />
{:else if open === 'vouchers'}<ShopVouchers onclose={close} />
{:else if open === 'limit'}<ShopLimit onclose={close} />
{:else if open === 'clear'}
  <Dialog title="Vymazat nákup?" onclose={close}>
    <p>Smažou se všechny položky ({v.lines.length}). Na účet se nic nezapíše.</p>
    <div class="row"><button class="btn danger grow" onclick={() => { shop.act('clear'); close() }}><Icon name="delete" />Vymazat</button><button class="btn grow" onclick={close}><Icon name="close" />Zpět</button></div>
  </Dialog>
{:else if open === 'unsaved'}
  <Dialog title={d.id ? 'Uložit rozepsanou změnu?' : 'Přidat i rozepsanou položku?'} onclose={close}>
    <p>{d.name.trim() || 'Položka'} za {v.draftText} ještě není v účtence.</p>
    <div class="row"><button class="btn primary grow" onclick={() => { shop.act('commit'); close(); go('/nakup/hotovo') }}><Icon name="check" />{d.id ? 'Uložit' : 'Přidat'}</button>
      <button class="btn grow" onclick={() => { close(); go('/nakup/hotovo') }}>Vynechat</button></div>
  </Dialog>
{/if}
{#if big}
  {@const svg = codeSvg(app.fin!.model, app.fin!.model.barcodeGuess(big.code), big.code)}
  <Dialog title={big.name} onclose={() => (big = null)}>
    <div class="white">{#if svg}<svg viewBox={`0 0 ${svg.w} ${svg.h}`} preserveAspectRatio={svg.linear ? 'none' : 'xMidYMid'} class:linear={svg.linear} aria-label="Čárový kód"><path d={svg.path} fill="#000" /></svg>{/if}<span>{big.code}</span></div>
  </Dialog>
{/if}

<style>
  .shop { display: grid; grid-template-columns: minmax(0, 1fr) minmax(320px, 420px); grid-template-rows: auto 1fr; gap: 14px; align-items: start; }
  .head { grid-column: 1; background: var(--primary-c); color: var(--on-primary-c); border-radius: 22px; padding: 14px 16px; display: flex; flex-direction: column; gap: 8px; }
  .entry { grid-column: 1; } .receipt { grid-column: 2; grid-row: 1 / 3; display: flex; flex-direction: column; gap: 12px; }
  .min { min-width: 0; } .cur { width: 96px; flex: none; }
  .sums { align-items: flex-end; } .sums > div { display: flex; flex-direction: column; min-width: 0; } .rt { text-align: right; }
  .pay { font-size: 1.7rem; line-height: 1.15; overflow-wrap: anywhere; }
  .meter { position: relative; height: 10px; border-radius: 5px; overflow: hidden; background: color-mix(in srgb, currentColor 16%, transparent); }
  .meter i { position: absolute; inset: 0 auto 0 0; background: var(--primary); transition: width .2s; } .meter .next { opacity: .4; } .meter.over i { background: var(--error); }
  .limit { border: 0; background: transparent; font: inherit; font-size: .9rem; color: inherit; display: flex; gap: 6px; align-items: center; padding: 0; text-align: left; cursor: pointer; }
  .limit.NEAR { font-weight: 600; } .limit.OVER { color: var(--error); font-weight: 600; }
  .head .chip { border-color: currentColor; } .head .chip.on { background: var(--primary); color: var(--on-primary); }
  .tall { min-height: 38px; } .entry .seg button { white-space: nowrap; }
  .big { font-size: 1.5rem; font-weight: 600; }
  .keys { display: none; gap: 6px; }
  .keys .chip { flex: 1; justify-content: center; font-size: 1.1rem; min-height: 40px; }
  @media (pointer: coarse) { .keys { display: flex; } }
  .stepper { display: flex; border: 1px solid var(--outline); border-radius: 20px; overflow: hidden; flex: none; }
  .stepper button { border: 0; background: transparent; color: inherit; font: inherit; min-width: 40px; min-height: 40px; cursor: pointer; font-weight: 600; } .stepper button:disabled { opacity: .4; }
  .empty { text-align: center; padding: 28px 12px; }
  .paper { background: var(--surface); color: var(--text); font-family: ui-monospace, Consolas, monospace; font-size: .92rem; padding: 14px 0; --z: 7px;
    clip-path: none; border-radius: 4px; box-shadow: 0 1px 6px #0003; }
  .line { padding: 0; } .line.sel { background: var(--primary-c); color: var(--on-primary-c); }
  .line button { width: 100%; border: 0; background: transparent; color: inherit; font: inherit; text-align: left; padding: 6px 14px; display: flex; flex-direction: column; gap: 2px; cursor: pointer; }
  .two { display: flex; justify-content: space-between; gap: 10px; } .two > :first-child { min-width: 0; overflow-wrap: anywhere; } .two > :last-child { white-space: nowrap; }
  .sm { font-size: .8rem; opacity: .85; } .off, .part { color: var(--primary); opacity: 1; } .line.sel .off, .line.sel .part { color: inherit; }
  .line .code { padding-top: 0; text-decoration: underline; width: auto; }
  .total { border-top: 1px dashed var(--outline); margin: 8px 14px 0; padding-top: 8px; display: flex; flex-direction: column; gap: 3px; }
  .bold { font-weight: 700; } .dash { border-top: 1px dashed var(--outline); padding-top: 6px; margin-top: 4px; }
  .menu { display: flex; flex-direction: column; margin: -6px; }
  .mi { display: flex; align-items: center; gap: 12px; border: 0; background: transparent; color: inherit; font: inherit; padding: 11px 10px; border-radius: 10px; cursor: pointer; text-align: left; } .mi:hover { background: var(--surface-2); }
  .countries { max-height: 40dvh; overflow-y: auto; } .countries .list-row, .menu .mi { width: 100%; }
  .found { color: var(--primary); font-size: 1.3rem; }
  .white { background: #fff; color: #000; border-radius: 14px; padding: 14px; display: flex; flex-direction: column; align-items: center; gap: 6px; } .white svg { width: 100%; max-height: 260px; } .white svg.linear { height: 90px; }
  @media (max-width: 900px) {
    .shop { display: flex; flex-direction: column; align-items: stretch; }
    .head { position: sticky; top: -16px; z-index: 4; border-radius: 18px; padding: 10px 12px; gap: 6px; }
    .pay { font-size: 1.4rem; }
    /* psané pole nesmí zajet pod součet, který zůstává nahoře */
    .entry input { scroll-margin-top: 180px; }
    .wide { display: none; }
  }
</style>
