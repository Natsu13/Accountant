<script lang="ts">
  // Pár hotových barev a poslední kolečko pro namíchání vlastní (ui/ColorPicker.kt).
  import { QUICK_COLORS, css } from '../lib/ui'
  import { fromHsv, parseHex, toHsv, type Hsv } from '../lib/color'
  import Icon from './Icon.svelte'
  import Popup from './Popup.svelte'
  let { value, onchange, colors = QUICK_COLORS }: { value: number; onchange: (c: number) => void; colors?: number[] } = $props()
  const same = (a: number, b: number) => ((a ^ b) & 0xffffff) === 0
  let custom = $derived(!colors.some((c) => same(c, value)))
  let anchor: HTMLButtonElement | undefined = $state()
  let open = $state(false), hsv = $state<Hsv>({ h: 0, s: 0, v: 0 }), hex = $state('')
  const dark = (c: number) => (((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114) / 1000 > 150

  function toggle() { open = !open; if (open) { hsv = toHsv(value); hex = css(value).toUpperCase() } }
  function emit(rgb: number) { onchange((0xff000000 | rgb) | 0) }
  function mix(p: Partial<Hsv>) { hsv = { ...hsv, ...p }; const c = fromHsv(hsv); hex = css(c).toUpperCase(); emit(c) }
  function pick(c: number) { onchange(c | 0); hsv = toHsv(c); hex = css(c).toUpperCase() }
  function typed(t: string) { hex = t; const c = parseHex(t); if (c != null) { hsv = toHsv(c); emit(c) } }

  const unit = (x: number) => Math.min(1, Math.max(0, x))
  function track(move: (x: number, y: number) => void) {
    const at = (e: PointerEvent) => { const r = (e.currentTarget as HTMLElement).getBoundingClientRect(); move(unit((e.clientX - r.left) / r.width), unit((e.clientY - r.top) / r.height)) }
    return {
      onpointerdown: (e: PointerEvent) => { (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId); at(e) },
      onpointermove: (e: PointerEvent) => { if ((e.currentTarget as HTMLElement).hasPointerCapture(e.pointerId)) at(e) },
    }
  }
  const area = track((x, y) => mix({ s: x, v: 1 - y })), hue = track((x) => mix({ h: Math.min(359.9, x * 360) }))
  function keys(e: KeyboardEvent, square: boolean) {
    const dx = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0, dy = e.key === 'ArrowUp' ? 1 : e.key === 'ArrowDown' ? -1 : 0
    if (!dx && !dy) return
    e.preventDefault()
    if (square) mix({ s: unit(hsv.s + dx * 0.02), v: unit(hsv.v + dy * 0.02) }); else mix({ h: Math.min(359.9, Math.max(0, hsv.h + (dx + dy) * 3)) })
  }
</script>

<div class="swatches">
  {#each colors as c}
    <button type="button" class:on={same(c, value)} style:background={css(c)} aria-label="Barva {css(c)}" onclick={() => pick(c)}></button>
  {/each}
  <button type="button" class="rainbow" bind:this={anchor} class:on={custom} aria-label="Vlastní barva" title="Vlastní barva" aria-expanded={open} onclick={toggle}>
    <span style:background={custom ? css(value) : 'var(--surface)'} style:color={custom ? (dark(value) ? '#000' : '#fff') : 'var(--text)'}><Icon name="palette" size={13} /></span></button>
</div>
{#if open && anchor}
  <Popup {anchor} onclose={() => (open = false)} width={320} label="Vlastní barva">
    <div class="area" role="slider" tabindex="0" aria-label="Sytost a jas" aria-valuenow={Math.round(hsv.s * 100)} aria-valuetext="sytost {Math.round(hsv.s * 100)} %, jas {Math.round(hsv.v * 100)} %"
      style:--hue={css(fromHsv({ h: hsv.h, s: 1, v: 1 }))} {...area} onkeydown={(e) => keys(e, true)}>
      <i style:left="{hsv.s * 100}%" style:top="{(1 - hsv.v) * 100}%" style:background={css(fromHsv(hsv))}></i></div>
    <div class="hue" role="slider" tabindex="0" aria-label="Odstín" aria-valuemin="0" aria-valuemax="360" aria-valuenow={Math.round(hsv.h)} {...hue} onkeydown={(e) => keys(e, false)}>
      <i style:left="{(hsv.h / 360) * 100}%" style:top="50%" style:background={css(fromHsv({ h: hsv.h, s: 1, v: 1 }))}></i></div>
    <div class="row"><span class="sample" style:background={css(value)}></span>
      <input class="input grow" class:bad={parseHex(hex) == null} aria-label="Kód barvy" maxlength="7" value={hex} oninput={(e) => typed(e.currentTarget.value)} />
      <button type="button" class="btn" onclick={() => (open = false)}><Icon name="check" />Hotovo</button></div>
  </Popup>
{/if}

<style>
  .rainbow { background: conic-gradient(red, #ff0, lime, cyan, blue, magenta, red); display: grid; place-items: center; }
  .rainbow span { width: 18px; height: 18px; border-radius: 50%; display: grid; place-items: center; }
  .area { position: relative; height: 160px; border-radius: 10px; cursor: crosshair; touch-action: none; background: linear-gradient(to top, #000, transparent), linear-gradient(to right, #fff, var(--hue)); }
  .hue { position: relative; height: 14px; border-radius: 7px; cursor: pointer; touch-action: none; background: linear-gradient(to right, red, #ff0, lime, cyan, blue, magenta, red); }
  i { position: absolute; width: 20px; height: 20px; margin: -10px 0 0 -10px; border-radius: 50%; border: 3px solid #fff; box-shadow: 0 0 0 1px #0008; box-sizing: border-box; pointer-events: none; }
  .sample { width: 38px; height: 38px; border-radius: 10px; flex: none; }
  .row { flex-wrap: wrap; }
  .row .input { min-width: 96px; width: 0; }
</style>
