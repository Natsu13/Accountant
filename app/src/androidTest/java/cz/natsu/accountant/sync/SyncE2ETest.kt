package cz.natsu.accountant.sync

import android.content.ContentValues
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.natsu.accountant.data.AppDatabase
import cz.natsu.accountant.data.SyncMeta
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Dvě „zařízení“ (dvě databáze v paměti) synchronizují přes skutečný server.
 * Spuštění: server v režimu multi/open na počítači a `-e syncServer http://10.0.2.2:8797`.
 */
@RunWith(AndroidJUnit4::class)
class SyncE2ETest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val server = InstrumentationRegistry.getArguments().getString("syncServer")

    private inner class Device(name: String, withShared: Boolean = false) {
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) = SyncMeta.install(db)
            }).build()
        val account = SyncAccount(ctx, "sync_test_$name").also { it.clear() }
        val dir = File(ctx.cacheDir, "sync_test_$name").apply { deleteRecursively(); mkdirs() }
        val settings = cz.natsu.accountant.settings.SettingsRepository(ctx, "sync_test_settings_$name").also { it.replaceAll(emptyMap()) }
        val notices = cz.natsu.accountant.notify.BankNoticeStore(ctx, "sync_test_notices_$name").also { it.update { cz.natsu.accountant.notify.NoticeConfig() } }
        val shopping = cz.natsu.accountant.data.ShoppingStore(ctx, "sync_test_shopping_$name").also { it.update { cz.natsu.accountant.data.ShoppingData() } }
        val shared = SharedSync(ctx, settings, notices, "sync_test_shared_$name", shopping).also { it.reset() }
        val engine = SyncEngine(db, account, dir, shared = shared.takeIf { withShared })
        val auth = SyncAuth(account)
        val sql get() = db.openHelper.writableDatabase

        fun insert(table: String, vararg kv: Pair<String, Any?>): Long {
            val cv = ContentValues()
            kv.forEach { (k, v) ->
                when (v) {
                    null -> cv.putNull(k); is Long -> cv.put(k, v); is Int -> cv.put(k, v); is String -> cv.put(k, v)
                    is Double -> cv.put(k, v); else -> error("typ")
                }
            }
            return sql.insert(table, 0, cv)
        }

        fun str(q: String, vararg args: Any): String? = sql.query(q, args).use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }
        fun long(q: String, vararg args: Any): Long = sql.query(q, args).use { it.moveToFirst(); it.getLong(0) }
        fun sync() = runBlocking { engine.sync() }
    }

    private lateinit var a: Device
    private lateinit var b: Device

    @Before fun setUp() {
        assumeTrue("chybí -e syncServer", server != null)
        a = Device("a"); b = Device("b")
    }

    @After fun tearDown() {
        if (::a.isInitialized) { a.db.close(); b.db.close(); a.account.clear(); b.account.clear() }
    }

    @Test fun twoDevicesSyncMergeAndDelete() = runBlocking {
        val email = "e2e-${UUID.randomUUID()}@test.cz"
        val password = "Tajné heslo s háčky ✓"
        a.auth.register(server!!, email, password, "A")

        // ---- data na A ----
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        val acc = a.insert("accounts", "alias" to "bezny", "name" to "Běžný účet", "typeId" to type, "currency" to "CZK",
            "color" to 0, "initialBalance" to 100000L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        val cat = a.insert("categories", "name" to "Jídlo", "color" to 0, "kind" to "EXPENSE", "sortOrder" to 0)
        val sub = a.insert("categories", "name" to "Obědy", "parentId" to cat, "color" to 0, "kind" to "EXPENSE", "sortOrder" to 1)
        val tx = a.insert("transactions", "alias" to "t1", "kind" to "EXPENSE", "accountId" to acc, "amount" to -12990L,
            "categoryId" to sub, "timestamp" to 1_765_000_000_000L, "title" to "Nákup", "note" to "", "expression" to "",
            "receiptImage" to "/data/user/0/cz.natsu.accountant/files/receipts/abc.jpg", "attachments" to "", "tags" to "")
        a.insert("transaction_items", "transactionId" to tx, "name" to "Rohlík", "amount" to -390L, "categoryId" to sub,
            "expression" to "", "sortOrder" to 0)
        a.insert("dashboard_widgets", "type" to "ACCOUNT", "width" to 2, "height" to 1, "sortOrder" to 0,
            "config" to """{"accountId":"$acc","period":"THIS_MONTH","accounts":"ids:$acc"}""")

        val r1 = a.sync()
        assertEquals(7, r1.pushed)
        assertEquals(0, a.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))

        // ---- B se přihlásí a stáhne vše ----
        b.auth.login(server, email, password, "B")
        val r2 = b.sync()
        assertEquals(7, r2.pulled)
        assertEquals(0, r2.errors)
        assertEquals("Nákup", b.str("SELECT title FROM transactions"))
        // odkazy přeložené na lokální id B
        assertEquals("Běžný účet", b.str("SELECT a.name FROM transactions t JOIN accounts a ON a.id = t.accountId"))
        assertEquals("Obědy", b.str("SELECT c.name FROM transactions t JOIN categories c ON c.id = t.categoryId"))
        assertEquals("Jídlo", b.str("SELECT p.name FROM categories c JOIN categories p ON p.id = c.parentId WHERE c.name = 'Obědy'"))
        assertEquals("Rohlík", b.str("SELECT i.name FROM transaction_items i JOIN transactions t ON t.id = i.transactionId"))
        val bAcc = b.long("SELECT id FROM accounts")
        assertEquals("""{"accountId":"$bAcc","period":"THIS_MONTH","accounts":"ids:$bAcc"}""", b.str("SELECT config FROM dashboard_widgets"))
        // cesta k účtence přepsaná na složku zařízení B
        assertEquals(File(b.dir, "abc.jpg").absolutePath, b.str("SELECT receiptImage FROM transactions"))
        assertEquals(0, b.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))

        // ---- různá pole na obou stranách → sloučí se ----
        a.sql.execSQL("UPDATE transactions SET title = 'Nákup Albert'")
        Thread.sleep(5)
        b.sql.execSQL("UPDATE transactions SET note = 'na víkend'")
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) {
            assertEquals("Nákup Albert", d.str("SELECT title FROM transactions"))
            assertEquals("na víkend", d.str("SELECT note FROM transactions"))
        }

        // ---- stejné pole na obou stranách → vyhraje novější, zapíše se konflikt ----
        a.sql.execSQL("UPDATE transactions SET amount = -15000")
        Thread.sleep(20)
        b.sql.execSQL("UPDATE transactions SET amount = -16000")
        a.sync()
        val rb = b.sync()
        assertEquals(1, rb.conflicts)
        a.sync()
        assertEquals(-16000L, a.long("SELECT amount FROM transactions"))
        assertEquals(-16000L, b.long("SELECT amount FROM transactions"))
        assertEquals("amount", b.str("SELECT fields FROM sync_conflicts"))

        // ---- smazání na B (s položkami přes CASCADE) ----
        b.sql.execSQL("DELETE FROM transactions")
        b.sync(); a.sync()
        assertEquals(0L, a.long("SELECT COUNT(*) FROM transactions"))
        assertEquals(0L, a.long("SELECT COUNT(*) FROM transaction_items"))
        assertNull(a.str("SELECT uid FROM sync_meta WHERE tbl = 'transactions' AND deletedAt IS NULL"))
        assertEquals(0, a.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        assertEquals(0, b.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
    }

    /** Obě zařízení zapíšou pohyb se stejným ID (alias): nic se neztratí a ID se na obou shodnou. */
    /** Nastavení párování z notifikací (banky, pravidla účtů, slova) mezi zařízeními, účty přes uid. */
    @Test fun closedMonthsShared() = runBlocking {
        a = Device("a", withShared = true); b = Device("b", withShared = true)
        val email = "e2e-${UUID.randomUUID()}@test.cz"
        a.auth.register(server!!, email, "heslo heslo", "A")
        a.settings.update { it.copy(closedMonths = "2026-11", closeChecked = "2026-11:1") }
        a.sync()
        b.auth.login(server, email, "heslo heslo", "B"); b.sync()
        assertEquals("2026-11", b.settings.settings.value.closedMonths)
        assertEquals("", b.settings.settings.value.closeChecked)

        // znovu otevřený měsíc se přenese zpět
        b.settings.update { it.copy(closedMonths = "") }
        b.sync(); a.sync()
        assertEquals("", a.settings.settings.value.closedMonths)
        assertEquals(false, a.shared.isDirty(SharedSync.SETTINGS_UID))

        // aktualizace z verze, která klíč neznala: hodnota je jen v základu a nesmí se smazat
        a.settings.update { it.copy(closedMonths = "2026-10") }
        a.sync(); b.sync()
        b.settings.update { it.copy(closedMonths = "") }
        ctx.getSharedPreferences("sync_test_shared_b", android.content.Context.MODE_PRIVATE).edit().remove("closedMonths.adopted").commit()
        val upgraded = SharedSync(ctx, b.settings, b.notices, "sync_test_shared_b")
        assertEquals("2026-10", b.settings.settings.value.closedMonths)
        assertEquals(false, upgraded.isDirty(SharedSync.SETTINGS_UID))
    }

    /** Nákupní seznam: věci přidané na obou zařízeních se spojí, odškrtnutí a smazání se přenese. */
    @Test fun shoppingList() = runBlocking {
        a = Device("a", withShared = true); b = Device("b", withShared = true)
        val email = "e2e-${UUID.randomUUID()}@test.cz"
        a.auth.register(server!!, email, "heslo heslo", "A")
        fun names(d: Device) = d.shopping.data.value.list.map { it.name + (if (it.done) "+" else "") }.sorted()
        a.shopping.update { it.addToList("mléko\nrohlík 5") }
        b.shopping.update { it.addToList("máslo") }
        a.sync(); b.auth.login(server, email, "heslo heslo", "B"); b.sync(); a.sync()
        assertEquals(listOf("mléko", "máslo", "rohlík"), names(a)); assertEquals(names(a), names(b))
        a.shopping.update { d -> d.removed(d.list.first { it.name == "mléko" }.id) }
        b.shopping.update { d -> d.check(d.list.first { it.name == "rohlík" }.id, true) }
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("máslo", "rohlík+"), names(a)); assertEquals(names(a), names(b))
        assertEquals(false, a.shared.isDirty(SharedSync.SHOPPING_UID)); assertEquals(false, b.shared.isDirty(SharedSync.SHOPPING_UID))
        assertEquals(1, b.shopping.data.value.list.count { it.quantity == 5 })
    }

    @Test fun bankNoticeSettings() = runBlocking {
        a.db.close(); b.db.close()
        a = Device("na", withShared = true); b = Device("nb", withShared = true)
        val email = "e2e-notices-${UUID.randomUUID()}@test.cz"
        val password = "heslo-notices-123"
        a.auth.register(server!!, email, password, "A")
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        fun acc(d: Device, alias: String, t: Long) = d.insert("accounts", "alias" to alias, "name" to alias, "typeId" to t, "currency" to "CZK",
            "color" to 0, "initialBalance" to 0L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        // na B jiná lokální id: nejdřív vlastní účet, pak stažené
        val bType = b.insert("account_types", "name" to "Jiný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        acc(b, "jen_b", bType)
        val main = acc(a, "hlavni", type)
        val saving = acc(a, "sporeni", type)
        val words = cz.natsu.accountant.bank.NoticeWords.DEFAULT.let { it.with(cz.natsu.accountant.bank.WordKind.INCOME, it.income + "dobropis") }
        a.notices.update {
            it.copy(account = main, banks = setOf("airbank", "fio"), words = words,
                rules = listOf(cz.natsu.accountant.notify.AccountRule(saving, "Spoření", "fio")))
        }
        a.sync()
        b.auth.login(server, email, password, "B")
        b.sync()

        val bMain = b.long("SELECT id FROM accounts WHERE alias = 'hlavni'")
        val bSaving = b.long("SELECT id FROM accounts WHERE alias = 'sporeni'")
        assertTrue(bSaving != saving || bMain != main)
        val cb = b.notices.config.value
        assertEquals(bMain, cb.account)
        assertEquals(setOf("airbank", "fio"), cb.banks)
        assertEquals(listOf(cz.natsu.accountant.notify.AccountRule(bSaving, "Spoření", "fio")), cb.rules)
        assertTrue("dobropis" in cb.words.income)
        assertEquals(bSaving, b.notices.accountFor("fio", "Příjem na Spoření"))

        // změna na B se vrátí na A
        b.notices.setEnabled("csas", true)
        b.sync()
        a.sync()
        assertEquals(setOf("airbank", "fio", "csas"), a.notices.config.value.banks)
        assertEquals(main, a.notices.config.value.account)
        assertEquals(saving, a.notices.config.value.rules.single().accountId)
    }

    @Test fun sameAliasOnTwoDevices() = runBlocking {
        val email = "e2e-alias-${UUID.randomUUID()}@test.cz"
        val password = "heslo-alias-123"
        a.auth.register(server!!, email, password, "A")
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        a.insert("accounts", "alias" to "bezny", "name" to "Běžný účet", "typeId" to type, "currency" to "CZK",
            "color" to 0, "initialBalance" to 0L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        a.sync()
        b.auth.login(server, email, password, "B")
        b.sync()

        fun tx(d: Device, amount: Long) = d.insert("transactions", "alias" to "platba_20261217", "kind" to "EXPENSE",
            "accountId" to d.long("SELECT id FROM accounts"), "amount" to amount, "timestamp" to 1_765_000_000_000L,
            "title" to "Platba", "note" to "", "expression" to "", "attachments" to "", "tags" to "")
        tx(a, 1000L); tx(b, 2000L)
        repeat(3) { a.sync(); b.sync() }

        for (d in listOf(a, b)) {
            assertEquals(2L, d.long("SELECT COUNT(*) FROM transactions"))
            assertEquals(0L, d.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        }
        val q = "SELECT GROUP_CONCAT(alias || ':' || amount) FROM (SELECT alias, amount FROM transactions ORDER BY amount)"
        assertEquals(a.str(q), b.str(q))
        assertEquals(setOf("platba_20261217", "platba_20261217_2"),
            a.str("SELECT GROUP_CONCAT(alias) FROM transactions")!!.split(',').toSet())
    }

    /** Smazání proti úpravě stejného pohybu: novější úprava pohyb zachová i s položkami, novější smazání ho smaže všude. */
    @Test fun deleteAgainstEdit() = runBlocking {
        val email = "e2e-delete-${UUID.randomUUID()}@test.cz"
        val password = "heslo-delete-123"
        a.auth.register(server!!, email, password, "A")
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        val acc = a.insert("accounts", "alias" to "bezny", "name" to "Běžný účet", "typeId" to type, "currency" to "CZK",
            "color" to 0, "initialBalance" to 0L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        for (n in listOf("prvni", "druhy", "treti")) {
            val tx = a.insert("transactions", "alias" to n, "kind" to "EXPENSE", "accountId" to acc, "amount" to 1000L,
                "timestamp" to 1_765_000_000_000L, "title" to n, "note" to "", "expression" to "", "attachments" to "", "tags" to "")
            a.insert("transaction_items", "transactionId" to tx, "name" to "Položka $n", "amount" to 1000L, "expression" to "", "sortOrder" to 0)
        }
        a.sync()
        b.auth.login(server, email, password, "B")
        b.sync()

        // 1. smazané na serveru dřív, než druhé zařízení pošle svou úpravu
        b.sql.execSQL("DELETE FROM transactions WHERE alias = 'prvni'")
        Thread.sleep(20)
        a.sql.execSQL("UPDATE transactions SET title = 'prvni upraveny' WHERE alias = 'prvni'")
        b.sync()
        repeat(2) { a.sync(); b.sync() }
        // 2. úprava je na serveru dřív, než se odešle starší smazání
        b.sql.execSQL("DELETE FROM transactions WHERE alias = 'druhy'")
        Thread.sleep(20)
        a.sql.execSQL("UPDATE transactions SET title = 'druhy upraveny' WHERE alias = 'druhy'")
        repeat(2) { a.sync(); b.sync() }
        // 3. smazání je novější než úprava
        a.sql.execSQL("UPDATE transactions SET title = 'treti upraveny' WHERE alias = 'treti'")
        Thread.sleep(20)
        b.sql.execSQL("DELETE FROM transactions WHERE alias = 'treti'")
        repeat(2) { a.sync(); b.sync() }
        a.sync()

        for ((n, d) in listOf("A" to a, "B" to b)) {
            assertEquals(n, "druhy upraveny,prvni upraveny", d.str("SELECT GROUP_CONCAT(title) FROM (SELECT title FROM transactions ORDER BY title)"))
            assertEquals(n, "Položka druhy,Položka prvni", d.str("SELECT GROUP_CONCAT(name) FROM (SELECT i.name FROM transaction_items i ORDER BY i.name)"))
            assertEquals(n, 0L, d.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        }
    }

    @Test fun doubleConfirmationMerged() = runBlocking {
        val email = "e2e-double-${UUID.randomUUID()}@test.cz"
        val password = "heslo-double-123"
        a.auth.register(server!!, email, password, "A")
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        val acc = a.insert("accounts", "alias" to "bezny", "name" to "Běžný účet", "typeId" to type, "currency" to "CZK",
            "color" to 0, "initialBalance" to 0L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        a.insert("planned", "alias" to "netflix", "title" to "Netflix", "kind" to "EXPENSE", "accountId" to acc,
            "amount" to 29900L, "expression" to "", "useFormula" to 0, "startDate" to 20800L, "recurrence" to "MONTHLY",
            "interval" to 1, "windowDays" to 0, "endType" to "NEVER", "note" to "", "active" to 1, "createdAt" to 1L)
        a.sync()
        b.auth.login(server, email, password, "B")
        b.sync()

        fun confirm(d: Device, amount: Long, occ: Long, note: String = "") = d.insert("transactions",
            "alias" to "netflix_$occ", "kind" to "EXPENSE", "accountId" to d.long("SELECT id FROM accounts"),
            "amount" to amount, "timestamp" to 1_765_000_000_000L, "title" to "Netflix", "note" to note, "expression" to "",
            "attachments" to "", "tags" to "", "plannedId" to d.long("SELECT id FROM planned"), "occurrenceDate" to occ)
        confirm(a, 29900L, 20800L); confirm(b, 29900L, 20800L, note = "kartou")   // stejné → sloučit, zůstane s poznámkou
        confirm(a, 29900L, 20830L); confirm(b, 31900L, 20830L)                     // jiná částka → nechat oba
        repeat(3) { a.sync(); b.sync() }

        for (d in listOf(a, b)) {
            assertEquals(1L, d.long("SELECT COUNT(*) FROM transactions WHERE occurrenceDate = 20800"))
            assertEquals("kartou", d.str("SELECT note FROM transactions WHERE occurrenceDate = 20800"))
            assertEquals(2L, d.long("SELECT COUNT(*) FROM transactions WHERE occurrenceDate = 20830"))
            assertEquals(0L, d.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        }
    }

    /** Telefon aktualizovaný později: sloupce, které zatím vyplnilo jiné zařízení, doplní a první úpravou je nesmaže. */
    @Test fun columnsAddedByUpdateAreFilled() = runBlocking {
        setupPlan("e2e-cols-${UUID.randomUUID()}@test.cz", "heslo-cols-123")
        for (i in 1..2) a.insert("transactions", "alias" to "claude$i", "kind" to "EXPENSE", "accountId" to a.long("SELECT id FROM accounts"),
            "amount" to 112500L, "timestamp" to 1_765_000_000_000L, "title" to "Claude", "note" to "", "expression" to "", "attachments" to "", "tags" to "",
            "foreignAmount" to 5000L, "foreignCurrency" to "USD", "foreignEstimate" to 1)
        a.sync(); b.sync()
        // jako by b měl do teď verzi bez sloupců: v řádku prázdno, hodnoty jen v základu
        b.sql.execSQL("UPDATE transactions SET foreignAmount = NULL, foreignCurrency = NULL, foreignEstimate = 0")
        b.sql.execSQL("UPDATE sync_meta SET dirty = 0")
        b.account.syncedColumns = null
        b.sql.execSQL("UPDATE transactions SET title = 'Claude Pro' WHERE alias = 'claude1'")
        assertEquals(1, b.sync().pushed); a.sync()
        for (d in listOf(a, b)) {
            assertEquals(2L, d.long("SELECT COUNT(*) FROM transactions WHERE foreignAmount = 5000 AND foreignCurrency = 'USD' AND foreignEstimate = 1"))
            assertEquals("Claude Pro", d.str("SELECT title FROM transactions WHERE alias = 'claude1'"))
        }
        // vymazání po aktualizaci už je skutečná úprava
        b.sql.execSQL("UPDATE transactions SET foreignAmount = NULL, foreignCurrency = NULL WHERE alias = 'claude2'")
        b.sync(); a.sync()
        assertEquals(1L, a.long("SELECT COUNT(*) FROM transactions WHERE foreignAmount IS NOT NULL"))
    }

    private suspend fun setupPlan(email: String, password: String) {
        a.auth.register(server!!, email, password, "A")
        val type = a.insert("account_types", "name" to "Běžný", "icon" to "bank", "fields" to "[]", "sortOrder" to 0)
        val acc = a.insert("accounts", "alias" to "bezny", "name" to "Běžný účet", "typeId" to type, "currency" to "CZK",
            "color" to 0, "initialBalance" to 0L, "initialExpression" to "", "inOverview" to 1, "fieldValues" to "{}",
            "note" to "", "archived" to 0, "sortOrder" to 0, "createdAt" to 1L, "groupName" to "")
        a.insert("planned", "alias" to "najem", "title" to "Nájem", "kind" to "EXPENSE", "accountId" to acc,
            "amount" to 1500000L, "expression" to "", "useFormula" to 0, "startDate" to 20800L, "recurrence" to "MONTHLY",
            "interval" to 1, "windowDays" to 0, "endType" to "NEVER", "note" to "", "active" to 1, "createdAt" to 1L)
        a.sync()
        b.auth.login(server, email, password, "B")
        b.sync()
    }

    /** Stejný termín zrušený/posunutý na dvou zařízeních → jedna výjimka, novější hodnota, nic nevisí. */
    /** Půjčky, měřiče a poukazy; zařízení, které je ve starší verzi přeskočilo, si je po aktualizaci stáhne. */
    @Test fun newTablesAfterUpdate() = runBlocking {
        val email = "e2e-tables-${UUID.randomUUID()}@test.cz"
        val password = "heslo-tables-123"
        a.auth.register(server!!, email, password, "A")
        val dao = a.db.evidence()
        val loan = dao.insert(cz.natsu.accountant.data.Loan(name = "Hypotéka", currency = "CZK", principal = 300_000_000, startDate = 20103, rate = 5.0, payment = 1_979_867, color = 0))
        dao.insert(cz.natsu.accountant.data.LoanEvent(loanId = loan, day = 20300, amount = 100, rate = 4.89))
        val meter = dao.insert(cz.natsu.accountant.data.Meter(name = "Byt", kind = "GAS", unit = "m³", currency = "CZK", price = 2.0, factor = 10.6, periodStart = 20454))
        dao.insert(cz.natsu.accountant.data.MeterReading(meterId = meter, day = 20454, value = 12000.0))
        dao.insert(cz.natsu.accountant.data.Voucher(name = "Klub", currency = "CZK", code = "123", format = "CODE_128", color = 0, icon = "cafe"))
        dao.insertPriceItems(listOf(cz.natsu.accountant.data.PriceItem(name = "Káva", price = 5500, currency = "CZK", vatRate = 12, color = 0)))
        assertEquals(6, a.sync().pushed)
        b.auth.login(server, email, password, "B")
        b.sync()
        suspend fun check() {
            val d = b.db.evidence()
            assertEquals(5.0, d.allLoans().single().rate, 0.0)
            assertEquals(d.allLoans().single().id to 4.89, d.allLoanEvents().single().let { it.loanId to it.rate })
            assertEquals(d.allMeters().single().id to 12000.0, d.allReadings().single().let { it.meterId to it.value })
            assertEquals(null to "123", d.allVouchers().single().let { it.remaining to it.code })
            assertEquals("cafe", d.allVouchers().single().icon)
            assertEquals("Káva" to 5500L, d.allPriceItems().single().let { it.name to it.price })
        }
        check()
        // jako by B při stahování tabulky ještě neznalo
        val added = listOf("loans", "loan_events", "meters", "meter_readings", "vouchers", "price_items")
        for (t in added.reversed()) { b.sql.execSQL("DELETE FROM $t"); b.sql.execSQL("DELETE FROM sync_meta WHERE tbl = '$t'") }
        b.account.syncedTables = SyncMeta.TABLES.filterNot { it in added }.joinToString(",")
        b.account.syncedColumns = b.account.syncedColumns!!.filterNot { it.substringBefore(':') in added }.toSet()
        b.sync()
        check()
        assertEquals(0, b.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        // smazaná půjčka vezme i svoje změny
        a.db.evidence().delete(a.db.evidence().allLoans().single()); a.sync(); b.sync()
        assertEquals(0, b.long("SELECT COUNT(*) FROM loans") + b.long("SELECT COUNT(*) FROM loan_events"))
    }

    @Test fun exceptionCollisionMerged() = runBlocking {
        setupPlan("e2e-exc-${UUID.randomUUID()}@test.cz", "heslo-exc-123")
        a.insert("planned_exceptions", "plannedId" to a.long("SELECT id FROM planned"), "occurrenceDate" to 20830L, "skip" to 1)
        Thread.sleep(20)
        b.insert("planned_exceptions", "plannedId" to b.long("SELECT id FROM planned"), "occurrenceDate" to 20830L,
            "skip" to 0, "movedTo" to 20832L)
        repeat(3) { assertEquals(0, a.sync().errors); assertEquals(0, b.sync().errors) }
        for (d in listOf(a, b)) {
            assertEquals(1L, d.long("SELECT COUNT(*) FROM planned_exceptions"))
            assertEquals(20832L, d.long("SELECT movedTo FROM planned_exceptions"))   // B je novější
            assertEquals(0L, d.long("SELECT COUNT(*) FROM sync_meta WHERE dirty = 1"))
        }
        assertEquals(a.str("SELECT uid FROM sync_meta WHERE tbl = 'planned_exceptions' AND deletedAt IS NULL"),
            b.str("SELECT uid FROM sync_meta WHERE tbl = 'planned_exceptions' AND deletedAt IS NULL"))
    }

    /** Chyba zápisu má v historii důvod a název: položka účtenky k pohybu, který tady mezitím smazali. */
    @Test fun errorReasonRecorded() = runBlocking {
        setupPlan("e2e-err-${UUID.randomUUID()}@test.cz", "heslo-err-123")
        val tx = a.insert("transactions", "alias" to "obed", "kind" to "EXPENSE", "accountId" to a.long("SELECT id FROM accounts"),
            "amount" to 15000L, "timestamp" to 1_765_000_000_000L, "title" to "Oběd", "note" to "", "expression" to "",
            "attachments" to "", "tags" to "")
        a.sync(); b.sync()
        a.insert("transaction_items", "transactionId" to tx, "name" to "Polévka", "amount" to 5000L, "expression" to "", "sortOrder" to 0)
        a.sync()
        b.sql.execSQL("DELETE FROM transactions")
        val r = b.sync()
        assertTrue(r.errors >= 1)
        val e = r.errorItems.first { it.collection == "transaction_items" }
        assertEquals("Polévka", e.title)
        assertTrue(e.reason, e.reason.startsWith("chybí nadřazený záznam"))
    }

    @Test fun filesUploadDownloadChangeDelete() = runBlocking {
        val email = "e2e-files-${UUID.randomUUID()}@test.cz"
        val password = "heslo-pro-soubory"
        a.auth.register(server!!, email, password, "A")
        val photo = ByteArray(200_000) { (it * 31 % 251).toByte() } // víc bloků secretstreamu
        File(a.dir, "r1.jpg").writeBytes(photo)
        File(a.dir, "r1.json").writeText("""{"store":"Albert"}""")
        val ra = a.sync()
        assertEquals(2, ra.filesUp)

        b.auth.login(server, email, password, "B")
        val rb = b.sync()
        assertEquals(2, rb.filesDown)
        assertEquals(photo.toList(), File(b.dir, "r1.jpg").readBytes().toList())
        assertEquals("""{"store":"Albert"}""", File(b.dir, "r1.json").readText())
        assertEquals(0, b.engine.pendingCount())

        // změna doprovodného souboru na B → A dostane novou verzi
        Thread.sleep(1100) // jiný čas změny souboru
        File(b.dir, "r1.json").writeText("""{"store":"Billa"}""")
        assertEquals(1, b.sync().filesUp)
        assertEquals(1, a.sync().filesDown)
        assertEquals("""{"store":"Billa"}""", File(a.dir, "r1.json").readText())

        // stejný obsah pod jiným názvem se nahraje jen jednou (blob podle obsahu)
        File(a.dir, "r2.jpg").writeBytes(photo)
        assertEquals(0, a.sync().filesUp)
        b.sync()
        assertEquals(photo.toList(), File(b.dir, "r2.jpg").readBytes().toList())

        // smazání na A → smaže se i na B
        File(a.dir, "r1.jpg").delete()
        a.sync(); b.sync()
        assertEquals(false, File(b.dir, "r1.jpg").exists())
        assertEquals(true, File(b.dir, "r2.jpg").exists())
        assertEquals(0, a.engine.pendingCount())
        assertEquals(0, b.engine.pendingCount())
    }

    /**
     * Ruční kontrola webu: účet připravený skriptem a upravený z prohlížeče.
     * `-e webEmail … -e webPassword … -e webTitle …` (bez nich se přeskočí).
     */
    @Test fun webAccount() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val email = args.getString("webEmail") ?: return@runBlocking
        a.auth.login(server!!, email, args.getString("webPassword")!!, "A")
        val r = a.sync()
        assertEquals(0, r.errors)
        val title = args.getString("webTitle")!!
        assertEquals(args.getString("webAmount")!!.toLong(), a.long("SELECT amount FROM transactions WHERE title = ?", title))
        assertEquals("Obědy", a.str("SELECT c.name FROM transactions t JOIN categories c ON c.id = t.categoryId WHERE t.title = ?", title))
        assertEquals("Běžný účet", a.str("SELECT a.name FROM transactions t JOIN accounts a ON a.id = t.accountId WHERE t.title = ?", title))
        args.getString("webTags")?.let { assertEquals(it, a.str("SELECT tags FROM transactions WHERE title = ?", title)) }
        args.getString("webItem")?.let {
            assertEquals(it, a.str("SELECT i.name || ':' || i.amount || ':' || i.quantity FROM transaction_items i " +
                "JOIN transactions t ON t.id = i.transactionId WHERE t.title = ?", title))
        }
        // úprava z telefonu → web ji uvidí
        a.sql.execSQL("UPDATE transactions SET note = 'z telefonu' WHERE title = ?", arrayOf(title))
        assertEquals(0, a.sync().errors)
    }

    /**
     * Ruční kontrola webu (etapa W2): záznamy založené na webu dorazily do telefonu a telefon připojí
     * k pohybu [webTitle] fotku účtenky, kterou pak web zobrazí. `-e webEmail … -e webPassword … -e webTitle …`
     */
    @Test fun webRecords() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val email = args.getString("webEmail") ?: return@runBlocking
        a.auth.login(server!!, email, args.getString("webPassword")!!, "A")
        assertEquals(0, a.sync().errors)
        assertEquals(1L, a.long("SELECT COUNT(*) FROM accounts WHERE name = 'Hotovost'"))
        assertEquals("Petr", a.str("SELECT p.name FROM debt_items d JOIN persons p ON p.id = d.personId WHERE d.title = 'Pivo'"))
        assertEquals(1L, a.long("SELECT COUNT(*) FROM debt_history h JOIN persons p ON p.id = h.personId WHERE p.name = 'Petr' AND h.action = 'CREATED'"))
        assertEquals("MONTHLY", a.str("SELECT recurrence FROM planned WHERE title = 'Nájem'"))
        assertEquals(1L, a.long("SELECT COUNT(*) FROM goals WHERE name = 'Dovolená'"))
        assertEquals(1L, a.long("SELECT COUNT(*) FROM notes WHERE title = 'Nákup'"))
        // účtenka z telefonu
        val bmp = android.graphics.Bitmap.createBitmap(120, 200, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bmp).apply {
            drawColor(android.graphics.Color.WHITE)
            drawText("UCTENKA 149,00", 10f, 100f, android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 14f })
        }
        val f = File(a.dir, "receipt_web_test.png")
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        a.sql.execSQL("UPDATE transactions SET receiptImage = ? WHERE title = ?", arrayOf(f.absolutePath, args.getString("webTitle")!!))
        val r = a.sync()
        assertEquals(0, r.errors)
        assertEquals(1, r.filesUp)
    }
}
