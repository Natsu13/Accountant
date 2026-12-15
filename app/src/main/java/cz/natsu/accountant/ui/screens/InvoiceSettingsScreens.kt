@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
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
@Composable
fun InvoiceSettingsScreen(nav: NavController) {
    val dao = LocalContainer.current.db.invoices()
    val suppliers = remember(dao) { dao.observeSuppliers() }.collectAsStateWithLifecycle(null).value
    val fin = rememberFinance()
    val series = remember(dao) { dao.observeSeries() }.collectAsStateWithLifecycle(emptyList()).value
    val invoices = remember(dao) { dao.observeInvoices() }.collectAsStateWithLifecycle(emptyList()).value
    val scope = rememberCoroutineScope()

    AppScaffold(title = "Fakturace – nastavení", onBack = { nav.popBackStack() }) { padding ->
        if (suppliers == null) { Loading(); return@AppScaffold }
        val sup = suppliers.firstOrNull()
        var editSeries by remember { mutableStateOf<InvoiceSeries?>(null) }
        var fieldsDialog by remember { mutableStateOf(false) }
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionTitle("Dodavatel")
            SupplierForm(sup) { s ->
                // vzhled se ukládá zvlášť (hned), formulář ho nepřepíše
                scope.launch {
                    if (s.id == 0L) dao.createSupplier(s.copy(isDefault = true))
                    else dao.updateSupplier(s.copy(template = sup!!.template, accentColor = sup.accentColor,
                        customTemplate = sup.customTemplate, logo = sup.logo))
                }
            }
            if (sup == null) return@Column

            SectionTitle("Vzhled faktury")
            InvoiceAppearance(sup, nav)

            SectionTitle("Účty pro platbu")
            val payable = remember(fin.accounts, fin.types) { PaymentAccounts.list(fin.accounts, fin.types) }
            val defaultId = sup.defaultAccountId?.takeIf { id -> payable.any { it.first.id == id } } ?: payable.firstOrNull()?.first?.id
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
            TextButton(onClick = { fieldsDialog = true }, Modifier.padding(horizontal = 8.dp)) { Text("Doplnit pole typům účtů…") }

            SectionTitle("Číselné řady")
            val today = LocalDate.now()
            series.filter { it.supplierId == sup.id }.forEach { sr ->
                val numbers = invoices.filter { it.seriesId == sr.id }.map { it.number }
                ListItem(
                    modifier = Modifier.clickable { editSeries = sr },
                    headlineContent = { Text(sr.name + if (sr.isDefault) " · výchozí" else "") },
                    supportingContent = {
                        Text("${sr.kind.label} · ${sr.format} · další ${InvoiceNumbering.next(sr.format, numbers, today.year, today.monthValue)}")
                    },
                )
            }
            TextButton(onClick = { editSeries = InvoiceSeries(supplierId = sup.id, name = "") }, Modifier.padding(horizontal = 8.dp)) {
                Text("+ Přidat řadu")
            }
        }
        editSeries?.let { s -> SeriesDialog(s, series) { editSeries = null } }
        if (fieldsDialog) InvoiceFieldsDialog(nav) { fieldsDialog = false }
    }
}

@Composable
private fun SupplierForm(existing: InvoiceSupplier?, onSave: (InvoiceSupplier) -> Unit) {
    // klíč je id: změna vzhledu (uloží se hned) nesmaže rozepsané údaje ve formuláři
    var f by remember(existing?.id) { mutableStateOf(existing ?: InvoiceSupplier(name = "")) }
    var dueDays by remember(existing?.id) { mutableStateOf((existing?.dueDays ?: 14).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    val dirty = existing == null || f != existing || dueDays != existing.dueDays.toString()
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true,
                  modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) =
            OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = singleLine, modifier = modifier,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard))

        field("Jméno / název firmy", f.name) { f = f.copy(name = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("IČ", f.ico, KeyboardType.Number, modifier = Modifier.weight(1f)) { f = f.copy(ico = it.filter(Char::isDigit).take(8)) }
            field("DIČ", f.dic, modifier = Modifier.weight(1f)) { f = f.copy(dic = it.uppercase().replace(" ", "")) }
        }
        field("Ulice a číslo", f.street) { f = f.copy(street = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("PSČ", f.zip, KeyboardType.Number, modifier = Modifier.weight(1f)) { f = f.copy(zip = it) }
            field("Město", f.city, modifier = Modifier.weight(2f)) { f = f.copy(city = it) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Plátce DPH")
                Text(if (f.vatPayer) "Faktury s DPH a rekapitulací" else "Na faktuře bude „Nejsem plátce DPH“",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(f.vatPayer, { f = f.copy(vatPayer = it) })
        }
        field("Zápis v rejstříku", f.registryNote, singleLine = false) { f = f.copy(registryNote = it) }
        Text("Např. „Fyzická osoba zapsaná v živnostenském rejstříku.“", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        field("E-mail", f.email, KeyboardType.Email) { f = f.copy(email = it.trim()) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field("Telefon", f.phone, KeyboardType.Phone, modifier = Modifier.weight(1f)) { f = f.copy(phone = it) }
            field("Web", f.web, KeyboardType.Uri, modifier = Modifier.weight(1f)) { f = f.copy(web = it.trim()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            field("Splatnost (dny)", dueDays, KeyboardType.Number, modifier = Modifier.weight(1f)) { dueDays = it.filter(Char::isDigit).take(3) }
            Dropdown("Měna", INVOICE_CURRENCIES, f.currency, { it }, { f = f.copy(currency = it) }, Modifier.weight(1f))
        }
        field("Text v patičce faktury", f.footer, singleLine = false) { f = f.copy(footer = it) }
        // šablona upomínky: prázdné pole = výchozí text (ukazuje se předvyplněný, uloží se jen změna)
        Text("Upomínka", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
        field("Předmět upomínky", f.reminderSubject.ifBlank { cz.natsu.accountant.data.InvoiceReminder.DEFAULT_SUBJECT }) {
            f = f.copy(reminderSubject = if (it == cz.natsu.accountant.data.InvoiceReminder.DEFAULT_SUBJECT) "" else it)
        }
        field("Text upomínky", f.reminderText.ifBlank { cz.natsu.accountant.data.InvoiceReminder.DEFAULT_TEXT }, singleLine = false) {
            f = f.copy(reminderText = if (it.trim() == cz.natsu.accountant.data.InvoiceReminder.DEFAULT_TEXT) "" else it)
        }
        Text("Proměnné: " + cz.natsu.accountant.data.InvoiceReminder.VARIABLES.joinToString(" · ") { (k, v) -> "{$k} $v" } +
            ". Řádek, kde je jen prázdná proměnná (např. bez odkazu na web), se vynechá.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (f.reminderSubject.isNotBlank() || f.reminderText.isNotBlank())
            TextButton(onClick = { f = f.copy(reminderSubject = "", reminderText = "") }) { BtnIcon(Icons.Default.RestartAlt); Text("Obnovit výchozí text upomínky") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (saved && !dirty) Text("Uloženo", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        Button(enabled = dirty, modifier = Modifier.fillMaxWidth(), onClick = {
            error = when {
                f.name.isBlank() -> "Vyplň jméno nebo název firmy"
                f.ico.isNotEmpty() && !Ico.isValid(f.ico) -> "IČ nemá platný kontrolní součet"
                f.vatPayer && f.dic.isBlank() -> "Plátce DPH musí mít DIČ"
                dueDays.toIntOrNull() == null -> "Zadej splatnost ve dnech"
                else -> null
            }
            if (error != null) return@Button
            saved = true
            onSave(f.copy(name = f.name.trim(), ico = f.ico.padStart(if (f.ico.isEmpty()) 0 else 8, '0'), dueDays = dueDays.toInt()))
        }) { BtnIcon(Icons.Default.Save); Text(if (existing == null) "Uložit dodavatele" else "Uložit změny") }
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
