package cz.natsu.accountant.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.DailyLimit
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.screens.dailyLimit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private data class DailyData(val title: String, val main: String, val until: String, val bad: Boolean)

/** Widget „Dnes můžeš utratit“ ([DailyLimit]). */
class DailyWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = load(context)
        provideContent {
            val data by remember { widgetChanges(context).map { load(context) } }.collectAsState(first)
            GlanceTheme { Content(context, data) }
        }
    }

    private suspend fun load(context: Context): DailyData {
        val c = (context.applicationContext as AccountantApp).container
        val s = c.settings.settings.value
        val fin = c.finance.state.first { it.loaded }
        val rates = c.rates.provider
        val ctx = CalcContext(rates, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, rates, s.defaultCurrency) }
        val r = dailyLimit(fin, c.db.goals().all(), s, ctx, LocalDate.now())
        return DailyData(DailyLimit.title(r), DailyLimit.main(r, s.decimalComma), DailyLimit.until(r), r.left < 0)
    }

    @Composable
    private fun Content(context: Context, d: DailyData) {
        val muted = GlanceTheme.colors.onSurfaceVariant
        Column(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp).padding(14.dp)
                .clickable(androidx.glance.appwidget.action.actionStartActivity(android.content.Intent(context, MainActivity::class.java)
                    .setData(android.net.Uri.parse("accountant://widget/daily")).putExtra(MainActivity.EXTRA_ROUTE, Routes.DAILY))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(d.title, style = TextStyle(color = muted, fontSize = 12.sp), maxLines = 1)
            Text(d.main, style = TextStyle(color = if (d.bad) GlanceTheme.colors.error else GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(d.until, style = TextStyle(color = muted, fontSize = 12.sp), maxLines = 2)
        }
    }

    companion object {
        suspend fun refresh(context: Context) = runCatching { DailyWidget().updateAll(context) }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyWidget()
}
