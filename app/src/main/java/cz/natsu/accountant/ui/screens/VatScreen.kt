@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.data.*
import cz.natsu.accountant.rates.VatDownload
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.launch

/** Země a sazby DPH po úpravách v nastavení. */
@Composable
internal fun rememberVat(): VatBook {
    val raw = rememberSettings().vatRates
    return remember(raw) { VatEdits.parse(raw).book() }
}

internal fun ratesText(l: List<Int>, dc: Boolean) = l.joinToString(" / ") { Shopping.rateText(it, dc).removeSuffix(" %") } + " %"

/** Editor sazeb DPH: úpravy, vlastní země a načtení z veřejného seznamu. */
@Composable
fun VatScreen(nav: NavController) {
    val c = LocalContainer.current
    val s = rememberSettings()
    val dc = s.decimalComma
    val scope = rememberCoroutineScope()
    val edits = remember(s.vatRates) { VatEdits.parse(s.vatRates) }
    val book = remember(edits) { edits.book() }
    var q by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<VatCountry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<Pair<VatCountry, List<Int>>>?>(null) }
    fun save(f: (VatEdits) -> VatEdits) = c.settings.update { it.copy(vatRates = f(VatEdits.parse(it.vatRates)).encode()) }

    AppScaffold(title = "Sazby DPH", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(Modifier.padding(padding).imePadding().fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Používají se v nákupní kalkulačce a synchronizují se s webem. Klepnutím na zemi sazby upravíš.", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(Icons.Default.CloudDownload, if (busy) "Načítám…" else "Načíst sazby", Modifier.weight(1f), enabled = !busy) {
                            busy = true; message = null
                            scope.launch {
                                try {
                                    val diff = VatSource.changes(book, VatDownload.load(today()))
                                    save { it.copy(loadedAt = today().toEpochDay()) }
                                    if (diff.isEmpty()) message = "Sazby jsou aktuální." else found = diff
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                                    message = "Sazby se nepovedlo načíst. Zkontroluj připojení a zkus to znovu."
                                } finally { busy = false }
                            }
                        }
                        ActionButton(Icons.Default.Add, "Přidat zemi", Modifier.weight(1f), primary = false) { edit = VatCountry("", "", s.defaultCurrency, emptyList()) }
                    }
                    message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    Text("Zdroj: ${VatSource.NAME}, země EU a Velká Británie." + (edits.loadedAt?.let { " Naposledy ${Loans.date(it)}." } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text("Hledat zemi nebo měnu") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = androidx.compose.foundation.shape.CircleShape)
            }
            items(book.search(q), key = { it.code }) { v ->
                CenteredListItem({ Text(v.name) }, Modifier.clickable { edit = v }, { Text(v.flag, style = MaterialTheme.typography.headlineSmall) },
                    { Text(v.currency + when { v.own -> " · vlastní"; v.code in edits.rates -> " · upraveno"; else -> "" }) },
                    { Text(ratesText(v.rates, dc), style = MaterialTheme.typography.titleSmall) })
            }
        }
    }
    edit?.let { v ->
        VatEditDialog(v, v.code in edits.rates, dc, { edit = null }, { x -> save { it.with(if (x.code.isEmpty()) x.copy(code = it.newCode()) else x) } }, { save { it.without(v.code) } })
    }
    found?.let { l ->
        AlertDialog({ found = null }, title = { Text("Nalezené změny") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    l.forEach { (v, n) ->
                        Column {
                            Text("${v.flag} ${v.name}", fontWeight = FontWeight.SemiBold)
                            Text("${ratesText(v.rates, dc)} → ${ratesText(n, dc)}")
                        }
                    }
                }
            },
            confirmButton = { TextButton({ save { e -> l.fold(e) { a, (v, n) -> a.with(v.copy(rates = n)) } }; message = "Sazby jsou upravené."; found = null }) { BtnIcon(Icons.Default.Check); Text("Použít") } },
            dismissButton = { TextButton({ found = null }) { Text("Nechat moje") } })
    }
}

/** Sazby jedné země; první je základní. Prázdný kód = nová vlastní země. */
@Composable
private fun VatEditDialog(v: VatCountry, changed: Boolean, dc: Boolean, onDismiss: () -> Unit, onSave: (VatCountry) -> Unit, onReset: () -> Unit) {
    val own = v.code.isEmpty() || v.own
    var name by remember { mutableStateOf(v.name) }
    var currency by remember { mutableStateOf(v.currency) }
    var rates by remember { mutableStateOf(v.rates) }
    var text by remember { mutableStateOf("") }
    val typed = Shopping.parseRate(text)
    fun add() { typed?.let { rates = (rates + it).distinct(); text = "" } }
    val all = if (typed != null) (rates + typed).distinct() else rates
    AlertDialog(onDismiss, title = { Text(if (v.code.isEmpty()) "Nová země" else "${v.flag} ${v.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (own) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Název") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                    Dropdown("Měna", remember { (Currencies.common + VatCountries.ALL.map { it.currency } + v.currency).distinct() }, currency, { "$it (${Currencies.symbol(it)})" }, { currency = it }, Modifier.fillMaxWidth())
                }
                if (rates.isNotEmpty()) Text("Klepnutím zvolíš základní sazbu.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rates.forEachIndexed { i, r ->
                        InputChip(i == 0, { rates = listOf(r) + (rates - r) }, { Text(Shopping.rateText(r, dc) + if (i == 0) " základní" else "") },
                            trailingIcon = { Icon(Icons.Default.Close, "Odebrat ${Shopping.rateText(r, dc)}", Modifier.size(18.dp).clickable { rates = rates - r }) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("Přidat sazbu") }, suffix = { Text("%") }, singleLine = true, isError = text.isNotBlank() && typed == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
                    FilledTonalIconButton({ add() }, Modifier.size(48.dp), enabled = typed != null) { Icon(Icons.Default.Add, "Přidat sazbu") }
                }
                if (v.own) TextButton({ onReset(); onDismiss() }) { BtnIcon(Icons.Default.Delete); Text("Smazat zemi") }
                else if (changed) TextButton({ onReset(); onDismiss() }) { BtnIcon(Icons.Default.Restore); Text("Obnovit výchozí") }
            }
        },
        confirmButton = { TextButton({ onSave(v.copy(name = name.trim(), currency = currency, rates = all)); onDismiss() }, enabled = all.isNotEmpty() && name.isNotBlank() && (text.isBlank() || typed != null)) { BtnIcon(Icons.Default.Check); Text("Uložit") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } })
}
