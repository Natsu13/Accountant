@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceParty
import cz.natsu.accountant.data.InvoiceSupplier
import cz.natsu.accountant.data.TaxExpenses
import cz.natsu.accountant.data.TaxReport
import cz.natsu.accountant.data.TaxReturn
import cz.natsu.accountant.data.TaxYears
import cz.natsu.accountant.data.VatReturn
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Podklad pro daně: příjmy a výdaje za rok, DPH na výstupu a rozpis pro kontrolní hlášení ([TaxReport]). */
@Composable
fun TaxScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val context = LocalContext.current
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val rules = rememberTaxYears()
    var year by rememberSaveable { mutableStateOf(today.year) }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    var supplierId by rememberSaveable { mutableStateOf<Long?>(null) }
    val supplier = d?.suppliers?.let { l -> l.firstOrNull { it.id == supplierId } ?: l.firstOrNull() }
    val report = remember(d, fin, rates, supplier, s.decimalComma) {
        if (d == null || supplier == null) null
        else TaxReport(supplier, d.invoices, { d.supplier(it)?.id == supplier.id }, d::items,
            { i -> InvoiceFlow.party(i.clientSnapshot) ?: i.clientId?.let { d.clientById[it] }?.let(InvoiceParty::of) }, fin, rates, s.decimalComma, d.received)
    }
    val period = report?.let { (chosen ?: it.periodOf(today.toEpochDay())).coerceIn(0, it.periods - 1) } ?: 0
    val income = remember(report, year) { report?.incomeSections(year).orEmpty() }
    val vat = remember(report, year, period) { report?.vatSections(year, period).orEmpty() }

    // Rozepsané volby u faktur bez daně, než se uloží a vrátí z databáze
    var data by remember(supplier?.id, supplier?.taxData) { mutableStateOf(supplier?.taxData.orEmpty()) }
    val files = remember(report, data, year, period, rules) { if (report == null || supplier == null) null else VatReturn(supplier, report, data, year, period, rules.of(year)) }
    var message by remember(year, period, supplier?.id) { mutableStateOf<String?>(null) }
    fun set(key: String, value: String) {
        val id = supplier?.id ?: return
        val next = TaxReturn.set(data, year, key, value)
        data = next; message = null
        scope.launch(NonCancellable) { dao.setTaxData(id, next) }
    }

    AppScaffold(title = "Daně a DPH", onBack = { nav.popBackStack() }, actions = {
        if (report != null) IconButton(onClick = {
            val text = TaxReport.text("Podklad pro daně – ${supplier!!.name}", income + vat.map { it.copy(title = "${it.title} (${report.periodLabel(year, period)})") })
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Sdílet podklad"))
        }) { Icon(Icons.Default.Share, "Sdílet podklad") }
        IconButton(onClick = { nav.navigate(Routes.invoiceSettings("SUPPLIER")) }) { Icon(Icons.Default.Settings, "Nastavení daní") }
    }) { padding ->
        if (d == null || !fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (report == null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Nejdřív vyplň svoje údaje: jestli jsi plátce DPH a jak uplatňuješ výdaje.")
                        ActionButton(Icons.Default.Settings, "Nastavení fakturace") { nav.navigate(Routes.INVOICE_SETTINGS) }
                    }
                }
                return@LazyColumn
            }
            if (d.suppliers.size > 1) item { Dropdown("Dodavatel", d.suppliers, supplier, { it.name }, { supplierId = it.id }, Modifier.fillMaxWidth()) }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ year-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí rok") }
                    Text("$year", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                    IconButton({ year++ }, enabled = year < today.year) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další rok") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(Icons.Default.Receipt, "Přijaté doklady", Modifier.weight(1f)) { nav.navigate(Routes.RECEIVED) }
                    ActionButton(Icons.Default.Description, "Přiznání a pojištění", Modifier.weight(1f), primary = false) { nav.navigate(Routes.TAX_RETURN) }
                }
            }
            items(income) { TaxSection(it, nav) }
            if (vat.isNotEmpty()) item {
                Dropdown("Období DPH", (0 until report.periods).toList(), period, { report.periodLabel(year, it) }, { chosen = it }, Modifier.fillMaxWidth())
            }
            items(vat) { TaxSection(it, nav) }
            if (files?.needed == true) item { VatFiles(files, nav, message, { message = it }) { k, v -> set(k, v) } }
        }
    }
}

/** Pravidla pro daně; při otevření obrazovky se zkusí stáhnout nová. */
@Composable
internal fun rememberTaxYears(): TaxYears {
    val store = LocalContainer.current.taxYears
    LaunchedEffect(store) { store.refresh() }
    return store.years.collectAsState().value
}

/** Přiznání k DPH a kontrolní hlášení za vybrané období ([VatReturn]). */
@Composable
private fun VatFiles(f: VatReturn, nav: NavController, message: String?, done: (String) -> Unit, set: (String, String) -> Unit) {
    var control by rememberSaveable { mutableStateOf(false) }
    val save = rememberFileSaver("text/xml", done) { LocalDate.now().toEpochDay().let { if (control) f.controlXml(it) else f.xml(it) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val fields = f.fields()
        if (fields.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(f.fieldsTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                fields.forEach { x -> key(x.key) { TaxField(x, f[x.key]) { set(x.key, it) } } }
            }
        }
        TaxSection(f.section(), nav)
        Problems(f.problems)
        ActionButton(Icons.Default.FileDownload, "Přiznání k DPH", Modifier.fillMaxWidth(), enabled = f.problems.isEmpty()) { control = false; save(f.fileName) }
        if (f.hasControl) {
            TaxSection(f.controlSection(), nav)
            Problems(f.controlProblems - f.problems.toSet())
            ActionButton(Icons.Default.FileDownload, "Kontrolní hlášení", Modifier.fillMaxWidth(), enabled = f.controlProblems.isEmpty()) { control = true; save(f.controlFileName) }
        }
        message?.let { Text(it) }
    }
}

@Composable
internal fun TaxSection(sec: TaxReport.Section, nav: NavController) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(sec.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            sec.rows.forEach { r ->
                val open = r.invoiceId?.let { id -> Modifier.clickable { nav.navigate(Routes.invoice(id)) } }
                    ?: r.docId?.let { id -> Modifier.clickable { nav.navigate(Routes.receivedDoc(id)) } } ?: Modifier
                Row(open.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val weight = if (r.strong) FontWeight.Bold else null
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(r.label, fontWeight = weight)
                        if (r.note.isNotEmpty()) Text(r.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(r.value, fontWeight = weight, textAlign = TextAlign.End)
                }
            }
            sec.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Nastavení daní u dodavatele (Fakturace – nastavení → Dodavatel). */
@Composable
internal fun SupplierTax(f: InvoiceSupplier, set: (InvoiceSupplier) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Dropdown("Výdaje u daně z příjmů", TaxExpenses.OPTIONS.map { it.first }, f.taxExpenses,
            { v -> TaxExpenses.OPTIONS.firstOrNull { it.first == v }?.second ?: "$v %" }, { set(f.copy(taxExpenses = it)) }, Modifier.fillMaxWidth())
        if (f.vatPayer) Dropdown("Zdaňovací období DPH", listOf(1, 3), f.vatMonths, { if (it == 3) "Čtvrtletí" else "Měsíc" },
            { set(f.copy(vatMonths = it)) }, Modifier.fillMaxWidth())
        SField("Štítek pro podnikání", f.taxTag) { set(f.copy(taxTag = it.replace(",", "").removePrefix("#"))) }
        Text("Výdaje a příjmy bez faktury s tímhle štítkem se započítají do podkladu pro daně (Více → Daně a DPH).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
