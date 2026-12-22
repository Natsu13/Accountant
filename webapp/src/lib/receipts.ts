// Hledání účtenky podle kódu (ReceiptStore.findByCode): aplikace ukládá vedle fotky <název>.json (ReceiptMeta) s kódem;
// soubory se synchronizují, web je stáhne a dešifruje.
import { K } from './shared'
import type { Vault } from './vault.svelte'

export interface ReceiptMeta {
  shop?: string; total?: string
  items?: { name: string; amount: string }[]
  code?: { value: string; format: string; image?: string | null } | null
}
export interface ReceiptHit { image: string; meta: ReceiptMeta }

/** Shoda celá, nebo u kódů od 6 znaků jeden obsahuje druhý (čtečka občas vynechá číslici na kraji). */
export const codeMatches = (stored: string, query: string): boolean => K.receiptCodeMatches(stored, query)

/** Účtenky pro hledání v celé aplikaci (WebModel.search). */
export const searchReceipts = (list: ReceiptHit[]): string => JSON.stringify(list.map(({ image, meta }) => ({
  image, shop: meta.shop ?? '', total: String(meta.total ?? ''), code: meta.code?.value ?? '', items: (meta.items ?? []).map((i) => i.name) })))

const cache = new Map<string, ReceiptMeta | null>() // klíč: název + fid (změněný soubor se načte znovu)

/** Metadata všech fotek účtenek v trezoru (nejnovější první); [progress] hlásí stahování. */
export async function receiptIndex(v: Vault, progress: (done: number, total: number) => void = () => {}): Promise<ReceiptHit[]> {
  const files = v.all('files').filter((r) => r.fields.fid).sort((a, b) => a.seq - b.seq)
  const names = new Map(files.map((r) => [String(r.fields.name), r]))
  const metas = files.filter((r) => String(r.fields.name).endsWith('.json'))
    .map((r) => ({ json: String(r.fields.name), image: String(r.fields.name).replace(/\.json$/, '.jpg'), key: `${r.fields.name}|${r.fields.fid}` }))
    .filter((m) => names.has(m.image))
  const out: ReceiptHit[] = []
  let done = 0
  for (const m of metas) {
    if (!cache.has(m.key)) {
      try {
        const d = await v.loadFile(m.json)
        cache.set(m.key, d ? JSON.parse(new TextDecoder().decode(d)) : null)
      } catch { cache.set(m.key, null) }
    }
    progress(++done, metas.length)
    const meta = cache.get(m.key)
    if (meta) out.push({ image: m.image, meta })
  }
  return out.reverse()
}

/** Kódy z obrázku přes BarcodeDetector (Chrome na Androidu, macOS, ChromeOS); null = prohlížeč to neumí. */
export async function readCodes(file: Blob): Promise<string[] | null> {
  const BD = (globalThis as any).BarcodeDetector
  if (!BD) return null
  const bmp = await createImageBitmap(file)
  try { return ((await new BD().detect(bmp)) as { rawValue: string }[]).map((c) => c.rawValue).filter(Boolean) } finally { bmp.close() }
}
export const canReadCodes = () => typeof (globalThis as any).BarcodeDetector !== 'undefined'
