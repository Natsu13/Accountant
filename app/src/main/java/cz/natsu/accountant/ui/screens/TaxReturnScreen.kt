@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceParty
import cz.natsu.accountant.data.TaxDeadlines
import cz.natsu.accountant.data.TaxReport
import cz.natsu.accountant.data.TaxReturn
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Přiznání k dani z příjmů a přehledy pro ČSSZ a zdravotní pojišťovnu: formulář, výpočet a soubory z [TaxReturn]. Nic se nikam neodesílá. */
@Composable
fun TaxReturnScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var supplierId by rememberSaveable { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val supplier = d?.suppliers?.let { l -> l.firstOrNull { it.id == supplierId } ?: l.firstOrNull() }
    // Rozepsaný formulář: při psaní se nečeká na uložení, změna odjinud (synchronizace) ho přepíše
    var data by remember(supplier?.id) { mutableStateOf(supplier?.taxData.orEmpty()) }
    // Vlastní zápisy se z databáze vracejí se zpožděním, rozepsaný text nesmí přepsat
    val mine = remember(supplier?.id) { HashSet<String>() }
    val saving = remember { Mutex() }
    LaunchedEffect(supplier?.taxData) { supplier?.taxData?.let { if (it == data) mine.clear() else if (it !in mine) data = it } }

    val rules = rememberTaxYears()
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val year = chosen?.takeIf { it in rules.years } ?: rules.current(LocalDate.now().year)

    val income = remember(d, fin, rates, supplier?.copy(taxData = ""), s.decimalComma, year) {
        if (d == null || supplier == null) null
        else TaxReport(supplier, d.invoices, { d.supplier(it)?.id == supplier.id }, d::items,
            { i -> InvoiceFlow.party(i.clientSnapshot) ?: i.clientId?.let { d.clientById[it] }?.let(InvoiceParty::of) }, fin, rates, s.decimalComma, d.received).income(year)
    }
    val r = remember(income, data, year, rules) { if (income == null || supplier == null) null else TaxReturn(supplier, income, data, year, rules.of(year)) }

    fun set(field: String, value: String) {
        val id = supplier?.id ?: return
        val next = TaxReturn.set(data, year, field, value)
        data = next; mine += next; message = null
        scope.launch(NonCancellable) { saving.withLock { dao.setTaxData(id, data) } }
    }

    // Který soubor se právě ukládá: dpf, cssz, nebo id souboru navíc
    var which by rememberSaveable { mutableStateOf("dpf") }
    val save = rememberFileSaver("text/xml", { message = it }) {
        val today = LocalDate.now().toString()
        when (which) { "dpf" -> r!!.taxXml(); "cssz" -> r!!.socialXml(today); else -> r!!.extraText(r.extraFiles.first { it.id == which }, today) }
    }
    val saveText = rememberFileSaver("text/plain", { message = it }) { r!!.healthText() }

    AppScaffold(title = "Přiznání a pojištění $year", onBack = { nav.popBackStack() }) { padding ->
        if (d == null || !fin.loaded) { Loading(); return@AppScaffold }
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (r == null) { Text("Nejdřív vyplň svoje údaje v nastavení fakturace."); return@Column }
            if (d.suppliers.size > 1) Dropdown("Dodavatel", d.suppliers, supplier, { it.name }, { supplierId = it.id }, Modifier.fillMaxWidth())
            if (rules.years.size > 1) Dropdown("Rok", rules.years, year, { "$it" }, { chosen = it; message = null }, Modifier.fillMaxWidth())
            Text("Vyplň, co se tě týká. Změny se ukládají samy, nic se nikam neodesílá.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TaxDeadlinesCard(TaxDeadlines(data, year, rules.of(year), LocalDate.now().toEpochDay()), onSet = ::set)
            r.form().forEach { g ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(g.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        g.fields.forEach { f -> key(year, f.key) { TaxField(f, r[f.key]) { set(f.key, it) } } }
                        if (g.note.isNotEmpty()) Text(g.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            TaxSection(r.taxSection(), nav)
            Problems(r.taxProblems)
            ActionButton(Icons.Default.FileDownload, "Soubor pro finanční úřad", Modifier.fillMaxWidth(), enabled = r.taxProblems.isEmpty()) { which = "dpf"; save(r.taxFileName) }
            TaxSection(r.socialSection(), nav)
            Problems(r.socialProblems)
            ActionButton(Icons.Default.FileDownload, "Soubor pro ČSSZ", Modifier.fillMaxWidth(), enabled = r.socialProblems.isEmpty()) { which = "cssz"; save(r.socialFileName) }
            TaxSection(r.healthSection(), nav)
            Problems(r.healthProblems)
            ActionButton(Icons.Default.FileDownload, "Podklad pro zdravotní pojišťovnu", Modifier.fillMaxWidth(), enabled = r.healthProblems.isEmpty()) { saveText(r.healthFileName) }
            r.extraFiles.forEach { f ->
                r.extraSection(f).takeIf { it.rows.isNotEmpty() }?.let { TaxSection(it, nav) }
                Problems(r.extraProblems(f))
                ActionButton(Icons.Default.FileDownload, f.label, Modifier.fillMaxWidth(), enabled = r.extraProblems(f).isEmpty()) { which = f.id; save(r.extraName(f)) }
            }
            message?.let { Text(it) }
        }
    }
}

/** Uložení textu do souboru, který uživatel vybere; vrací spuštění s navrženým názvem. [content] se volá až po výběru. */
@Composable
internal fun rememberFileSaver(mime: String, done: (String) -> Unit, content: () -> String): (String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching {
                val text = content()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            }.onSuccess { done("Soubor je uložený. Před podáním ho zkontroluj.") }.onFailure { done("Soubor se nepovedlo vytvořit: ${it.message}") }
        }
    }
    return { launcher.launch(it) }
}

@Composable
internal fun Problems(list: List<String>) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    list.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun TaxField(f: TaxReturn.Field, value: String, set: (String) -> Unit) {
    val hint: (@Composable () -> Unit)? = if (f.hint.isEmpty()) null else { { Text(f.hint) } }
    when (f.type) {
        TaxReturn.Type.BOOL -> Row(Modifier.fillMaxWidth().clickable { set(if (value == "1") "" else "1") }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.label)
                if (f.hint.isNotEmpty()) Text(f.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(value == "1", { set(if (it) "1" else "") })
        }
        TaxReturn.Type.CHOICE -> Dropdown(f.label, f.options, f.options.firstOrNull { it.first == value } ?: f.options.first(), { it.second }, { set(it.first) }, Modifier.fillMaxWidth())
        else -> OutlinedTextField(value, set, Modifier.fillMaxWidth(), label = { Text(f.label) }, supportingText = hint, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = when (f.type) {
                TaxReturn.Type.MONEY -> KeyboardType.Decimal
                TaxReturn.Type.NUMBER -> KeyboardType.Number
                else -> KeyboardType.Text
            }))
    }
}
