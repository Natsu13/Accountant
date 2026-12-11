package cz.natsu.accountant.sync

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import cz.natsu.accountant.data.AppDatabase
import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * Synchronizace dat s jedním trezorem na serveru (docs/sync-design.md, kap. 3).
 * Postup: stáhnout změny ze serveru a sloučit je → odeslat lokální změny → co server odmítl jako konflikt,
 * sloučit a odeslat znovu.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val account: SyncAccount,
    private val receiptsDir: File,
    private val apiFactory: (String, () -> String?) -> SyncApi = { url, tok -> SyncApi(url, tok) },
) {
    data class Report(
        val pulled: Int = 0, val pushed: Int = 0, val conflicts: Int = 0, val errors: Int = 0,
        val filesUp: Int = 0, val filesDown: Int = 0,
    )

    companion object {
        private val lock = Mutex()
        private const val PAGE = 500
        private const val PUSH_BATCH = 200
    }

    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase
    private val codec by lazy { RecordCodec(sql, receiptsDir) }
    private lateinit var api: SyncApi
    private lateinit var vault: String
    private lateinit var mk: ByteArray
    private var report = Report()

    suspend fun sync(): Report = lock.withLock {
        withContext(Dispatchers.IO) {
            val st = account.state() ?: throw IllegalStateException("Nepřihlášeno k serveru")
            mk = account.masterKey() ?: throw IllegalStateException("Chybí klíč trezoru – přihlas se znovu")
            CryptoV1.init()
            vault = st.vault
            api = apiFactory(st.server) { account.accessToken() }
            report = Report()
            try {
                ensureToken(st.server)
                authed { pull(account.state()!!.cursor) }
                authed { push() }
                account.markSynced(null)
            } catch (e: Exception) {
                account.markSynced(e.message ?: e.javaClass.simpleName)
                throw e
            }
            report
        }
    }

    // ---------- tokeny ----------

    private fun ensureToken(server: String) {
        if (System.currentTimeMillis() < account.accessExpires()) return
        val refresh = account.refreshToken() ?: throw ApiException(401, "unauthorized", "chybí refresh token")
        val o = apiFactory(server) { null }.refresh(refresh)
        account.setTokens(o.str("accessToken"), o.str("refreshToken"), o.str("expiresIn").toLong())
    }

    private suspend fun <T> authed(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiException) {
        if (e.status != 401) throw e
        account.setTokens(account.accessToken() ?: "", null, 0) // vynutit obnovu
        ensureToken(api.baseUrl)
        block()
    }

    private fun JsonObject.str(k: String) = (this[k] as kotlinx.serialization.json.JsonPrimitive).content

    // ---------- stažení ----------

    private class Meta(
        val localId: Long, val deletedAt: Long?, val dirty: Boolean, val updatedAt: Long, val serverSeq: Long, val base: String?,
    )

    private fun meta(table: String, uid: String): Meta? = sql.query(
        "SELECT localId, deletedAt, dirty, updatedAt, serverSeq, base FROM sync_meta WHERE tbl = ? AND uid = ?",
        arrayOf<Any>(table, uid),
    ).use {
        if (!it.moveToFirst()) null
        else Meta(it.getLong(0), if (it.isNull(1)) null else it.getLong(1), it.getInt(2) == 1, it.getLong(3), it.getLong(4),
            if (it.isNull(5)) null else it.getString(5))
    }

    private suspend fun pull(fromCursor: Long) {
        var since = fromCursor
        var fullResync = false
        val seen = HashSet<String>()
        while (true) {
            val page = api.changes(vault, since, PAGE)
            if (page.reset) {
                since = 0; fullResync = true; seen.clear()
                continue
            }
            if (page.records.isNotEmpty()) apply(page.records, seen.takeIf { fullResync })
            report = report.copy(pulled = report.pulled + page.records.size)
            since = if (page.hasMore) page.records.last().seq else maxOf(page.seq, page.records.lastOrNull()?.seq ?: 0)
            account.setCursor(since)
            if (!page.hasMore) break
        }
        if (fullResync) dropUnseen(seen)
    }

    /** Zapíše stránku změn ze serveru v jedné transakci; rodiče před dětmi, odkazy dopočítá druhým průchodem. */
    private suspend fun apply(changes: List<SyncApi.Change>, seen: MutableSet<String>?) {
        val order = SyncSchema.TABLES.withIndex().associate { it.value to it.index }
        val sorted = changes.filter { it.collection in order }.sortedWith(compareBy({ order[it.collection] }, { it.seq }))
        db.withTransaction {
            val unresolved = mutableListOf<Pair<RecordCodec.Record, Long>>()
            for (ch in sorted) {
                seen?.add(ch.uid)
                try {
                    applyOne(ch, unresolved)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    report = report.copy(errors = report.errors + 1)
                }
            }
            for ((r, id) in unresolved) codec.fixRefs(r, id)
        }
    }

    private fun decrypt(ch: SyncApi.Change): RecordCodec.Record {
        val plain = CryptoV1.openRecord(mk, vault, ch.collection, ch.uid, ch.data!!)
        return codec.decode(ch.collection, ch.uid, plain)
    }

    private fun clean(uid: String, serverSeq: Long, base: String?) {
        sql.execSQL("UPDATE sync_meta SET dirty = 0, serverSeq = ?, base = ? WHERE uid = ?", arrayOf<Any?>(serverSeq, base, uid))
    }

    private fun applyOne(ch: SyncApi.Change, unresolved: MutableList<Pair<RecordCodec.Record, Long>>) {
        val m = meta(ch.collection, ch.uid)
        if (m != null && ch.seq <= m.serverSeq) return // tuhle verzi už máme (např. vlastní odeslaná)
        if (ch.deleted || ch.data == null) {
            when {
                m == null -> return
                m.deletedAt != null -> clean(ch.uid, ch.seq, null)
                m.dirty -> {
                    // smazáno jinde, tady upraveno: úprava vyhrává a odešle se znovu jako nová verze
                    sql.execSQL("UPDATE sync_meta SET serverSeq = ? WHERE uid = ?", arrayOf<Any>(ch.seq, ch.uid))
                    logConflict(ch.collection, ch.uid, setOf("*"), "upraveno zde", "smazáno jinde")
                }
                else -> {
                    codec.delete(ch.collection, m.localId)
                    clean(ch.uid, ch.seq, null)
                }
            }
            return
        }
        val remote = decrypt(ch)
        val remoteJson = String(codec.encode(remote))
        when {
            m == null -> writeClean(remote, ch.seq, remoteJson, unresolved)
            m.deletedAt != null -> {
                if (m.dirty && Merge.deleteWins(m.deletedAt, remote.time)) {
                    sql.execSQL("UPDATE sync_meta SET serverSeq = ? WHERE uid = ?", arrayOf<Any>(ch.seq, ch.uid))
                    logConflict(ch.collection, ch.uid, setOf("*"), "smazáno zde", "upraveno jinde")
                } else writeClean(remote, ch.seq, remoteJson, unresolved)
            }
            !m.dirty -> writeClean(remote, ch.seq, remoteJson, unresolved)
            else -> {
                // obě strany změnily stejný záznam → sloučit po polích proti poslední společné verzi
                val local = codec.read(ch.collection, m.localId) ?: return writeClean(remote, ch.seq, remoteJson, unresolved)
                val base = m.base?.let { runCatching { codec.decode(ch.collection, ch.uid, it.encodeToByteArray()).fields }.getOrNull() }
                val merged = Merge.fields(base, local, m.updatedAt, remote.fields, remote.time)
                if (merged.conflicts.isNotEmpty()) {
                    val remoteWins = remote.time > m.updatedAt
                    logConflict(ch.collection, ch.uid, merged.conflicts,
                        pick(if (remoteWins) remote.fields else local, merged.conflicts),
                        pick(if (remoteWins) local else remote.fields, merged.conflicts))
                    report = report.copy(conflicts = report.conflicts + 1)
                }
                codec.write(RecordCodec.Record(ch.collection, ch.uid, maxOf(remote.time, m.updatedAt), merged.fields), unresolved)
                // sloučená verze je nová lokální změna: zůstává dirty, základ = verze ze serveru
                sql.execSQL("UPDATE sync_meta SET serverSeq = ?, base = ?, dirty = 1 WHERE uid = ?",
                    arrayOf<Any>(ch.seq, remoteJson, ch.uid))
            }
        }
    }

    private fun pick(fields: Map<String, JsonElement>, keys: Set<String>) = JsonObject(fields.filterKeys { it in keys }).toString()

    private fun writeClean(r: RecordCodec.Record, seq: Long, json: String, unresolved: MutableList<Pair<RecordCodec.Record, Long>>) {
        if (codec.write(r, unresolved) == null) {
            report = report.copy(errors = report.errors + 1)
            return
        }
        clean(r.uid, seq, json)
    }

    private fun logConflict(table: String, uid: String, fields: Set<String>, kept: String, lost: String) {
        sql.execSQL("INSERT INTO sync_conflicts (ts, tbl, uid, fields, kept, lost) VALUES (?,?,?,?,?,?)",
            arrayOf<Any>(System.currentTimeMillis(), table, uid, fields.joinToString(","), kept, lost))
        sql.execSQL("DELETE FROM sync_conflicts WHERE id NOT IN (SELECT id FROM sync_conflicts ORDER BY id DESC LIMIT 200)")
    }

    /** Po úplném stažení (server už nedrží staré smazané záznamy): co server nemá, bylo tam dávno smazáno. */
    private suspend fun dropUnseen(seen: Set<String>) = db.withTransaction {
        val gone = sql.query("SELECT tbl, localId, uid, dirty FROM sync_meta WHERE deletedAt IS NULL AND serverSeq > 0").use { c ->
            buildList { while (c.moveToNext()) if (c.getString(2) !in seen) add(listOf(c.getString(0), c.getLong(1), c.getString(2), c.getInt(3))) }
        }
        for ((tbl, id, uid, dirty) in gone) {
            if (dirty == 1) sql.execSQL("UPDATE sync_meta SET serverSeq = 0, base = NULL WHERE uid = ?", arrayOf(uid))
            else {
                codec.delete(tbl as String, id as Long)
                sql.execSQL("DELETE FROM sync_meta WHERE uid = ?", arrayOf(uid))
            }
        }
    }

    // ---------- odeslání ----------

    private class Pending(val table: String, val localId: Long, val uid: String, val updatedAt: Long, val deleted: Boolean,
                          val serverSeq: Long, val base: String?)

    private suspend fun push() {
        repeat(5) {
            val pending = sql.query(
                "SELECT tbl, localId, uid, updatedAt, deletedAt IS NOT NULL, serverSeq, base FROM sync_meta WHERE dirty = 1",
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(Pending(c.getString(0), c.getLong(1), c.getString(2), c.getLong(3), c.getInt(4) == 1,
                        c.getLong(5), if (c.isNull(6)) null else c.getString(6)))
                }
            }
            if (pending.isEmpty()) return
            var conflicts = 0
            for (batch in pending.chunked(PUSH_BATCH)) {
                val items = ArrayList<Pair<Pending, SyncApi.PushItem>>()
                val sent = HashMap<String, String?>()
                for (p in batch) {
                    if (p.table !in SyncSchema.TABLES) continue
                    if (p.deleted) {
                        if (p.serverSeq == 0L) { // na serveru nikdy nebylo → stačí zapomenout
                            sql.execSQL("DELETE FROM sync_meta WHERE uid = ? AND dirty = 1 AND deletedAt IS NOT NULL", arrayOf(p.uid))
                            continue
                        }
                        items += p to SyncApi.PushItem(p.table, p.uid, p.serverSeq, true, null)
                        sent[p.uid] = null
                        continue
                    }
                    val local = codec.read(p.table, p.localId) ?: continue
                    // pole, kterým tahle verze aplikace nerozumí (z novější verze), se zachovají ze základu
                    val baseFields = p.base?.let { runCatching { codec.decode(p.table, p.uid, it.encodeToByteArray()).fields }.getOrNull() }
                    val fields = (baseFields.orEmpty() + local)
                    val plain = codec.encode(RecordCodec.Record(p.table, p.uid, p.updatedAt, fields))
                    items += p to SyncApi.PushItem(p.table, p.uid, p.serverSeq, false,
                        CryptoV1.sealRecord(mk, vault, p.table, p.uid, plain))
                    sent[p.uid] = String(plain)
                }
                if (items.isEmpty()) continue
                val res = api.push(vault, items.map { it.second })
                db.withTransaction {
                    for ((p, item) in items) {
                        val seq = res.accepted[api.key(item.collection, item.uid)] ?: continue
                        sql.execSQL("UPDATE sync_meta SET serverSeq = ?, base = ? WHERE uid = ?", arrayOf<Any?>(seq, sent[p.uid], p.uid))
                        // mezitím upravené zůstane dirty a odešle se v dalším kole
                        sql.execSQL("UPDATE sync_meta SET dirty = 0 WHERE uid = ? AND updatedAt = ?", arrayOf<Any>(p.uid, p.updatedAt))
                    }
                }
                report = report.copy(pushed = report.pushed + res.accepted.size)
                if (res.conflicts.isNotEmpty()) {
                    conflicts += res.conflicts.size
                    // server záznam nemá (dávno smazaný a uklizený) → poslat znovu jako nový
                    for (gone in res.conflicts.filter { it.seq == 0L }) {
                        sql.execSQL("UPDATE sync_meta SET serverSeq = 0, base = NULL WHERE uid = ?", arrayOf(gone.uid))
                    }
                    apply(res.conflicts.filter { it.seq > 0 }, null)
                }
            }
            if (conflicts == 0) return
        }
    }
}
