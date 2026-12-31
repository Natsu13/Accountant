<script lang="ts">
  // Nákupní seznam (list v ShoppingScreen aplikace). Synchronizuje se, v obchodě se odškrtává v nákupní kalkulačce v telefonu.
  import { tick } from 'svelte'
  import Icon from '../components/Icon.svelte'
  import { SHOPPING_UID } from '../lib/merge'
  import { fieldsOf } from '../lib/records'
  import { SW } from '../lib/shared'
  import { app } from '../lib/state.svelte'

  interface Entry { id: number; name: string; done: boolean; quantity: string; text: string }
  const raw = () => JSON.stringify(fieldsOf('shared', SHOPPING_UID))
  let list = $derived(JSON.parse(SW.shoppingList(raw(), app.settings!.decimalComma)) as Entry[])
  let sorted = $derived([...list.filter((e) => !e.done), ...list.filter((e) => e.done)])
  let left = $derived(list.filter((e) => !e.done).length)
  const save = (json: string) => app.vault!.put('shared', SHOPPING_UID, JSON.parse(json))

  let text = $state('')
  function add() { if (text.trim()) save(SW.shoppingAdd(raw(), text)); text = '' }
  /** Vložený text s víc řádky: co řádek, to věc. */
  function paste(e: ClipboardEvent) {
    const t = e.clipboardData?.getData('text') ?? ''
    if (!/\n/.test(t.trim())) return
    e.preventDefault(); save(SW.shoppingAdd(raw(), t))
  }

  let editing = $state<number | null>(null), draft = $state('')
  async function edit(e: Entry) { editing = e.id; draft = e.text; await tick(); document.getElementById('edit-' + e.id)?.focus() }
  function finish(ok: boolean) {
    if (editing != null && ok && draft.trim()) save(SW.shoppingEdit(raw(), editing, draft))
    editing = null
  }
</script>

<div class="col">
  <form class="card col" onsubmit={(e) => { e.preventDefault(); add() }}>
    <div class="row"><input class="input grow" placeholder="Co koupit, třeba mléko 3" aria-label="Co koupit" bind:value={text} onpaste={paste} />
      <button class="btn primary" disabled={!text.trim()}><Icon name="add" />Přidat</button></div>
    <span class="small muted">Množství napiš za název: „rohlík 5“, „brambory 2 kg“. Můžeš vložit i celý seznam, každá věc na svůj řádek. V telefonu ho najdeš v nákupní kalkulačce.</span>
  </form>
  {#if list.length}
    <div class="row wrap"><span class="grow muted">{left ? `Zbývá koupit: ${left} z ${list.length}` : 'Všechno je koupené.'}</span>
      {#if left < list.length}<button class="btn text" onclick={() => save(SW.shoppingClearDone(raw()))}><Icon name="delete" />Smazat koupené</button>{/if}</div>
    <div class="card list">
      {#each sorted as e (e.id)}
        <div class="list-row">
          {#if editing === e.id}
            <input class="input grow" id={'edit-' + e.id} aria-label="Upravit položku" bind:value={draft} onblur={() => finish(true)}
              onkeydown={(k) => { if (k.key === 'Enter') finish(true); else if (k.key === 'Escape') finish(false) }} />
          {:else}
            <label class="row grow item" class:done={e.done}><input type="checkbox" checked={e.done} onchange={(x) => save(SW.shoppingCheck(raw(), e.id, x.currentTarget.checked))} />
              <span class="grow name">{e.name}</span><span class="muted num">{e.quantity}</span></label>
            <button class="icon-btn" title="Upravit" aria-label={`Upravit ${e.name}`} onclick={() => edit(e)}><Icon name="edit" size={20} /></button>
            <button class="icon-btn" title="Smazat" aria-label={`Smazat ${e.name}`} onclick={() => save(SW.shoppingRemove(raw(), e.id))}><Icon name="close" size={20} /></button>
          {/if}
        </div>
      {/each}
    </div>
  {:else}<p class="muted">Seznam je prázdný.</p>{/if}
</div>

<style>
  .item { cursor: pointer; min-width: 0; }
  .name { min-width: 0; overflow-wrap: anywhere; }
  .done { opacity: .55; }
  .done .name { text-decoration: line-through; }
</style>
