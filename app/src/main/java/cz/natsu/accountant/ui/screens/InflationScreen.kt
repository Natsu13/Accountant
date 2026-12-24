package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.Inflation
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberSettings

/** Osobní inflace: zdražení vlastního nákupu z účtenek proti předchozímu období a proti inflaci ČSÚ. */
@Composable
fun InflationScreen(nav: NavController) {
    val s = rememberSettings()
    val dc = s.decimalComma
    val cur = s.defaultCurrency
    val points = rememberPricePoints()
    val store = LocalContainer.current.inflation
    val csu by store.data.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { store.refresh() }
    var period by rememberSaveable { mutableIntStateOf(Inflation.ROLLING) }
    AppScaffold(title = "Osobní inflace", onBack = { nav.popBackStack() }) { padding ->
        if (points == null) { Loading(); return@AppScaffold }
        val periods = remember(points, cur) { Inflation.periods(points, cur) }
        val r = remember(points, cur, period) { Inflation.compute(points, cur, period) }
        val official = remember(csu, period, cur, dc) { Inflation.officialRows(csu.yearly, csu.rolling, period, cur, dc) }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (periods.size > 1) item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    periods.forEach { p -> FilterChip(p == period, { period = p }, { Text(Inflation.title(p)) }) }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Tvůj nákup", style = MaterialTheme.typography.bodySmall, color = muted)
                        val pct = r.pct
                        if (pct == null) Text(Inflation.EMPTY, style = MaterialTheme.typography.bodyMedium)
                        else {
                            Text(Inflation.percent(pct, dc), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                            Text(Inflation.summary(r, cur, dc), style = MaterialTheme.typography.bodyMedium)
                        }
                        official.forEach { (label, value) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Text(value, fontWeight = FontWeight.Medium)
                            }
                        }
                        if (pct != null) Inflation.notes(r).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
                    }
                }
            }
            if (r.items.isNotEmpty()) item { SectionTitle("Výrobky od největšího zdražení") }
            items(r.items, key = { it.key + "|" + it.unit }) { i ->
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.priceDetail(i.key, exact = true)) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(i.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Inflation.prices(i, cur, dc), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Text(Inflation.percent(i.pct, dc), fontWeight = FontWeight.Medium,
                        color = if (i.now > i.before) MaterialTheme.colorScheme.error else if (i.now < i.before) CHEAP else muted)
                }
            }
        }
    }
}
