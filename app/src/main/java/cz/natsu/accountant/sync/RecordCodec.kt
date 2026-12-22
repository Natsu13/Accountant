package cz.natsu.accountant.sync

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Převod řádku tabulky na přenosný JSON a zpět. Přenosný tvar nemá lokální `id`, odkazy jsou `uid`
 * a soubory jen názvy. Formát záznamu: `{"v":1,"t":<čas změny ms>,"f":{sloupec: hodnota}}`.
 */
class RecordCodec(private val db: SupportSQLiteDatabase, private val receiptsDir: File) {

    class Record(val table: String, val uid: String, val time: Long, val fields: Map<String, JsonElement>)

    private val json = Json

    companion object {
        /** Tabulky s unikátním sloupcem alias (ID pro výpočty). */
        val UNIQUE_ALIAS = setOf("accounts", "transactions", "planned", "persons")
        /** Tabulky s unikátním klíčem z více sloupců: kolize se sloučí ([mergeUnique]). */
        val UNIQUE_KEYS = mapOf("planned_exceptions" to listOf("plannedId", "occurrenceDate"))
    }

    // ---------- uid ↔ lokální id ----------

    fun uidOf(table: String, localId: Long): String? =
        db.query("SELECT uid FROM sync_meta WHERE tbl = ? AND localId = ?", arrayOf<Any>(table, localId))
            .use { if (it.moveToFirst()) it.getString(0) else null }

    /** Lokální id živého (nesmazaného) řádku s daným uid. */
    fun localIdOf(table: String, uid: String): Long? =
        db.query("SELECT localId FROM sync_meta WHERE tbl = ? AND uid = ? AND deletedAt IS NULL", arrayOf<Any>(table, uid))
            .use { if (it.moveToFirst()) it.getLong(0) else null }

    // ---------- řádek → JSON ----------

    fun read(table: String, localId: Long): Map<String, JsonElement>? =
        db.query("SELECT * FROM $table WHERE id = ?", arrayOf<Any>(localId)).use { c ->
            if (!c.moveToFirst()) return null
            val out = LinkedHashMap<String, JsonElement>()
            for (i in 0 until c.columnCount) {
                val name = c.getColumnName(i)
                if (name == "id") continue
                out[name] = exportValue(table, name, cell(c, i))
            }
            out
        }

    private fun cell(c: Cursor, i: Int): JsonElement = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> JsonNull
        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
        else -> JsonPrimitive(c.getString(i))
    }

    private fun exportValue(table: String, col: String, v: JsonElement): JsonElement {
        if (v is JsonNull) return v
        SyncSchema.REFS[table]?.get(col)?.let { target ->
            val id = v.jsonPrimitive.longOrNull ?: return JsonNull
            return uidOf(target, id)?.let(::JsonPrimitive) ?: JsonNull
        }
        if (col in SyncSchema.FILE_COLUMNS[table].orEmpty()) return JsonPrimitive(File(v.jsonPrimitive.content).name)
        if (col in SyncSchema.FILE_LIST_COLUMNS[table].orEmpty()) {
            return JsonPrimitive(v.jsonPrimitive.content.lines().filter { it.isNotBlank() }.joinToString("\n") { File(it).name })
        }
        if (table == "dashboard_widgets" && col == "config") return JsonPrimitive(mapConfig(v.jsonPrimitive.content, export = true))
        return v
    }

    private fun mapConfig(text: String, export: Boolean): String {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return text
        val out = obj.mapValues { (k, v) ->
            // Výběr účtů dlaždice: v telefonu „ids:1,2“ (místní id), v záznamu „uids:…“
            if (k == "accounts") {
                val s = (v as? JsonPrimitive)?.content ?: return@mapValues v
                return@mapValues JsonPrimitive(when {
                    export && s.startsWith("ids:") ->
                        "uids:" + s.removePrefix("ids:").split(',').mapNotNull { it.toLongOrNull()?.let { id -> uidOf("accounts", id) } }.joinToString(",")
                    !export && s.startsWith("uids:") ->
                        "ids:" + s.removePrefix("uids:").split(',').mapNotNull { localIdOf("accounts", it) }.joinToString(",")
                    else -> s
                })
            }
            val target = SyncSchema.WIDGET_CONFIG_REFS[k] ?: return@mapValues v
            val s = (v as? JsonPrimitive)?.content ?: return@mapValues v
            val mapped = if (export) s.toLongOrNull()?.let { uidOf(target, it) } else localIdOf(target, s)?.toString()
            mapped?.let(::JsonPrimitive) ?: JsonNull
        }.filterValues { it !is JsonNull }
        return JsonObject(out).toString()
    }

    fun encode(r: Record): ByteArray =
        JsonObject(mapOf("v" to JsonPrimitive(1), "t" to JsonPrimitive(r.time), "f" to JsonObject(r.fields)))
            .toString().encodeToByteArray()

    fun decode(table: String, uid: String, bytes: ByteArray): Record {
        val o = json.parseToJsonElement(bytes.decodeToString()).jsonObject
        val v = o["v"]?.jsonPrimitive?.longOrNull ?: 0
        if (v != 1L) throw IllegalStateException("neznámá verze záznamu $v")
        return Record(table, uid, o["t"]?.jsonPrimitive?.longOrNull ?: 0, o.getValue("f").jsonObject)
    }

    // ---------- JSON → řádek ----------

    /** Sloupce tabulky v lokální DB (záznam ze serveru může mít víc polí z novější verze aplikace). */
    private val columns = HashMap<String, Map<String, Pair<String, Boolean>>>()

    private fun columnsOf(table: String) = columns.getOrPut(table) {
        db.query("PRAGMA table_info($table)").use { c ->
            buildMap {
                while (c.moveToNext()) put(
                    c.getString(c.getColumnIndexOrThrow("name")),
                    c.getString(c.getColumnIndexOrThrow("type")).uppercase() to (c.getInt(c.getColumnIndexOrThrow("notnull")) == 1),
                )
            }
        }
    }

    fun columnNames(table: String): Set<String> = columnsOf(table).keys

    /** Doplní do řádku jen sloupce [cols] ze záznamu ze serveru; řádek, který už v nich něco má, nechá být. Vrací, jestli zapsal. */
    fun fillNew(r: Record, localId: Long, cols: Set<String>): Boolean {
        val values = r.fields.filterKeys { it in cols }.filterValues { it !is JsonNull }
        if (values.isEmpty()) return false
        val own = read(r.table, localId) ?: return false
        if (cols.any { c -> own[c]?.let { it !is JsonNull && it.jsonPrimitive.content !in setOf("", "0") } == true }) return false
        val cv = ContentValues()
        for ((col, value) in values) {
            val target = SyncSchema.REFS[r.table]?.get(col)
            if (target != null) cv.put(col, localIdOf(target, value.jsonPrimitive.content) ?: continue)
            else put(cv, col, importValue(r.table, col, value), columnsOf(r.table).getValue(col).first)
        }
        return cv.size() > 0 && db.update(r.table, SQLiteDatabase.CONFLICT_ABORT, cv, "id = ?", arrayOf(localId)) > 0
    }

    /**
     * Zapíše záznam do tabulky (vloží nebo přepíše). Odkaz na řádek, který lokálně ještě není,
     * se dočasně vynechá a vrátí se v [unresolved] — doplní se druhým průchodem.
     * Vrací lokální id, nebo null, když řádek nejde zapsat (chybí povinný rodič).
     */
    /** Hláška poslední chyby [write] (pro důvod v historii syncu). */
    var lastError: String? = null

    fun write(r: Record, unresolved: MutableList<Pair<Record, Long>>): Long? {
        val cols = columnsOf(r.table)
        val cv = ContentValues()
        var missing = false
        for ((col, value) in r.fields) {
            val (type, notNull) = cols[col] ?: continue
            if (col == "id") continue
            val target = SyncSchema.REFS[r.table]?.get(col)
            if (target != null && value !is JsonNull) {
                val id = localIdOf(target, value.jsonPrimitive.content)
                if (id == null) {
                    missing = true
                    if (notNull) cv.put(col, 0L) else cv.putNull(col)
                } else cv.put(col, id)
                continue
            }
            put(cv, col, importValue(r.table, col, value), type)
        }
        val existing = localIdOf(r.table, r.uid)
        if (r.table in UNIQUE_ALIAS) resolveAlias(r, cv, existing)
        if (existing == null) mergeUnique(r, cv)?.let { id ->
            if (missing) unresolved += r to id
            return id
        }
        val id = try {
            if (existing != null) {
                db.update(r.table, SQLiteDatabase.CONFLICT_ABORT, cv, "id = ?", arrayOf(existing))
                existing
            } else {
                // uid mohl patřit dřív smazanému řádku → uvolnit ho pro nový řádek
                db.delete("sync_meta", "uid = ? AND deletedAt IS NOT NULL", arrayOf(r.uid))
                val newId = db.insert(r.table, SQLiteDatabase.CONFLICT_ABORT, cv)
                db.execSQL("UPDATE sync_meta SET uid = ? WHERE tbl = ? AND localId = ?", arrayOf<Any>(r.uid, r.table, newId))
                newId
            }
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            lastError = e.message
            return null // např. chybí povinný rodič (smazaný na serveru)
        }
        if (missing) unresolved += r to id
        return id
    }

    /** uid stažených záznamů, kterým se při zápisu změnilo ID (alias): je potřeba je poslat zpět na server. */
    val renamed = HashSet<String>()

    /**
     * Stejné ID (alias) mají dva různé záznamy – např. dvě zařízení potvrdila stejný termín a obě navrhla
     * `kickstarter_20261217`. Přejmenuje se ten s větším uid, na všech zařízeních stejně, takže se shodnou.
     */
    private fun resolveAlias(r: Record, cv: ContentValues, existing: Long?) {
        val alias = cv.getAsString("alias") ?: return
        val holder = db.query("SELECT id FROM ${r.table} WHERE alias = ? AND id != ?", arrayOf<Any>(alias, existing ?: -1L))
            .use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
        val free = generateSequence(2) { it + 1 }.map { "${alias}_$it" }.first { a ->
            db.query("SELECT 1 FROM ${r.table} WHERE alias = ?", arrayOf<Any>(a)).use { !it.moveToFirst() }
        }
        val holderUid = uidOf(r.table, holder)
        if (holderUid != null && holderUid < r.uid) {
            cv.put("alias", free)
            renamed += r.uid
        } else {
            // přejmenuje se lokální záznam; trigger ho označí k odeslání
            db.execSQL("UPDATE ${r.table} SET alias = ? WHERE id = ?", arrayOf<Any>(free, holder))
        }
    }

    /**
     * Stejný unikátní klíč ze dvou zařízení (např. výjimka téhož termínu): sloučí se do jednoho řádku.
     * Na všech zařízeních stejně: zůstane uid menší, hodnoty novější verze; druhé uid se smaže i na serveru.
     * Vrací lokální id sloučeného řádku, nebo null, když ke kolizi nedošlo.
     */
    private fun mergeUnique(r: Record, cv: ContentValues): Long? {
        val keys = UNIQUE_KEYS[r.table] ?: return null
        if (keys.any { cv.get(it) == null }) return null
        val holder = db.query("SELECT id FROM ${r.table} WHERE " + keys.joinToString(" AND ") { "$it = ?" },
            keys.map { cv.get(it) }.toTypedArray()).use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
        class Meta(val uid: String, val updatedAt: Long, val serverSeq: Long)
        val m = db.query("SELECT uid, updatedAt, serverSeq FROM sync_meta WHERE tbl = ? AND localId = ?", arrayOf<Any>(r.table, holder))
            .use { if (it.moveToFirst()) Meta(it.getString(0), it.getLong(1), it.getLong(2)) else null } ?: return null
        val remoteNewer = r.time > m.updatedAt
        if (remoteNewer) db.update(r.table, SQLiteDatabase.CONFLICT_ABORT, cv, "id = ?", arrayOf(holder))
        fun tombstone(uid: String, serverSeq: Long) {
            val fake = db.query("SELECT MIN(0, IFNULL(MIN(localId), 0)) - 1 FROM sync_meta WHERE tbl = ?", arrayOf(r.table))
                .use { it.moveToFirst(); it.getLong(0) }
            db.execSQL("INSERT INTO sync_meta (tbl, localId, uid, updatedAt, deletedAt, dirty, serverSeq) VALUES (?, ?, ?, ?, ?, 1, ?)",
                arrayOf<Any>(r.table, fake, uid, System.currentTimeMillis(), System.currentTimeMillis(), serverSeq))
        }
        db.delete("sync_meta", "uid = ? AND deletedAt IS NOT NULL", arrayOf(r.uid))
        if (m.uid < r.uid) {
            // zůstává lokální uid; stažené se smaže i na serveru (serverSeq doplní clean, renamed ho znovu označí k odeslání)
            tombstone(r.uid, 0)
        } else {
            // zůstává stažené uid: řádek ho převezme, lokální uid se na serveru smaže
            db.execSQL("UPDATE sync_meta SET uid = ? WHERE tbl = ? AND localId = ?", arrayOf<Any>(r.uid, r.table, holder))
            if (m.serverSeq > 0) tombstone(m.uid, m.serverSeq)
            if (remoteNewer) return holder
        }
        renamed += r.uid
        return holder
    }

    /** Druhý průchod: doplní odkazy na řádky, které přišly později ve stejné dávce. */
    fun fixRefs(r: Record, localId: Long) {
        val cv = ContentValues()
        SyncSchema.REFS[r.table].orEmpty().forEach { (col, target) ->
            val v = r.fields[col] ?: return@forEach
            if (v is JsonNull) return@forEach
            localIdOf(target, v.jsonPrimitive.content)?.let { cv.put(col, it) }
        }
        if (cv.size() > 0) db.update(r.table, SQLiteDatabase.CONFLICT_IGNORE, cv, "id = ?", arrayOf(localId))
    }

    private fun importValue(table: String, col: String, v: JsonElement): JsonElement {
        if (v is JsonNull) return v
        val s = v.jsonPrimitive.content
        if (col in SyncSchema.FILE_COLUMNS[table].orEmpty()) return JsonPrimitive(File(receiptsDir, File(s).name).absolutePath)
        if (col in SyncSchema.FILE_LIST_COLUMNS[table].orEmpty()) {
            return JsonPrimitive(s.lines().filter { it.isNotBlank() }.joinToString("\n") { File(receiptsDir, File(it).name).absolutePath })
        }
        if (table == "dashboard_widgets" && col == "config") return JsonPrimitive(mapConfig(s, export = false))
        return v
    }

    private fun put(cv: ContentValues, col: String, v: JsonElement, type: String) {
        if (v is JsonNull) { cv.putNull(col); return }
        val p = v.jsonPrimitive
        when {
            type.contains("INT") -> p.longOrNull?.let { cv.put(col, it) } ?: p.booleanOrNull?.let { cv.put(col, if (it) 1L else 0L) }
                ?: cv.put(col, p.content)
            type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB") -> p.doubleOrNull?.let { cv.put(col, it) }
                ?: cv.putNull(col)
            else -> cv.put(col, p.content)
        }
    }

    fun delete(table: String, localId: Long) {
        db.delete(table, "id = ?", arrayOf(localId))
    }
}
