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
import androidx.compose.foundation.lazy.itemsIndexed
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
import cz.natsu.accountant.data.Scenario
import cz.natsu.accountant.data.ScenarioChange
import cz.natsu.accountant.data.ScenarioEvent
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

typealias ForecastResult = cz.natsu.accountant.data.ForecastResult

@Composable
fun rememberForecast(scope: AccountScope, days: Int, mode: SpendingMode, scenario: List<ScenarioChange> = emptyList()): ForecastResult {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val today = remember { LocalDate.now() }
    val accounts = scope.resolve(fin)
    val ids = accounts.map { it.id }.toSet()
    val dates = remember(today, days) { (0..days).map { today.plusDays(it.toLong()) } }
    val occ = rememberOccurrences(today.minusYears(1), dates.last()).filter { it.touches(ids) }
    return remember(fin, occ, s, rates, dates, mode, ids, scenario) {
        cz.natsu.accountant.data.ForecastRun.compute(fin, accounts, occ, today, days, mode, s.defaultCurrency, rates, s.budgetStartDay, scenario)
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
    var scenarioText by rememberSaveable { mutableStateOf("") }
    val scenario = remember(scenarioText) { Scenario.decode(scenarioText) }
    val scope = AccountScope.decode(scopeText)
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    fun money(v: Long) = Money.format(v, cur, dc)
    AppScaffold(title = "Výhled zůstatku", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val f = rememberForecast(scope, days, spending, scenario)
        // Výhled beze změn na porovnání
        val plain = if (scenario.isEmpty()) null else rememberForecast(scope, days, spending)
        val byDay = f.series.toMap()
        // Plánované pohyby a pohyby scénáře podle dne
        val rows: List<Pair<LocalDate, Any>> = remember(f) { (f.added.map { it.date to it } + f.events).sortedBy { it.first } }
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
                    Modifier.fillMaxWidth().height(220.dp), threshold = s.totalRed, compare = plain?.series?.map { it.second })
                if (plain != null) Text("Čárkovaně výhled beze změn", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        if (plain != null && last != null) plain.series.lastOrNull()?.let { p ->
                            val diff = last.second - p.second
                            SummaryLine("Rozdíl proti výhledu beze změn", (if (diff > 0) "+" else "") + money(diff),
                                if (diff < 0) MaterialTheme.colorScheme.error else null)
                            plain.low?.let { SummaryLine("Nejníž beze změn (${shortDate(it.date)})", money(it.value)) }
                        }
                        if (spending != SpendingMode.NONE) Text("Běžná útrata: asi ${money(f.dailySpending)} denně " +
                            if (spending == SpendingMode.BUDGET) "(zbytek rozpočtů)" else "(průměr posledních 90 dní)",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { ScenarioCard(scenario, fin, cur, dc) { scenarioText = Scenario.encode(it) } }
            if (rows.isNotEmpty()) item {
                Text("Plánované pohyby", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            }
            itemsIndexed(rows, key = { i, r -> (r.second as? Occurrence)?.key ?: "co$i" }) { _, (day, row) ->
                if (row is ScenarioEvent) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary)
                            Text("${shortDate(day)} · co když" + (byDay[day]?.let { " · pak ${money(it)}" } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(money(row.amount), color = if (row.amount > 0) Color(0xFF43A047) else MaterialTheme.colorScheme.onSurface)
                    }
                    return@itemsIndexed
                }
                val o = row as Occurrence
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
