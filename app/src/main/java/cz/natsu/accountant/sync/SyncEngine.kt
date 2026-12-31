package cz.natsu.accountant.sync

import cz.natsu.accountant.data.SyncMeta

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
    private val shared: SharedSync? = null,
    /** Smí se teď nahrávat a stahovat účtenky (pravidlo „jen přes Wi-Fi“). */
    private val mediaAllowed: () -> Boolean = { true },
) {
    init {
        require(SyncSchema.TABLES.toSet() == SyncMeta.TABLES.toSet()) { "SyncSchema.TABLES ≠ SyncMeta.TABLES" }
    }

    /** Právě běží synchronizace (pro ikonu v liště a obrazovku stavu). */
    val running = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Počet lokálních změn, které ještě nejsou na serveru. */
    fun pendingCount(): Int = sql.query("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1").use { it.moveToFirst(); it.getInt(0) } +
        (shared?.let { s -> SharedSync.UIDS.count { s.isDirty(it) } } ?: 0) + files.pendingCount()

    /** Popis záznamu pro historii: název, částka v haléřích (nebo null) a druh (INCOME/EXPENSE/TRANSFER u pohybů). */
    data class Described(val title: String, val amountMinor: Long? = null, val kind: String? = null)

    /**
     * Čitelný popis staženého záznamu podle toho, jak teď vypadá v telefonu (název, titulek, číslo, částka).
     * null, když už v telefonu není (mezitím smazaný).
     */
    fun describe(item: SyncItem): Described? {
        if (item.collection == SharedSync.COLLECTION) return Described("Nastavení aplikace")
        if (item.collection == FileSync.COLLECTION) return null
        if (item.collection !in SyncSchema.TABLES) return null
        val id = codec.localIdOf(item.collection, item.uid) ?: return null
        val cols = sql.query("SELECT name FROM pragma_table_info('${item.collection}')").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        val label = listOf("title", "name", "number", "itemTitle", "fileName", "type", "occurrenceDate", "effectiveFrom")
            .firstOrNull { it in cols }
        val amount = listOf("amount", "newAmount", "unitPrice", "target").firstOrNull { it in cols }
        val kind = "kind".takeIf { it in cols }
        val select = listOfNotNull(label, amount, kind).ifEmpty { return Described("#$id") }.joinToString(",")
        return sql.query("SELECT $select FROM ${item.collection} WHERE id = ?", arrayOf<Any>(id)).use { c ->
            if (!c.moveToFirst()) return@use null
            fun col(n: String?) = n?.let { c.getColumnIndex(it) }?.takeIf { it >= 0 && !c.isNull(it) }
            val text = col(label)?.let { i ->
                when (label) {
                    // epoch day, ne milisekundy
                    "occurrenceDate", "effectiveFrom" -> java.time.LocalDate.ofEpochDay(c.getLong(i)).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
                    "type" -> c.getString(i).let { t -> runCatching { cz.natsu.accountant.data.WidgetType.valueOf(t).label }.getOrDefault(t) }
                    else -> c.getString(i)
                }
            }?.takeIf { it.isNotBlank() }
            Described(text ?: if (item.collection == "invoices") "Koncept faktury" else "Bez názvu", col(amount)?.let { c.getLong(it) }, col(kind)?.let { c.getString(it) })
        }
    }

    class Conflict(val ts: Long, val table: String, val uid: String, val fields: String, val kept: String, val lost: String)

    fun conflicts(limit: Int = 100): List<Conflict> =
        sql.query("SELECT ts, tbl, uid, fields, kept, lost FROM sync_conflicts ORDER BY id DESC LIMIT $limit").use { c ->
            buildList { while (c.moveToNext()) add(Conflict(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5))) }
        }

    fun clearConflicts() = sql.execSQL("DELETE FROM sync_conflicts")

    data class Report(
        val pulled: Int = 0, val pushed: Int = 0, val conflicts: Int = 0, val errors: Int = 0,
        val filesUp: Int = 0, val filesDown: Int = 0,
        /** sloučená dvojitá potvrzení stejného termínu */
        val merged: Int = 0,
        /** záznamy, které se nepodařilo zapsat nebo odeslat, s důvodem (nejvýš [MAX_ITEMS]) */
        val errorItems: List<SyncError> = emptyList(),
        /** stažené změny podle kolekce (tabulka, „files“, „shared“) */
        val pulledBy: Map<String, Int> = emptyMap(),
        /** stažené záznamy (nejvýš [MAX_ITEMS]) pro rozpis v historii */
        val pulledItems: List<SyncItem> = emptyList(),
    )

    /** Chyba u jednoho záznamu: kolekce, uid, srozumitelný důvod a název záznamu (je-li znám). */
    data class SyncError(val collection: String, val uid: String, val reason: String, val title: String? = null)

    private fun fail(collection: String, uid: String, reason: String, title: String? = null) {
        report = report.copy(
            errors = report.errors + 1,
            errorItems = if (report.errorItems.size >= MAX_ITEMS) report.errorItems
                else report.errorItems + SyncError(collection, uid, reason, title),
        )
    }

    private fun fail(ch: SyncApi.Change, e: Exception) =
        fail(ch.collection, ch.uid, cz.natsu.accountant.sync.SyncErrors.reason(e.message, e.javaClass.simpleName))

    /** Stažený záznam: kolekce, uid a jestli šlo o smazání. */
    data class SyncItem(val collection: String, val uid: String, val deleted: Boolean)

    companion object {
        private val lock = Mutex()
        private const val PAGE = 500
        /** Sloupce z první verze, která si je pamatuje ([SyncAccount.syncedColumns]): starší je určitě neznala. */
        private val BEFORE_TRACKING = setOf("transactions:foreignAmount", "transactions:foreignCurrency", "transactions:foreignEstimate")
        private const val PUSH_BATCH = 200
        const val MAX_ITEMS = 200
    }

    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase
    private val codec by lazy { RecordCodec(sql, receiptsDir) }
    private val files by lazy { FileSync(sql, receiptsDir).also { FileSync.install(sql) } }
    private lateinit var api: SyncApi
    private lateinit var vault: String
    private lateinit var mk: ByteArray
    private var report = Report()

    suspend fun sync(): Report = lock.withLock {
        running.value = true
        try { doSync() } finally { running.value = false }
    }

    private suspend fun prepare(): SyncAccount.State {
        val st = account.state() ?: throw IllegalStateException("Nepřihlášeno k serveru")
        mk = account.masterKey() ?: throw IllegalStateException("Chybí klíč trezoru – přihlas se znovu")
        CryptoV1.init()
        vault = st.vault
        api = apiFactory(st.server) { account.accessToken() }
        return st
    }

    /** Výsledek kontroly šifrování: záznamy stažené ze serveru tak, jak je server drží. */
    class Verify(val checked: Int, val encrypted: Int, val opened: Int, val sample: String?)

    /** Stáhne vzorek záznamů a ověří, že na serveru leží jen šifrované bloky, které jde otevřít jen naším klíčem. */
    suspend fun verifyEncryption(limit: Int = 50): Verify = lock.withLock {
        withContext(Dispatchers.IO) {
            val st = prepare()
            ensureToken(st.server)
            val page = authed { api.changes(vault, 0, limit) }
            val live = page.records.filter { it.data != null }
            var enc = 0; var opened = 0
            for (r in live) {
                val d = r.data!!
                val text = String(d, Charsets.ISO_8859_1)
                if (d.size > 26 && d[0] == 1.toByte() && "\"f\":" !in text && "\"v\":" !in text) enc++
                if (runCatching { CryptoV1.openRecord(mk, vault, r.collection, r.uid, d) }.isSuccess) opened++
            }
            Verify(live.size, enc, opened, live.firstOrNull()?.data?.copyOf(24)?.let { with(CryptoV1) { it.toHex() } })
        }
    }

    /** Dotaz na server s přihlášením tohoto zařízení (obnoví token, když vypršel). */
    suspend fun <T> serverCall(block: (SyncApi) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            val st = prepare()
            ensureToken(st.server)
            authed { block(api) }
        }
    }

    suspend fun fingerprint(): String? = account.masterKey()?.let { CryptoV1.init(); CryptoV1.fingerprint(it) }

    private suspend fun doSync(): Report =
        withContext(Dispatchers.IO) {
            val st = prepare()
            report = Report()
            val started = System.currentTimeMillis()
            val switching = account.syncedVault != vault
            // čerstvá instalace (jen výchozí data) se připojuje k existujícímu účtu: výchozí data už jsou na serveru
            val seedOnly = switching && onlySeedData()
            if (switching) switchVault()
            shared?.uidOf = { codec.uidOf("accounts", it) }
            shared?.idOf = { codec.localIdOf("accounts", it) }
            try {
                ensureToken(st.server)
                // nové tabulky (nebo první synchronizace této verze): stáhnout vše znovu, ať nechybí, co starší verze přeskočila
                val tables = SyncSchema.TABLES.joinToString(",") + "|" + SharedSync.UIDS.size
                val from = if (account.syncedTables != tables) 0L else account.state()!!.cursor
                fillNewColumns()
                authed { pull(from) }
                account.syncedTables = tables
                if (seedOnly) dropDuplicateSeeds()
                if (!account.seedDuplicatesCleaned) { removeExactSeedCopies(); account.seedDuplicatesCleaned = true }
                mergeDoubleConfirmations()
                authed { push() }
                authed { pushFiles() }
                if (mediaAllowed()) authed { downloadFiles() }
                account.markSynced(null)
                account.addHistory(SyncRun(started, System.currentTimeMillis() - started, null, report))
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                account.markSynced(msg)
                if (e !is kotlinx.coroutines.CancellationException)
                    account.addHistory(SyncRun(started, System.currentTimeMillis() - started, msg, report))
                throw e
            }
            report
        }

    /**
     * Jiný trezor než minule (jiný účet nebo server): vše v telefonu je pro něj nové. Záznamy se pošlou znovu
     * a se staženými se sloučí; smazané, které tam nikdy nebyly, se zapomenou.
     */
    private suspend fun switchVault() {
        db.withTransaction {
            sql.execSQL("DELETE FROM sync_meta WHERE deletedAt IS NOT NULL")
            sql.execSQL("UPDATE sync_meta SET dirty = 1, serverSeq = 0, base = NULL")
        }
        shared?.reset()
        files.reset()
        account.setCursor(0)
        account.syncedVault = vault
    }

    /**
     * Aktualizace přidala sloupce, které jiné zařízení už mohlo vyplnit: hodnoty leží v základu záznamu (pole z novější
     * verze se v něm zachovávají), ale v řádku je prázdno. Bez doplnění by je první úprava řádku všude smazala.
     */
    private suspend fun fillNewColumns() {
        val all = SyncSchema.TABLES.flatMapTo(HashSet()) { t -> codec.columnNames(t).map { "$t:$it" } }
        val known = account.syncedColumns ?: (all - BEFORE_TRACKING)
        val added = (all - known).groupBy({ it.substringBefore(':') }, { it.substringAfter(':') })
        for ((table, cols) in added) db.withTransaction {
            val rows = sql.query("SELECT localId, uid, base, dirty, updatedAt FROM sync_meta WHERE tbl = ? AND base IS NOT NULL AND deletedAt IS NULL", arrayOf(table)).use { c ->
                buildList { while (c.moveToNext()) add(listOf<Any>(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4))) }
            }
            for ((id, uid, base, dirty, updated) in rows) {
                val r = runCatching { codec.decode(table, uid as String, (base as String).encodeToByteArray()) }.getOrNull() ?: continue
                // doplnění není úprava: stav řádku pro synchronizaci zůstane, jaký byl
                if (codec.fillNew(r, id as Long, cols.toSet()))
                    sql.execSQL("UPDATE sync_meta SET dirty = ?, updatedAt = ? WHERE tbl = ? AND localId = ?", arrayOf(dirty, updated, table, id))
            }
        }
        account.syncedColumns = all
    }

    /** Klíč, podle kterého se výchozí záznam pozná na serveru (tabulky, které aplikace sama založí při instalaci). */
    private val seedKeys = mapOf(
        "account_types" to "t.name",
        "categories" to "t.name || '|' || t.kind",
        "dashboard_widgets" to "t.type",
    )

    /** V telefonu nejsou žádná data kromě výchozích (typy účtů, kategorie, dlaždice přehledu). */
    private fun onlySeedData(): Boolean {
        val list = seedKeys.keys.joinToString(",") { "'$it'" }
        return sql.query("SELECT COUNT(*) FROM sync_meta WHERE deletedAt IS NULL AND tbl NOT IN ($list)").use { it.moveToFirst(); it.getInt(0) } == 0
    }

    /**
     * Po prvním stažení z existujícího účtu: výchozí záznamy z instalace, které server už má (stejný název),
     * se zahodí, jinak by bylo všechno dvakrát. Upravené nebo vlastní záznamy zůstanou.
     */
    private suspend fun dropDuplicateSeeds() = db.withTransaction {
        for ((tbl, key) in seedKeys) {
            fun keys(serverSeq: String) = sql.query(
                "SELECT m.localId, m.uid, $key FROM sync_meta m JOIN $tbl t ON t.id = m.localId " +
                    "WHERE m.tbl = ? AND m.deletedAt IS NULL AND m.serverSeq $serverSeq", arrayOf(tbl),
            ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }
            val server = keys("> 0").map { it.third }.toSet()
            if (server.isEmpty()) continue
            for ((id, uid, k) in keys("= 0")) if (k in server) {
                codec.delete(tbl, id)
                sql.execSQL("DELETE FROM sync_meta WHERE uid = ?", arrayOf(uid))
            }
        }
    }

    /**
     * Úklid po starší chybě: výchozí data se po připojení čisté instalace nahrála podruhé. Smaže jen přesné kopie
     * (všechny sloupce kromě id stejné), na které nic neodkazuje; z každé skupiny jedna zůstane.
     */
    private suspend fun removeExactSeedCopies() = db.withTransaction {
        // podkategorie se porovnávají podle názvu rodiče (rodiče jsou dva různé záznamy)
        val columns = mapOf(
            "dashboard_widgets" to "t.type, t.width, t.height, t.sortOrder, t.config",
            "account_types" to "t.name, t.icon, t.fields, t.sortOrder",
            "categories" to "t.name, (SELECT p.name FROM categories p WHERE p.id = t.parentId), t.color, t.kind, t.sortOrder, t.budget, t.budgetCurrency",
        )
        // děti před rodiči: kategorie-dítě odkazuje na rodiče, smaže se dřív, pak rodič už není odkazovaný
        for (round in 0..1) for ((tbl, cols) in columns) {
            val refs = SyncSchema.REFS.flatMap { (t, m) -> m.filterValues { it == tbl }.keys.map { t to it } }
            val groups = sql.query("SELECT GROUP_CONCAT(t.id) FROM $tbl t GROUP BY $cols HAVING COUNT(*) > 1").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0).split(',').map(String::toLong).sorted()) }
            }
            for (ids in groups) {
                fun referenced(id: Long) = refs.any { (t, col) ->
                    sql.query("SELECT 1 FROM $t WHERE $col = ? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }
                }
                val keep = ids.firstOrNull(::referenced) ?: ids.first()
                for (id in ids) if (id != keep && !referenced(id)) codec.delete(tbl, id)
            }
        }
    }

    /**
     * Stejný termín potvrzený na dvou místech (úplně stejně) → jeden pohyb se smaže; smazání se pošle na server.
     * Který zůstane, rozhodne [cz.natsu.accountant.data.DoubleConfirmations] stejně na všech zařízeních.
     */
    private suspend fun mergeDoubleConfirmations() = db.withTransaction {
        val rows = sql.query(
            "SELECT t.id, m.uid, t.plannedId, t.occurrenceDate, t.kind, t.accountId, t.toAccountId, t.amount, t.toAmount, " +
                "(SELECT COUNT(*) FROM transaction_items i WHERE i.transactionId = t.id) + " +
                "(CASE WHEN t.receiptImage IS NOT NULL THEN 1 ELSE 0 END) + (CASE WHEN t.attachments != '' THEN 1 ELSE 0 END) + " +
                "(CASE WHEN t.note != '' THEN 1 ELSE 0 END) + " +
                "10 * (SELECT COUNT(*) FROM invoices v WHERE v.paymentTxId = t.id) " +
                "FROM transactions t JOIN sync_meta m ON m.tbl = 'transactions' AND m.localId = t.id AND m.deletedAt IS NULL " +
                "WHERE t.plannedId IS NOT NULL AND t.occurrenceDate IS NOT NULL AND EXISTS (SELECT 1 FROM transactions o " +
                "WHERE o.id != t.id AND o.plannedId = t.plannedId AND o.occurrenceDate = t.occurrenceDate)",
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(cz.natsu.accountant.data.DoubleConfirmations.Row(
                    c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getLong(5),
                    if (c.isNull(6)) null else c.getLong(6), c.getLong(7), if (c.isNull(8)) null else c.getLong(8), c.getInt(9),
                ))
            }
        }
        val remove = cz.natsu.accountant.data.DoubleConfirmations.toRemove(rows)
        // splátka dluhu ze smazaného dvojčete pohybu (příjem od osoby) – patří k ponechanému pohybu
        val repaySources = remove.mapNotNull { id ->
            sql.query("SELECT alias FROM transactions WHERE id = ?", arrayOf<Any>(id)).use { if (it.moveToFirst()) it.getString(0) else null }
        }.flatMap { listOf("tx:$it", "items:$it") }
        remove.forEach { codec.delete("transactions", it) }
        repaySources.forEach { src ->
            sql.query("SELECT id FROM debt_items WHERE source = ?", arrayOf<Any>(src)).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
                .forEach { codec.delete("debt_items", it) }
        }
        // Dluhy z podílů na předplatném: stejný termín potvrzený na dvou zařízeních vytvořil dluh dvakrát.
        // Zůstane ten s nejmenším uid (na všech zařízeních stejný), nezaplacené kopie bez splátek zmizí.
        val debtDupes = sql.query(
            "SELECT d.id FROM debt_items d JOIN sync_meta m ON m.tbl = 'debt_items' AND m.localId = d.id AND m.deletedAt IS NULL " +
                "WHERE d.source IS NOT NULL AND d.paid = 0 AND NOT EXISTS (SELECT 1 FROM debt_items r WHERE r.relatedItemId = d.id) " +
                "AND EXISTS (SELECT 1 FROM debt_items o JOIN sync_meta om ON om.tbl = 'debt_items' AND om.localId = o.id " +
                "AND om.deletedAt IS NULL WHERE o.id != d.id AND o.personId = d.personId AND o.source = d.source AND om.uid < m.uid)",
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        debtDupes.forEach { codec.delete("debt_items", it) }
        val merged = remove.size + debtDupes.size
        if (merged > 0) report = report.copy(merged = report.merged + merged)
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
            // vlastní odeslané změny se vrací v příští stránce (kurzor je před nimi); nejsou to stažené změny
            val fresh = page.records.filterNot { known(it) }
            if (page.records.isNotEmpty()) apply(page.records, seen.takeIf { fullResync })
            val by = report.pulledBy.toMutableMap()
            for (r in fresh) by.merge(r.collection, 1, Int::plus)
            val items = (report.pulledItems + fresh.map { SyncItem(it.collection, it.uid, it.deleted) }).takeLast(MAX_ITEMS)
            report = report.copy(pulled = report.pulled + fresh.size, pulledBy = by, pulledItems = items)
            since = if (page.hasMore) page.records.last().seq else maxOf(page.seq, page.records.lastOrNull()?.seq ?: 0)
            account.setCursor(since)
            if (!page.hasMore) break
        }
        if (fullResync) { dropUnseen(seen); files.dropUnseen(seen) }
    }

    /** Tuhle verzi záznamu už zařízení má (typicky ji samo odeslalo). */
    private fun known(ch: SyncApi.Change): Boolean = when (ch.collection) {
        SharedSync.COLLECTION -> shared?.let { ch.seq <= it.seq(ch.uid) } ?: false
        FileSync.COLLECTION -> ch.seq <= files.knownSeq(ch.uid)
        else -> meta(ch.collection, ch.uid)?.let { ch.seq <= it.serverSeq } ?: false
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
                    fail(ch, e)
                }
            }
            for ((r, id) in unresolved) codec.fixRefs(r, id)
        }
        // až po tabulkách: výběr účtů v nastavení odkazuje na uid účtů
        applyShared(changes.filter { it.collection == SharedSync.COLLECTION })
        applyFiles(changes.filter { it.collection == FileSync.COLLECTION }, seen)
    }

    private fun applyShared(changes: List<SyncApi.Change>) {
        val s = shared ?: return
        for (ch in changes.sortedBy { it.seq }) {
            if (ch.deleted || ch.data == null) continue
            try {
                val r = decrypt(ch)
                val local = s.read(ch.uid)
                val remoteWins = r.time > s.localTime(ch.uid)
                val conflicts = s.applyRemote(ch.uid, ch.seq, r.fields, r.time)
                if (conflicts.isNotEmpty()) {
                    logConflict(SharedSync.COLLECTION, ch.uid, conflicts,
                        pick(if (remoteWins) r.fields else local, conflicts), pick(if (remoteWins) local else r.fields, conflicts))
                    report = report.copy(conflicts = report.conflicts + 1)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                fail(ch, e)
            }
        }
    }

    private fun applyFiles(changes: List<SyncApi.Change>, seen: MutableSet<String>?) {
        for (ch in changes.sortedBy { it.seq }) {
            seen?.add(ch.uid)
            try {
                val fields = if (ch.deleted || ch.data == null) null else decrypt(ch).fields
                files.applyRemote(ch.uid, ch.seq, fields) { name ->
                    logConflict(FileSync.COLLECTION, ch.uid, setOf(name), "verze z jiného zařízení", "verze z tohoto zařízení")
                    report = report.copy(conflicts = report.conflicts + 1)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                fail(ch, e)
            }
        }
    }

    // ---------- soubory ----------

    private fun downloadFiles() {
        val n = files.download(api, vault, mk)
        report = report.copy(filesDown = report.filesDown + n)
    }

    /** Nahraje nové a změněné soubory (šifrovaný blob + záznam v „files“) a odešle smazání. */
    private suspend fun pushFiles() {
        if (!mediaAllowed()) return
        val (uploads, removals) = files.scan(mk)
        if (uploads.isEmpty() && removals.isEmpty()) return
        val onServer = if (uploads.isEmpty()) emptySet() else api.listBlobs(vault).toMutableSet()
        class Sent(val item: SyncApi.PushItem, val done: (Long) -> Unit)
        val sent = ArrayList<Sent>()
        for (u in uploads) {
            val data = runCatching { u.file.readBytes() }.getOrNull() ?: continue
            val mtime = u.file.lastModified()
            val (fid, blob) = CryptoV1.sealFile(mk, data)
            if (fid !in onServer) {
                try {
                    api.putBlob(vault, fid, blob)
                } catch (e: ApiException) {
                    // server nepřijímá soubory (jen data): soubory přeskočit, data se synchronizují dál
                    if (e.code == "files_disabled") return
                    // příliš velký soubor nebo plná kvóta: ostatní soubory i data pokračují
                    if (e.status != 413) throw e
                    fail(FileSync.COLLECTION, u.uid, "soubor ${u.file.name} je moc velký nebo je na serveru plná kvóta")
                    continue
                }
                (onServer as MutableSet).add(fid)
                report = report.copy(filesUp = report.filesUp + 1)
            }
            val plain = codec.encode(RecordCodec.Record(FileSync.COLLECTION, u.uid, mtime, files.fields(u.file.name, fid, data.size.toLong())))
            sent += Sent(SyncApi.PushItem(FileSync.COLLECTION, u.uid, u.baseSeq, false,
                CryptoV1.sealRecord(mk, vault, FileSync.COLLECTION, u.uid, plain))) { seq ->
                files.uploaded(u, fid, seq, data.size.toLong(), mtime)
                if (u.oldFid != fid && files.orphan(u.oldFid)) runCatching { api.deleteBlob(vault, u.oldFid!!) }
            }
        }
        for (r in removals) {
            sent += Sent(SyncApi.PushItem(FileSync.COLLECTION, r.row.uid, r.row.seq, true, null)) {
                files.removed(r.row)
                if (files.orphan(r.row.fid)) runCatching { api.deleteBlob(vault, r.row.fid!!) }
            }
        }
        for (batch in sent.chunked(PUSH_BATCH)) {
            val res = api.push(vault, batch.map { it.item })
            for (s in batch) res.accepted[api.key(s.item.collection, s.item.uid)]?.let(s.done)
            report = report.copy(pushed = report.pushed + res.accepted.size)
            for (gone in res.conflicts.filter { it.seq == 0L }) files.resetSeq(gone.uid)
            applyFiles(res.conflicts.filter { it.seq > 0 }, null)
        }
    }

    /** Stáhne jeden soubor hned (otevření účtenky, která ještě není v telefonu). */
    suspend fun fetchFile(path: String): Boolean {
        val f = File(path)
        if (f.isFile) return true
        if (!account.isLoggedIn || f.parentFile?.canonicalPath != receiptsDir.canonicalPath) return false
        val row = files.row(f.name) ?: return false
        return runCatching { serverCall { api -> files.fetch(api, vault, mk, row) } }.getOrDefault(false)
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
                    keepChildren(ch.collection, m.localId)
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
                } else {
                    writeClean(remote, ch.seq, remoteJson, unresolved)
                    if (m.dirty) restoreChildren(ch.collection, ch.uid, m.deletedAt, unresolved)
                }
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
                codec.renamed.remove(ch.uid) // zůstává dirty i tak
                // sloučená verze je nová lokální změna: zůstává dirty, základ = verze ze serveru
                sql.execSQL("UPDATE sync_meta SET serverSeq = ?, base = ?, dirty = 1 WHERE uid = ?",
                    arrayOf<Any>(ch.seq, remoteJson, ch.uid))
            }
        }
    }

    /** Zachovaný záznam si nechá i svoje podřízené: označí se jako upravené, takže jejich smazání odjinud neplatí a odešlou se znovu. */
    private fun keepChildren(table: String, localId: Long) {
        for ((child, col) in SyncSchema.CHILDREN[table].orEmpty()) {
            val ids = sql.query("SELECT id FROM $child WHERE $col = ?", arrayOf<Any>(localId)).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            for (id in ids) {
                sql.execSQL("UPDATE sync_meta SET dirty = 1, updatedAt = ? WHERE tbl = ? AND localId = ?", arrayOf<Any>(System.currentTimeMillis(), child, id))
                keepChildren(child, id)
            }
        }
    }

    /** Rodič se vrátil (úprava odjinud je novější než zdejší smazání): vrátit i podřízené smazané spolu s ním, z poslední společné verze. */
    private fun restoreChildren(table: String, uid: String, deletedAt: Long, unresolved: MutableList<Pair<RecordCodec.Record, Long>>) {
        class Gone(val uid: String, val deletedAt: Long, val dirty: Boolean, val seq: Long, val base: String)
        for ((child, col) in SyncSchema.CHILDREN[table].orEmpty()) {
            val gone = sql.query(
                "SELECT uid, deletedAt, dirty, serverSeq, base FROM sync_meta WHERE tbl = ? AND ABS(deletedAt - ?) <= ? AND base LIKE ?",
                arrayOf<Any>(child, deletedAt, SyncSchema.DELETED_TOGETHER_MS, "%$uid%"),
            ).use { c -> buildList { while (c.moveToNext()) add(Gone(c.getString(0), c.getLong(1), c.getInt(2) == 1, c.getLong(3), c.getString(4))) } }
            for (g in gone) {
                val r = codec.decode(child, g.uid, g.base.encodeToByteArray())
                if ((r.fields[col] as? kotlinx.serialization.json.JsonPrimitive)?.content != uid) continue
                writeClean(r, g.seq, g.base, unresolved)
                // smazání už na serveru je → poslat záznam znovu
                if (!g.dirty) sql.execSQL("UPDATE sync_meta SET dirty = 1 WHERE uid = ?", arrayOf(g.uid))
                restoreChildren(child, g.uid, g.deletedAt, unresolved)
            }
        }
    }

    private fun pick(fields: Map<String, JsonElement>, keys: Set<String>) = JsonObject(fields.filterKeys { it in keys }).toString()

    private fun writeClean(r: RecordCodec.Record, seq: Long, json: String, unresolved: MutableList<Pair<RecordCodec.Record, Long>>) {
        if (codec.write(r, unresolved) == null) {
            val title = listOf("title", "name", "alias", "number").firstNotNullOfOrNull { k ->
                (r.fields[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
            }
            fail(r.table, r.uid, cz.natsu.accountant.sync.SyncErrors.reason(codec.lastError), title)
            return
        }
        clean(r.uid, seq, json)
        // přejmenované ID poslat zpět, ať ho mají všechna zařízení stejné
        if (codec.renamed.remove(r.uid)) sql.execSQL("UPDATE sync_meta SET dirty = 1 WHERE uid = ?", arrayOf(r.uid))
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

    /** Sdílená nastavení: jeden záznam na položku, odesílá se, když se liší od poslední verze ze serveru. */
    private suspend fun pushShared(): Int {
        val s = shared ?: return 0
        val items = SharedSync.UIDS.filter { s.isDirty(it) }.map { uid ->
            val fields = s.outgoing(uid)
            Triple(uid, fields, SyncApi.PushItem(SharedSync.COLLECTION, uid, s.seq(uid), false,
                CryptoV1.sealRecord(mk, vault, SharedSync.COLLECTION, uid,
                    codec.encode(RecordCodec.Record(SharedSync.COLLECTION, uid, maxOf(s.localTime(uid), 1), fields)))))
        }
        if (items.isEmpty()) return 0
        val res = api.push(vault, items.map { it.third })
        for ((uid, fields, item) in items) {
            val seq = res.accepted[api.key(item.collection, uid)] ?: continue
            s.accepted(uid, seq, fields)
        }
        report = report.copy(pushed = report.pushed + res.accepted.size)
        applyShared(res.conflicts.filter { it.seq > 0 })
        return res.conflicts.size
    }

    private suspend fun push() {
        for (i in 0 until 5) if (pushShared() == 0) break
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
                        // u smazaného zůstane poslední verze: může se vrátit s rodičem (restoreChildren)
                        sql.execSQL("UPDATE sync_meta SET serverSeq = ?, base = COALESCE(?, base) WHERE uid = ?", arrayOf<Any?>(seq, sent[p.uid], p.uid))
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
