<script lang="ts">
  // Editor menu: pořadí položek a co je pod „Více“. Jeden seznam s předělem, přetahuje se za úchyt (myš i prst).
  import { flip } from 'svelte/animate'
  import { defaultLayout, loadLayout, saveLayout, type NavLayout, type Page } from '../lib/nav.svelte'
  import Icon from './Icon.svelte'

  let { onclose }: { onclose: () => void } = $props()

  const DIVIDER: Page = { path: '|', label: '', icon: '' }
  const flat = (l: NavLayout) => [...l.shown, DIVIDER, ...l.hidden]
  let rows = $state.raw(flat(loadLayout()))
  let split = $derived(rows.indexOf(DIVIDER))
  let drag = $state<string | null>(null)
  let list: HTMLElement, box: HTMLElement
  $effect(() => box.focus())

  function move(from: number, to: number) {
    // první položka v menu musí zůstat
    if (to < 0 || to >= rows.length || from === to) return
    const l = [...rows]; l.splice(to, 0, ...l.splice(from, 1))
    if (l[0] !== DIVIDER) rows = l
  }
  const toggle = (i: number) => move(i, split)

  function start(e: PointerEvent, p: Page) {
    if (e.button) return
    e.preventDefault(); (e.currentTarget as HTMLElement).focus(); drag = p.path
  }
  function dragging(e: PointerEvent) {
    if (!drag) return
    const r = list.getBoundingClientRect()
    if (e.clientY < r.top + 32) list.scrollTop -= 10
    else if (e.clientY > r.bottom - 32) list.scrollTop += 10
    const from = rows.findIndex((x) => x.path === drag)
    // offsetTop neovlivní probíhající animace přesunu
    const y = e.clientY - r.top + list.scrollTop
    const els = [...list.children] as HTMLElement[]
    let to = els.findIndex((el) => y < el.offsetTop + el.offsetHeight)
    if (to < 0) to = els.length - 1
    // přes vyšší řádek (předěl) až za jeho polovinou, jinak by řádky přeskakovaly tam a zpět
    const mid = els[to].offsetTop + els[to].offsetHeight / 2
    if ((to > from && y < mid) || (to < from && y > mid)) return
    move(from, to)
  }
  function key(e: KeyboardEvent, i: number) {
    const d = e.key === 'ArrowUp' ? -1 : e.key === 'ArrowDown' ? 1 : 0
    if (!d) return
    e.preventDefault()
    const el = e.currentTarget as HTMLElement
    move(i, i + d)
    requestAnimationFrame(() => { el.focus(); el.scrollIntoView({ block: 'nearest' }) })
  }
  function save() {
    saveLayout({ shown: rows.slice(0, split), hidden: rows.slice(split + 1) })
    onclose()
  }
</script>

<svelte:window onpointermove={dragging} onpointerup={() => (drag = null)} onpointercancel={() => (drag = null)} onkeydown={(e) => e.key === 'Escape' && onclose()} />

<!-- svelte-ignore a11y_no_static_element_interactions -->
<div class="modal-back" onpointerdown={(e) => e.target === e.currentTarget && onclose()}>
  <div class="modal ed" role="dialog" aria-modal="true" aria-labelledby="nav-ed" tabindex="-1" bind:this={box}>
    <div class="row"><b id="nav-ed" class="grow title">Upravit menu</b><button class="icon-btn" aria-label="Zavřít" onclick={onclose}><Icon name="close" size={20} /></button></div>
    <p class="muted small">Přetáhni položky za úchyt. Co se do menu nevejde, přesune se do Více samo.</p>
    <div class="list" class:busy={!!drag} bind:this={list}>
      {#each rows as p, i (p.path)}
        <div class="it" class:div={p === DIVIDER} class:drag={drag === p.path} class:off={i > split} animate:flip={{ duration: 140 }}>
          {#if p === DIVIDER}<span>Ve Více</span>
          {:else}
            <button class="handle" aria-label={`Přesunout: ${p.label} (šipky nahoru a dolů)`} onpointerdown={(e) => start(e, p)} onkeydown={(e) => key(e, i)}><Icon name="drag" size={20} /></button>
            <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path d={p.icon} fill="currentColor" /></svg>
            <span class="grow ell">{p.label}</span>
            <button class="icon-btn" disabled={i < split && split === 1} title={i < split ? 'Přesunout do Více' : 'Dát do menu'} aria-label={`${i < split ? 'Přesunout do Více' : 'Dát do menu'}: ${p.label}`} onclick={() => toggle(i)}>
              <Icon name={i < split ? 'remove' : 'add'} size={20} /></button>
          {/if}
        </div>
      {/each}
    </div>
    <div class="row">
      <button class="btn text" onclick={() => (rows = flat(defaultLayout()))}><Icon name="restore" />Výchozí</button>
      <button class="btn right" onclick={onclose}>Zrušit</button>
      <button class="btn primary" onclick={save}><Icon name="check" />Uložit</button>
    </div>
  </div>
</div>

<style>
  .ed { width: min(420px, 100%); overflow: hidden; outline: none; }
  .title { font-size: 1.15rem; }
  p { margin: -8px 0 0; }
  .list { position: relative; flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; margin: 0 -8px; padding: 0 8px; }
  .list.busy { cursor: grabbing; user-select: none; }
  .it { display: flex; align-items: center; gap: 10px; height: 44px; padding-right: 4px; border-radius: 12px; background: var(--surface); }
  .it:not(.div):hover { background: var(--surface-2); }
  .it.off { color: var(--muted); }
  .it.drag, .it.drag:hover { background: var(--primary-c); color: var(--on-primary-c); box-shadow: 0 4px 14px #0004; position: relative; z-index: 1; }
  .busy .it:not(.drag):hover { background: var(--surface); }
  .it svg { flex: none; }
  .div { height: 36px; gap: 12px; padding: 0 4px; font-size: .8rem; font-weight: 600; color: var(--primary); }
  .div::after { content: ''; flex: 1; height: 1px; background: var(--outline); }
  .handle { border: 0; background: none; color: var(--muted); cursor: grab; touch-action: none; display: grid; place-items: center; width: 36px; height: 44px; flex: none; border-radius: 12px; }
  .busy .handle { cursor: inherit; }
  .handle:focus-visible { outline: 2px solid var(--primary); outline-offset: -4px; }
  .icon-btn:disabled { opacity: .3; cursor: default; }
</style>
