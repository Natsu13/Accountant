@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import android.content.Context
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.RecurringCandidate
import cz.natsu.accountant.data.Recurring
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.switchTab
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val PREFS = "recurring"

/** Skryté návrhy (klíče skupin) – uložené v SharedPreferences. */
private class Dismissed(private val ctx: Context) {
    var keys by mutableStateOf(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("dismissed", emptySet())!!.toSet())
        private set
    fun set(v: Set<String>) {
        keys = v
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("dismissed", v).apply()
    }
}

@Composable
private fun rememberDismissed(): Dismissed {
    val ctx = LocalContext.current.applicationContext
    return remember { Dismissed(ctx) }
}

/** Návrhy opakovaných plateb pro aktuální data (bez skrytých). */
@Composable
internal fun rememberRecurring(): List<RecurringCandidate> {
    val fin = rememberFinance()
    val d = rememberDismissed()
    return remember(fin, d.keys) { if (fin.loaded) Recurring.detect(fin, LocalDate.now(), d.keys) else emptyList() }
}

/** Upozornění do seznamu plánů: „našel jsem N opakovaných plateb“. */
@Composable
internal fun RecurringBanner(nav: NavController, modifier: Modifier = Modifier) {
    val list = rememberRecurring()
    if (list.isEmpty()) return
    Card(modifier) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("V historii je ${list.size} ${if (list.size in 2..4) "pravidelné pohyby" else if (list.size == 1) "pravidelný pohyb" else "pravidelných pohybů"} bez plánu",
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { nav.switchTab(Routes.RECURRING) }) { Text("Ukázat") }
        }
    }
}

@Composable
fun RecurringScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val dismissed = rememberDismissed()
    val list = remember(fin, dismissed.keys) { if (fin.loaded) Recurring.detect(fin, LocalDate.now(), dismissed.keys) else emptyList() }
    var created by remember { mutableStateOf(0) }
    val dc = s.decimalComma

    AppScaffold(title = "Opakované platby", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Pohyby, které se v historii opakují pravidelně a ještě nemají plán. Z plánu je uvidíš v kalendáři a výhledu " +
                    "a dosavadní pohyby se k němu přiřadí.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (created > 0) item { Text("Přidáno plánů: $created", color = Color(0xFF43A047)) }
            if (list.isEmpty()) item {
                Text(if (dismissed.keys.isEmpty()) "Nic dalšího jsem nenašel. Stačí aspoň 3 platby se stejným názvem v pravidelném rozestupu."
                    else "Nic dalšího jsem nenašel.", style = MaterialTheme.typography.bodyMedium)
            }
            items(list, key = { it.key }) { c ->
                val acc = fin.accountById[c.accountId]
                val cur = acc?.currency ?: s.defaultCurrency
                val cat = c.categoryId?.let { fin.categoryById[it] }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sign = if (c.kind == TxKind.INCOME) 1 else -1
                            Text((if (c.amountVaries) "~" else "") + Money.format(sign * c.amount, cur, dc),
                                color = if (sign > 0) Color(0xFF43A047) else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                        }
                        Text("${c.periodLabel} · ${c.count}× · naposledy ${shortDate(c.last)} · další asi ${shortDate(c.next)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (cat != null) { ColorDot(cat.color, 8.dp); Spacer(Modifier.width(6.dp)) }
                            Text(listOfNotNull(acc?.name, cat?.name, if (c.amountVaries) "částka se mění" else null).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    val id = repo.createPlanFromHistory(c)
                                    created++
                                    nav.navigate(Routes.planned(id))
                                }
                            }) { Text("Vytvořit plán") }
                            OutlinedButton(onClick = { dismissed.set(dismissed.keys + c.key) }) { Text("Není to pravidelné") }
                        }
                    }
                }
            }
            if (dismissed.keys.isNotEmpty()) item {
                TextButton(onClick = { dismissed.set(emptySet()) }) { Text("Znovu ukázat skryté (${dismissed.keys.size})") }
            }
        }
    }
}
