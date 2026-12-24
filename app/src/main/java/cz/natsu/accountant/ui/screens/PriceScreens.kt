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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.PricePoint
import cz.natsu.accountant.data.Prices
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.LineChart
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings

internal val CHEAP = Color(0xFF43A047)

@Composable
internal fun rememberPricePoints(): List<PricePoint>? {
    val fin = rememberFinance()
    val dao = LocalContainer.current.db.transactions()
    val items = remember(dao) { dao.observeAllItems() }.collectAsStateWithLifecycle(null).value
    return remember(items, fin) { if (items == null || !fin.loaded) null else Prices.points(items, fin) }
}

private fun per(p: PricePoint) = p.unit?.let { " /$it" } ?: ""

private fun dmy(p: PricePoint) = "${p.date.dayOfMonth}. ${p.date.monthValue}. ${p.date.year}"

/** Hledání položek z účtenek: výrobky s rozpětím cen a obchody. */
@Composable
fun PriceSearchScreen(nav: NavController) {
    val s = rememberSettings()
    val points = rememberPricePoints()
    var query by rememberSaveable { mutableStateOf("") }
    val dc = s.decimalComma
    AppScaffold(title = "Ceny z účtenek", onBack = { nav.popBackStack() }) { padding ->
        if (points == null) { Loading(); return@AppScaffold }
        val found = remember(points, query) { Prices.search(points, query) }
        val products = remember(found) { Prices.products(found) }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    label = { Text("Hledat položku (např. mléko, máslo)") })
            }
            if (points.isEmpty()) item {
                Text("Zatím žádné položky. Naskenuj účtenku nebo rozepiš výdaj na položky – pak tu půjde hledat a srovnávat ceny.",
                    style = MaterialTheme.typography.bodyMedium)
            } else if (products.isEmpty()) item { Text("Nic nenalezeno.", style = MaterialTheme.typography.bodyMedium) }
            // srovnání všeho, co odpovídá dotazu (různé názvy téhož v různých obchodech)
            if (query.isNotBlank() && products.size > 1) item {
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.priceDetail(query, exact = false)) }) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Srovnat vše pro „${query.trim()}“", fontWeight = FontWeight.Medium)
                        Text("${found.size} nákupů · ${products.size} názvů · ${found.map { it.shop.lowercase() }.distinct().size} obchodů",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (query.isBlank() && products.isNotEmpty()) item { SectionTitle("Nejčastěji kupované") }
            items(products.take(100), key = { it.key }) { p ->
                val cur = p.last.currency
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.priceDetail(p.key, exact = true)) }) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Money.format(p.last.price, cur, dc) + per(p.last), fontWeight = FontWeight.Medium)
                        }
                        val range = if (p.min == p.max) "" else " · ${Money.format(p.min, cur, dc)} – ${Money.format(p.max, cur, dc)}"
                        Text("${p.count}× · ${p.shops.joinToString(", ")}$range · naposledy ${p.last.shop} ${shortDate(p.last.date)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Detail výrobku: vývoj ceny, srovnání obchodů a všechny nákupy. [exact] = [q] je normalizovaný název, jinak hledaný text. */
@Composable
fun PriceDetailScreen(nav: NavController, q: String, exact: Boolean) {
    val s = rememberSettings()
    val points = rememberPricePoints()
    val dc = s.decimalComma
    val list = remember(points, q, exact) {
        points?.let { all -> if (exact) all.filter { Prices.normalize(it.item.name) == q } else Prices.search(all, q) }
    }
    val title = list?.firstOrNull()?.item?.name?.takeIf { exact } ?: "„$q“"
    AppScaffold(title = title, onBack = { nav.popBackStack() }) { padding ->
        if (list == null) { Loading(); return@AppScaffold }
        if (list.isEmpty()) { Text("Nic nenalezeno.", Modifier.padding(padding).padding(16.dp)); return@AppScaffold }
        val cur = list.first().currency
        val shops = remember(list) { Prices.byShop(list) }
        val chronological = remember(list) { list.sortedBy { it.date } }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val last = list.first()
                        Text("Naposledy ${Money.format(last.price, last.currency, dc)}${per(last)} · ${last.shop} · ${dmy(last)}",
                            fontWeight = FontWeight.Medium)
                        Text("Nejlevněji ${Money.format(list.minOf { it.price }, cur, dc)} · nejdráž ${Money.format(list.maxOf { it.price }, cur, dc)} · " +
                            "průměr ${Money.format(list.sumOf { it.price } / list.size, cur, dc)} · ${list.size}× koupeno",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (chronological.size >= 2) {
                            val first = chronological.first()
                            val diff = last.price - first.price
                            if (diff != 0L && first.price > 0) Text(
                                "Od ${dmy(first)} ${if (diff > 0) "zdraženo" else "zlevněno"} o ${Money.format(kotlin.math.abs(diff), cur, dc)} " +
                                    "(${if (diff > 0) "+" else "−"}${kotlin.math.abs(diff) * 100 / first.price} %)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (diff > 0) MaterialTheme.colorScheme.error else CHEAP)
                        }
                    }
                }
            }
            if (chronological.size >= 2) item {
                LineChart(chronological.map { shortDate(it.date) to it.price }, { Money.format(it, cur, dc) },
                    MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(180.dp), zeroBased = false)
            }
            if (shops.size > 1 || shops.isNotEmpty()) item { SectionTitle("Podle obchodu (poslední cena)") }
            items(shops, key = { "s" + it.shop }) { sp ->
                val cheapest = sp === shops.first() && shops.size > 1
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(sp.shop, fontWeight = FontWeight.Medium, color = if (cheapest) CHEAP else Color.Unspecified)
                        Text("${sp.count}× · nejlevněji ${Money.format(sp.min, sp.last.currency, dc)} · průměr ${Money.format(sp.avg, sp.last.currency, dc)} · " +
                            "naposledy ${shortDate(sp.last.date)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(Money.format(sp.last.price, sp.last.currency, dc) + per(sp.last), fontWeight = FontWeight.SemiBold,
                        color = if (cheapest) CHEAP else Color.Unspecified)
                }
            }
            item { SectionTitle("Nákupy") }
            items(list, key = { "p" + it.item.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.txEdit(p.tx.id)) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val qty = p.item.quantity?.let { cz.natsu.accountant.data.ItemNames.formatQty(it, p.item.unit, dc).let { q -> if (p.item.unit == null) "$q ks" else q } }
                        Text(listOfNotNull(dmy(p), p.tx.title, qty?.let { "$it × ${Money.format(p.price, p.currency, dc)}${per(p)}" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(Money.format(p.lineAmount, p.currency, dc))
                }
            }
        }
    }
}
