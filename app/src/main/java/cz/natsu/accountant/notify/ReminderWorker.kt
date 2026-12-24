package cz.natsu.accountant.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.R
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.screens.formulaAmount
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Jednou za pár hodin zkontroluje plánované pohyby a upozorní na blížící se a čekající. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as AccountantApp).container
        val s = container.settings.settings.value
        // Nejdřív automatické potvrzení splatných plateb (běží i bez upozornění)
        val confirmed = autoConfirmDue(container, container.finance.state.first { it.loaded }, s)
        val canNotify = s.notifications && (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        if (!canNotify) return Result.success()
        if (confirmed.isNotEmpty()) {
            ensureChannel()
            val fin0 = container.finance.state.value
            confirmed.forEach { (o, amount) ->
                val cur = fin0.accountById[o.planned.accountId]?.currency ?: "CZK"
                notify("${o.key}:auto".hashCode(), "Zapsáno automaticky: ${o.planned.title}",
                    "${o.dueDay().dayOfMonth}. ${o.dueDay().monthValue}. · ${Money.format(amount, cur, s.decimalComma)}")
            }
            // Počkat, až se potvrzené pohyby promítnou do stavu
            kotlinx.coroutines.delay(500)
        }

        val fin = container.finance.state.first { it.loaded }
        val ctx = CalcContext(container.rates.provider, s.decimalComma, s.defaultCurrency) {
            fin.resolveRef(it, container.rates.provider, s.defaultCurrency)
        }
        val today = LocalDate.now()
        val maxReminder = (fin.planned.mapNotNull { it.reminderDays } + s.reminderDays).max()
        val occ = Occurrences.build(
            fin.planned, fin.plannedExceptions, fin.transactions, today.minusDays(30), today.plusDays(maxReminder.toLong()),
            fin.priceChanges,
        ) { p, d -> formulaAmount(p, d, fin, ctx) }

        val prefs = applicationContext.getSharedPreferences("notified", Context.MODE_PRIVATE)
        val notified = prefs.getStringSet("keys", emptySet())!!.toMutableSet()
        ensureChannel()
        for (o in occ) {
            if (o.confirmedTx != null || o.skipped) continue
            val reminder = (o.planned.reminderDays ?: s.reminderDays).toLong()
            val days = ChronoUnit.DAYS.between(today, o.date)
            val (key, whenText) = when {
                days in 1..reminder -> "${o.key}:soon" to "za $days ${if (days == 1L) "den" else if (days < 5) "dny" else "dní"}"
                o.needsAction(today) -> "${o.key}:due" to if (o.windowEnd < today) "zpožděno" else "dnes"
                else -> continue
            }
            if (key in notified) continue
            val cur = fin.accountById[o.planned.accountId]?.currency ?: "CZK"
            val amount = o.amount?.let { " · " + Money.format(it, cur, s.decimalComma) } ?: ""
            val kind = if (o.planned.isTransfer) "Převod" else if (o.planned.kind == TxKind.INCOME) "Příjem" else "Platba"
            notify(key.hashCode(), "$kind: ${o.planned.title}", "$whenText (${o.date.dayOfMonth}. ${o.date.monthValue}.)$amount", o)
            notified += key
        }
        // Rozpočty: upozornit jednou za měsíc při 80 % a při překročení
        val month = Budgets.monthOf(today, s.budgetStartDay)
        for (b in Budgets.compute(fin, month, container.rates.provider, s.budgetStartDay, today)) {
            val (level, title) = when {
                b.ratio >= 1.0 -> "100" to "Rozpočet překročen: ${b.category.name}"
                b.ratio >= 0.8 -> "80" to "Rozpočet skoro vyčerpán: ${b.category.name}"
                else -> continue
            }
            val key = "budget:${b.category.id}:$month:${s.budgetStartDay}:$level"
            if (key in notified) continue
            notify(key.hashCode(), title, "Utraceno ${Money.format(b.spent, b.currency, s.decimalComma)} " +
                "z ${Money.format(b.limit, b.currency, s.decimalComma)} (${(b.ratio * 100).toInt()} %)")
            notified += key
            if (level == "100") notified += "budget:${b.category.id}:$month:${s.budgetStartDay}:80"
        }
        // Měsíční uzávěrka: jednou připomenout začátkem nového období
        cz.natsu.accountant.data.MonthClose.shouldRemind(fin, today, s.budgetStartDay,
            cz.natsu.accountant.data.MonthClose.closedMonths(s.closedMonths))?.let { m ->
            val key = "close:$m"
            if (key !in notified) {
                notify(key.hashCode(), "Měsíční uzávěrka: ${cz.natsu.accountant.data.MonthlyReport.monthName(m)}",
                    "Zkontroluj kategorie, nepotvrzené termíny a zůstatky", route = cz.natsu.accountant.ui.Routes.MONTH_CLOSE)
                notified += key
            }
        }
        // Neobvyklé platby: každou oznámit jednou, jen čerstvé
        val dismissed = cz.natsu.accountant.data.Unusual.dismissed(s.dismissedAlerts)
        for (a in cz.natsu.accountant.data.Unusual.detect(fin, s.budgetStartDay, container.rates.provider, s.defaultCurrency, s.decimalComma, today)) {
            val key = "unusual:${a.key}"
            if (key in notified || a.key in dismissed || a.date < today.minusDays(cz.natsu.accountant.data.Unusual.NOTIFY_DAYS)) continue
            notify(key.hashCode(), a.title, a.text, route = cz.natsu.accountant.ui.Routes.UNUSUAL)
            notified += key
        }
        // Záruky: jednou oznámit, že brzy skončí
        for (w in cz.natsu.accountant.data.Warranties.list(container.db.transactions().observeAllItems().first(), fin.transactions, today)) {
            if (!w.soon || w.key in notified) continue
            val u = w.until
            notify(w.key.hashCode(), "Končí záruka: ${w.item.name.ifBlank { w.tx.title }}",
                "Platí do ${u.dayOfMonth}. ${u.monthValue}. ${u.year} (${cz.natsu.accountant.data.Warranties.left(w, today)}) · ${w.tx.title}",
                route = cz.natsu.accountant.ui.Routes.WARRANTIES)
            notified += w.key
        }
        // Poukazy: jednou dva týdny předem a jednou poslední tři dny
        for (v in container.db.evidence().allVouchers()) {
            if (!cz.natsu.accountant.data.Vouchers.soon(v, today)) continue
            val last = cz.natsu.accountant.data.Vouchers.left(v, today)!! <= 3
            val key = "voucher:${v.id}:${v.expires}" + if (last) ":last" else ""
            if (key in notified) continue
            notify("voucher:${v.id}".hashCode(), "Končí platnost: ${v.name}", listOfNotNull(cz.natsu.accountant.data.Vouchers.validity(v, today),
                v.remaining?.let { "zbývá ${Money.format(it, v.currency, s.decimalComma)}" }).joinToString(" · "), route = cz.natsu.accountant.ui.Routes.VOUCHERS)
            notified += key
        }
        // Výhled: součet účtů v přehledu klesne do 30 dní pod hranici (jen když dnes ještě nad ní je)
        s.totalRed?.let { red ->
            val accs = fin.accounts.filter { it.inOverview && !it.archived }
            val ids = accs.map { it.id }.toSet()
            val days = (0..30).map { today.plusDays(it.toLong()) }
            val occ30 = Occurrences.build(fin.planned, fin.plannedExceptions, fin.transactions, today.minusYears(1), days.last(),
                fin.priceChanges) { p, d -> formulaAmount(p, d, fin, ctx) }.filter { it.touches(ids) }
            val proj = cz.natsu.accountant.ui.screens.projectDays(fin, accs, occ30, days, today, false, s, container.rates.provider)
            val low = cz.natsu.accountant.data.Forecast.lowest(days.mapNotNull { d -> proj[d]?.total?.let { d to it } }, today)
            val now = proj[today]?.total
            if (low != null && now != null && now >= red && low.value < red) {
                val key = "low:${low.date}"
                if (key !in notified) {
                    notify(key.hashCode(), "Zůstatek klesne pod hranici",
                        "${low.date.dayOfMonth}. ${low.date.monthValue}. bude ${Money.format(low.value, s.defaultCurrency, s.decimalComma)} " +
                            "(hranice ${Money.format(red, s.defaultCurrency, s.decimalComma)})")
                    notified += key
                }
            }
        }
        // Spořicí cíle: jednou oznámit splnění
        for (g in container.db.goals().all().filter { !it.archived }) {
            val p = cz.natsu.accountant.data.Goals.progress(g, fin, container.rates.provider, today)
            val key = "goal:${g.id}:done"
            if (p.state != cz.natsu.accountant.data.GoalState.REACHED || key in notified) continue
            notify(key.hashCode(), "Cíl splněn: ${g.name}", "Naspořeno ${Money.format(p.current, g.currency, s.decimalComma)} " +
                "z ${Money.format(g.target, g.currency, s.decimalComma)} 🎉")
            notified += key
        }
        // Faktury: jednou oznámit, že je po splatnosti; opakované vytvořit (se synchronizací je vytvoří ona)
        if (!container.syncAccount.isLoggedIn) runCatching { container.invoiceRepeater.run() }
        val invDao = container.db.invoices()
        val itemsByInvoice = invDao.allItems().groupBy { it.invoiceId }
        for (inv in invDao.allInvoices()) {
            if (cz.natsu.accountant.data.InvoiceFlow.state(inv, today.toEpochDay()) != cz.natsu.accountant.data.InvoiceState.OVERDUE) continue
            if (inv.kind == cz.natsu.accountant.data.InvoiceKind.CREDIT_NOTE) continue
            val key = "invoice:${inv.id}:${inv.dueDate}:overdue"
            if (key in notified) continue
            val total = cz.natsu.accountant.data.InvoiceMath.totals(itemsByInvoice[inv.id].orEmpty(), inv.vatMode).total
            val client = cz.natsu.accountant.data.InvoiceFlow.party(inv.clientSnapshot)?.name.orEmpty()
            val due = java.time.LocalDate.ofEpochDay(inv.dueDate)
            notify(key.hashCode(), "Faktura ${inv.number} je po splatnosti",
                listOf(client, Money.format(total, inv.currency, s.decimalComma), "splatná ${due.dayOfMonth}. ${due.monthValue}.")
                    .filter(String::isNotBlank).joinToString(" · "))
            notified += key
        }
        // Staré klíče netřeba držet věčně
        prefs.edit().putStringSet("keys", notified.toList().takeLast(500).toSet()).apply()
        return Result.success()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Plánované pohyby", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    @Suppress("MissingPermission")
    private fun notify(id: Int, title: String, text: String, occurrence: cz.natsu.accountant.data.Occurrence? = null,
        route: String? = null) {
        val intent = PendingIntent.getActivity(
            // vlastní číslo požadavku, ať cesta nepřepíše záměr ostatních oznámení
            applicationContext, if (route == null) 0 else id,
            Intent(applicationContext, MainActivity::class.java).also {
                if (route != null) it.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_ROUTE, route)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .also { b -> occurrence?.let { QuickConfirm.addActions(applicationContext, b, it, id, CHANNEL) } }
            .build()
        NotificationManagerCompat.from(applicationContext).notify(id, n)
    }

    companion object {
        private const val CHANNEL = "planned"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "reminders", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS).build(),
            )
            runNow(context)
        }

        /** Kontrola hned (po spuštění aplikace a po uložení plánu). */
        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "reminders-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>().build(),
            )
        }
    }
}
