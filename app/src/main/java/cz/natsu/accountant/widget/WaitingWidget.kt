package cz.natsu.accountant.widget

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.ColorFilter
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.R
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.notify.BankNoticeFlow
import cz.natsu.accountant.notify.QuickConfirm
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.screens.formulaAmount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Změny dat pro widgety. Dokud běží relace widgetu (asi minutu), `update` obsah znovu nenačte –
 * proto se musí sledovat přímo v něm.
 */
internal fun widgetChanges(context: Context): Flow<Unit> {
    val c = (context.applicationContext as AccountantApp).container
    return combine(c.finance.state, c.settings.settings, c.bankNotices.pending) { fin, _, _ -> fin.loaded }.filter { it }.map { }
}

/** Řádek widgetu: platba z oznámení ([notice]) nebo termín plánu ([plan] + původní [date]). */
private data class WaitingRow(
    val title: String, val detail: String, val amount: String, val route: String,
    val notice: String = "", val plan: Long = 0, val date: Long = 0,
    /** Bez částky potvrdit nejde – jen otevřít v aplikaci. */
    val canConfirm: Boolean = true,
)

/** Widget „čeká na potvrzení“: platby z oznámení banky a splatné termíny plánů, potvrdí se tlačítkem ✓. */
class WaitingWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = load(context)
        provideContent {
            val rows by remember { widgetChanges(context).map { load(context) } }.collectAsState(first)
            GlanceTheme { Content(rows) }
        }
    }

    private suspend fun load(context: Context): List<WaitingRow> {
        val c = (context.applicationContext as AccountantApp).container
        val s = c.settings.settings.value
        val fin = c.finance.state.first { it.loaded }
        fun day(d: LocalDate) = "${d.dayOfMonth}. ${d.monthValue}."
        // termín, který potvrdí platba z oznámení, se neukazuje podruhé (jinak by šel zapsat dvakrát)
        val matched = mutableSetOf<Pair<Long, LocalDate>>()
        val notices = c.bankNotices.pending.value.sortedByDescending { it.ts }.map { p ->
            BankNoticeFlow.match(c, fin, p)?.let { matched += it.planned.id to it.original }
            WaitingRow(
                BankNoticeFlow.title(p),
                listOf(day(Instant.ofEpochMilli(p.ts).atZone(ZoneId.systemDefault()).toLocalDate()), p.bank).filter { it.isNotBlank() }.joinToString(" · "),
                (if (p.income) "+" else "−") + Money.format(p.amount, p.currency, s.decimalComma), Routes.txEdit(notice = p.id), notice = p.id,
            )
        }
        val rates = c.rates.provider
        val ctx = CalcContext(rates, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, rates, s.defaultCurrency) }
        val today = LocalDate.now()
        val plans = Occurrences.build(fin.planned.filter { it.active }, fin.plannedExceptions, fin.transactions, today.minusDays(60), today,
            fin.priceChanges, fin.planned) { p, d -> formulaAmount(p, d, fin, ctx) }
            .filter { it.needsAction(today) && (it.planned.id to it.original) !in matched }.sortedBy { it.date }
            .map { o ->
                val cur = fin.accountById[o.planned.accountId]?.currency ?: s.defaultCurrency
                val sign = if (o.planned.isTransfer) "" else if (o.planned.kind == TxKind.INCOME) "+" else "−"
                WaitingRow(o.planned.title, "termín " + day(o.date), o.amount?.let { sign + Money.format(it, cur, s.decimalComma) } ?: "?",
                    Routes.planned(o.planned.id), plan = o.planned.id, date = o.original.toEpochDay(), canConfirm = o.amount != null)
            }
        return notices + plans
    }

    @Composable
    private fun Content(rows: List<WaitingRow>) {
        val text = GlanceTheme.colors.onSurface
        val muted = GlanceTheme.colors.onSurfaceVariant
        Column(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp).padding(14.dp)
            .clickable(open(""))) {
            Text("Čeká na potvrzení" + if (rows.isEmpty()) "" else " (${rows.size})",
                style = TextStyle(color = text, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Spacer(GlanceModifier.height(6.dp))
            if (rows.isEmpty()) Text("Nic nečeká ✓", style = TextStyle(color = muted, fontSize = 13.sp))
            else LazyColumn(GlanceModifier.fillMaxSize()) {
                items(rows) { r ->
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(GlanceModifier.defaultWeight().clickable(open(r.route))) {
                            Text(r.title, style = TextStyle(color = text, fontSize = 14.sp), maxLines = 1)
                            Text("${r.amount} · ${r.detail}", style = TextStyle(color = muted, fontSize = 12.sp), maxLines = 1)
                        }
                        if (r.canConfirm) Box(
                            GlanceModifier.padding(start = 8.dp).clickable(actionRunCallback<ConfirmWaiting>(
                                actionParametersOf(NOTICE to r.notice, PLAN to r.plan, DATE to r.date))),
                        ) {
                            Box(GlanceModifier.size(40.dp).background(GlanceTheme.colors.primaryContainer).cornerRadius(20.dp),
                                contentAlignment = Alignment.Center) {
                                Image(ImageProvider(R.drawable.ic_check), "Potvrdit ${r.title}", GlanceModifier.size(22.dp),
                                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun open(route: String) = actionStartActivity(
        Intent(LocalContext.current, MainActivity::class.java)
            // různá data = různý PendingIntent pro každý řádek
            .setData(android.net.Uri.parse("accountant://widget/" + android.net.Uri.encode(route)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply { if (route.isNotEmpty()) putExtra(MainActivity.EXTRA_ROUTE, route) },
    )

    companion object {
        val NOTICE = ActionParameters.Key<String>("notice")
        val PLAN = ActionParameters.Key<Long>("plan")
        val DATE = ActionParameters.Key<Long>("date")

        suspend fun refresh(context: Context) = runCatching { WaitingWidget().updateAll(context) }
    }
}

/** Tlačítko ✓ ve widgetu. */
class ConfirmWaiting : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val c = (context.applicationContext as AccountantApp).container
        val notice = parameters[WaitingWidget.NOTICE].orEmpty()
        val plan = parameters[WaitingWidget.PLAN] ?: 0L
        val date = parameters[WaitingWidget.DATE] ?: 0L
        val text = runCatching {
            if (notice.isNotEmpty()) BankNoticeFlow.record(c, notice) ?: "Nejde zapsat – otevři aplikaci"
            else QuickConfirm.confirm(c, plan, date, null).also {
                // widget se překreslí až s novým pohybem
                withTimeoutOrNull(3_000) { c.finance.state.first { s -> s.transactions.any { it.plannedId == plan && it.occurrenceDate == date } } }
            }
        }.getOrElse { "Nepodařilo se zapsat: ${it.message}" }
        Handler(Looper.getMainLooper()).post { Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show() }
        WaitingWidget.refresh(context)
    }
}

class WaitingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WaitingWidget()
}
