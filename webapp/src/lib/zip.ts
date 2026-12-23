// Malý ZIP pro export a import faktur: zápis bez komprese, čtení i komprimovaných souborů (umí ho samy prohlížeče).

const CRC = Uint32Array.from({ length: 256 }, (_, n) => { for (let k = 0; k < 8; k++) n = n & 1 ? 0xedb88320 ^ (n >>> 1) : n >>> 1; return n >>> 0 })
export function crc32(b: Uint8Array): number {
  let c = 0xffffffff
  for (const x of b) c = CRC[(c ^ x) & 255] ^ (c >>> 8)
  return (c ^ 0xffffffff) >>> 0
}

export function zip(files: [string, string | Uint8Array][], now = new Date()): Uint8Array<ArrayBuffer> {
  const enc = new TextEncoder(), parts: Uint8Array[] = [], dir: Uint8Array[] = []
  const time = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1), date = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate()
  let offset = 0
  for (const [name, content] of files) {
    const n = enc.encode(name), data = typeof content === 'string' ? enc.encode(content) : content, crc = crc32(data)
    const h = new DataView(new ArrayBuffer(30)), c = new DataView(new ArrayBuffer(46))
    h.setUint32(0, 0x04034b50, true); c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true)
    // společná část: verze, příznak UTF-8, bez komprese, čas, CRC, velikosti, délka názvu
    for (const [v, at] of [[h, 4], [c, 6]] as const) {
      v.setUint16(at, 20, true); v.setUint16(at + 2, 0x800, true); v.setUint16(at + 6, time, true); v.setUint16(at + 8, date, true)
      v.setUint32(at + 10, crc, true); v.setUint32(at + 14, data.length, true); v.setUint32(at + 18, data.length, true); v.setUint16(at + 22, n.length, true)
    }
    c.setUint32(42, offset, true)
    parts.push(new Uint8Array(h.buffer), n, data); dir.push(new Uint8Array(c.buffer), n)
    offset += 30 + n.length + data.length
  }
  const size = dir.reduce((s, x) => s + x.length, 0), end = new DataView(new ArrayBuffer(22))
  end.setUint32(0, 0x06054b50, true); end.setUint16(8, files.length, true); end.setUint16(10, files.length, true); end.setUint32(12, size, true); end.setUint32(16, offset, true)
  const out = new Uint8Array(offset + size + 22)
  let at = 0
  for (const p of [...parts, ...dir, new Uint8Array(end.buffer)]) { out.set(p, at); at += p.length }
  return out
}

export const isZip = (b: Uint8Array) => b.length > 22 && b[0] === 0x50 && b[1] === 0x4b

/** Soubory ze ZIPu, které projdou přes [want]; dohromady nejvýš [max] bajtů po rozbalení. */
export async function unzip(b: Uint8Array, want: (name: string) => boolean, max = 50_000_000): Promise<[string, Uint8Array][]> {
  const v = new DataView(b.buffer, b.byteOffset, b.length), bad = () => new Error('Soubor ZIP je poškozený')
  let e = b.length - 22
  while (e >= 0 && v.getUint32(e, true) !== 0x06054b50) e--
  if (e < 0) throw bad()
  const out: [string, Uint8Array][] = []
  let p = v.getUint32(e + 16, true), left = max
  for (let i = v.getUint16(e + 10, true); i > 0; i--) {
    if (p + 46 > b.length || v.getUint32(p, true) !== 0x02014b50) throw bad()
    const method = v.getUint16(p + 10, true), size = v.getUint32(p + 20, true), nl = v.getUint16(p + 28, true), at = v.getUint32(p + 42, true)
    const name = new TextDecoder().decode(b.subarray(p + 46, p + 46 + nl))
    p += 46 + nl + v.getUint16(p + 30, true) + v.getUint16(p + 32, true)
    if (name.endsWith('/') || !want(name)) continue
    if (at + 30 > b.length) throw bad()
    const from = at + 30 + v.getUint16(at + 26, true) + v.getUint16(at + 28, true), raw = b.slice(from, from + size)
    if (method !== 0 && method !== 8) throw new Error('ZIP používá neznámou kompresi')
    const data = method === 0 ? raw : await inflate(raw, left)
    if ((left -= data.length) < 0) throw new Error('Soubor je moc velký (nejvýš 50 MB)')
    out.push([name, data])
  }
  return out
}

async function inflate(raw: Uint8Array<ArrayBuffer>, max: number): Promise<Uint8Array> {
  const r = new Blob([raw]).stream().pipeThrough(new DecompressionStream('deflate-raw')).getReader(), parts: Uint8Array[] = []
  let n = 0
  for (;;) {
    const { done, value } = await r.read()
    if (done) break
    if ((n += value.length) > max) { await r.cancel(); throw new Error('Soubor je moc velký (nejvýš 50 MB)') }
    parts.push(value)
  }
  const out = new Uint8Array(n)
  let at = 0
  for (const x of parts) { out.set(x, at); at += x.length }
  return out
}
