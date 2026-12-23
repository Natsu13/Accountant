// Soubory pro import a hromadný export faktur (InvoiceFiles v aplikaci).
import { isZip, unzip } from './zip'

/** Text podle kódování v hlavičce XML (výchozí UTF-8). */
export function decodeXml(b: Uint8Array): string {
  if (b[0] === 0xff && b[1] === 0xfe) return new TextDecoder('utf-16le').decode(b)
  if (b[0] === 0xfe && b[1] === 0xff) return new TextDecoder('utf-16be').decode(b)
  const label = /encoding=["']([^"']+)/.exec(new TextDecoder('latin1').decode(b.subarray(0, 200)))?.[1] ?? 'utf-8'
  try { return new TextDecoder(/^utf-16/i.test(label) ? 'utf-8' : label).decode(b) } catch { return new TextDecoder().decode(b) }
}

/** XML soubory jako [název, text]; ZIP a ISDOCX se rozbalí. */
export async function xmlFiles(name: string, b: Uint8Array, depth = 0): Promise<[string, string][]> {
  if (!isZip(b)) return [[name, decodeXml(b)]]
  const base = (n: string) => n.slice(n.lastIndexOf('/') + 1)
  const out: [string, string][] = []
  for (const [n, data] of await unzip(b, (x) => /\.(isdoc|xml|isdocx|zip)$/i.test(x) && !base(x).startsWith('.') && base(x) !== 'manifest.xml')) {
    if (!/\.(isdocx|zip)$/i.test(n)) out.push([base(n), decodeXml(data)])
    else if (depth < 2) out.push(...await xmlFiles(base(n), data, depth + 1))
  }
  return out
}

/**
 * Víc HTML dokumentů do jednoho pro tisk, každý na nové stránce. Spojit jde jen dokumenty se stejným vzhledem,
 * proto vrací jeden dokument za každý použitý styl (víc jich je jen u víc dodavatelů).
 */
export function joinDocuments(html: string[]): string[] {
  const groups = new Map<string, string[]>()
  for (const h of html) {
    const head = /^[\s\S]*?<body[^>]*>/i.exec(h)?.[0] ?? ''
    const key = head.replace(/<title>[\s\S]*?<\/title>/i, '<title>Faktury</title>')
    const body = h.slice(head.length).replace(/<\/body>[\s\S]*$/i, '')
    groups.set(key, [...(groups.get(key) ?? []), body])
  }
  return [...groups].map(([head, bodies]) => head + bodies.map((b, i) => `<div${i ? ' style="break-before:page"' : ''}>${b}</div>`).join('') + (head ? '</body></html>' : ''))
}
