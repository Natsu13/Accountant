package cz.natsu.accountant.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.AppContainer
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.R
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.screens.formulaAmount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Rychlé potvrzení termínu přímo z připomínky: „Zaplaceno“ (částka podle plánu) a „Jiná částka“
 * (napíše se do oznámení, umí i „50 USD“). Výsledek nahradí připomínku a za chvíli zmizí.
 */
object QuickConfirm {
    const val ACTION_PAID = "cz.natsu.accountant.PLAN_PAID"
    const val ACTION_OTHER = "cz.natsu.accountant.PLAN_OTHER"
    private const val EXTRA_PLAN = "plan"
    private const val EXTRA_DATE = "date"
    private const val EXTRA_NOTIF = "notif"
    private const val EXTRA_CHANNEL = "channel"
    const val KEY_AMOUNT = "amount"

    /** Jak dlouho zůstane oznámení s výsledkem. */
    private const val RESULT_MS = 8_000L

    /** Přidá k připomínce termínu tlačítka (jen u termínu, který jde potvrdit). */
    fun addActions(ctx: Context, b: NotificationCompat.Builder, o: Occurrence, notifId: Int, channel: String) {
        fun intent(action: String) = Intent(ctx, QuickConfirmReceiver::class.java).setAction(action)
            .putExtra(EXTRA_PLAN, o.planned.id).putExtra(EXTRA_DATE, o.original.toEpochDay())
            .putExtra(EXTRA_NOTIF, notifId).putExtra(EXTRA_CHANNEL, channel)
        val label = if (o.planned.isTransfer) "Převedeno" else if (o.planned.kind == TxKind.INCOME) "Přišlo" else "Zaplaceno"
        if (o.amount != null) b.addAction(0, label, PendingIntent.getBroadcast(ctx, notifId * 2, intent(ACTION_PAID),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        // pole pro částku přímo v oznámení – PendingIntent musí být měnitelný, systém do něj vloží text
        val input = RemoteInput.Builder(KEY_AMOUNT).setLabel("Částka (např. 1290 nebo 50 USD)").build()
        b.addAction(NotificationCompat.Action.Builder(0, "Jiná částka",
            PendingIntent.getBroadcast(ctx, notifId * 2 + 1, intent(ACTION_OTHER),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addRemoteInput(input).setAllowGeneratedReplies(false).build())
    }

    /** Potvrdí termín; [expr] = jiná částka (null = podle plánu). Vrací text pro uživatele. */
    suspend fun confirm(c: AppContainer, planId: Long, original: Long, expr: String?): String {
        val fin = c.finance.state.first { it.loaded }
        val s = c.settings.settings.value
        val ctx = CalcContext(c.rates.provider, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, c.rates.provider, s.defaultCurrency) }
        val plan = fin.plannedById[planId] ?: return "Plán už neexistuje"
        val d = LocalDate.ofEpochDay(original)
        val o = Occurrences.build(listOf(plan), fin.plannedExceptions, fin.transactions, d.minusDays(60), d.plusDays(60),
            fin.priceChanges, fin.planned) { p, day -> formulaAmount(p, day, fin, ctx) }.firstOrNull { it.original == d }
            ?: return "Termín ${plan.title} nenalezen"
        if (o.confirmedTx != null) return "${plan.title}: už je potvrzeno"
        val cur = fin.accountById[plan.accountId]?.currency ?: "CZK"
        val amount = if (expr != null) {
            evaluateAmount(expr, cur, ctx).minor?.takeIf { it > 0 } ?: return "Nerozumím částce „$expr“ – nic se nezapsalo"
        } else o.amount ?: return "${plan.title}: chybí částka – potvrď v aplikaci"
        // cizí měna: pohyb dostane pevnou částku v měně účtu (odhad podle ČNB) a k ní původní částku; zadaná částka v Kč je skutečná
        val foreign = expr?.let { cz.natsu.accountant.data.ForeignPay.ofExpression(it, cur, ctx) }
        val estimate = if (expr != null) foreign != null else o.exception?.amount == null
        c.finance.confirmOccurrence(o, amount, System.currentTimeMillis(), Money.toInput(amount, cur, s.decimalComma), foreign = foreign, estimate = estimate)
        return "Zapsáno: ${plan.title} " + Money.format(amount, cur, s.decimalComma)
    }

    /** Nahradí oznámení výsledkem (bez tlačítek), které samo zmizí. */
    @Suppress("MissingPermission")
    fun showResult(ctx: Context, notifId: Int, channel: String, text: String) {
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(RESULT_MS)
            .build()
        NotificationManagerCompat.from(ctx).notify(notifId, n)
    }

    internal fun handle(context: Context, intent: Intent, done: BroadcastReceiver.PendingResult) {
        val c = (context.applicationContext as AccountantApp).container
        val planId = intent.getLongExtra(EXTRA_PLAN, 0)
        val date = intent.getLongExtra(EXTRA_DATE, Long.MIN_VALUE)
        val notifId = intent.getIntExtra(EXTRA_NOTIF, 0)
        val channel = intent.getStringExtra(EXTRA_CHANNEL) ?: return done.finish()
        val expr = if (intent.action == ACTION_OTHER)
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_AMOUNT)?.toString()?.trim()?.ifBlank { null } else null
        if (intent.action == ACTION_OTHER && expr == null) {
            showResult(context, notifId, channel, "Nezadaná částka – nic se nezapsalo")
            return done.finish()
        }
        c.scope.launch {
            try {
                val text = runCatching { confirm(c, planId, date, expr) }.getOrElse { "Nepodařilo se zapsat: ${it.message}" }
                showResult(context, notifId, channel, text)
            } finally { done.finish() }
        }
    }
}

/** Tlačítka „Zaplaceno“ / „Jiná částka“ v připomínce termínu. */
class QuickConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        QuickConfirm.handle(context.applicationContext, intent, goAsync())
    }
}
