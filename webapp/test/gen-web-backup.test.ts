// @ts-nocheck – běží jen v Node (vitest), typy Node web nemá
// Jednorázově: vytvoří app/src/test/resources/backup-from-web.json (export zálohy z webu) pro WebBackupImportTest v aplikaci.
import { it } from 'vitest'
import { writeFileSync } from 'node:fs'
import sample from '../../docs/backup-sample.json'
import { toRecords } from '../src/lib/backup'
import { WebModel } from '../src/lib/shared'

it.skipIf(!process.env.GEN_WEB_BACKUP)('generuje backup-from-web.json', () => {
  let n = 0
  const a = toRecords(sample, () => `00000000-0000-4000-8000-${String(++n).padStart(12, '0')}`)
  const m = new WebModel(JSON.stringify(a.records.map((r) => ({ c: r.collection, u: r.uid, f: r.fields }))))
  writeFileSync('../app/src/test/resources/backup-from-web.json', JSON.stringify(JSON.parse(m.backupJson(JSON.stringify(a.settings), 1_700_000_000_000)), null, 2) + '\n')
})
