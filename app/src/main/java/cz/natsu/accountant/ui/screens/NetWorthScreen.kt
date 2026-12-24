package cz.natsu.accountant.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.NetWorth
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ChoiceChips
import cz.natsu.accountant.ui.LineChart
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import java.time.LocalDate

private enum class WorthRange(val label: String, val months: Long?) {
    M3("3 měsíce", 3), Y1("Rok", 12), Y3("3 roky", 36), ALL("Vše", null)
}

/** Vývoj majetku: součet všech účtů v čase, volitelně i s dluhy lidí. */
@Composable
fun NetWorthScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    var range by rememberSaveable { mutableStateOf(WorthRange.Y1) }
    var withDebts by rememberSaveable { mutableStateOf(true) }
    val t = today()
    fun money(v: Long) = Money.format(v, cur, dc)

    val from = remember(fin, range) {
        val first = NetWorth.firstDay(fin) ?: t.toEpochDay()
        range.months?.let { maxOf(t.minusMonths(it).toEpochDay(), first - 1) } ?: (first - 1)
    }
    val series = remember(fin, rates, from, withDebts, cur) {
        if (fin.loaded) NetWorth.series(fin, from, t.toEpochDay(), cur, rates, withDebts) else emptyList()
    }
    // Konce měsíců (nejnovější nahoře) se změnou proti předchozímu
    val months = remember(fin, rates, from, withDebts, cur) {
        if (!fin.loaded) return@remember emptyList()
        val ends = generateSequence(t) { it.withDayOfMonth(1).minusDays(1) }
            .takeWhile { it.toEpochDay() >= from }.take(37).toList().reversed()
        val pts = ends.map { d -> d to NetWorth.series(fin, d.toEpochDay(), d.toEpochDay(), cur, rates, withDebts).last().total }
        pts.mapIndexed { i, (d, v) -> Triple(d, v, if (i == 0) null else v - pts[i - 1].second) }.reversed()
    }

    AppScaffold(title = "Vývoj majetku", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ChoiceChips(WorthRange.entries, range, { it.label }, { range = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (fin.loans.any { it.inNetWorth }) "Včetně dluhů s lidmi a půjček" else "Včetně dluhů s lidmi", Modifier.weight(1f))
                    Switch(withDebts, { withDebts = it })
                }
            }
            val last = series.lastOrNull()
            if (last == null) {
                item { Text("Zatím žádné pohyby.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Čisté jmění dnes", style = MaterialTheme.typography.labelLarge)
                            Text(money(last.total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                            val diff = last.total - series.first().total
                            Text("${if (diff >= 0) "+" else ""}${money(diff)} za zvolené období",
                                color = if (diff >= 0) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error)
                            Text("Účty ${money(last.accounts)}" + if (withDebts) " · ${if (fin.loans.any { it.inNetWorth }) "dluhy" else "lidé"} ${money(last.debts)}" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (series.size >= 2) item {
                    LineChart(series.map { shortDate(LocalDate.ofEpochDay(it.day)) to it.total }, ::money,
                        MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(240.dp), zeroBased = false)
                }
                if (months.isNotEmpty()) {
                    item { SectionTitle("Po měsících") }
                    items(months) { (d, v, ch) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (d == t) "Dnes" else "${d.monthValue}/${d.year}", Modifier.weight(1f))
                            ch?.let {
                                Text("${if (it >= 0) "+" else ""}${money(it)}", style = MaterialTheme.typography.bodySmall,
                                    color = if (it >= 0) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(end = 12.dp))
                            }
                            Text(money(v), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}
