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
import kotlinx.coroutines.FlowPreview

@OptIn(FlowPreview::class)
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val rates = RatesRepository(context, db.rateHistory())
    val finance = FinanceRepository(db, scope) { settings.settings.value.decimalComma }
    val backup = BackupManager(db, java.io.File(context.filesDir, "receipts"))
    val receipts = ReceiptStore(context)
    val autoBackup = cz.natsu.accountant.backup.AutoBackup(context)
    val syncAccount = cz.natsu.accountant.sync.SyncAccount(context)
    val syncAuth = cz.natsu.accountant.sync.SyncAuth(syncAccount)
    val sync = cz.natsu.accountant.sync.SyncEngine(db, syncAccount, java.io.File(context.filesDir, "receipts"))

    init {
        scope.launch {
            finance.seedIfEmpty()
            db.dashboard().seedIfEmpty()
        }
        // Widget na ploše sledovat změny dat a nastavení
        scope.launch {
            kotlinx.coroutines.flow.combine(finance.state, settings.settings) { f, s -> f to s }
                .filter { it.first.loaded }
                .debounce(1500)
                .collect { cz.natsu.accountant.widget.BalanceWidget.refresh(context) }
        }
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
    }
}
