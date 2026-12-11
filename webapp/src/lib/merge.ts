// Slučování po polích — stejná pravidla jako shared/.../sync/Merge.kt.
export type Fields = Record<string, unknown>

const same = (a: unknown, b: unknown) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null)

export function mergeFields(base: Fields | null, local: Fields, localTime: number, remote: Fields, remoteTime: number) {
  const remoteWins = remoteTime > localTime
  const keys = new Set([...Object.keys(base ?? {}), ...Object.keys(local), ...Object.keys(remote)])
  if (base == null) {
    return { fields: remoteWins ? remote : local, conflicts: [...keys].filter((k) => !same(local[k], remote[k])) }
  }
  const out: Fields = {}
  const conflicts: string[] = []
  for (const k of keys) {
    const b = base[k] ?? null, l = local[k] ?? null, r = remote[k] ?? null
    if (same(l, r)) out[k] = l
    else if (same(l, b)) out[k] = r
    else if (same(r, b)) out[k] = l
    else { conflicts.push(k); out[k] = remoteWins ? r : l }
  }
  return { fields: out, conflicts }
}

export const deleteWins = (deleteTime: number, editTime: number) => deleteTime >= editTime
