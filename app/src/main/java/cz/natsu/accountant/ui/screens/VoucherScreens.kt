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

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun rememberVouchers(): List<Voucher>? {
    val dao = LocalContainer.current.db.evidence()
    val l = remember { dao.observeVouchers() }.collectAsStateWithLifecycle(null).value
    val t = today()
    return remember(l, t) { l?.let { Vouchers.sort(it, t) } }
}

private fun icon(v: Voucher) = typeIcon(v.icon ?: Vouchers.DEFAULT_ICON)
private fun ink(v: Voucher) = if (Vouchers.darkText(v.color)) Color.Black else Color.White

/** Poukaz jako karta v její barvě: název, hodnota a platnost. */
@Composable
private fun VoucherFace(v: Voucher, modifier: Modifier = Modifier) {
    val dc = rememberSettings().decimalComma
    val on = ink(v)
    val usable = Vouchers.active(v, today())
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color(v.color).copy(alpha = if (usable) 1f else 0.45f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon(v), null, tint = on)
            Text(v.name, Modifier.weight(1f), color = on, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (v.code.isNotBlank()) Icon(if (v.format == "QR_CODE") Icons.Default.QrCode2 else Icons.Default.ViewWeek, null, tint = on)
        }
        Vouchers.value(v, dc)?.let { Text(it, color = on, style = MaterialTheme.typography.titleLarge) }
        Vouchers.validity(v, today())?.let { Text(it, color = on, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun VouchersScreen(nav: NavController) {
    val list = rememberVouchers()
    var shown by remember { mutableStateOf<Long?>(null) }
    AppScaffold(
        title = "Poukazy a karty", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.voucherEdit()) }) { Icon(Icons.Default.Add, "Nový poukaz") } },
    ) { padding ->
        if (list == null) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.isEmpty()) item {
                Text("Zatím nic. Přidej dárkový poukaz nebo věrnostní kartu, kód stačí vyfotit. U pokladny ho pak ukážeš z telefonu a před koncem platnosti ti přijde upozornění.")
            }
            items(list, key = { it.id }) { v -> VoucherFace(v, Modifier.fillMaxWidth().clickable { shown = v.id }) }
        }
    }
    list?.firstOrNull { it.id == shown }?.let { v -> VoucherCardDialog(v, { shown = null; nav.navigate(Routes.voucherEdit(v.id)) }) { shown = null } }
}

/** Dlaždice na přehledu; klepnutí na kartu ji rovnou ukáže. */
@Composable
internal fun VouchersTile(nav: NavController, maxRows: Int, modifier: Modifier) {
    val dc = rememberSettings().decimalComma
    val t = today()
    val list = rememberVouchers().orEmpty().filter { Vouchers.active(it, t) }
    var shown by remember { mutableStateOf<Long?>(null) }
    Column(modifier.clickable { nav.navigate(Routes.VOUCHERS) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (list.isEmpty()) Text("Přidej poukaz nebo kartu (Více → Poukazy a karty).", style = MaterialTheme.typography.bodySmall)
        list.take(maxRows).forEach { v ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(v.color)).clickable { shown = v.id }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon(v), null, Modifier.size(18.dp), tint = ink(v))
                Text(v.name, Modifier.weight(1f), color = ink(v), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                v.remaining?.let { Text(Money.format(it, v.currency, dc), color = ink(v), style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
            }
        }
        if (list.size > maxRows) Text("a další ${list.size - maxRows}…", style = MaterialTheme.typography.bodySmall)
    }
    list.firstOrNull { it.id == shown }?.let { v -> VoucherCardDialog(v, { shown = null; nav.navigate(Routes.voucherEdit(v.id)) }) { shown = null } }
}

/** Karta přes celou obrazovku pro pokladnu: kód na bílém podkladu a plný jas. */
@Composable
private fun VoucherCardDialog(v: Voucher, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val dc = rememberSettings().decimalComma
    val code = remember(v.code, v.format) { if (v.code.isBlank()) null else CardCodes.bitmap(v.format, v.code) }
    val on = ink(v)
    var spending by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
            onDispose { }
        }
        Column(Modifier.fillMaxSize().background(Color(v.color)).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon(v), null, Modifier.size(32.dp), tint = on)
                Text(v.name, Modifier.weight(1f), color = on, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                IconButton(onDismiss) { Icon(Icons.Default.Close, "Zavřít", tint = on) }
            }
            Vouchers.value(v, dc)?.let { Text(it, color = on, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold) }
            Vouchers.validity(v, today())?.let { Text(it, color = on, style = MaterialTheme.typography.bodyLarge) }
            if (v.code.isNotBlank()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(vertical = 20.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (code != null) {
                    val linear = code.height == 1
                    Image(code.asImageBitmap(), "Kód karty", if (linear) Modifier.fillMaxWidth().height(130.dp) else Modifier.fillMaxWidth(0.8f).aspectRatio(code.width.toFloat() / code.height),
                        contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
                }
                Text(v.code, color = Color.Black, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                if (code == null) Text("Obrázek kódu z tohohle čísla udělat nejde (${Barcodes.label(v.format)}). Nadiktuj číslo, nebo v úpravě zkontroluj druh kódu.",
                    color = Color.DarkGray, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            if (v.note.isNotBlank()) Text(v.note, color = on)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = ButtonDefaults.buttonColors(containerColor = on, contentColor = Color(v.color))
                if ((v.remaining ?: 0) > 0) Button({ spending = true }, Modifier.weight(1f), colors = colors) { BtnIcon(Icons.Default.ShoppingCart); Text("Utratit", maxLines = 1) }
                Button(onEdit, Modifier.weight(1f), colors = colors) { BtnIcon(Icons.Default.Edit); Text("Upravit", maxLines = 1) }
            }
        }
        if (spending) SpendDialog(v, dc, { spending = false }) { left -> scope.launch { dao.update(v.copy(remaining = left)) } }
    }
}

@Composable
private fun SpendDialog(v: Voucher, dc: Boolean, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    val ctx = rememberCalcContext()
    var expr by remember { mutableStateOf("") }
    val a = evaluateAmount(expr, v.currency, ctx).minor
    val left = v.remaining!!
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Kolik jsi utratil(a)?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(expr, { expr = it }, v.currency, "Částka", Modifier.fillMaxWidth())
                TextButton({ expr = Money.toInput(left, v.currency, dc) }) { Text("Všechno (${Money.format(left, v.currency, dc)})") }
                if (a != null && a > left) Text("Na poukazu je jen ${Money.format(left, v.currency, dc)}.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = a != null && a in 1..left, onClick = { onSave(left - a!!); onDismiss() }) { Text("Uložit") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}

@Composable
fun VoucherEditScreen(nav: NavController, id: Long) {
    val s = rememberSettings()
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    val all = rememberVouchers()
    val existing = all?.firstOrNull { it.id == id }
    if (all == null || (id > 0 && existing == null)) { AppScaffold(title = "Poukaz", onBack = { nav.popBackStack() }) { Loading() }; return }
    val dc = s.decimalComma
    val currency = existing?.currency ?: s.defaultCurrency
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var value by remember { mutableStateOf(existing?.remaining?.let { Money.toInput(it, currency, dc) } ?: "") }
    var hasEnd by remember { mutableStateOf(existing?.expires != null) }
    var end by remember { mutableStateOf(dayToMillis(existing?.expires ?: LocalDate.now().plusYears(1).toEpochDay())) }
    var code by remember { mutableStateOf(existing?.code ?: "") }
    var format by remember { mutableStateOf(existing?.format ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[all.size % Palette.colors.size]) }
    var icon by remember { mutableStateOf(existing?.icon ?: Vouchers.DEFAULT_ICON) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val shape = format.ifBlank { Barcodes.guess(code) }
    AppScaffold(title = if (existing == null) "Nový poukaz nebo karta" else "Upravit poukaz", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } }) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Název (např. obchod)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            AmountField(value, { value = it }, currency, if (existing == null) "Hodnota" else "Zbývá", Modifier.fillMaxWidth(), hint = "U věrnostní karty nech prázdné")
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Omezená platnost", Modifier.weight(1f)); Switch(hasEnd, { hasEnd = it }) }
            if (hasEnd) DateField(end, { end = it }, Modifier.fillMaxWidth(), label = "Platí do")
            CardCodeButton { c, f -> code = c; format = f }
            OutlinedTextField(code, { code = it; format = "" }, label = { Text("Číslo nebo kód karty") }, modifier = Modifier.fillMaxWidth())
            if (code.isNotBlank()) {
                Dropdown("Druh kódu", Barcodes.FORMATS, Barcodes.FORMATS.firstOrNull { it.first == shape }, { it.second }, { format = it.first }, Modifier.fillMaxWidth())
                if (remember(shape, code) { CardCodes.bitmap(shape, code.trim()) } == null)
                    Text("Tenhle druh k číslu nesedí, ukáže se jen číslo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            IconPicker(icon, { icon = it ?: Vouchers.DEFAULT_ICON })
            ColorPicker(color) { color = it }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Archivovat", Modifier.weight(1f)); Switch(archived, { archived = it }) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val v = if (value.isBlank()) null else evaluateAmount(value, currency, ctx).minor
                error = when {
                    name.isBlank() -> "Vyplň název"
                    value.isNotBlank() && (v == null || v < 0) -> "Hodnota není platná"
                    else -> null
                }
                if (error != null) return@Button
                val x = Voucher(id = existing?.id ?: 0, name = name.trim(), currency = currency, initial = if (v == null) null else maxOf(existing?.initial ?: v, v), remaining = v,
                    expires = if (hasEnd) millisToDay(end) else null, code = code.trim(), format = if (code.isBlank()) "" else shape, color = color, icon = icon, note = note.trim(),
                    archived = archived, sortOrder = existing?.sortOrder ?: all.size, createdAt = existing?.createdAt ?: System.currentTimeMillis())
                scope.launch { if (existing == null) dao.insert(x) else dao.update(x); nav.popBackStack() }
            }) { BtnIcon(Icons.Default.Check); Text("Uložit") }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat poukaz?", "„${existing.name}“ se smaže i s kódem.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack() } }, { confirmDelete = false })
}
