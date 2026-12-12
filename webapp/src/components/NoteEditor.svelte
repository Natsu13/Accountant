<script lang="ts">
  // Editor poznámky s výpočty: čísla řádků | obarvený text (průhledné textarea nad ním) | výsledek řádku.
  // Vše je v jedné mřížce, takže výsledky sedí k řádkům i při zalomení. Napovídání u kurzoru: @účty, $součty,
  // proměnné z poznámky, funkce a měny; šedý dokončovací text na konci řádku (Tab ho přijme).
  import { tick } from 'svelte'
  import { K } from '../lib/shared'
  import type { StatementResult } from '../lib/calc'
  import Icon from './Icon.svelte'

  interface Ref { token: string; label: string; group: string }
  interface Item { insert: string; label: string; sub: string; kind: string }
  let { value, results, comma, refs, lineResult, onchange, placeholder = '' }: {
    value: string; results: StatementResult[][]; comma: boolean; refs: Ref[]
    lineResult: (i: number) => [string, boolean] | null; onchange: (v: string) => void; placeholder?: string
  } = $props()

  const KINDS = K.noteSyntaxKinds().map((k) => k.toLowerCase())
  const FUNCS = K.noteFunctions()
  const CURS = K.allCurrencies()

  let ta: HTMLTextAreaElement
  let rows: HTMLElement[] = $state([])
  let focused = $state(false), caretLine = $state(0), caretAtEnd = $state(false)
  let help = $state(false), copied = $state<number | null>(null)
  let sug = $state<{ items: Item[]; from: number; word: string; x: number; y: number; hi: number; nav: boolean } | null>(null)

  let lines = $derived(value.split('\n'))
  type Seg = { t: string; k: string | null; e: boolean }
  let segs = $derived.by((): Seg[][] => {
    const arr = K.noteSyntax(value, comma)
    const kinds: (string | null)[] = new Array(value.length).fill(null)
    for (let i = 0; i < arr.length; i += 3) for (let p = arr[i]; p < arr[i + 1]; p++) kinds[p] = KINDS[arr[i + 2]]
    let off = 0
    return lines.map((line, li) => {
      const err = new Array<boolean>(line.length).fill(false)
      const hash = line.indexOf('#'), codeLen = hash >= 0 ? hash : line.length
      for (const st of results[li] ?? []) {
        if (st.errorPos == null) continue
        const from = st.errorPos >= codeLen ? Math.max(0, line.slice(0, codeLen).trimEnd().length - 1) : st.errorPos
        const to = Math.max(st.errorEnd ?? from + 1, from + 1)
        for (let p = from; p < to && p < line.length; p++) err[p] = true
      }
      const out: Seg[] = []
      let cur: Seg | null = null
      for (let c = 0; c < line.length; c++) {
        const k = kinds[off + c], e = err[c]
        if (cur && cur.k === k && cur.e === e) cur.t += line[c]
        else out.push((cur = { t: line[c], k, e }))
      }
      off += line.length + 1
      return out
    })
  })
  let ghost = $derived.by(() => {
    if (!sug || !caretAtEnd) return ''
    const it = sug.items[sug.hi]
    return it.insert.toLowerCase().startsWith(sug.word.toLowerCase()) ? it.insert.slice(sug.word.length) : ''
  })

  function caret() {
    const pos = ta.selectionStart, before = value.slice(0, pos), start = before.lastIndexOf('\n') + 1
    return { pos, li: before.split('\n').length - 1, col: pos - start }
  }
  function track() {
    const c = caret()
    caretLine = c.li
    caretAtEnd = ta.selectionStart === ta.selectionEnd && c.col === lines[c.li].length
  }
  function caretRect(li: number, col: number): DOMRect {
    const row = rows[li]
    const w = document.createTreeWalker(row, NodeFilter.SHOW_TEXT)
    let n: Node | null, left = col
    while ((n = w.nextNode())) {
      const len = n.textContent!.length
      if (left <= len) {
        const r = document.createRange(); r.setStart(n, left); r.setEnd(n, left)
        const rs = r.getClientRects()
        return rs.length ? rs[rs.length - 1] : r.getBoundingClientRect()
      }
      left -= len
    }
    const r = row.getBoundingClientRect()
    return new DOMRect(r.left + 12, r.top, 0, 22)
  }

  async function suggest() {
    if (ta.selectionStart !== ta.selectionEnd) return (sug = null)
    const { pos, li, col } = caret(), line = lines[li], before = line.slice(0, col)
    if (before.includes('#') || /[\p{L}\p{N}_]/u.test(line[col] ?? '')) return (sug = null)
    const m = before.match(/[@$][\p{L}\p{N}_]*$|[\p{L}_][\p{L}\p{N}_]*$/u)
    if (!m) return (sug = null)
    const word = m[0], lw = word.toLowerCase()
    let items: Item[] = []
    if (word[0] === '@' || word[0] === '$') {
      items = refs.filter((o) => o.token[0] === word[0] && o.token.toLowerCase() !== lw &&
        (o.token.toLowerCase().startsWith(lw) || (lw.length > 1 && o.label.toLowerCase().includes(lw.slice(1)))))
        .map((o) => ({ insert: o.token, label: o.token, sub: o.label, kind: 'ref' }))
    } else {
      const own = line.match(/^\s*([\p{L}_][\p{L}\p{N}_]*)\s*=/u)?.[1]
      items = [
        ...K.noteVariables(value).filter((v) => v !== own && v.toLowerCase() !== lw && v.toLowerCase().startsWith(lw))
          .map((v) => ({ insert: v, label: v, sub: 'proměnná', kind: 'variable' })),
        ...FUNCS.filter((f) => f !== lw && f.startsWith(lw)).map((f) => ({ insert: f + '(', label: f + '( )', sub: 'funkce', kind: 'function' })),
        ...(word.length >= 2 ? CURS.filter((c) => c.toLowerCase() !== lw && c.toLowerCase().startsWith(lw))
          .map((c) => ({ insert: c, label: c, sub: `měna ${K.currencySymbol(c)}`, kind: 'currency' })) : []),
      ]
    }
    items = items.slice(0, 8)
    if (!items.length) return (sug = null)
    await tick()
    const r = caretRect(li, col - word.length)
    sug = { items, from: pos - word.length, word, x: r.left, y: r.bottom + 4, hi: 0, nav: false }
  }

  function replace(from: number, to: number, text: string) {
    const v = value.slice(0, from) + text + value.slice(to), np = from + text.length
    onchange(v)
    tick().then(() => { ta.focus(); ta.setSelectionRange(np, np); track(); suggest() })
  }
  function accept(it: Item) { const s = sug!; sug = null; replace(s.from, ta.selectionStart, it.insert) }
  /** Vložení z lišty (operátory, měny, @ / $ otevře napovídání). */
  function insert(t: string) {
    const a = ta.selectionStart, b = ta.selectionEnd
    const pad = /^[+\-*/=]$/.test(t) ? ` ${t} ` : /^[A-ZČ]/.test(t) ? ` ${t}` : t
    replace(a, b, pad)
  }

  function key(e: KeyboardEvent) {
    if (sug) {
      const n = sug.items.length
      if (e.key === 'ArrowDown') { sug.hi = (sug.hi + 1) % n; sug.nav = true; e.preventDefault(); return }
      if (e.key === 'ArrowUp') { sug.hi = (sug.hi - 1 + n) % n; sug.nav = true; e.preventDefault(); return }
      if (e.key === 'Tab' || (e.key === 'Enter' && sug.nav) || (e.key === 'ArrowRight' && ghost)) { accept(sug.items[sug.hi]); e.preventDefault(); return }
      if (e.key === 'Escape') { sug = null; e.preventDefault(); return }
    }
    if (e.key === 'Tab' && !e.shiftKey) { replace(ta.selectionStart, ta.selectionEnd, '  '); e.preventDefault() }
  }
  function copy(i: number) {
    const r = lineResult(i)
    if (!r || r[1]) return
    navigator.clipboard?.writeText(r[0]); copied = i
    setTimeout(() => { if (copied === i) copied = null }, 1200)
  }
</script>

<div class="ed">
  <div class="bar">
    {#each ['+', '-', '*', '/', '(', ')', '%', '=', '@', '$', '#', 'Kč', 'EUR', 'USD'] as k}
      <button type="button" class="key" class:mono={k.length === 1} onpointerdown={(e) => e.preventDefault()} onclick={() => insert(k)}
        title={k === '@' ? 'Účet (@id)' : k === '$' ? 'Součet skupiny ($skupina)' : k === '#' ? 'Komentář' : ''}>{k === '*' ? '×' : k === '/' ? '÷' : k === '-' ? '−' : k}</button>
    {/each}
    <span class="grow"></span>
    <button type="button" class="key" class:on={help} onclick={() => (help = !help)} title="Nápověda"><Icon name="help" size={18} /></button>
  </div>
  {#if help}
    <div class="help small">
      <div><code>nájem = 15 000</code> proměnná · <code>@bezny</code> zůstatek účtu · <code>$banka</code> součet skupiny</div>
      <div><code>100 EUR na Kč</code> převod · <code>20 %</code> procenta · <code>round(x)</code>, <code>min(a; b)</code>, <code>pracovni_dny()</code></div>
      <div><code># text</code> komentář · <b>Tab</b> / <b>→</b> přijme návrh · šipky vyberou jiný · klik na výsledek ho zkopíruje</div>
    </div>
  {/if}
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <div class="code" onscroll={() => (sug = null)} onclick={(e) => {
    // klik do prázdného místa pod textem = kurzor na konec
    if (e.target === e.currentTarget || (e.target as HTMLElement).classList.contains('grid')) { ta.focus(); ta.setSelectionRange(value.length, value.length); track() }
  }}>
    <div class="grid" style:--n={lines.length}>
      {#each lines as _, i}
        {@const r = lineResult(i)}
        {@const cur = focused && i === caretLine}
        <div class="num" class:cur style:grid-row={i + 1}>{i + 1}</div>
        <div class="hl" class:cur style:grid-row={i + 1} bind:this={rows[i]}>{#each segs[i] as s}<span class={s.k} class:err={s.e}>{s.t}</span>{/each}{#if cur && ghost}<span class="ghost">{ghost}</span>{/if}</div>
        <div class="res" class:cur style:grid-row={i + 1}>
          {#if r}
            <button type="button" class="val" class:bad={r[1]} title={r[1] ? r[0] : 'Zkopírovat'} onclick={() => copy(i)}>
              {#if r[1]}<span class="dot">!</span>{r[0]}{:else if copied === i}<Icon name="check" size={14} />zkopírováno{:else}{r[0]}{/if}
            </button>
          {/if}
        </div>
      {/each}
      <textarea bind:this={ta} {value} {placeholder} spellcheck="false" autocomplete="off" autocapitalize="off"
        oninput={(e) => { onchange(e.currentTarget.value); track(); suggest() }}
        onkeydown={key} onkeyup={(e) => { if (!e.key.startsWith('Arrow') || !sug) track() }} onclick={() => { track(); sug = null }}
        onfocus={() => { focused = true; track() }} onblur={() => { focused = false; sug = null }}></textarea>
    </div>
  </div>
</div>

{#if sug}
  <div class="sug" style:left="{sug.x}px" style:top="{sug.y}px" role="listbox">
    {#each sug.items as it, i}
      <button type="button" class="it" class:hi={i === sug.hi} role="option" aria-selected={i === sug.hi}
        onpointerdown={(e) => e.preventDefault()} onclick={() => accept(it)} onmouseenter={() => (sug!.hi = i)}>
        <span class="badge {it.kind}">{it.kind === 'ref' ? it.label[0] : it.kind === 'function' ? 'ƒ' : it.kind === 'currency' ? '¤' : 'x'}</span>
        <span class="lab">{it.label}</span><span class="sub ell">{it.sub}</span>
      </button>
    {/each}
    <div class="tip">Tab vloží · ↑↓ vybere · Esc zavře</div>
  </div>
{/if}

<style>
  .ed {
    --c-number: light-dark(#098658, #b5cea8); --c-variable: light-dark(#001080, #9cdcfe); --c-assign: light-dark(#0070c1, #4fc1ff);
    --c-function: light-dark(#795e26, #dcdcaa); --c-currency: light-dark(#a31515, #ce9178); --c-ref: light-dark(#af00db, #c586c0);
    --c-operator: light-dark(#5f6368, #d4d4d4); --c-comment: light-dark(#008000, #6a9955);
    display: flex; flex-direction: column; min-height: 0; flex: 1; border: 1px solid var(--outline); border-radius: 16px; overflow: hidden; background: var(--surface);
  }
  .bar { display: flex; flex-wrap: wrap; gap: 4px; padding: 6px 8px; border-bottom: 1px solid var(--outline); background: var(--surface-2); }
  .key { min-width: 32px; height: 30px; padding: 0 8px; border: 0; border-radius: 8px; background: transparent; color: var(--text); cursor: pointer; display: inline-flex; align-items: center; justify-content: center; font-size: 13px; }
  .key.mono { font-family: ui-monospace, Consolas, monospace; font-size: 15px; }
  .key:hover, .key.on { background: var(--surface-3); }
  .help { padding: 8px 12px; border-bottom: 1px solid var(--outline); display: flex; flex-direction: column; gap: 4px; color: var(--muted); background: var(--surface-2); }
  .help code { color: var(--text); background: var(--surface-3); padding: 0 4px; border-radius: 4px; }
  .code { cursor: text; flex: 1; min-height: 260px; overflow: auto; overscroll-behavior: contain; }
  .grid { position: relative; display: grid; grid-template-columns: auto minmax(0, 1fr) minmax(130px, max-content); padding: 10px 0 40px;
    font: 14px/22px ui-monospace, 'Cascadia Code', Consolas, monospace; min-height: 100%; align-content: start; }
  .num { grid-column: 1; padding: 0 10px 0 14px; text-align: right; color: var(--muted); opacity: .55; user-select: none; font-size: 12px; }
  .hl { grid-column: 2; padding: 0 14px 0 6px; white-space: pre-wrap; overflow-wrap: anywhere; min-height: 22px; color: var(--text); }
  .res { grid-column: 3; padding: 0 8px; border-left: 1px solid var(--outline); background: var(--surface-2); text-align: right; white-space: nowrap; min-height: 22px; }
  .cur.num { opacity: 1; color: var(--primary); font-weight: 600; }
  .cur.hl, .cur.num { background: color-mix(in srgb, var(--primary) 7%, transparent); }
  .cur.res { background: color-mix(in srgb, var(--primary) 10%, var(--surface-2)); }
  textarea { grid-column: 2; grid-row: 1 / span var(--n); z-index: 1; margin: 0; border: 0; outline: 0; resize: none; overflow: hidden;
    padding: 0 14px 0 6px; font: inherit; white-space: pre-wrap; overflow-wrap: anywhere; background: transparent; color: transparent; caret-color: var(--text); }
  textarea::placeholder { color: var(--muted); opacity: .7; }
  textarea::selection { background: color-mix(in srgb, var(--primary) 28%, transparent); color: transparent; }
  .val { border: 0; background: transparent; padding: 0 6px; border-radius: 6px; cursor: pointer; font: 600 13px/22px system-ui, sans-serif;
    font-variant-numeric: tabular-nums; color: var(--primary); display: inline-flex; align-items: center; gap: 4px; max-width: 280px; overflow: hidden; text-overflow: ellipsis; }
  .val:hover { background: var(--primary-c); color: var(--on-primary-c); }
  .val.bad { color: var(--error); font-weight: 400; font-size: 12px; cursor: help; }
  .val.bad:hover { background: transparent; color: var(--error); }
  .dot { display: inline-grid; place-items: center; width: 15px; height: 15px; border-radius: 50%; background: var(--error); color: #fff; font-size: 10px; font-weight: 700; flex: none; }
  .number { color: var(--c-number); } .variable { color: var(--c-variable); } .assign { color: var(--c-assign); font-weight: 600; }
  .function { color: var(--c-function); font-style: italic; } .currency { color: var(--c-currency); } .ref { color: var(--c-ref); font-weight: 600; }
  .operator { color: var(--c-operator); } .keyword { color: var(--c-operator); font-style: italic; } .comment { color: var(--c-comment); font-style: italic; }
  .error { color: var(--error); }
  .err { text-decoration: wavy underline var(--error); text-underline-offset: 3px; }
  .ghost { color: var(--muted); opacity: .6; display: inline-block; width: 0; white-space: pre; }
  .sug { position: fixed; z-index: 200; min-width: 240px; max-width: 380px; background: var(--surface); border: 1px solid var(--outline); border-radius: 12px;
    box-shadow: 0 12px 32px #0004; padding: 4px; animation: pop .1s ease-out; }
  @keyframes pop { from { opacity: 0; transform: translateY(-3px); } }
  .it { display: flex; align-items: center; gap: 8px; width: 100%; border: 0; background: transparent; padding: 6px 8px; border-radius: 8px; cursor: pointer; text-align: left; color: var(--text); }
  .it.hi { background: var(--primary-c); color: var(--on-primary-c); }
  .lab { font-family: ui-monospace, Consolas, monospace; font-size: 13px; font-weight: 600; white-space: nowrap; }
  .sub { flex: 1; min-width: 0; text-align: right; font-size: 12px; opacity: .7; }
  .badge { display: grid; place-items: center; width: 20px; height: 20px; border-radius: 6px; font-size: 12px; font-weight: 700; flex: none; color: var(--surface); }
  .badge.ref { background: var(--c-ref); } .badge.variable { background: var(--c-assign); } .badge.function { background: var(--c-function); } .badge.currency { background: var(--c-currency); }
  .tip { font-size: 11px; color: var(--muted); padding: 4px 8px 2px; border-top: 1px solid var(--outline); margin-top: 4px; }
</style>
