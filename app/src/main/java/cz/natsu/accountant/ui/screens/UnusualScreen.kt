package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Unusual
import cz.natsu.accountant.data.UnusualKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings

/** Neobvyklé platby: zdražení, stejná platba dvakrát, útrata v kategorii nad průměrem. */
@Composable
fun UnusualScreen(nav: NavController) {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val dc = s.decimalComma
    val t = today()
    val all = remember(fin, rates, s.budgetStartDay, s.defaultCurrency, dc, t) {
        if (fin.loaded) Unusual.detect(fin, s.budgetStartDay, rates, s.defaultCurrency, dc, t) else emptyList()
    }
    val txById = remember(fin) { fin.transactions.associateBy { it.id } }
    val dismissed = Unusual.dismissed(s.dismissedAlerts)
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val list = if (showHidden) all else all.filter { it.key !in dismissed }
    val hidden = all.count { it.key in dismissed }

    fun dismiss(key: String, on: Boolean) = container.settings.update { it.copy(dismissedAlerts = Unusual.setDismissed(it.dismissedAlerts, key, on)) }

    AppScaffold(title = "Neobvyklé platby", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) item {
                Text("Nic neobvyklého. Hlídá se zdražení pravidelných plateb, stejná platba dvakrát a útrata v kategorii výrazně nad průměrem.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(list, key = { it.key }) { a ->
                val off = a.key in dismissed
                Card(Modifier.fillMaxWidth().alpha(if (off) 0.6f else 1f)) {
                    Column(Modifier.padding(16.dp, 12.dp)) {
                        Row {
                            Icon(when (a.kind) {
                                UnusualKind.PRICE -> Icons.AutoMirrored.Filled.TrendingUp
                                UnusualKind.DUPLICATE -> Icons.Default.ContentCopy
                                UnusualKind.CATEGORY -> Icons.Default.PieChart
                            }, null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(a.title, fontWeight = FontWeight.Medium)
                                Text(a.text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (a.kind == UnusualKind.CATEGORY) Text("Největší výdaje", Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        a.txIds.mapNotNull { txById[it] }.forEach { tx ->
                            Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.txEdit(tx.id)) }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(tx.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatDate(tx.timestamp), Modifier.padding(horizontal = 8.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Money.format(tx.amount, fin.currencyOf(tx), dc))
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            a.plannedId?.let { id ->
                                ActionButton(Icons.Default.EventRepeat, "Otevřít plán", Modifier.weight(1f), primary = false) { nav.navigate(Routes.planned(id)) }
                            }
                            if (off) ActionButton(Icons.AutoMirrored.Filled.Undo, "Vrátit", Modifier.weight(1f), primary = false) { dismiss(a.key, false) }
                            else ActionButton(Icons.Default.Check, "V pořádku", Modifier.weight(1f)) { dismiss(a.key, true) }
                        }
                    }
                }
            }
            if (hidden > 0) item {
                TextButton(onClick = { showHidden = !showHidden }) { Text(if (showHidden) "Schovat vyřízené" else "Zobrazit vyřízené ($hidden)") }
            }
        }
    }
}
