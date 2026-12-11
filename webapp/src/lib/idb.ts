// Malý obal nad IndexedDB: jedna databáze na trezor, úložiště „recs“ (šifrované záznamy) a „meta“.
const req = <T>(r: IDBRequest<T>) => new Promise<T>((ok, err) => { r.onsuccess = () => ok(r.result); r.onerror = () => err(r.error) })

export async function openDb(name: string): Promise<IDBDatabase> {
  const r = indexedDB.open(name, 1)
  r.onupgradeneeded = () => { r.result.createObjectStore('recs'); r.result.createObjectStore('meta') }
  return req(r)
}

export async function getAll(db: IDBDatabase, store: string): Promise<[string, any][]> {
  const tx = db.transaction(store, 'readonly').objectStore(store)
  const [keys, vals] = await Promise.all([req(tx.getAllKeys()), req(tx.getAll())])
  return keys.map((k, i) => [String(k), vals[i]])
}

export async function getOne(db: IDBDatabase, store: string, key: string): Promise<any> {
  return req(db.transaction(store, 'readonly').objectStore(store).get(key))
}

export function write(db: IDBDatabase, store: string, puts: [string, any][], dels: string[] = []): Promise<void> {
  return new Promise((ok, err) => {
    const tx = db.transaction(store, 'readwrite')
    const s = tx.objectStore(store)
    for (const [k, v] of puts) s.put(v, k)
    for (const k of dels) s.delete(k)
    tx.oncomplete = () => ok()
    tx.onerror = () => err(tx.error)
  })
}

export function deleteDb(name: string): Promise<void> {
  return new Promise((ok) => { const r = indexedDB.deleteDatabase(name); r.onsuccess = r.onerror = r.onblocked = () => ok() })
}
