package cz.natsu.accountant.rates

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
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Automatická aktualizace kurzů ČNB: když je zapnutá a lístek je starší než poslední vyhlášený. */
class RatesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as AccountantApp).container
        if (!c.settings.settings.value.autoRates) return Result.success()
        if (!RateTable.isStale(c.rates.table.value, LocalDateTime.now())) return Result.success()
        return if (c.rates.sync().isSuccess) Result.success() else if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "rates-auto", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RatesWorker>(3, TimeUnit.HOURS).setConstraints(online).build(),
            )
            runNow(context)
        }

        fun runNow(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(
            "rates-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RatesWorker>().setConstraints(online).build(),
        )
    }
}
