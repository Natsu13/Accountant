<script lang="ts">
  // Kdo se dělí o položku: díly, procenta nebo přesná částka (PeopleSheet v aplikaci).
  import Dialog from './Dialog.svelte'
  import Icon from './Icon.svelte'
  import { app } from '../lib/state.svelte'
  import { SW } from '../lib/shared'
  import { css } from '../lib/ui'
  import { symbol, toInput } from '../lib/money'
  import { shop, type Fixed, type Person } from '../lib/shop.svelte'
  let { onclose }: { onclose: () => void } = $props()
  const comma = app.settings!.decimalComma
  let v = $derived(shop.view!), c = $derived(shop.state!.cart)
  let name = $state('')
  let others = $derived(app.fin!.persons.filter((p) => !Number(p.f.archived ?? 0) && !v.people.some((x) => x.uid === p.uid)))
  let last = $derived([...c.items].reverse().find((i) => i.id !== c.draft.id && (Object.keys(i.shares).length || Object.keys(i.fixed).length)))

  function set(shares: Record<string, number>, fixed: Record<string, Fixed>) {
    const s = Object.fromEntries(Object.entries(shares).filter(([, n]) => n > 0)), only = Object.keys(s)
    shop.draft({ shares: only.length === 1 && only[0] === '0' ? {} : s, fixed })
  }
  const shares = () => Object.fromEntries(v.people.filter((p) => p.share > 0).map((p) => [p.key, p.share]))
  function share(p: Person, n: number) { const f = { ...c.draft.fixed }; delete f[p.key]; set({ ...shares(), [p.key]: n }, f) }
  function fix(p: Person, f: Fixed) { const s = shares(); delete s[p.key]; set(s, { ...c.draft.fixed, [p.key]: f }) }

  // rozepsané hodnoty procent a částek
  let texts = $state<Record<string, string>>({})
  const mode = (p: Person) => { const f = c.draft.fixed[p.key]; return !f ? 'S' : f.percent != null ? 'P' : 'A' }
  const shown = (p: Person) => { const f = c.draft.fixed[p.key]; return texts[p.key] ?? (f.percent != null ? SW.rateText(f.percent, comma).replace(/\s*%$/, '') : toInput(f.amount ?? 0, f.currency, comma)) }
  function toMode(p: Person, m: string) {
    if (m === mode(p)) return
    delete texts[p.key]
    if (m === 'S') share(p, 1)
    else if (m === 'P') fix(p, { percent: 5000, amount: null, currency: '' })
    else fix(p, { percent: null, amount: 0, currency: c.currency })
  }
  const parse = (p: Person, t: string) => (mode(p) === 'P' ? SW.parseRate(t) ?? null : (shop.calc.price(t, c.draft.fixed[p.key].currency) ?? null))
  function type(p: Person, t: string) {
    texts[p.key] = t
    const n = parse(p, t)
    if (n == null || n < 0) return
    fix(p, mode(p) === 'P' ? { percent: n, amount: null, currency: '' } : { percent: null, amount: n, currency: c.draft.fixed[p.key].currency })
  }
  function add() { if (name.trim()) shop.act('person', name.trim()); name = '' }
</script>

<Dialog title="Kdo se dělí?" {onclose}>
  <p class="muted small">U každého zvol díly, procenta nebo přesnou částku. Zbytek se rozdělí podle dílů.</p>
  <div class="chips">
    <button class="chip" disabled={v.people.length < 2} onclick={() => { texts = {}; set(Object.fromEntries(v.people.map((p) => [p.key, 1])), {}) }}>Rovnoměrně</button>
    <button class="chip" onclick={() => { texts = {}; set({}, {}) }}>Jen já</button>
    {#if last}<button class="chip" onclick={() => { texts = {}; set(last!.shares, last!.fixed) }}>Jako minule</button>{/if}
  </div>
  {#each v.people as p (p.key)}
    <div class="person">
      <span class="dot" style:background={p.color != null ? css(p.color) : 'var(--outline)'}></span>
      <div class="grow col gap">
        <div class="row"><b class="grow">{p.name}</b><span class="num muted">{mode(p) === 'S' && !p.share ? 'neplatí nic' : p.part}</span></div>
        <div class="row wrap"><div class="chips grow">{#each [['S', 'díly'], ['P', '%'], ['A', symbol(c.currency)]] as [m, l]}<button class="chip" class:on={mode(p) === m} onclick={() => toMode(p, m)}>{l}</button>{/each}</div>
          {#if mode(p) === 'S'}<div class="row"><button class="btn sq" aria-label={`Ubrat díl: ${p.name}`} disabled={!p.share} onclick={() => share(p, p.share - 1)}>−</button><b class="num n">{p.share}</b><button class="btn sq" aria-label={`Přidat díl: ${p.name}`} disabled={p.share >= 20} onclick={() => share(p, p.share + 1)}>+</button></div>
          {:else}<input class="input num val" class:bad={parse(p, shown(p)) == null} inputmode="decimal" aria-label={`Podíl: ${p.name}`} value={shown(p)} oninput={(e) => type(p, e.currentTarget.value)} />{/if}</div>
      </div>
    </div>
  {/each}
  {#if v.bad && v.priceMinor}<span class="err small">Procenta a částky dohromady přesahují cenu položky.</span>{/if}
  <form class="row" onsubmit={(e) => { e.preventDefault(); add() }}><input class="input grow" placeholder="Přidat jménem" aria-label="Přidat jménem" maxlength="60" bind:value={name} /><button class="btn" disabled={!name.trim()}><Icon name="add" />Přidat</button></form>
  {#if others.length}<div class="chips">{#each others as p (p.uid)}<button class="chip" onclick={() => shop.act('personUid', p.uid)}><span class="dot" style:background={css(p.color)}></span>{p.name}</button>{/each}</div>{/if}
  <button class="btn primary" onclick={onclose}><Icon name="check" />Hotovo</button>
</Dialog>

<style>
  .person { display: flex; gap: 10px; align-items: flex-start; } .person > .dot { margin-top: 6px; } .gap { gap: 6px; min-width: 0; }
  .val { width: 110px; } .n { min-width: 24px; text-align: center; } .sq { min-width: 40px; justify-content: center; }
</style>
