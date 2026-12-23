@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import kotlinx.coroutines.NonCancellable
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.Ico
import cz.natsu.accountant.data.InvoiceKind
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.ui.Routes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import cz.natsu.accountant.data.InvoiceNumbering
import cz.natsu.accountant.data.InvoiceSeries
import cz.natsu.accountant.data.InvoiceSupplier
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import kotlinx.coroutines.launch
import java.time.LocalDate

private val INVOICE_CURRENCIES = listOf("CZK", "EUR", "USD", "GBP", "PLN", "CHF")

/** Nastavení fakturace: dodavatel, účty pro platbu, číselné řady. */
private enum class SettingsTab(val label: String, val icon: ImageVector) {
    SUPPLIER("Dodavatel", Icons.Default.Business),
    DOCS("Doklady", Icons.Default.Description),
    LOOK("Vzhled", Icons.Default.Palette),
    PAYMENT("Platby", Icons.Default.AccountBalance),
    REMINDER("Upomínky", Icons.Default.NotificationsActive),
}

/** Nastavení fakturace rozdělené do záložek; přepíná je plovoucí lišta dole. */
@Composable
fun InvoiceSettingsScreen(nav: NavController, initialTab: String = "") {
    val dao = LocalContainer.current.db.invoices()
    val suppliers = remember(dao) { dao.observeSuppliers() }.collectAsStateWithLifecycle(null).value
    val fin = rememberFinance()
    val series = remember(dao) { dao.observeSeries() }.collectAsStateWithLifecycle(emptyList()).value
    val invoices = remember(dao) { dao.observeInvoices() }.collectAsStateWithLifecycle(emptyList()).value
    val scope = rememberCoroutineScope()

    AppScaffold(title = "Fakturace – nastavení", onBack = { nav.popBackStack() }) { padding ->
        if (suppliers == null) { Loading(); return@AppScaffold }
        val sup = suppliers.firstOrNull()
        var tab by rememberSaveable { mutableStateOf(SettingsTab.entries.firstOrNull { it.name == initialTab } ?: SettingsTab.SUPPLIER) }
        var editSeries by remember { mutableStateOf<InvoiceSeries?>(null) }
        var fieldsDialog by remember { mutableStateOf(false) }
        // Rozepsané údaje dodavatele sdílí záložky Dodavatel, Doklady a Upomínky; ukládá je jedno tlačítko.
        // Vzhled se ukládá hned a zvlášť, proto se při porovnání i ukládání bere z uloženého dodavatele.
        var f by remember(sup?.id) { mutableStateOf(sup ?: InvoiceSupplier(name = "")) }
        var dueDays by remember(sup?.id) { mutableStateOf((sup?.dueDays ?: 14).toString()) }
        var error by remember { mutableStateOf<String?>(null) }
        fun withLook(x: InvoiceSupplier) = if (sup == null) x else x.copy(template = sup.template, accentColor = sup.accentColor,
            customTemplate = sup.customTemplate, logo = sup.logo)
        val dirty = sup == null || withLook(f) != sup || dueDays != sup.dueDays.toString()
        fun save() {
            error = when {
                f.name.isBlank() -> "Vyplň jméno nebo název firmy"
                f.ico.isNotEmpty() && !Ico.isValid(f.ico) -> "IČ nemá platný kontrolní součet"
                f.vatPayer && f.dic.isBlank() -> "Plátce DPH musí mít DIČ"
                dueDays.toIntOrNull() == null -> "Zadej výchozí splatnost ve dnech"
                else -> null
            }
            error?.let { e -> tab = if (e.contains("splatnost")) SettingsTab.DOCS else SettingsTab.SUPPLIER; return }
            val out = withLook(f.copy(name = f.name.trim(), ico = f.ico.padStart(if (f.ico.isEmpty()) 0 else 8, '0'), dueDays = dueDays.toInt()))
            scope.launch(NonCancellable) { if (out.id == 0L) dao.createSupplier(out.copy(isDefault = true)) else dao.updateSupplier(out) }
        }
        val shown = if (sup == null) SettingsTab.SUPPLIER else tab
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

        Box(Modifier.padding(padding).fillMaxSize()) {
            key(shown) {
                Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 160.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                    when (shown) {
                        SettingsTab.SUPPLIER -> {
                            if (sup == null) Text("Než vystavíš první fakturu, vyplň svoje údaje. Další nastavení se objeví po uložení.",
                                Modifier.padding(horizontal = 16.dp))
                            SupplierIdentity(f) { f = it }
                            SectionTitle("Daně")
                            SupplierTax(f) { f = it }
                        }
                        SettingsTab.DOCS -> {
                            SectionTitle("Výchozí hodnoty")
                            SupplierDefaults(f, dueDays, { f = it }, { dueDays = it })
                            SectionTitle("Číselné řady")
                            val today = LocalDate.now()
                            series.filter { it.supplierId == f.id }.forEach { sr ->
                                val numbers = invoices.filter { it.seriesId == sr.id }.map { it.number }
                                ListItem(
                                    modifier = Modifier.clickable { editSeries = sr },
                                    leadingContent = { Icon(Icons.Default.Tag, null) },
                                    headlineContent = { Text(sr.name + if (sr.isDefault) " · výchozí" else "") },
                                    supportingContent = {
                                        Text("${sr.kind.label} · ${sr.format} · další ${InvoiceNumbering.next(sr.format, numbers, today.year, today.monthValue)}")
                                    },
                                    trailingContent = { Icon(Icons.Default.Edit, "Upravit řadu") },
                                )
                            }
                            TextButton(onClick = { editSeries = InvoiceSeries(supplierId = f.id, name = "") }, Modifier.padding(horizontal = 8.dp)) {
                                BtnIcon(Icons.Default.Add); Text("Přidat řadu")
                            }
                        }
                        SettingsTab.LOOK -> InvoiceAppearance(sup!!, nav)
                        SettingsTab.PAYMENT -> {
                            val payable = remember(fin.accounts, fin.types) { PaymentAccounts.list(fin.accounts, fin.types) }
                            val defaultId = sup!!.defaultAccountId?.takeIf { id -> payable.any { it.first.id == id } } ?: payable.firstOrNull()?.first?.id
                            SectionTitle("Účet na fakturách")
                            payable.forEach { (a, info) ->
                                ListItem(
                                    modifier = Modifier.clickable { scope.launch { dao.setDefaultAccount(sup.id, a.id) } },
                                    leadingContent = { RadioButton(selected = a.id == defaultId, onClick = null) },
                                    headlineContent = { Text(a.name) },
                                    supportingContent = {
                                        Text(listOf(info.accountNumber, info.iban.chunked(4).joinToString(" "), info.swift).filter { it.isNotBlank() }.joinToString(" · "))
                                    },
                                    trailingContent = {
                                        IconButton(onClick = { nav.navigate(Routes.accountEdit(a.id)) }) { Icon(Icons.Default.Edit, "Upravit účet") }
                                    },
                                )
                            }
                            Text(
                                (if (payable.isEmpty()) "Zatím žádný účet nejde použít. " else "Klepnutím vybereš výchozí účet. ") +
                                    "Na fakturu jde účet, jehož typ má pole druhu „Číslo účtu / IBAN“ a to je vyplněné (např. typ Bankovní účet). " +
                                    "IBAN se dopočítá z čísla účtu. SWIFT se vezme z pole, které se jmenuje „SWIFT“ nebo „BIC“.",
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { fieldsDialog = true }, Modifier.padding(horizontal = 8.dp)) {
                                BtnIcon(Icons.AutoMirrored.Filled.PlaylistAdd); Text("Doplnit pole typům účtů…")
                            }
                        }
                        SettingsTab.REMINDER -> SupplierReminder(f) { f = it }
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dirty && shown in listOf(SettingsTab.SUPPLIER, SettingsTab.DOCS, SettingsTab.REMINDER))
                    ExtendedFloatingActionButton(onClick = { save() }, icon = { Icon(Icons.Default.Save, null) },
                        text = { Text(if (sup == null) "Uložit dodavatele" else "Uložit změny") })
                if (sup != null && !imeOpen) FloatingTabBar(shown) { tab = it }
            }
        }
        editSeries?.let { s -> SeriesDialog(s, series) { editSeries = null } }
        if (fieldsDialog) InvoiceFieldsDialog(nav) { fieldsDialog = false }
    }
}

/** Plovoucí lišta záložek (zaoblená, se stínem) nad obsahem. */
@Composable
private fun FloatingTabBar(selected: SettingsTab, onSelect: (SettingsTab) -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp, tonalElevation = 3.dp) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingsTab.entries.forEach { t ->
                val on = t == selected
                val fg = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.clip(RoundedCornerShape(22.dp))
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { onSelect(t) }.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, null, Modifier.size(22.dp), tint = fg)
                    Text(t.label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun SField(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true,
                   modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))

@Composable
private fun SupplierIdentity(f: InvoiceSupplier, set: (InvoiceSupplier) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SField("Jméno / název firmy", f.name) { set(f.copy(name = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SField("IČ", f.ico, KeyboardType.Number, modifier = Modifier.weight(1f)) { set(f.copy(ico = it.filter(Char::isDigit).take(8))) }
            SField("DIČ", f.dic, modifier = Modifier.weight(1f)) { set(f.copy(dic = it.uppercase().replace(" ", ""))) }
        }
        SField("Ulice a číslo", f.street) { set(f.copy(street = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SField("PSČ", f.zip, KeyboardType.Number, modifier = Modifier.weight(1f)) { set(f.copy(zip = it)) }
            SField("Město", f.city, modifier = Modifier.weight(2f)) { set(f.copy(city = it)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Plátce DPH")
                Text(if (f.vatPayer) "Faktury s DPH a rekapitulací" else "Na faktuře bude „Nejsem plátce DPH“",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(f.vatPayer, { set(f.copy(vatPayer = it)) })
        }
        SField("Zápis v rejstříku", f.registryNote, singleLine = false) { set(f.copy(registryNote = it)) }
        Text("Např. „Fyzická osoba zapsaná v živnostenském rejstříku.“", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SField("E-mail", f.email, KeyboardType.Email) { set(f.copy(email = it.trim())) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SField("Telefon", f.phone, KeyboardType.Phone, modifier = Modifier.weight(1f)) { set(f.copy(phone = it)) }
            SField("Web", f.web, KeyboardType.Uri, modifier = Modifier.weight(1f)) { set(f.copy(web = it.trim())) }
        }
    }
}

@Composable
private fun SupplierDefaults(f: InvoiceSupplier, dueDays: String, set: (InvoiceSupplier) -> Unit, setDue: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DueDaysSetting(dueDays, setDue, Modifier.weight(1f))
            Dropdown("Měna", INVOICE_CURRENCIES, f.currency, { it }, { set(f.copy(currency = it)) }, Modifier.weight(1f))
        }
        SField("Text v patičce faktury", f.footer, singleLine = false) { set(f.copy(footer = it)) }
    }
}

@Composable
private fun SupplierReminder(f: InvoiceSupplier, set: (InvoiceSupplier) -> Unit) {
    val R = cz.natsu.accountant.data.InvoiceReminder
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // prázdné pole = výchozí text (ukazuje se předvyplněný, uloží se jen změna)
        Text("Text, který se předvyplní při odeslání upomínky. Před odesláním ho jde ještě upravit.",
            style = MaterialTheme.typography.bodyMedium)
        SField("Předmět upomínky", f.reminderSubject.ifBlank { R.DEFAULT_SUBJECT }) {
            set(f.copy(reminderSubject = if (it == R.DEFAULT_SUBJECT) "" else it))
        }
        SField("Text upomínky", f.reminderText.ifBlank { R.DEFAULT_TEXT }, singleLine = false) {
            set(f.copy(reminderText = if (it.trim() == R.DEFAULT_TEXT) "" else it))
        }
        Text("Proměnné: " + R.VARIABLES.joinToString(" · ") { (k, v) -> "{$k} $v" } +
            ". Řádek, kde je jen prázdná proměnná (např. bez odkazu na web), se vynechá.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (f.reminderSubject.isNotBlank() || f.reminderText.isNotBlank())
            TextButton(onClick = { set(f.copy(reminderSubject = "", reminderText = "")) }) { BtnIcon(Icons.Default.RestartAlt); Text("Obnovit výchozí text") }
    }
}

/**
 * Doplní vybraným typům účtů pole „Číslo účtu / IBAN“ (a volitelně „SWIFT / BIC“). Předvybere typy, které vypadají
 * jako bankovní a pole nemají. Pod tím účty, které pole mají, ale číslo v nich chybí.
 */
@Composable
private fun InvoiceFieldsDialog(nav: NavController, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val scope = rememberCoroutineScope()
    var swift by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val incomplete = fin.types.filter { !PaymentAccounts.hasAccountField(it) || (swift && !PaymentAccounts.hasSwiftField(it)) }
    val others = incomplete.count { !PaymentAccounts.looksLikeBank(it) }
    val candidates = incomplete.filter { showAll || PaymentAccounts.looksLikeBank(it) }.sortedByDescending { PaymentAccounts.looksLikeBank(it) }
    var picked by remember { mutableStateOf(fin.types.filter { !PaymentAccounts.hasAccountField(it) && PaymentAccounts.looksLikeBank(it) }.map { it.id }.toSet()) }
    val typeById = fin.types.associateBy { it.id }
    val missingNumber = fin.accounts.filter { a ->
        !a.archived && typeById[a.typeId]?.let(PaymentAccounts::hasAccountField) == true && PaymentAccounts.of(a, typeById[a.typeId]) == null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pole pro faktury") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Vybraným typům účtů přidám pole „Číslo účtu / IBAN“. Číslo pak vyplníš v úpravě účtu.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Přidat i pole SWIFT / BIC (platby ze zahraničí)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(swift, { swift = it })
                }
                if (candidates.isEmpty()) Text(
                    if (incomplete.isEmpty()) "Všechny typy účtů už potřebná pole mají." else "Bankovní typy účtů už potřebná pole mají.",
                    Modifier.padding(vertical = 8.dp))
                candidates.forEach { t ->
                    val missing = listOfNotNull(
                        "číslo účtu".takeIf { !PaymentAccounts.hasAccountField(t) },
                        "SWIFT".takeIf { swift && !PaymentAccounts.hasSwiftField(t) },
                    )
                    Row(Modifier.fillMaxWidth().clickable { picked = if (t.id in picked) picked - t.id else picked + t.id },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(t.id in picked, null)
                        Column(Modifier.weight(1f)) {
                            Text(t.name)
                            Text("chybí: " + missing.joinToString(", ") + if (PaymentAccounts.looksLikeBank(t)) " · doporučeno" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!showAll && others > 0) TextButton(onClick = { showAll = true }) { Text("Ukázat i ostatní typy ($others)") }
                if (missingNumber.isNotEmpty()) {
                    Text("Účty bez vyplněného čísla", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    missingNumber.forEach { a ->
                        Text(a.name, Modifier.fillMaxWidth().clickable { onDismiss(); nav.navigate(Routes.accountEdit(a.id)) }.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = {
            val chosen = candidates.filter { it.id in picked }
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                scope.launch {
                    chosen.forEach { container.db.accountTypes().update(PaymentAccounts.withInvoiceFields(it, swift)) }
                    onDismiss()
                }
            }) { Text("Přidat pole") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
private fun SeriesDialog(s: InvoiceSeries, all: List<InvoiceSeries>, onDismiss: () -> Unit) {
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var f by remember { mutableStateOf(s) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (s.id == 0L) "Nová číselná řada" else "Upravit řadu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(f.name, { f = f.copy(name = it) }, label = { Text("Název") }, singleLine = true)
                Dropdown("Druh dokladu", InvoiceKind.entries, f.kind, { it.label }, { f = f.copy(kind = it) }, Modifier.fillMaxWidth())
                OutlinedTextField(f.format, { f = f.copy(format = it.trim()) }, label = { Text("Formát čísla") }, singleLine = true,
                    supportingText = { Text("Např. ${InvoiceNumbering.format(f.format, today.year, today.monthValue, 1)}") })
                Text("{RRRR} rok, {RR} rok dvojmístně, {MM} měsíc, {NNNN} pořadí (počet N = počet číslic). " +
                    "Pořadí začíná od 1 každý rok, s {MM} každý měsíc.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Výchozí řada pro tento druh dokladu", Modifier.weight(1f))
                    Switch(f.isDefault, { f = f.copy(isDefault = it) })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    f.name.isBlank() -> "Vyplň název"
                    !Regex("\\{N+\\}").containsMatchIn(f.format) -> "Formát musí obsahovat pořadí, např. {NNNN}"
                    else -> null
                }
                if (error != null) return@TextButton
                val v = f.copy(name = f.name.trim(), sortOrder = if (s.id == 0L) all.size else s.sortOrder)
                scope.launch {
                    val id = if (v.id == 0L) dao.insertSeries(v) else { dao.updateSeries(v); v.id }
                    if (v.isDefault) all.filter { it.id != id && it.supplierId == v.supplierId && it.kind == v.kind && it.isDefault }
                        .forEach { dao.updateSeries(it.copy(isDefault = false)) }
                    onDismiss()
                }
            }) { Text("Uložit") }
        },
        dismissButton = {
            Row {
                if (s.id != 0L) TextButton(onClick = {
                    scope.launch {
                        if (dao.countInSeries(s.id) > 0) error = "Řada už má faktury, smazat nejde" else confirmDelete = true
                    }
                }) { Text("Smazat") }
                TextButton(onClick = onDismiss) { Text("Zrušit") }
            }
        },
    )
    if (confirmDelete) ConfirmDialog("Smazat řadu?", "Řada „${s.name}“ se smaže.", "Smazat",
        { scope.launch { dao.deleteSeries(s); onDismiss() } }, { confirmDelete = false })
}
