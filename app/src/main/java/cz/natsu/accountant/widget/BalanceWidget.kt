package cz.natsu.accountant.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.screens.formulaAmount
import cz.natsu.accountant.ui.screens.total
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Co widget ukazuje: součet účtů v přehledu a nejbližší nepotvrzené plánované pohyby. */
private data class WidgetData(
    val title: String,
    val total: String,
    val upcoming: List<Triple<String, String, Boolean>>, // datum, název, částka; true = příjem
    val amounts: List<String>,
)

class BalanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = load(context)
        provideContent {
            val data by remember { widgetChanges(context).map { load(context) } }.collectAsState(first)
            GlanceTheme { Content(data) }
        }
    }

    private suspend fun load(context: Context): WidgetData {
        val container = (context.applicationContext as AccountantApp).container
        val s = container.settings.settings.value
        val fin = container.finance.state.first { it.loaded }
        val rates = container.rates.provider
        val cur = s.defaultCurrency
        val scope = cz.natsu.accountant.ui.AccountScope.decode(s.widgetAccounts)
        val accounts = scope.resolve(fin)
        val ids = accounts.map { it.id }.toSet()
        val (sum, _) = total(accounts, fin, cur, rates)
        val ctx = CalcContext(rates, s.decimalComma, cur) { fin.resolveRef(it, rates, cur) }
        val today = LocalDate.now()
        val occ = Occurrences.build(fin.planned, fin.plannedExceptions, fin.transactions, today.minusDays(7), today.plusDays(30), fin.priceChanges) { p, d ->
            formulaAmount(p, d, fin, ctx)
        }.filter { it.confirmedTx == null && !it.skipped && it.touches(ids) && it.signIn(ids) != 0 && it.windowEnd >= today.minusDays(7) }.take(4)
        return WidgetData(
            title = if (scope.kind == cz.natsu.accountant.ui.AccountScope.Kind.OVERVIEW) "Celkem v přehledu" else scope.label(fin),
            total = Money.format(sum, cur, s.decimalComma),
            upcoming = occ.map { o ->
                Triple(if (o.date < today) "čeká" else "${o.date.dayOfMonth}. ${o.date.monthValue}.", o.planned.title,
                    o.signIn(ids) > 0)
            },
            amounts = occ.map { o ->
                val c = fin.accountById[o.planned.accountId]?.currency ?: cur
                o.amount?.let { (if (o.signIn(ids) > 0) "+" else "−") + Money.format(it, c, s.decimalComma) } ?: "?"
            },
        )
    }

    @Composable
    private fun Content(d: WidgetData) {
        val text = GlanceTheme.colors.onSurface
        val muted = GlanceTheme.colors.onSurfaceVariant
        Column(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp)
                .padding(14.dp).clickable(actionStartActivity<MainActivity>()),
        ) {
            Text(d.title, style = TextStyle(color = muted, fontSize = 12.sp), maxLines = 1)
            Text(d.total, style = TextStyle(color = text, fontSize = 24.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Spacer(GlanceModifier.height(8.dp))
            if (d.upcoming.isEmpty()) Text("Žádné plánované pohyby na 30 dní.", style = TextStyle(color = muted, fontSize = 12.sp))
            d.upcoming.forEachIndexed { i, (date, title, income) ->
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(date, style = TextStyle(color = muted, fontSize = 12.sp), modifier = GlanceModifier.padding(end = 6.dp))
                    Text(title, style = TextStyle(color = text, fontSize = 13.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                    Text(
                        d.amounts[i],
                        style = TextStyle(
                            color = if (income) androidx.glance.color.ColorProvider(day = Color(0xFF2E7D32), night = Color(0xFF81C784)) else text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) = runCatching { BalanceWidget().updateAll(context) }
    }
}

class BalanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BalanceWidget()
}
