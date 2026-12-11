package cz.natsu.accountant.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.natsu.accountant.AccountantApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/** Nastavení synchronizace jen pro toto zařízení. */
data class SyncSettings(
    /** Synchronizovat samo (po změnách a pravidelně); vypnuto = jen tlačítkem. */
    val auto: Boolean = true,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    /** Pravidelná synchronizace v minutách (nejméně 15). */
    val intervalMin: Int = 60,
    /** Účtenky a přílohy stahovat a nahrávat jen přes Wi-Fi. */
    val receiptsWifiOnly: Boolean = true,
)

class SyncPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("sync_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<SyncSettings> = _settings.asStateFlow()

    private fun read() = SyncSettings(
        auto = prefs.getBoolean("auto", true),
        wifiOnly = prefs.getBoolean("wifiOnly", true),
        chargingOnly = prefs.getBoolean("chargingOnly", false),
        intervalMin = prefs.getInt("intervalMin", 60),
        receiptsWifiOnly = prefs.getBoolean("receiptsWifiOnly", true),
    )

    fun update(f: (SyncSettings) -> SyncSettings) {
        val s = f(_settings.value)
        prefs.edit().putBoolean("auto", s.auto).putBoolean("wifiOnly", s.wifiOnly).putBoolean("chargingOnly", s.chargingOnly)
            .putInt("intervalMin", s.intervalMin).putBoolean("receiptsWifiOnly", s.receiptsWifiOnly).apply()
        _settings.value = s
    }
}

/** Synchronizace na pozadí (WorkManager): pravidelně a krátce po lokální změně. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as AccountantApp).container
        if (!c.syncAccount.isLoggedIn) return Result.success()
        return try {
            c.sync.sync()
            Result.success()
        } catch (e: ApiException) {
            // 4xx kromě 429 se opakováním nespraví (např. odhlášené zařízení)
            if ((e.status == 429 || e.status >= 500) && runAttemptCount < 5) Result.retry() else Result.failure()
        } catch (e: java.io.IOException) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        } catch (e: Exception) {
            Result.failure()
        }
    }

    companion object {
        private const val PERIODIC = "sync-periodic"
        private const val SOON = "sync-soon"

        private fun constraints(s: SyncSettings) = Constraints.Builder()
            .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(s.chargingOnly)
            .build()

        /** Naplánuje nebo zruší pravidelnou synchronizaci podle nastavení a přihlášení. */
        fun schedule(context: Context, s: SyncSettings, loggedIn: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!loggedIn || !s.auto) {
                wm.cancelUniqueWork(PERIODIC); wm.cancelUniqueWork(SOON)
                return
            }
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SyncWorker>(s.intervalMin.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                    .setConstraints(constraints(s)).build(),
            )
        }

        /** Po lokální změně: synchronizace za chvíli (další změna odpočet posune). */
        fun requestSoon(context: Context, s: SyncSettings, delaySec: Long = 30) {
            if (!s.auto) return
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(delaySec, TimeUnit.SECONDS)
                    .setConstraints(constraints(s)).build(),
            )
        }
    }
}
