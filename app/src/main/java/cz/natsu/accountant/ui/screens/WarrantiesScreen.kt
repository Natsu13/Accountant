package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.VerifiedUser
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.Warranties
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings

/** Záruky věcí z účtenek: nejdřív ty, co končí nejdřív; klepnutí otevře pohyb s účtenkou. */
@Composable
fun WarrantiesScreen(nav: NavController) {
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    val dao = LocalContainer.current.db.transactions()
    val items = remember(dao) { dao.observeAllItems() }.collectAsStateWithLifecycle(null).value
    val t = today()
    val all = remember(items, fin, t) { Warranties.list(items.orEmpty(), fin.transactions, t) }
    var showExpired by rememberSaveable { mutableStateOf(false) }
    val expired = all.count { !it.active }

    AppScaffold(title = "Záruky", onBack = { nav.popBackStack() }) { padding ->
        if (items == null || !fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (expired == all.size) item {
                Text("Žádná platná záruka. Nastavíš ji u výdaje: v položkách účtenky klepni na množství a vyber délku záruky. Měsíc před koncem přijde upozornění.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(all.filter { it.active || showExpired }, key = { it.item.id }) { w ->
                Card(onClick = { nav.navigate(Routes.txEdit(w.tx.id)) }, modifier = Modifier.fillMaxWidth().alpha(if (w.active) 1f else 0.6f)) {
                    Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val color = if (w.soon) MaterialTheme.colorScheme.error else if (w.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        Icon(Icons.Default.VerifiedUser, null, tint = color)
                        Column(Modifier.weight(1f)) {
                            Text(w.item.name.ifBlank { w.tx.title }, fontWeight = FontWeight.Medium)
                            Text("Do ${formatDate(w.until)} · ${Warranties.left(w, t)}", style = MaterialTheme.typography.bodyMedium, color = color)
                            Text("${w.tx.title} · ${formatDate(w.tx.timestamp)} · ${Money.format(w.item.amount, fin.currencyOf(w.tx), dc)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (w.tx.receiptImage != null) Icon(Icons.AutoMirrored.Filled.ReceiptLong, "Má účtenku", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (expired > 0) item {
                TextButton(onClick = { showExpired = !showExpired }) { Text(if (showExpired) "Schovat prošlé" else "Zobrazit prošlé ($expired)") }
            }
        }
    }
}
