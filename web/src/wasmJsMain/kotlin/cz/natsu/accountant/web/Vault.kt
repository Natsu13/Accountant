package cz.natsu.accountant.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cz.natsu.accountant.sync.Merge
import cz.natsu.accountant.sync.crypto.CryptoV1
import cz.natsu.accountant.sync.crypto.CryptoV1.toHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Záznam trezoru v paměti: pole jako v aplikaci (odkazy = uid). [base] = poslední verze ze serveru (pro slučování). */
class Rec(
    val collection: String,
    val uid: String,
    val seq: Long,
    val time: Long,
    val fields: Map<String, JsonElement>,
    val base: Map<String, JsonElement>?,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
)

/** Přihlášení: server, trezor a hlavní klíč. Drží se jen v paměti a v sessionStorage karty. */
class Session(val server: String, val email: String, val vault: String, val mk: ByteArray, val tokens: WebApi.Tokens) {
    val api = WebApi(server, tokens)

    fun save() {
        TabStorage["server"] = server; TabStorage["email"] = email; TabStorage["vault"] = vault
        TabStorage["mk"] = mk.toHex(); TabStorage["access"] = tokens.access; TabStorage["refresh"] = tokens.refresh
    }

    companion object {
        private val KEYS = listOf("server", "email", "vault", "mk", "access", "refresh")

        fun restore(): Session? {
            val v = KEYS.map { TabStorage[it] ?: return null }
            val mk = ByteArray(v[3].length / 2) { v[3].substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            return Session(v[0], v[1], v[2], mk, WebApi.Tokens(v[4], v[5]) { TabStorage["access"] = it.access; TabStorage["refresh"] = it.refresh })
        }

        fun clear() = KEYS.forEach { TabStorage[it] = null }

        suspend fun login(server: String, email: String, password: String, totp: String?): Session {
            CryptoV1.init()
            val api = WebApi(server, null)
            val kdf = api.prelogin(email).getValue("kdf").jsonObject
            val keys = CryptoV1.derivePassword(password, b64.decode(kdf.s("salt")), kdf.s("ops").toLong(), kdf.s("mem").toInt())
            val res = api.login(email, keys.authKey, totp, "Web")
            val v = (res.getValue("vaults") as JsonArray).first().jsonObject
            val vault = v.s("id")
            val mk = CryptoV1.unwrapKey(keys.kek, b64.decode(v.s("wrapPassword")), "password", vault)
            val tokens = WebApi.Tokens(res.s("accessToken"), res.s("refreshToken")) { TabStorage["access"] = it.access; TabStorage["refresh"] = it.refresh }
            LocalStorage["lastServer"] = server; LocalStorage["lastEmail"] = email
            return Session(server, email, vault, mk, tokens).also { it.save() }
        }
    }
}

/**
 * Data trezoru v paměti a jejich synchronizace se serverem. Stejná pravidla jako aplikace:
 * slučování po polích ([Merge]), smazání vs. úprava → novější vyhraje.
 */
class VaultStore(val session: Session) {
    private val recs = HashMap<String, Rec>()
    private val lock = Mutex()
    /** Synchronizace nezávislá na obrazovce, která ji spustila (editor se po uložení zavře). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun syncInBackground() { scope.launch { sync() } }
    private var cursor = 0L

    /** Mění se po každé změně dat; obrazovky podle ní přepočítávají. */
    var version by mutableStateOf(0)
        private set
    var syncing by mutableStateOf(false)
        private set
    var lastSync by mutableStateOf<Long?>(null)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var conflicts by mutableStateOf(0)
        private set

    private val json = Json

    fun all(collection: String): List<Rec> = recs.values.filter { it.collection == collection && !it.deleted }
    fun get(collection: String, uid: String): Rec? = recs[WebApi.key(collection, uid)]?.takeIf { !it.deleted }
    val pending: Int get() = recs.values.count { it.dirty }

    // ---------- úpravy z UI ----------

    fun put(collection: String, uid: String, fields: Map<String, JsonElement>) {
        val k = WebApi.key(collection, uid)
        val old = recs[k]
        recs[k] = Rec(collection, uid, old?.seq ?: 0, nowMs(), fields, old?.base, dirty = true)
        version++
    }

    fun delete(collection: String, uid: String) {
        val k = WebApi.key(collection, uid)
        val old = recs[k] ?: return
        recs[k] = Rec(collection, uid, old.seq, nowMs(), old.fields, old.base, dirty = true, deleted = true)
        version++
    }

    // ---------- synchronizace ----------

    suspend fun sync() = lock.withLock {
        syncing = true
        try {
            pull()
            for (i in 0 until 5) if (push() == 0) break
            lastSync = nowMs(); lastError = null
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            lastError = when (e) {
                is ApiException -> if (e.status == 401) "Přihlášení vypršelo, přihlas se znovu" else "${e.status}: ${e.message}"
                else -> e.message ?: e.toString()
            }
        } finally {
            syncing = false
            version++
        }
    }

    private suspend fun pull() {
        var since = cursor
        var full = false
        val seen = HashSet<String>()
        while (true) {
            val page = session.api.changes(session.vault, since)
            if (page.reset) { since = 0; full = true; seen.clear(); continue }
            for (ch in page.records) { seen += WebApi.key(ch.collection, ch.uid); applyRemote(ch) }
            since = if (page.hasMore) page.records.last().seq else maxOf(page.seq, page.records.lastOrNull()?.seq ?: 0)
            if (!page.hasMore) break
        }
        if (full || cursor == 0L) recs.keys.retainAll { it in seen || recs[it]?.dirty == true }
        cursor = since
    }

    private fun decode(ch: WebApi.Change): Pair<Long, Map<String, JsonElement>> {
        val plain = CryptoV1.openRecord(session.mk, session.vault, ch.collection, ch.uid, ch.data!!)
        val o = json.parseToJsonElement(plain.decodeToString()).jsonObject
        val v = o["v"]?.jsonPrimitive?.longOrNull ?: 0
        check(v == 1L) { "neznámá verze záznamu $v" }
        return (o["t"]?.jsonPrimitive?.longOrNull ?: 0) to o.getValue("f").jsonObject
    }

    private fun applyRemote(ch: WebApi.Change) {
        val k = WebApi.key(ch.collection, ch.uid)
        val local = recs[k]
        if (ch.deleted || ch.data == null) {
            // smazané na serveru; lokální neodeslaná úprava novější než smazání by ho vrátila – web smazání respektuje
            if (local == null || !local.dirty || local.deleted) recs.remove(k)
            else recs[k] = Rec(ch.collection, ch.uid, ch.seq, local.time, local.fields, null, dirty = true)
            return
        }
        val (time, fields) = try { decode(ch) } catch (e: Exception) { return }
        if (local == null || !local.dirty) {
            recs[k] = Rec(ch.collection, ch.uid, ch.seq, time, fields, fields)
            return
        }
        if (local.deleted) {
            recs[k] = if (Merge.deleteWins(local.time, time)) Rec(ch.collection, ch.uid, ch.seq, local.time, fields, fields, dirty = true, deleted = true)
            else Rec(ch.collection, ch.uid, ch.seq, time, fields, fields)
            return
        }
        val m = Merge.fields(local.base, local.fields, local.time, fields, time)
        if (m.conflicts.isNotEmpty()) conflicts++
        recs[k] = Rec(ch.collection, ch.uid, ch.seq, maxOf(time, local.time), m.fields, fields, dirty = m.fields != fields)
    }

    /** Odešle změny; vrátí počet konfliktů (ty se sloučí a pošlou v dalším kole). */
    private suspend fun push(): Int {
        val dirty = recs.values.filter { it.dirty }
        if (dirty.isEmpty()) return 0
        var conflictCount = 0
        for (batch in dirty.chunked(200)) {
            val items = batch.map { r ->
                val data = if (r.deleted) null else CryptoV1.sealRecord(session.mk, session.vault, r.collection, r.uid,
                    JsonObject(mapOf("v" to JsonPrimitive(1), "t" to JsonPrimitive(r.time), "f" to JsonObject(r.fields))).toString().encodeToByteArray())
                WebApi.PushItem(r.collection, r.uid, r.seq, r.deleted, data)
            }
            val res = session.api.push(session.vault, items)
            for (r in batch) {
                val k = WebApi.key(r.collection, r.uid)
                val seq = res.accepted[k] ?: continue
                if (recs[k] !== r) continue // mezitím znovu upraveno
                if (r.deleted) recs.remove(k) else recs[k] = Rec(r.collection, r.uid, seq, r.time, r.fields, r.fields)
            }
            for (ch in res.conflicts) { applyRemote(ch); conflictCount++ }
        }
        return conflictCount
    }
}
