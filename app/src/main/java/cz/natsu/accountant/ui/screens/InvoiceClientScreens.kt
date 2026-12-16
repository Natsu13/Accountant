@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.material.icons.filled.Save
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceKind
import cz.natsu.accountant.data.InvoiceState
import cz.natsu.accountant.data.InvoiceStatus
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.rememberSettings
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.toArgb
import cz.natsu.accountant.data.InvoiceFx
import cz.natsu.accountant.ui.BarGroup
import cz.natsu.accountant.ui.BarSeries
import cz.natsu.accountant.ui.ColumnChart
import java.time.LocalDate
import java.time.YearMonth
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.CompanyLookupClient
import cz.natsu.accountant.data.Ico
import cz.natsu.accountant.data.InvoiceClient
import cz.natsu.accountant.data.Vies
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import kotlinx.coroutines.launch

@Composable
private fun rememberClients(): List<InvoiceClient>? {
    val dao = LocalContainer.current.db.invoices()
    return remember(dao) { dao.observeClients() }.collectAsStateWithLifecycle(null).value
}

/** Seznam odběratelů s hledáním. */
@Composable
fun InvoiceClientsScreen(nav: NavController) {
    val clients = rememberClients()
    var query by remember { mutableStateOf("") }
    AppScaffold(
        title = "Odběratelé", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.clientEdit()) }) { Icon(Icons.Default.Add, "Nový odběratel") } },
    ) { padding ->
        if (clients == null) { Loading(); return@AppScaffold }
        val q = query.trim().lowercase()
        val shown = if (q.isEmpty()) clients else clients.filter {
            q in it.name.lowercase() || q in it.ico || q in it.dic.lowercase() || q in it.city.lowercase() || q in it.email.lowercase()
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (clients.isNotEmpty()) item {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Hledat název, IČ, město…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp))
            }
            if (clients.isEmpty()) item {
                Text("Zatím žádný odběratel. Přidej ho tlačítkem + – stačí zadat IČ a údaje se načtou z registru ARES.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            items(shown, key = { it.id }) { c ->
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.client(c.id)) },
                    headlineContent = { Text(c.name) },
                    supportingContent = {
                        Text(listOfNotNull(c.ico.takeIf { it.isNotBlank() }?.let { "IČ $it" }, c.city.takeIf { it.isNotBlank() },
                            if (c.archived) "archivováno" else null).joinToString(" · "))
                    },
                )
            }
        }
    }
}

/** Přehled odběratele: kontakty, souhrn faktur a jejich seznam; úprava tlačítkem. */
@Composable
fun InvoiceClientDetailScreen(nav: NavController, id: Long) {
    val d = rememberInvoiceData()
    val dc = rememberSettings().decimalComma
    val context = LocalContext.current
    val c = d?.clientById?.get(id)
    // smazaný (např. z úpravy) → zpět na seznam
    if (d != null && c == null) LaunchedEffect(Unit) { nav.popBackStack() }
    if (d == null || c == null) { AppScaffold(title = "Odběratel", onBack = { nav.popBackStack() }) { Loading() }; return }
    val t = todayDay()
    val rows = d.invoices.filter { it.clientId == id }.map { it to InvoiceFlow.state(it, t) }
    AppScaffold(
        title = c.name, onBack = { nav.popBackStack() },
        actions = { IconButton(onClick = { nav.navigate(Routes.clientEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") } },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.archived) Text("Archivováno – nenabízí se na nových fakturách", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.outline)
                        @Composable fun line(icon: ImageVector, text: String) {
                            if (text.isBlank()) return
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(10.dp)); Text(text)
                            }
                        }
                        line(Icons.Default.Business, listOfNotNull(c.ico.ifBlank { null }?.let { "IČ $it" }, c.dic.ifBlank { null }?.let { "DIČ $it" }).joinToString(" · "))
                        line(Icons.Default.Place, listOf(c.street, listOf(c.zip, c.city).filter(String::isNotBlank).joinToString(" "),
                            c.country.takeIf { it != "CZ" }.orEmpty()).filter(String::isNotBlank).joinToString(", "))
                        line(Icons.Default.Email, c.email)
                        line(Icons.Default.Phone, c.phone)
                        line(Icons.Default.Schedule, c.dueDays?.let { "Splatnost ${dueLabel(it)}" }.orEmpty())
                        line(Icons.AutoMirrored.Filled.Notes, c.note)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!c.archived && d.suppliers.isNotEmpty())
                        ActionButton(Icons.Default.Add, "Faktura", Modifier.weight(1f)) { nav.navigate(Routes.invoiceEdit(clientId = id)) }
                    ActionButton(Icons.Default.Edit, "Upravit", Modifier.weight(1f), primary = false) { nav.navigate(Routes.clientEdit(id)) }
                    if (c.email.isNotBlank()) ActionButton(Icons.Default.Email, "E-mail", Modifier.weight(1f), primary = false) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(c.email)))) }
                    }
                    if (c.phone.isNotBlank()) ActionButton(Icons.Default.Phone, "Volat", Modifier.weight(1f), primary = false) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + c.phone.filter { it.isDigit() || it == '+' }))) }
                    }
                }
            }
            val issued = rows.filter { it.first.status == InvoiceStatus.ISSUED }
            if (issued.isNotEmpty()) item {
                fun sums(l: List<Pair<Invoice, InvoiceState>>) = l.groupBy { it.first.currency }
                    .map { (cur, list) -> Money.format(list.sumOf { d.total(it.first) }, cur, dc) }.joinToString(" + ")
                val open = issued.filter { (it.second == InvoiceState.UNPAID || it.second == InvoiceState.OVERDUE) && it.first.kind != InvoiceKind.CREDIT_NOTE }
                val overdue = open.filter { it.second == InvoiceState.OVERDUE }
                val paid = issued.mapNotNull { (i, _) -> i.paidDate?.let { it - i.issueDate } }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Fakturováno: ${sums(issued)} (${issued.size})", fontWeight = FontWeight.SemiBold)
                        if (open.isNotEmpty()) Text("Neuhrazeno: ${sums(open)} (${open.size})")
                        if (overdue.isNotEmpty()) Text("Po splatnosti: ${sums(overdue)} (${overdue.size})", color = MaterialTheme.colorScheme.error)
                        if (paid.isNotEmpty()) Text("Platí v průměru za ${dueLabel(Math.round(paid.average()).toInt())} od vystavení",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (issued.isNotEmpty()) item { ClientYearChart(issued.map { it.first }, d, dc) }
            item { Text(if (rows.isEmpty()) "Zatím žádná faktura." else "Faktury", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
            items(rows, key = { it.first.id }) { (inv, st) ->
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.invoice(inv.id)) },
                    headlineContent = { Text(if (inv.status == InvoiceStatus.DRAFT) "Koncept" else inv.number) },
                    supportingContent = {
                        Text(if (st == InvoiceState.PAID) "uhrazeno ${fmtDay(inv.paidDate!!)}" else "splatnost ${fmtDay(inv.dueDate)}")
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(Money.format(d.total(inv), inv.currency, dc), fontWeight = FontWeight.SemiBold)
                            StateBadge(st)
                        }
                    },
                )
            }
        }
    }
}

/** Malý sloupcový graf za posledních 12 měsíců: vystaveno (podle data vystavení) × uhrazeno (podle data úhrady), v Kč. */
@Composable
private fun ClientYearChart(issued: List<Invoice>, d: InvoiceData, dc: Boolean) {
    val now = YearMonth.now()
    val months = (11 downTo 0).map { now.minusMonths(it.toLong()) }
    fun czk(inv: Invoice): Long? = when {
        inv.currency == "CZK" -> d.total(inv)
        InvoiceFx.applies(inv) -> InvoiceFx.czk(d.total(inv), inv)
        else -> null // cizí měna bez kurzu se nedá sečíst
    }
    val billed = HashMap<YearMonth, Long>(); val paid = HashMap<YearMonth, Long>()
    issued.forEach { inv ->
        val v = czk(inv) ?: return@forEach
        billed.merge(YearMonth.from(LocalDate.ofEpochDay(inv.issueDate)), v, Long::plus)
        if (inv.kind != InvoiceKind.CREDIT_NOTE) inv.paidDate?.let { paid.merge(YearMonth.from(LocalDate.ofEpochDay(it)), v, Long::plus) }
    }
    val groups = months.map { ym ->
        BarGroup("${ym.monthValue}", listOf((billed[ym] ?: 0L).coerceAtLeast(0).toDouble(), (paid[ym] ?: 0L).toDouble()))
    }
    if (groups.all { g -> g.values.all { it == 0.0 } }) return
    val series = listOf(BarSeries("Vystaveno", MaterialTheme.colorScheme.primary.toArgb()), BarSeries("Uhrazeno", 0xFF43A047.toInt()))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text("Vývoj za rok", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            ColumnChart(groups, series, { Money.format(it.toLong(), "CZK", dc) }, Modifier.fillMaxWidth().height(120.dp).padding(top = 4.dp))
        }
    }
}

/** Úprava odběratele: načtení z ARES podle IČ nebo názvu, ověření DIČ ve VIES. */
@Composable
fun InvoiceClientEditScreen(nav: NavController, id: Long) {
    val clients = rememberClients()
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val existing = clients?.firstOrNull { it.id == id }
    if (clients == null || (id > 0 && existing == null)) { AppScaffold(title = "Odběratel", onBack = { nav.popBackStack() }) { Loading() }; return }

    var f by remember { mutableStateOf(existing ?: InvoiceClient(name = "")) }
    var dueDays by remember { mutableStateOf(existing?.dueDays?.toString() ?: "") }
    var busy by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<InvoiceClient>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    // IČ, pro které se už ARES ptal automaticky (ať se při úpravách nedotazuje pořád dokola)
    var autoLoaded by remember { mutableStateOf(existing?.ico ?: "") }

    /** Údaje z registru do formuláře; kontakty a poznámka zůstanou. */
    fun apply(r: InvoiceClient) {
        f = f.copy(name = r.name, ico = r.ico, dic = r.dic, street = r.street, zip = r.zip, city = r.city, country = r.country)
        autoLoaded = r.ico
    }

    fun loadAres() {
        val ico = f.ico
        if (!Ico.isValid(ico)) { error = "IČ nemá platný kontrolní součet"; return }
        busy = true; error = null; info = null
        scope.launch {
            runCatching { CompanyLookupClient.aresByIco(ico) }
                .onSuccess { r -> if (r == null) error = "IČ $ico v registru ARES není" else { apply(r); info = "Načteno z ARES" } }
                .onFailure { error = "ARES nejde načíst: ${it.message}" }
            busy = false
        }
    }

    fun searchAres() {
        val name = f.name.trim()
        if (name.length < 3) { error = "Pro hledání zadej aspoň 3 znaky názvu"; return }
        busy = true; error = null; info = null
        scope.launch {
            runCatching { CompanyLookupClient.aresSearch(name) }
                .onSuccess { if (it.isEmpty()) error = "V ARES nic nenalezeno" else results = it }
                .onFailure { error = "ARES nejde načíst: ${it.message}" }
            busy = false
        }
    }

    fun checkVies() {
        if (Vies.split(f.dic) == null) { error = "DIČ musí začínat kódem státu, např. CZ12345678"; return }
        busy = true; error = null; info = null
        scope.launch {
            runCatching { CompanyLookupClient.vies(f.dic) }
                .onSuccess { r ->
                    when {
                        r == null -> error = "DIČ musí začínat kódem státu"
                        r.valid -> info = "DIČ je platné (VIES)" + if (r.name.isNotBlank()) ": ${r.name}" else ""
                        else -> error = "DIČ ve VIES není platné – firma není registrovaná k DPH v EU"
                    }
                    // u zahraničního odběratele doplnit, co chybí
                    if (r != null && r.valid && f.country != "CZ") f = f.copy(
                        name = f.name.ifBlank { r.name }, street = f.street.ifBlank { r.street },
                        zip = f.zip.ifBlank { r.zip }, city = f.city.ifBlank { r.city },
                    )
                }
                .onFailure { error = "VIES nejde ověřit: ${it.message}" }
            busy = false
        }
    }

    // automatické načtení, jakmile je zadané celé platné IČ
    LaunchedEffect(f.ico) {
        if (f.ico.length == 8 && f.ico != autoLoaded && Ico.isValid(f.ico)) { autoLoaded = f.ico; loadAres() }
    }

    AppScaffold(
        title = if (existing == null) "Nový odběratel" else "Upravit odběratele", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(f.ico, { f = f.copy(ico = it.filter(Char::isDigit).take(8)) }, label = { Text("IČ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = ::loadAres, enabled = !busy && f.ico.isNotBlank()) { BtnIcon(Icons.Default.CloudDownload); Text("Načíst z ARES") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(f.name, { f = f.copy(name = it) }, label = { Text("Název / jméno") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = ::searchAres, enabled = !busy && f.name.isNotBlank()) { Icon(Icons.Default.Search, "Hledat v ARES") }
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("Načítám…")
            }
            info?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(f.dic, { f = f.copy(dic = it.uppercase().replace(" ", "")) }, label = { Text("DIČ") }, singleLine = true,
                    modifier = Modifier.weight(1f))
                OutlinedButton(onClick = ::checkVies, enabled = !busy && f.dic.isNotBlank()) { BtnIcon(Icons.Default.VerifiedUser); Text("Ověřit") }
            }
            OutlinedTextField(f.street, { f = f.copy(street = it) }, label = { Text("Ulice a číslo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(f.zip, { f = f.copy(zip = it) }, label = { Text("PSČ") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(f.city, { f = f.copy(city = it) }, label = { Text("Město") }, singleLine = true, modifier = Modifier.weight(2f))
            }
            OutlinedTextField(f.country, { f = f.copy(country = it.uppercase().filter(Char::isLetter).take(2)) }, label = { Text("Stát (kód, např. CZ, SK, DE)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.email, { f = f.copy(email = it.trim()) }, label = { Text("E-mail") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.phone, { f = f.copy(phone = it) }, label = { Text("Telefon") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(dueDays, { dueDays = it.filter(Char::isDigit).take(3) }, label = { Text("Vlastní splatnost (dny)") }, singleLine = true,
                supportingText = { Text("Prázdné = výchozí splatnost z nastavení fakturace") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.note, { f = f.copy(note = it) }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Archivovat (nenabízet na nových fakturách)", Modifier.weight(1f))
                Switch(f.archived, { f = f.copy(archived = it) })
            }
            Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                error = when {
                    f.name.isBlank() -> "Vyplň název"
                    f.ico.isNotEmpty() && !Ico.isValid(f.ico) -> "IČ nemá platný kontrolní součet"
                    else -> null
                }
                if (error != null) return@Button
                val v = f.copy(name = f.name.trim(), street = f.street.trim(), city = f.city.trim(), zip = f.zip.trim(),
                    country = f.country.ifBlank { "CZ" }, dueDays = dueDays.toIntOrNull(), note = f.note.trim())
                scope.launch { if (existing == null) dao.insertClient(v) else dao.updateClient(v); nav.popBackStack() }
            }) { BtnIcon(Icons.Default.Save); Text("Uložit") }
        }
    }

    results?.let { list ->
        AlertDialog(
            onDismissRequest = { results = null },
            title = { Text("Nalezeno v ARES") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.ico }) { r ->
                        ListItem(
                            modifier = Modifier.clickable { apply(r); info = "Načteno z ARES"; results = null },
                            headlineContent = { Text(r.name) },
                            supportingContent = { Text("IČ ${r.ico} · ${listOf(r.street, r.city).filter { it.isNotBlank() }.joinToString(", ")}") },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { results = null }) { Text("Zavřít") } },
        )
    }
    if (confirmDelete && existing != null) {
        ConfirmDialog("Smazat odběratele?", "„${existing.name}“ se smaže. Má-li faktury, raději ho archivuj.", "Smazat",
            {
                scope.launch {
                    if (dao.countForClient(existing.id) > 0) { error = "Odběratel má faktury – smazat nejde, archivuj ho"; confirmDelete = false }
                    else { dao.deleteClient(existing); nav.popBackStack() }
                }
            }, { confirmDelete = false })
    }
}
