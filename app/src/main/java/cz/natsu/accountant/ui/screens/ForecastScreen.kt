@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Forecast
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Projection
import cz.natsu.accountant.data.SpendingMode
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AccountScope
import cz.natsu.accountant.ui.AccountScopePicker
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LineChart
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import java.time.LocalDate

/** Výhled: zůstatky po dnech (ve výchozí měně), nejnižší bod a pohyby, které ho tvoří. */
class ForecastResult(
    val series: List<Pair<LocalDate, Long>>,
    val low: Forecast.Low?,
    /** Plánované pohyby v horizontu s dnem, kdy se započítají. */
    val events: List<Pair<LocalDate, Occurrence>>,
    /** Běžná útrata za den (pro popisek), v nejmenší jednotce. */
    val dailySpending: Long,
)

@Composable
fun rememberForecast(scope: AccountScope, days: Int, mode: SpendingMode): ForecastResult {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val today = remember { LocalDate.now() }
    val accounts = scope.resolve(fin)
    val ids = accounts.map { it.id }.toSet()
    val dates = remember(today, days) { (0..days).map { today.plusDays(it.toLong()) } }
    val occ = rememberOccurrences(today.minusYears(1), dates.last()).filter { it.touches(ids) }
    return remember(fin, occ, s, rates, dates, mode, ids) {
        val proj = projectDays(fin, accounts, occ, dates, today, false, s, rates)
        val base = dates.mapNotNull { d -> proj[d]?.total?.let { d to it } }
        val cur = s.defaultCurrency
        val avg = if (mode == SpendingMode.AVERAGE) Forecast.averageDaily(fin, ids, today, cur, rates) else 0L
        val perDay: (LocalDate) -> Long = when (mode) {
            SpendingMode.NONE -> { _ -> 0L }
            SpendingMode.AVERAGE -> { _ -> avg }
            SpendingMode.BUDGET -> Forecast.budgetDaily(fin, today, cur, rates, s.budgetStartDay)
        }
        val series = Forecast.withSpending(base, today, perDay)
        val events = occ.filter { it.signIn(ids) != 0 }.mapNotNull { o -> Projection.effectiveDay(o, today, false)?.takeIf { it <= dates.last() }?.let { it to o } }
            .sortedBy { it.first }
        ForecastResult(series, Forecast.lowest(series, today), events, perDay(today.plusDays(1)))
    }
}

private fun mode(code: String?) = SpendingMode.entries.firstOrNull { it.name == code } ?: SpendingMode.NONE

/** Obsah dlaždice „Výhled zůstatku“. */
@Composable
internal fun ForecastTile(scope: AccountScope, days: Int, spend: String?, compact: Boolean, nav: NavController, modifier: Modifier) {
    val s = rememberSettings()
    val f = rememberForecast(scope, days, mode(spend))
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    Column(modifier.clickable { nav.navigate(Routes.forecast(scope.encode(), days, mode(spend).name)) }) {
        LineChart(f.series.map { (d, v) -> shortDate(d) to v }, { Money.format(it, cur, dc) }, MaterialTheme.colorScheme.primary,
            Modifier.fillMaxWidth().weight(1f), threshold = s.totalRed)
        if (!compact) f.low?.let { low ->
            val bad = s.totalRed != null && low.value < s.totalRed
            Text("Nejníž ${Money.format(low.value, cur, dc)} · ${shortDate(low.date)}", style = MaterialTheme.typography.labelMedium,
                color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun ForecastScreen(nav: NavController, scopeCode: String, initialDays: Int, spend: String) {
    val fin = rememberFinance()
    val s = rememberSettings()
    var days by rememberSaveable { mutableStateOf(initialDays) }
    var spending by rememberSaveable { mutableStateOf(mode(spend)) }
    var scopeText by rememberSaveable { mutableStateOf(scopeCode) }
    val scope = AccountScope.decode(scopeText)
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    fun money(v: Long) = Money.format(v, cur, dc)
    AppScaffold(title = "Výhled zůstatku", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val f = rememberForecast(scope, days, spending)
        val byDay = f.series.toMap()
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30, 60, 90, 180, 365).forEach { n ->
                        FilterChip(days == n, { days = n }, label = { Text(if (n == 365) "rok" else "$n dní") })
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountScopePicker(scope, { scopeText = it.encode() }, Modifier.fillMaxWidth())
                    Dropdown("Počítat s", SpendingMode.entries, spending, { it.label }, { spending = it }, Modifier.fillMaxWidth())
                }
            }
            item {
                LineChart(f.series.map { (d, v) -> shortDate(d) to v }, ::money, MaterialTheme.colorScheme.primary,
                    Modifier.fillMaxWidth().height(220.dp), threshold = s.totalRed)
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val first = f.series.firstOrNull()
                        val last = f.series.lastOrNull()
                        if (first != null && last != null) {
                            SummaryLine("Dnes", money(first.second))
                            SummaryLine("Za ${days} dní (${shortDate(last.first)})", money(last.second),
                                if (last.second >= first.second) Color(0xFF43A047) else MaterialTheme.colorScheme.error)
                        }
                        f.low?.let { low ->
                            val bad = s.totalRed != null && low.value < s.totalRed
                            SummaryLine("Nejníž (${shortDate(low.date)})", money(low.value), if (bad) MaterialTheme.colorScheme.error else null)
                            if (bad) Text("Klesne pod hranici ${money(s.totalRed!!)} (Nastavení → barvy kalendáře).",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        if (spending != SpendingMode.NONE) Text("Běžná útrata: asi ${money(f.dailySpending)} denně " +
                            if (spending == SpendingMode.BUDGET) "(zbytek rozpočtů)" else "(průměr posledních 90 dní)",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (f.events.isNotEmpty()) item {
                Text("Plánované pohyby", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            }
            items(f.events, key = { it.second.key }) { (day, o) ->
                val acc = fin.accountById[o.planned.accountId]
                val sign = o.signIn(scope.resolve(fin).map { it.id })
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.planned(o.planned.id)) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.planned.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("${shortDate(day)} · ${acc?.name ?: ""}" + (byDay[day]?.let { " · pak ${money(it)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(Money.format(sign * (o.amount ?: 0), acc?.currency ?: cur, dc),
                        color = if (sign > 0) Color(0xFF43A047) else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String, color: Color? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color ?: Color.Unspecified)
    }
}
