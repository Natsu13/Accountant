package cz.natsu.accountant.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Metadata pro synchronizaci (docs/sync-design.md, etapa D).
 *
 * Entity a DAO zůstávají beze změny: ke každému řádku synchronizovaných tabulek vede tabulka `sync_meta`
 * trvalé `uid`, čas poslední změny a čas smazání (tombstone). Udržují ji SQLite triggery, takže
 * se zachytí každý zápis včetně kaskádového mazání. `dirty = 1` = změna čeká na odeslání;
 * synchronizace ho po odeslání nebo po zapsání změn ze serveru vynuluje.
 *
 * Room tabulku ani triggery nezná a nekontroluje je; vytváří se v migraci 20→21 a při založení nové DB.
 */
object SyncMeta {
    /** Synchronizované tabulky. `rate_history` ne: je to cache kurzů ČNB, dá se stáhnout znovu. */
    val TABLES = listOf(
        "account_types", "accounts", "transactions", "transaction_items", "categories",
        "persons", "debt_items", "debt_sub_items", "debt_history", "debt_imports",
        "planned", "planned_sub_items", "planned_exceptions", "planned_price_changes",
        "notes", "dashboard_widgets", "goals",
    )

    private const val NOW = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    /** UUID v4 v čistém SQL (randomblob se vyhodnotí pro každý řádek zvlášť). */
    private const val UUID = "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || " +
        "substr(lower(hex(randomblob(2))), 2) || '-' || substr('89ab', 1 + (abs(random()) % 4), 1) || " +
        "substr(lower(hex(randomblob(2))), 2) || '-' || lower(hex(randomblob(6)))"

    /** Idempotentní: vytvoří tabulku, triggery a doplní metadata řádkům, které je ještě nemají. */
    fun install(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS sync_meta (
                tbl TEXT NOT NULL, localId INTEGER NOT NULL, uid TEXT NOT NULL,
                updatedAt INTEGER NOT NULL, deletedAt INTEGER, dirty INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY (tbl, localId))"""
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_sync_meta_uid ON sync_meta (uid)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_meta_dirty ON sync_meta (dirty)")
        for (t in TABLES) {
            // minSdk 26 = SQLite 3.18, bez UPSERT → INSERT OR IGNORE + UPDATE.
            // REPLACE (stejné id) zachová uid; AUTOINCREMENT zaručí, že nový záznam nedostane id smazaného.
            db.execSQL(
                """CREATE TRIGGER IF NOT EXISTS sync_ins_$t AFTER INSERT ON $t BEGIN
                    INSERT OR IGNORE INTO sync_meta (tbl, localId, uid, updatedAt, deletedAt, dirty)
                        VALUES ('$t', NEW.id, $UUID, $NOW, NULL, 1);
                    UPDATE sync_meta SET updatedAt = $NOW, deletedAt = NULL, dirty = 1
                        WHERE tbl = '$t' AND localId = NEW.id;
                END"""
            )
            db.execSQL(
                """CREATE TRIGGER IF NOT EXISTS sync_upd_$t AFTER UPDATE ON $t BEGIN
                    UPDATE sync_meta SET updatedAt = $NOW, dirty = 1 WHERE tbl = '$t' AND localId = NEW.id;
                END"""
            )
            db.execSQL(
                """CREATE TRIGGER IF NOT EXISTS sync_del_$t AFTER DELETE ON $t BEGIN
                    UPDATE sync_meta SET updatedAt = $NOW, deletedAt = $NOW, dirty = 1
                        WHERE tbl = '$t' AND localId = OLD.id;
                END"""
            )
            db.execSQL(
                """INSERT OR IGNORE INTO sync_meta (tbl, localId, uid, updatedAt, deletedAt, dirty)
                    SELECT '$t', id, $UUID, $NOW, NULL, 1 FROM $t"""
            )
        }
    }

    val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) = install(db)
    }
}
