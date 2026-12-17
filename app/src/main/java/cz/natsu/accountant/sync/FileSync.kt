package cz.natsu.accountant.sync

import androidx.sqlite.db.SupportSQLiteDatabase
import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Soubory ve složce účtenek (fotky, přílohy, importy dluhů a jejich doprovodné soubory).
 *
 * Obsah jde na server jako šifrovaný blob s id podle obsahu (CryptoV1.fileId), takže stejný soubor se
 * nahraje jen jednou. Ke každému názvu souboru patří záznam v kolekci „files“ (uid odvozené z názvu klíčem
 * trezoru, server název nezná) s polem name, fid a size. Stav v telefonu drží tabulka sync_files:
 * present = soubor odpovídá fid (je stažený / nahraný), size+mtime slouží k rychlému poznání změny.
 */
class FileSync(private val sql: SupportSQLiteDatabase, private val dir: File) {

    companion object {
        const val COLLECTION = "files"

        fun install(db: SupportSQLiteDatabase) = db.execSQL(
            """CREATE TABLE IF NOT EXISTS sync_files (
                name TEXT PRIMARY KEY NOT NULL, uid TEXT NOT NULL, fid TEXT, seq INTEGER NOT NULL DEFAULT 0,
                size INTEGER NOT NULL DEFAULT 0, mtime INTEGER NOT NULL DEFAULT 0, present INTEGER NOT NULL DEFAULT 0)"""
        )

        /** Uid záznamu podle názvu souboru: stejné na všech zařízeních, z uid se název nepozná. */
        fun uidFor(mk: ByteArray, name: String): String {
            val h = CryptoV1.fileId(mk, "name:$name".encodeToByteArray()).substring(0, 32).toCharArray()
            h[12] = '4' // tvar UUID v4 (server kontroluje formát)
            h[16] = "89ab"[h[16].digitToInt(16) and 3]
            val s = String(h)
            return "${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}"
        }

        private fun skip(f: File) = !f.isFile || f.name.startsWith(".") || f.name.endsWith(".tmp")
    }

    class Row(val name: String, val uid: String, val fid: String?, val seq: Long, val size: Long, val mtime: Long, val present: Boolean)

    private fun rows(where: String = "1", vararg args: Any): List<Row> =
        sql.query("SELECT name, uid, fid, seq, size, mtime, present FROM sync_files WHERE $where", args).use { c ->
            buildList {
                while (c.moveToNext()) add(Row(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getString(2),
                    c.getLong(3), c.getLong(4), c.getLong(5), c.getInt(6) == 1))
            }
        }

    fun row(name: String) = rows("name = ?", name).firstOrNull()
    private fun rowByUid(uid: String) = rows("uid = ?", uid).firstOrNull()
    fun knownSeq(uid: String): Long = rowByUid(uid)?.seq ?: 0

    private fun save(name: String, uid: String, fid: String?, seq: Long, size: Long, mtime: Long, present: Boolean) =
        sql.execSQL("INSERT OR REPLACE INTO sync_files (name, uid, fid, seq, size, mtime, present) VALUES (?,?,?,?,?,?,?)",
            arrayOf<Any?>(name, uid, fid, seq, size, mtime, if (present) 1 else 0))

    fun reset() = sql.execSQL("DELETE FROM sync_files")

    /** Soubor odpovídá poslednímu známému stavu (nezměněný od nahrání nebo stažení). */
    private fun unchanged(f: File, r: Row) = r.present && f.isFile && f.length() == r.size && f.lastModified() == r.mtime

    // ---------- ze serveru ----------

    /** Změna seznamu souborů ze serveru. Obsah se stáhne až v [download] (nebo při otevření). */
    fun applyRemote(uid: String, seq: Long, fields: Map<String, JsonElement>?, onConflict: (String) -> Unit) {
        val old = rowByUid(uid)
        if (old != null && seq <= old.seq) return
        if (fields == null) { // smazáno jinde
            if (old == null) return
            val f = File(dir, old.name)
            if (!f.exists() || unchanged(f, old)) {
                f.delete()
                sql.execSQL("DELETE FROM sync_files WHERE name = ?", arrayOf(old.name))
            } else {
                // tady mezitím změněný soubor vyhrává a nahraje se znovu jako nový
                save(old.name, old.uid, old.fid, 0, 0, 0, false)
                onConflict(old.name)
            }
            return
        }
        val name = fields["name"]?.jsonPrimitive?.content?.let { File(it).name } ?: return
        val fid = fields["fid"]?.jsonPrimitive?.content ?: return
        val size = fields["size"]?.jsonPrimitive?.longOrNull ?: 0
        val f = File(dir, name)
        val r = row(name)
        when {
            r?.fid == fid && f.isFile -> save(name, uid, fid, seq, r.size, r.mtime, r.present)
            r != null && f.isFile && !unchanged(f, r) -> {
                // obě strany změnily stejný soubor: vyhrává server, lokální verze se přepíše při stažení
                onConflict(name)
                save(name, uid, fid, seq, size, 0, false)
            }
            else -> save(name, uid, fid, seq, size, 0, false)
        }
    }

    /** Stáhne chybějící soubory (nejvýš [maxFiles]); vrací počet stažených. */
    fun download(api: SyncApi, vault: String, mk: ByteArray, maxFiles: Int = Int.MAX_VALUE): Int {
        var n = 0
        for (r in rows("present = 0 AND fid IS NOT NULL AND seq > 0")) {
            if (n >= maxFiles) break
            if (fetch(api, vault, mk, r)) n++
        }
        return n
    }

    fun fetch(api: SyncApi, vault: String, mk: ByteArray, r: Row): Boolean {
        val fid = r.fid ?: return false
        val data = CryptoV1.openFile(mk, fid, api.getBlob(vault, fid))
        dir.mkdirs()
        val tmp = File(dir, ".${r.name}.tmp")
        tmp.writeBytes(data)
        val f = File(dir, r.name)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        save(r.name, r.uid, fid, r.seq, f.length(), f.lastModified(), true)
        return true
    }

    // ---------- na server ----------

    class Upload(val file: File, val uid: String, val baseSeq: Long, val oldFid: String?)
    class Removal(val row: Row)

    /** Co je potřeba odeslat: nové a změněné soubory, smazané soubory. Mění jen řádky, kde se obsah nezměnil. */
    fun scan(mk: ByteArray): Pair<List<Upload>, List<Removal>> {
        val uploads = ArrayList<Upload>()
        val known = rows().associateBy { it.name }
        for (f in dir.listFiles().orEmpty()) {
            if (skip(f)) continue
            val r = known[f.name]
            if (r != null && unchanged(f, r)) continue
            // ještě nestažená novější verze ze serveru: lokální soubor je starý, nic neposílat
            if (r != null && !r.present && r.seq > 0) continue
            val fid = CryptoV1.fileId(mk, f.readBytes())
            if (r != null && r.fid == fid) {
                save(r.name, r.uid, fid, r.seq, f.length(), f.lastModified(), true)
                if (r.seq > 0) continue
            }
            uploads += Upload(f, r?.uid ?: uidFor(mk, f.name), r?.seq ?: 0, r?.fid)
        }
        val removals = rows("present = 1").filter { !File(dir, it.name).exists() }.mapNotNull { r ->
            if (r.seq == 0L) { sql.execSQL("DELETE FROM sync_files WHERE name = ?", arrayOf(r.name)); null } else Removal(r)
        }
        return uploads to removals
    }

    /** Přibližný počet souborů k odeslání (bez počítání otisků). */
    fun pendingCount(): Int {
        val known = rows().associateBy { it.name }
        val changed = dir.listFiles().orEmpty().count { f -> !skip(f) && known[f.name].let { it == null || (it.present && !unchanged(f, it)) || it.seq == 0L } }
        return changed + known.values.count { it.present && it.seq > 0 && !File(dir, it.name).exists() }
    }

    fun fields(name: String, fid: String, size: Long): Map<String, JsonElement> =
        mapOf("name" to JsonPrimitive(name), "fid" to JsonPrimitive(fid), "size" to JsonPrimitive(size))

    fun uploaded(u: Upload, fid: String, seq: Long, size: Long, mtime: Long) = save(u.file.name, u.uid, fid, seq, size, mtime, true)

    /** Server záznam nezná: poslat znovu jako nový. */
    fun resetSeq(uid: String) = sql.execSQL("UPDATE sync_files SET seq = 0 WHERE uid = ?", arrayOf(uid))

    fun removed(r: Row) = sql.execSQL("DELETE FROM sync_files WHERE name = ?", arrayOf(r.name))

    /** Blob, na který už žádný soubor neodkazuje (jde smazat ze serveru). */
    fun orphan(fid: String?): Boolean =
        fid != null && sql.query("SELECT COUNT(*) FROM sync_files WHERE fid = ?", arrayOf(fid)).use { it.moveToFirst(); it.getInt(0) } == 0

    /** Po úplném stažení: soubory, které server nezná, se pošlou znovu (nebo zapomenou, když tu nejsou). */
    fun dropUnseen(seen: Set<String>) {
        for (r in rows("seq > 0")) {
            if (r.uid in seen) continue
            if (r.present) save(r.name, r.uid, r.fid, 0, r.size, r.mtime, true)
            else sql.execSQL("DELETE FROM sync_files WHERE name = ?", arrayOf(r.name))
        }
    }
}
