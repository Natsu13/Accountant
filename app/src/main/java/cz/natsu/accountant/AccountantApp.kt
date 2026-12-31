package cz.natsu.accountant

import android.app.Application
import android.content.Context
import cz.natsu.accountant.data.AppDatabase
import cz.natsu.accountant.data.BackupManager
import cz.natsu.accountant.notify.ReminderWorker
import cz.natsu.accountant.receipt.ReceiptStore
import cz.natsu.accountant.data.FinanceRepository
import cz.natsu.accountant.rates.RatesRepository
import cz.natsu.accountant.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.FlowPreview

@OptIn(FlowPreview::class)
/** Klíč nastavení párování z notifikací v záloze. */
const val BANK_NOTICES_KEY = "bankNotices"
/** Klíč nákupního seznamu, známého zboží a limitu v záloze. */
const val SHOPPING_KEY = "shopping"

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val rates = RatesRepository(context, db.rateHistory())
    val finance = FinanceRepository(db, scope) { settings.settings.value.decimalComma }
    val backup = BackupManager(db, java.io.File(context.filesDir, "receipts"))
    val receipts = ReceiptStore(context)
    val autoBackup = cz.natsu.accountant.backup.AutoBackup(context)
    val syncAccount = cz.natsu.accountant.sync.SyncAccount(context)
    /** Platby z oznámení Air Bank čekající na zapsání. */
    val bankNotices = cz.natsu.accountant.notify.BankNoticeStore(context)

    /** Nákupní seznam, limit a ceny známého zboží. */
    val shopping = cz.natsu.accountant.data.ShoppingStore(context)

    /** Nastavení do zálohy: sdílená nastavení, párování z notifikací a nákupní seznam. */
    fun backupSettings(): Map<String, String> =
        cz.natsu.accountant.settings.SettingsRepository.toMap(settings.settings.value) + mapOf(BANK_NOTICES_KEY to bankNotices.backupJson(), SHOPPING_KEY to shopping.backupJson())

    fun restoreSettings(m: Map<String, String>) {
        settings.replaceAll(m - BANK_NOTICES_KEY - SHOPPING_KEY)
        m[BANK_NOTICES_KEY]?.let(bankNotices::restoreJson)
        m[SHOPPING_KEY]?.let(shopping::restoreJson)
    }
    val syncAuth = cz.natsu.accountant.sync.SyncAuth(syncAccount)
    val syncPrefs = cz.natsu.accountant.sync.SyncPrefs(context)
    val sharedSync = cz.natsu.accountant.sync.SharedSync(context, settings, bankNotices, shopping = shopping)
    val sync = cz.natsu.accountant.sync.SyncEngine(db, syncAccount, java.io.File(context.filesDir, "receipts"), shared = sharedSync,
        mediaAllowed = {
            val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
            !syncPrefs.settings.value.receiptsWifiOnly || !cm.isActiveNetworkMetered
        })

    /** Inflace podle ČSÚ pro osobní inflaci. */
    val inflation = cz.natsu.accountant.rates.InflationStore(context.filesDir)

    /** Daňová pravidla podle roků ze serveru. */
    val taxYears = cz.natsu.accountant.sync.TaxYearsStore(java.io.File(context.filesDir, "tax_years.json"), syncAccount, sync)

    /** Veřejné odkazy na faktury: po každé synchronizaci se nahrají změněné (stav, úhrada, vzhled). */
    val invoicePublisher = cz.natsu.accountant.ui.screens.InvoicePublisher(context, db, syncAccount, sync) { settings.settings.value.decimalComma }

    /** Opakované faktury: se synchronizací až po ní, jinak při startu (a denně z ReminderWorker). */
    val invoiceRepeater = cz.natsu.accountant.data.InvoiceRepeater(db, { finance.state.value }) { cur, day -> rates.ratesOn(java.time.LocalDate.ofEpochDay(day))?.czkPerUnit(cur)?.toDouble() }

    init {
        scope.launch {
            var was = false
            sync.running.collect { now ->
                if (was && !now) {
                    runCatching { invoiceRepeater.run() }
                    runCatching { invoicePublisher.refreshAll() }
                }
                was = now
            }
        }
        scope.launch {
            finance.state.first { it.loaded }
            if (!syncAccount.isLoggedIn) runCatching { invoiceRepeater.run() }
        }
        // potvrzení / zrušení výskytu plánovaného příjmu → úhrada faktury z plánu
        scope.launch {
            finance.state.filter { it.loaded }.map { it.transactions }.distinctUntilChanged().debounce(1000)
                .collect { runCatching { invoiceRepeater.autoPay() } }
        }
    }

    /** Po přihlášení, odhlášení nebo změně nastavení synchronizace: přeplánovat práci na pozadí. */
    fun syncScheduleChanged() =
        cz.natsu.accountant.sync.SyncWorker.schedule(context, syncPrefs.settings.value, syncAccount.isLoggedIn)

    /** Přihlášení k jinému účtu: sdílená nastavení se srovnají znovu od začátku. */
    fun syncAccountChanged() {
        sharedSync.reset()
        syncScheduleChanged()
    }

    private fun syncSoon() {
        if (syncAccount.isLoggedIn && !sync.running.value) cz.natsu.accountant.sync.SyncWorker.requestSoon(context, syncPrefs.settings.value)
    }

    // drží posluchače naživu (SharedPreferences drží jen slabý odkaz)
    private val aliasListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        sharedSync.touch(cz.natsu.accountant.sync.SharedSync.ALIASES_UID)
        if (sharedSync.isDirty(cz.natsu.accountant.sync.SharedSync.ALIASES_UID)) syncSoon()
    }

    init {
        scope.launch {
            finance.seedIfEmpty()
            db.dashboard().seedIfEmpty()
        }
        // Widget na ploše sledovat změny dat a nastavení
        scope.launch {
            kotlinx.coroutines.flow.combine(finance.state, settings.settings, bankNotices.pending) { f, s, p -> Triple(f, s, p) }
                .filter { it.first.loaded }
                .debounce(1500)
                .collect {
                    cz.natsu.accountant.widget.BalanceWidget.refresh(context)
                    cz.natsu.accountant.widget.WaitingWidget.refresh(context)
                    cz.natsu.accountant.widget.DailyWidget.refresh(context)
                    cz.natsu.accountant.widget.TripWidget.refresh(context)
                }
        }
        // výlety nejsou ve stavu financí, změna rozpočtu nebo kurzů se musí hlídat zvlášť
        scope.launch {
            kotlinx.coroutines.flow.combine(db.trips().observeAll(), rates.table) { _, _ -> }.debounce(1500)
                .collect { cz.natsu.accountant.widget.TripWidget.refresh(context) }
        }
        // lokální změny dat → synchronizace za chvíli (jen když opravdu něco čeká na odeslání)
        scope.launch {
            db.invalidationTracker.createFlow(*cz.natsu.accountant.data.SyncMeta.TABLES.toTypedArray(), emitInitialState = false)
                .debounce(2000)
                .collect { if (syncAccount.isLoggedIn && !sync.running.value && sync.pendingCount() > 0) syncSoon() }
        }
        // sdílená nastavení
        scope.launch {
            settings.settings.drop(1).collect {
                sharedSync.touch(cz.natsu.accountant.sync.SharedSync.SETTINGS_UID)
                if (sharedSync.isDirty(cz.natsu.accountant.sync.SharedSync.SETTINGS_UID)) syncSoon()
            }
        }
        // nákupní seznam
        scope.launch {
            shopping.data.map { it.list }.distinctUntilChanged().drop(1).collect {
                sharedSync.touch(cz.natsu.accountant.sync.SharedSync.SHOPPING_UID)
                if (sharedSync.isDirty(cz.natsu.accountant.sync.SharedSync.SHOPPING_UID)) syncSoon()
            }
        }
        // párování z notifikací (banky, pravidla, slova)
        scope.launch {
            bankNotices.config.drop(1).collect {
                sharedSync.touch(cz.natsu.accountant.sync.SharedSync.BANK_NOTICES_UID)
                if (sharedSync.isDirty(cz.natsu.accountant.sync.SharedSync.BANK_NOTICES_UID)) syncSoon()
            }
        }
        context.getSharedPreferences("item_aliases", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(aliasListener)
        scope.launch { syncPrefs.settings.drop(1).collect { syncScheduleChanged() } }
    }
}

class AccountantApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // ikona podle nastavení (i po obnovení zálohy)
        runCatching { cz.natsu.accountant.settings.AppIcons.apply(this, container.settings.settings.value.appIcon) }
        ReminderWorker.schedule(this)
        cz.natsu.accountant.backup.BackupWorker.schedule(this)
        cz.natsu.accountant.rates.RatesWorker.schedule(this)
        container.syncScheduleChanged()
    }
}
