@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
private fun rememberMeters(): List<Meter>? {
    val dao = LocalContainer.current.db.evidence()
    return remember { dao.observeMeters() }.collectAsStateWithLifecycle(null).value
}

@Composable
fun MetersScreen(nav: NavController) {
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val dc = rememberSettings().decimalComma
    val meters = rememberMeters()
    val readings by remember { dao.observeReadings() }.collectAsStateWithLifecycle(emptyList())
    var adding by remember { mutableStateOf<Meter?>(null) }
    var removing by remember { mutableStateOf<MeterReading?>(null) }
    var openId by remember { mutableStateOf<Long?>(null) }
    AppScaffold(
        title = "Energie a zálohy", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.meterEdit()) }) { Icon(Icons.Default.Add, "Nový měřič") } },
    ) { padding ->
        if (meters == null) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (meters.isEmpty()) item {
                Text("Zatím žádný měřič. Přidej elektřinu, plyn nebo vodu s cenou a zálohou z faktury a občas opiš stav. " +
                    "Uvidíš, jestli tě při vyúčtování čeká přeplatek nebo nedoplatek.")
            }
            items(meters, key = { it.id }) { m ->
                val e = remember(m, readings) { Meters.estimate(m, readings, today()) }
                val history = remember(m, readings) { Meters.history(m, readings) }
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.meterEdit(m.id)) }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (m.name == Meters.kind(m.kind).label) m.name else "${m.name} · ${Meters.kind(m.kind).label}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (e != null) {
                            val (label, value) = Meters.headline(m, e, dc)
                            Text(label, style = MaterialTheme.typography.labelLarge)
                            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                                color = if (m.advance > 0 && e.difference < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            Meters.rows(m, e, dc).forEach { (a, b) -> FactRow(a, b) }
                        }
                        Text(if (e != null) Meters.note(m, e) else Meters.NO_ESTIMATE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        history.take(if (openId == m.id) Int.MAX_VALUE else 2).forEach { u ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${Loans.date(u.reading.day)}: ${Loans.number(u.reading.value, dc)} ${m.unit}", style = MaterialTheme.typography.bodyMedium)
                                    Meters.usageText(m, u, dc)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                                IconButton({ removing = u.reading }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Smazat odečet", Modifier.size(18.dp)) }
                            }
                        }
                        if (history.size > 2 && openId != m.id) TextButton({ openId = m.id }) { Text("Všechny odečty (${history.size})") }
                        if (m.archived) Text("Archivováno", style = MaterialTheme.typography.labelSmall)
                        else ActionButton(Icons.Default.Add, "Zapsat odečet") { adding = m }
                    }
                }
            }
        }
    }
    adding?.let { m -> ReadingDialog(m, readings.filter { it.meterId == m.id }, dc) { adding = null } }
    removing?.let { r -> ConfirmDialog("Smazat odečet?", "Odhad se spočítá znovu bez něj.", "Smazat", { scope.launch { dao.delete(r) } }, { removing = null }) }
}

@Composable
private fun ReadingDialog(m: Meter, readings: List<MeterReading>, dc: Boolean, onDismiss: () -> Unit) {
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(System.currentTimeMillis()) }
    var value by remember { mutableStateOf("") }
    val v = Loans.parse(value)
    val last = readings.filter { it.day <= millisToDay(date) }.maxByOrNull { it.day }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(m.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(date, { date = it }, Modifier.fillMaxWidth())
                OutlinedTextField(value, { value = it }, label = { Text("Stav (${m.unit})") }, singleLine = true, isError = value.isNotBlank() && v == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                last?.let {
                    Text(if (v != null && v < it.value) "Je to míň než ${Loans.number(it.value, dc)} minule. Ulož jen, když se měřič vyměnil."
                        else "Minule ${Loans.number(it.value, dc)} ${m.unit} (${Loans.date(it.day)})", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = v != null, onClick = {
            scope.launch { dao.insert(MeterReading(meterId = m.id, day = millisToDay(date), value = v!!)); onDismiss() }
        }) { Text("Uložit") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}

@Composable
fun MeterEditScreen(nav: NavController, id: Long) {
    val s = rememberSettings()
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    val meters = rememberMeters()
    val existing = meters?.firstOrNull { it.id == id }
    if (meters == null || (id > 0 && existing == null)) { AppScaffold(title = "Měřič", onBack = { nav.popBackStack() }) { Loading() }; return }
    val dc = s.decimalComma
    val currency = existing?.currency ?: s.defaultCurrency
    var kind by remember { mutableStateOf(Meters.kind(existing?.kind ?: "ELECTRICITY")) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var price by remember { mutableStateOf(existing?.let { Loans.number(it.price, dc) } ?: "") }
    var factor by remember { mutableStateOf(Loans.number(existing?.factor ?: 1.0, dc)) }
    var fixed by remember { mutableStateOf(existing?.fixed?.takeIf { it > 0 }?.let { Money.toInput(it, currency, dc) } ?: "") }
    var advance by remember { mutableStateOf(existing?.advance?.takeIf { it > 0 }?.let { Money.toInput(it, currency, dc) } ?: "") }
    var start by remember { mutableStateOf(dayToMillis(existing?.periodStart ?: LocalDate.now().withDayOfYear(1).toEpochDay())) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    AppScaffold(title = if (existing == null) "Nový měřič" else "Upravit měřič", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } }) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Dropdown("Co se měří", Meters.KINDS, kind, { it.label }, { kind = it; factor = Loans.number(it.factor, dc) }, Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it }, label = { Text("Název (nepovinný, např. Chata)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(price, { price = it }, label = { Text("Cena za ${kind.billed} včetně DPH ($currency)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Z poslední faktury, i s distribucí") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (kind.billed != kind.unit) OutlinedTextField(factor, { factor = it }, label = { Text("Kolik ${kind.billed} je v 1 ${kind.unit}") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            AmountField(fixed, { fixed = it }, currency, "Stálé platby za měsíc", Modifier.fillMaxWidth(), hint = "Jistič, paušál, … (nepovinné)")
            AmountField(advance, { advance = it }, currency, "Záloha za měsíc", Modifier.fillMaxWidth(), hint = "Kolik platíš teď")
            DateField(start, { start = it }, Modifier.fillMaxWidth(), label = "Začátek zúčtovacího období")
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Archivovat", Modifier.weight(1f)); Switch(archived, { archived = it }) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val p = Loans.parse(price); val f = Loans.parse(factor)
                fun opt(t: String) = if (t.isBlank()) 0L else evaluateAmount(t, currency, ctx).minor?.takeIf { it >= 0 }
                val fx = opt(fixed); val adv = opt(advance)
                error = when {
                    p == null -> "Zadej cenu za ${kind.billed}"
                    f == null || f <= 0 -> "Přepočet musí být větší než nula"
                    fx == null || adv == null -> "Částka není platná"
                    else -> null
                }
                if (error != null) return@Button
                val m = Meter(id = existing?.id ?: 0, name = name.trim().ifBlank { kind.label }, kind = kind.code, unit = kind.unit, currency = currency, price = p!!, factor = f!!,
                    fixed = fx!!, advance = adv!!, periodStart = millisToDay(start), note = note.trim(), archived = archived,
                    sortOrder = existing?.sortOrder ?: meters.size, createdAt = existing?.createdAt ?: System.currentTimeMillis())
                scope.launch { if (existing == null) dao.insert(m) else dao.update(m); nav.popBackStack() }
            }) { BtnIcon(Icons.Default.Check); Text("Uložit") }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat měřič?", "„${existing.name}“ se smaže i se všemi odečty.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack() } }, { confirmDelete = false })
}
