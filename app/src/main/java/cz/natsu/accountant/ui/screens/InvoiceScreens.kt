@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tag
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Send
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import cz.natsu.accountant.data.InvoiceFx
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceClient
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceItem
import cz.natsu.accountant.data.InvoiceKind
import cz.natsu.accountant.data.InvoiceMath
import cz.natsu.accountant.data.InvoiceParty
import cz.natsu.accountant.data.InvoicePayments
import cz.natsu.accountant.data.InvoiceReminder
import cz.natsu.accountant.data.Isdoc
import cz.natsu.accountant.data.InvoiceSeries
import cz.natsu.accountant.data.InvoiceState
import cz.natsu.accountant.data.InvoiceStatus
import cz.natsu.accountant.data.InvoiceSupplier
import cz.natsu.accountant.data.ReceivedDoc
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.data.PaymentMethod
import cz.natsu.accountant.data.PriceList
import cz.natsu.accountant.data.Spayd
import cz.natsu.accountant.data.VatMode
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.switchTab
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ---------- data ----------

internal class InvoiceData(
    val suppliers: List<InvoiceSupplier>,
    val series: List<InvoiceSeries>,
    val clients: List<InvoiceClient>,
    val invoices: List<Invoice>,
    items: List<InvoiceItem>,
    val received: List<ReceivedDoc> = emptyList(),
) {
    val itemsByInvoice: Map<Long, List<InvoiceItem>> = items.groupBy { it.invoiceId }
    val clientById = clients.associateBy { it.id }
    fun items(id: Long) = itemsByInvoice[id].orEmpty()
    fun supplier(inv: Invoice) = suppliers.firstOrNull { it.id == inv.supplierId } ?: suppliers.firstOrNull()
    fun total(inv: Invoice) = InvoiceMath.totals(items(inv.id), inv.vatMode).total
    fun clientName(inv: Invoice) = InvoiceFlow.party(inv.clientSnapshot)?.name ?: inv.clientId?.let { clientById[it]?.name } ?: "Bez odběratele"
    /** Čísla vystavených dokladů v řadě (pro další číslo). */
    fun numbers(seriesId: Long, except: Long) =
        invoices.filter { it.seriesId == seriesId && it.status != InvoiceStatus.DRAFT && it.id != except }.map { it.number }
}

@Composable
internal fun rememberInvoiceData(): InvoiceData? {
    val dao = LocalContainer.current.db.invoices()
    val suppliers = remember(dao) { dao.observeSuppliers() }.collectAsStateWithLifecycle(null).value
    val series = remember(dao) { dao.observeSeries() }.collectAsStateWithLifecycle(null).value
    val clients = remember(dao) { dao.observeClients() }.collectAsStateWithLifecycle(null).value
    val invoices = remember(dao) { dao.observeInvoices() }.collectAsStateWithLifecycle(null).value
    val items = remember(dao) { dao.observeAllItems() }.collectAsStateWithLifecycle(null).value
    val received = remember(dao) { dao.observeReceived() }.collectAsStateWithLifecycle(null).value
    if (suppliers == null || series == null || clients == null || invoices == null || items == null || received == null) return null
    return remember(suppliers, series, clients, invoices, items, received) { InvoiceData(suppliers, series, clients, invoices, items, received) }
}

private val zone: ZoneId get() = ZoneId.systemDefault()
internal fun dayToMillis(d: Long) = LocalDate.ofEpochDay(d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
internal fun millisToDay(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()
private val DATE = DateTimeFormatter.ofPattern("d. M. yyyy")
internal fun fmtDay(d: Long): String = LocalDate.ofEpochDay(d).format(DATE)
internal fun todayDay() = LocalDate.now().toEpochDay()

@Composable
internal fun stateColor(s: InvoiceState): Color = when (s) {
    InvoiceState.DRAFT -> MaterialTheme.colorScheme.onSurfaceVariant
    InvoiceState.UNPAID -> MaterialTheme.colorScheme.tertiary
    InvoiceState.OVERDUE -> MaterialTheme.colorScheme.error
    InvoiceState.PAID -> MaterialTheme.colorScheme.primary
    InvoiceState.CANCELLED -> MaterialTheme.colorScheme.outline
}

@Composable
internal fun StateBadge(s: InvoiceState) {
    val c = stateColor(s)
    Text(s.label, color = c, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(c.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
}

internal fun Invoice.title() = if (status == InvoiceStatus.DRAFT) "Koncept – ${kind.label.lowercase()}" else "${kind.label} $number"

/** Text QR platby (SPAYD), nebo null: jen u převodu, kladné částky a neuhrazené faktury s IBAN. */
internal fun invoiceQrText(inv: Invoice, total: Long, pay: PaymentAccounts.Info?, supplierName: String, state: InvoiceState): String? =
    InvoiceFlow.qrText(inv, total, pay, supplierName, state)

// ---------- seznam ----------

@Composable
fun InvoicesScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val s = rememberSettings()
    val fin = rememberFinance()
    var filter by remember { mutableStateOf<InvoiceState?>(null) }
    var labelFilter by remember { mutableStateOf<String?>(null) }
    AppScaffold(
        title = "Faktury", onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { nav.switchTab(Routes.INVOICE_CLIENTS) }) { Icon(Icons.Default.People, "Odběratelé") }
            IconButton(onClick = { nav.navigate(Routes.INVOICE_SETTINGS) }) { Icon(Icons.Default.Settings, "Nastavení fakturace") }
            var menu by remember { mutableStateOf(false) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Další akce") }
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                androidx.compose.material3.DropdownMenuItem({ Text("Exportovat faktury") }, { menu = false; nav.navigate(Routes.INVOICE_EXPORT) },
                    leadingIcon = { Icon(Icons.Default.FileDownload, null) })
                androidx.compose.material3.DropdownMenuItem({ Text("Importovat faktury") }, { menu = false; nav.navigate(Routes.INVOICE_IMPORT) },
                    leadingIcon = { Icon(Icons.Default.FileUpload, null) })
            }
        },
        fab = {
            if (d != null && d.suppliers.isNotEmpty()) FloatingActionButton(onClick = { nav.navigate(Routes.invoiceEdit()) }) {
                Icon(Icons.Default.Add, "Nová faktura")
            }
        },
    ) { padding ->
        if (d == null) { Loading(); return@AppScaffold }
        val t = todayDay()
        val rows = d.invoices.map { it to InvoiceFlow.state(it, t) }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (d.suppliers.isEmpty()) item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Než vystavíš první fakturu, vyplň svoje údaje (dodavatele), účet pro platbu a číselnou řadu.")
                    Button(onClick = { nav.navigate(Routes.INVOICE_SETTINGS) }) { BtnIcon(Icons.Default.Settings); Text("Nastavení fakturace") }
                }
            }
            val allOpen = rows.filter { it.second == InvoiceState.UNPAID || it.second == InvoiceState.OVERDUE }
            // dobropisy nejsou pohledávka: ukážou se zvlášť jako částka k vrácení
            val open = allOpen.filter { it.first.kind != InvoiceKind.CREDIT_NOTE }
            val refunds = allOpen.filter { it.first.kind == InvoiceKind.CREDIT_NOTE }
            if (allOpen.isNotEmpty()) item {
                Card(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        fun sums(l: List<Pair<Invoice, InvoiceState>>) = l.groupBy { it.first.currency }
                            .map { (cur, list) -> Money.format(list.sumOf { d.total(it.first) }, cur, s.decimalComma) }.joinToString(" + ")
                        if (open.isNotEmpty()) Text("Neuhrazeno: ${sums(open)} (${open.size})", fontWeight = FontWeight.SemiBold)
                        val overdue = open.filter { it.second == InvoiceState.OVERDUE }
                        if (overdue.isNotEmpty()) Text("Po splatnosti: ${sums(overdue)} (${overdue.size})", color = MaterialTheme.colorScheme.error)
                        if (refunds.isNotEmpty()) Text("K vrácení z dobropisů: ${sums(refunds).replace("-", "")} (${refunds.size})")
                    }
                }
            }
            val matches = invoiceMatches(d, fin)
            if (matches.isNotEmpty()) item { Column(Modifier.padding(16.dp, 8.dp)) { PaymentMatchesCard(matches, fin, true) } }
            if (rows.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(filter == null, { filter = null }, label = { Text("Vše") })
                    listOf(InvoiceState.DRAFT, InvoiceState.UNPAID, InvoiceState.OVERDUE, InvoiceState.PAID, InvoiceState.CANCELLED).forEach { st ->
                        val n = rows.count { it.second == st }
                        if (n > 0) FilterChip(filter == st, { filter = if (filter == st) null else st }, label = { Text("${st.label} $n") })
                    }
                    rows.map { it.first.label }.filter(String::isNotBlank).distinct().sorted().forEach { l ->
                        FilterChip(labelFilter == l, { labelFilter = if (labelFilter == l) null else l }, label = { Text(l) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Label, null, Modifier.size(16.dp)) })
                    }
                }
            }
            if (d.suppliers.isNotEmpty() && rows.isEmpty()) item {
                Text("Zatím žádná faktura. Novou založíš tlačítkem +.", Modifier.padding(16.dp))
            }
            items(rows.filter { (filter == null || it.second == filter) && (labelFilter == null || it.first.label == labelFilter) }, key = { it.first.id }) { (inv, st) ->
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.invoice(inv.id)) },
                    headlineContent = { Text(d.clientName(inv)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(listOf(if (inv.status == InvoiceStatus.DRAFT) "Koncept" else inv.number,
                                if (st == InvoiceState.PAID) "uhrazeno ${fmtDay(inv.paidDate!!)}" else "splatnost ${fmtDay(inv.dueDate)}").joinToString(" · "))
                            if (inv.label.isNotBlank()) InvoiceLabelChip(inv.label)
                        }
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(Money.format(d.total(inv), inv.currency, s.decimalComma), fontWeight = FontWeight.SemiBold)
                            StateBadge(st)
                        }
                    },
                )
            }
        }
    }
}

// ---------- úprava konceptu ----------

private data class ItemRow(val name: String = "", val qty: String = "1", val unit: String = "", val price: String = "", val vat: Int = 21)

internal val VAT_RATES = listOf(21, 12, 0)
internal val INVOICE_CURRENCY_LIST = listOf("CZK", "EUR", "USD", "GBP", "PLN", "CHF")

internal fun qtyText(q: Double): String =
    if (q == Math.floor(q)) q.toLong().toString() else q.toString().replace('.', ',')

@Composable
fun InvoiceEditScreen(nav: NavController, id: Long, clientId: Long = 0) {
    val d = rememberInvoiceData()
    if (d == null) { AppScaffold(title = "Faktura", onBack = { nav.popBackStack() }) { Loading() }; return }
    val existing = d.invoices.firstOrNull { it.id == id }
    val supplier0 = existing?.let(d::supplier) ?: d.suppliers.firstOrNull()
    if ((id > 0 && existing == null) || supplier0 == null) { AppScaffold(title = "Faktura", onBack = { nav.popBackStack() }) { Loading() }; return }
    if (existing != null && (existing.status == InvoiceStatus.CANCELLED || existing.locked)) {
        AppScaffold(title = "Faktura", onBack = { nav.popBackStack() }) { p ->
            Text(if (existing.locked) "Faktura je zamčená. Odemkni ji v detailu (menu ⋮), pokud ji opravdu potřebuješ upravit."
                else "Stornovaná faktura se nedá upravit.", Modifier.padding(p).padding(16.dp))
        }
        return
    }
    InvoiceEditor(nav, d, existing, supplier0, d.clientById[clientId])
}

@Composable
private fun InvoiceEditor(nav: NavController, d: InvoiceData, existing: Invoice?, supplier: InvoiceSupplier, preClient: InvoiceClient? = null) {
    val container = LocalContainer.current
    val dao = container.db.invoices()
    val fin = rememberFinance()
    val st = rememberSettings()
    val ctx = rememberCalcContext()
    val scope = rememberCoroutineScope()
    val dc = st.decimalComma

    var inv by remember {
        mutableStateOf(existing ?: InvoiceFlow.draft(supplier, preClient, InvoiceFlow.defaultSeries(d.series, supplier.id, InvoiceKind.INVOICE), todayDay()))
    }
    val rows = remember {
        mutableStateListOf<ItemRow>().apply {
            val src = existing?.let { d.items(it.id) }.orEmpty()
            if (src.isEmpty()) add(ItemRow(vat = if (supplier.vatPayer) 21 else 0))
            else addAll(src.map { ItemRow(it.name, qtyText(it.quantity), it.unit, Money.toInput(it.unitPrice, inv.currency, dc), it.vatRate) })
        }
    }
    // vystavená (nezamčená) faktura: úprava zachová číslo a obnoví údaje stran
    val issued = existing?.status == InvoiceStatus.ISSUED
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Kurz ČNB k DUZP u cizí měny: načte se při změně měny nebo DUZP (uložený kurz se při otevření nepřepisuje)
    var rateInput by remember { mutableStateOf(inv.exchangeRate?.let { InvoiceFx.rateText(it, dc) }.orEmpty()) }
    var rateInfo by remember { mutableStateOf("") }
    var rateKey by remember { mutableStateOf(if (inv.exchangeRate != null) inv.currency to inv.taxDate else null) }
    var rateReload by remember { mutableStateOf(0) }
    LaunchedEffect(inv.currency, inv.taxDate, rateReload) {
        val key = inv.currency to inv.taxDate
        if (inv.currency == "CZK" || (key == rateKey && rateReload == 0)) return@LaunchedEffect
        rateKey = key
        rateInfo = "Načítám kurz ČNB…"
        val t = container.rates.ratesOn(java.time.LocalDate.ofEpochDay(inv.taxDate))
        val r = t?.czkPerUnit(inv.currency)?.toDouble()
        if (r != null) {
            inv = inv.copy(exchangeRate = r); rateInput = InvoiceFx.rateText(r, dc)
            rateInfo = "Kurz ČNB platný ${fmtDay(t.date.toEpochDay())}"
        } else rateInfo = "Kurz ČNB se nepodařilo načíst – zadej ho ručně."
        rateReload = 0
    }

    val client = inv.clientId?.let { d.clientById[it] }
    val seriesForKind = d.series.filter { it.supplierId == supplier.id && it.kind == inv.kind }
    val series = seriesForKind.firstOrNull { it.id == inv.seriesId }
    val payable = remember(fin.accounts, fin.types) { PaymentAccounts.list(fin.accounts, fin.types) }

    /** Řádky jako položky; null u řádku = neplatná cena nebo množství. */
    fun parsed(): List<InvoiceItem?> = rows.map { r ->
        val q = r.qty.replace(',', '.').replace(" ", "").toDoubleOrNull()
        val p = if (r.price.isBlank()) null else evaluateAmount(r.price, inv.currency, ctx).minor
        if (q == null || p == null) null
        else InvoiceItem(invoiceId = inv.id, name = r.name.trim(), quantity = q, unit = r.unit.trim(), unitPrice = p,
            vatRate = if (inv.vatMode == VatMode.NONE) 0 else r.vat)
    }

    fun save(issue: Boolean) {
        // číslo shodné s tím z řady = bez vlastního čísla (přidělí se až při vystavení)
        if (!issued) series?.let { se -> if (inv.number.isNotBlank() && inv.number.trim() == InvoiceFlow.nextNumber(inv, se, d.numbers(se.id, inv.id))) inv = inv.copy(number = "") }
        val p = parsed()
        val bad = p.withIndex().filter { it.value == null }.map { "Položka ${it.index + 1}: chybí nebo neplatná cena či množství" }
        val items = p.filterNotNull()
        val problems = bad + if (issue) InvoiceFlow.problems(inv, items, client, series, series?.let { d.numbers(it.id, inv.id) }.orEmpty()) else emptyList()
        errors = problems
        if (problems.isNotEmpty()) return
        val toSave = if (issue) InvoiceFlow.issue(inv, supplier, client!!, series!!, d.numbers(series.id, inv.id)) else inv
        scope.launch {
            val newId = dao.saveInvoice(toSave, items)
            if (issue && !issued) nav.navigate(Routes.invoice(newId)) { popUpTo(Routes.INVOICES) }
            else nav.popBackStack()
        }
    }

    AppScaffold(
        title = if (existing == null) "Nová faktura" else if (issued) "Upravit ${existing.number}" else "Upravit koncept", onBack = { nav.popBackStack() },
        actions = { if (existing != null && !issued) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Druh", InvoiceKind.entries, inv.kind, { it.label }, { k ->
                    inv = inv.copy(kind = k, seriesId = InvoiceFlow.defaultSeries(d.series, supplier.id, k)?.id)
                }, Modifier.weight(1f))
                Dropdown("Řada", seriesForKind, series, { it.name }, { inv = inv.copy(seriesId = it.id) }, Modifier.weight(1f),
                    isError = series == null)
            }
            // číslo: ukáže, co se přidělí z řady; „Změnit“ dovolí zadat vlastní
            val auto = series?.let { InvoiceFlow.nextNumber(inv, it, d.numbers(it.id, inv.id)) }
            var editNumber by remember { mutableStateOf(inv.number.isNotBlank()) }
            if (editNumber) OutlinedTextField(inv.number, { inv = inv.copy(number = it.take(30)) }, label = { Text("Číslo faktury") },
                placeholder = { Text(auto.orEmpty()) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                isError = series != null && inv.number.trim() in d.numbers(series.id, inv.id),
                supportingText = { Text(if (series != null && inv.number.trim() in d.numbers(series.id, inv.id)) "Toto číslo už v řadě je" else "Vlastní číslo místo čísla z řady") },
                trailingIcon = { IconButton(onClick = { inv = inv.copy(number = ""); editNumber = false }) { Icon(Icons.Default.RestartAlt, "Číslo z řady") } })
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Tag, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(auto ?: "Vyber číselnou řadu", style = MaterialTheme.typography.titleMedium)
                    Text("Číslo se přidělí při vystavení", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { inv = inv.copy(number = auto.orEmpty()); editNumber = true }) { BtnIcon(Icons.Default.Edit); Text("Změnit") }
            }
            val clients = d.clients.filter { !it.archived || it.id == inv.clientId }
            ClientPicker(clients, client, { c ->
                inv = inv.copy(clientId = c.id, dueDate = inv.issueDate + InvoiceFlow.dueDays(supplier, c))
            }, { nav.navigate(Routes.clientEdit()) }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(dayToMillis(inv.issueDate), { ms ->
                    val day = millisToDay(ms)
                    // splatnost se posune spolu s datem vystavení
                    inv = inv.copy(issueDate = day, taxDate = if (inv.taxDate == inv.issueDate) day else inv.taxDate,
                        dueDate = day + (inv.dueDate - inv.issueDate))
                }, Modifier.weight(1f), label = "Vystaveno")
                DueDatePicker(inv.issueDate, inv.dueDate, { inv = inv.copy(dueDate = it) }, Modifier.weight(1f))
            }
            if (supplier.vatPayer) DateField(dayToMillis(inv.taxDate), { inv = inv.copy(taxDate = millisToDay(it)) }, Modifier.fillMaxWidth(),
                label = "Datum zdanitelného plnění (DUZP)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Měna", INVOICE_CURRENCY_LIST, inv.currency, { it }, { inv = inv.copy(currency = it) }, Modifier.weight(1f))
                Dropdown("Úhrada", PaymentMethod.entries, inv.paymentMethod, { it.label }, { inv = inv.copy(paymentMethod = it) }, Modifier.weight(1f))
            }
            if (inv.currency != "CZK") {
                OutlinedTextField(rateInput, { v ->
                    rateInput = v
                    inv = inv.copy(exchangeRate = v.replace(',', '.').replace(" ", "").toDoubleOrNull()?.takeIf { it > 0 })
                    rateInfo = ""
                }, label = { Text("Kurz ČNB k DUZP (Kč za 1 ${inv.currency})") }, singleLine = true,
                    supportingText = { Text(rateInfo.ifBlank { "Na faktuře se podle něj vypíše přepočet a DPH v Kč." }) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    trailingIcon = { IconButton(onClick = { rateReload++ }) { Icon(Icons.Default.Refresh, "Načíst kurz ČNB") } },
                    modifier = Modifier.fillMaxWidth())
            }
            if (inv.paymentMethod == PaymentMethod.TRANSFER) {
                val none = Account(id = -1, alias = "", name = "Žádný účet", typeId = 0, currency = "", color = 0)
                val opts = listOf(none) + payable.map { it.first }
                AccountDropdown("Účet pro platbu", opts, opts.firstOrNull { it.id == (inv.bankAccountId ?: -1) },
                    { inv = inv.copy(bankAccountId = it.id.takeIf { id -> id > 0 }) }, Modifier.fillMaxWidth())
                if (payable.isEmpty()) Text("Žádný účet s číslem účtu – nastav ho v Nastavení fakturace.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(inv.variableSymbol, { inv = inv.copy(variableSymbol = it.filter(Char::isDigit).take(10)) },
                    label = { Text("Variabilní symbol") }, placeholder = { Text("= číslo faktury") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(inv.orderNumber, { inv = inv.copy(orderNumber = it) }, label = { Text("Objednávka") }, singleLine = true,
                    modifier = Modifier.weight(1f))
            }
            OutlinedTextField(inv.introText, { inv = inv.copy(introText = it) }, label = { Text("Text před položkami") },
                modifier = Modifier.fillMaxWidth())

            BlockTitle("Položky")
            if (supplier.vatPayer) {
                val modes = listOf(VatMode.WITHOUT_VAT, VatMode.WITH_VAT)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, m ->
                        SegmentedButton(inv.vatMode == m, { inv = inv.copy(vatMode = m) }, SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(m.label) }
                    }
                }
            }
            rows.forEachIndexed { i, r ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(r.name, { rows[i] = r.copy(name = it) }, label = { Text("Položka ${i + 1}") },
                                modifier = Modifier.weight(1f))
                            if (rows.size > 1) IconButton(onClick = { rows.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat položku") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(r.qty, { rows[i] = r.copy(qty = it) }, label = { Text("Množství") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            OutlinedTextField(r.unit, { rows[i] = r.copy(unit = it) }, label = { Text("Jednotka") }, singleLine = true,
                                placeholder = { Text("ks, hod") }, modifier = Modifier.weight(1f))
                            if (inv.vatMode != VatMode.NONE)
                                Dropdown("DPH", VAT_RATES, r.vat, { "$it %" }, { rows[i] = r.copy(vat = it) }, Modifier.weight(1f))
                        }
                        AmountField(r.price, { rows[i] = r.copy(price = it) }, inv.currency,
                            if (inv.vatMode == VatMode.WITH_VAT) "Cena za jednotku s DPH" else "Cena za jednotku", Modifier.fillMaxWidth(),
                            allowNegative = true, hint = "Záporná cena = sleva")
                    }
                }
            }
            val prices = rememberPriceItems().orEmpty().filter { !it.archived }
            var pricing by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { rows.add(ItemRow(vat = rows.lastOrNull()?.vat ?: 21)) }) { BtnIcon(Icons.Default.Add); Text("Přidat položku") }
                if (prices.isNotEmpty()) TextButton(onClick = { pricing = true }) { BtnIcon(Icons.Default.Sell); Text("Z ceníku") }
            }
            val rates = rememberRates() ?: cz.natsu.accountant.calc.NoRates
            if (pricing) PricePickSheet(prices, dc, { pricing = false }) { p ->
                val x = PriceList.rows(listOf(p to 1.0), supplier.vatPayer, inv.vatMode, inv.currency, rates).items.firstOrNull() ?: return@PricePickSheet false
                val row = ItemRow(x.name, "1", x.unit, Money.toInput(x.unitPrice, inv.currency, dc), if (inv.vatMode == VatMode.NONE) p.vatRate else x.vatRate)
                // stejné zboží znovu = o kus víc, prázdný první řádek se nahradí
                val same = rows.indexOfFirst { it.name == row.name && it.unit == row.unit && it.price == row.price }
                val q = rows.getOrNull(same)?.qty?.replace(',', '.')?.toDoubleOrNull()
                val blank = rows.indexOfFirst { it.name.isBlank() && it.price.isBlank() }
                when {
                    q != null -> rows[same] = rows[same].copy(qty = qtyText(q + 1))
                    blank >= 0 -> rows[blank] = row
                    else -> rows.add(row)
                }
                true
            }

            val totals = InvoiceMath.totals(parsed().filterNotNull(), inv.vatMode)
            TotalsBlock(totals, inv.vatMode, inv.currency, dc)

            OutlinedTextField(inv.note, { inv = inv.copy(note = it) }, label = { Text("Poznámka pod položkami") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(inv.label, { inv = inv.copy(label = it.take(40)) }, label = { Text("Interní štítek") }, singleLine = true,
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Label, null) }, supportingText = { Text("Jen pro tebe, na fakturu se netiskne") },
                modifier = Modifier.fillMaxWidth())
            val known = d.invoices.map { it.label }.filter { it.isNotBlank() && it != inv.label }.distinct().sorted()
            if (known.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                known.forEach { l -> AssistChip({ inv = inv.copy(label = l) }, { Text(l) }) }
            }
            errors.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (issued) {
                Button(onClick = { save(issue = true) }, Modifier.fillMaxWidth()) { BtnIcon(Icons.Default.Save); Text("Uložit změny") }
                Text("Faktura zůstane vystavená se stejným číslem; údaje dodavatele a odběratele se obnoví podle aktuálních. " +
                    "Hotovou fakturu zamkni v detailu, ať ji omylem nezměníš.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { save(issue = false) }, Modifier.weight(1f)) { BtnIcon(Icons.Default.Save); Text("Uložit koncept") }
                    Button(onClick = { save(issue = true) }, Modifier.weight(1f)) { BtnIcon(Icons.Default.Send); Text("Vystavit") }
                }
                Text("Vystavením se faktuře přidělí číslo a zmrazí se údaje dodavatele i odběratele. Upravit ji jde, dokud ji nezamkneš.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat koncept?", "Koncept faktury se smaže i s položkami.", "Smazat",
        { scope.launch { dao.deleteInvoice(existing); nav.popBackStack(Routes.INVOICES, false) } }, { confirmDelete = false })
}

@Composable
private fun TotalsBlock(t: InvoiceMath.Totals, mode: VatMode, currency: String, dc: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        @Composable
        fun line(label: String, v: Long, bold: Boolean = false) = Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
            Text(Money.format(v, currency, dc), fontWeight = if (bold) FontWeight.Bold else null)
        }
        if (mode != VatMode.NONE) {
            t.vatRows.forEach { r ->
                line("Základ ${r.rate} %", r.base)
                line("DPH ${r.rate} %", r.vat)
            }
            HorizontalDivider()
        }
        line("Celkem k úhradě", t.total, bold = true)
    }
}

// ---------- detail ----------

@Composable
fun InvoiceDetailScreen(nav: NavController, id: Long) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val st = rememberSettings()
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val inv = d?.invoices?.firstOrNull { it.id == id }
    if (d == null || inv == null) { AppScaffold(title = "Faktura", onBack = { nav.popBackStack() }) { Loading() }; return }
    val dc = st.decimalComma
    val state = InvoiceFlow.state(inv, todayDay())
    val supplierLive = d.supplier(inv)
    val supplierParty = InvoiceFlow.party(inv.supplierSnapshot) ?: supplierLive?.let(InvoiceParty::of)
    val clientParty = InvoiceFlow.party(inv.clientSnapshot) ?: inv.clientId?.let { d.clientById[it] }?.let(InvoiceParty::of)
    val items = d.items(inv.id)
    val totals = InvoiceMath.totals(items, inv.vatMode)
    val account = inv.bankAccountId?.let { fin.accountById[it] }
    val payInfo = account?.let { a -> PaymentAccounts.of(a, fin.types.firstOrNull { it.id == a.typeId }) }
    var paying by remember { mutableStateOf(false) }
    var unpaying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val container = LocalContainer.current

    fun openDraft(pair: Pair<Invoice, List<InvoiceItem>>) = scope.launch {
        val newId = dao.saveInvoice(pair.first, pair.second)
        nav.navigate(Routes.invoiceEdit(newId))
    }

    var menu by remember { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    fun exportIsdoc() {
        val input = d.documentInput(inv, fin.accountById, fin.types, dc, todayDay())
        val file = InvoicePdf.exportFile(context, Isdoc.fileName(inv))
        file.writeText(Isdoc.xml(input, inv.relatedInvoiceId?.let { r -> d.invoices.firstOrNull { it.id == r } }))
        InvoicePdf.share(context, file, inv.title(), "application/xml")
    }
    AppScaffold(title = inv.title(), onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Další akce") }
        androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
            @Composable
            fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, onClick: () -> Unit) =
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label, color = if (danger) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) },
                    leadingIcon = { Icon(icon, null, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { menu = false; onClick() },
                )
            if (inv.status == InvoiceStatus.ISSUED) {
                if (!inv.locked) item("Upravit", Icons.Default.Edit) { nav.navigate(Routes.invoiceEdit(inv.id)) }
                if (inv.locked) item("Odemknout", Icons.Default.LockOpen) { confirm = "unlock" }
                else item("Zamknout", Icons.Default.Lock) { scope.launch { dao.updateInvoice(inv.copy(locked = true)) } }
            }
            if (inv.status != InvoiceStatus.DRAFT) {
                item("Kopie jako nový koncept", Icons.Default.ContentCopy) { openDraft(InvoiceFlow.duplicate(inv, items, todayDay())) }
                item("Export ISDOC", Icons.Default.Code) { exportIsdoc() }
            }
            if (inv.status == InvoiceStatus.ISSUED && inv.kind != InvoiceKind.CREDIT_NOTE) item("Dobropis", Icons.Default.Replay) {
                openDraft(InvoiceFlow.creditNote(inv, items, InvoiceFlow.defaultSeries(d.series, inv.supplierId, InvoiceKind.CREDIT_NOTE), todayDay()))
            }
            if (inv.status == InvoiceStatus.ISSUED && inv.paidDate == null && !inv.locked) item("Stornovat", Icons.Default.Block, danger = true) { confirm = "cancel" }
            if (inv.status == InvoiceStatus.DRAFT) item("Smazat koncept", Icons.Default.Delete, danger = true) { confirm = "delete" }
        }
    }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(clientParty?.name ?: "Bez odběratele", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (inv.locked) Icon(Icons.Default.Lock, "Zamčeno", Modifier.padding(end = 6.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        StateBadge(state)
                    }
                    Text(Money.format(totals.total, inv.currency, dc), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Vystaveno ${fmtDay(inv.issueDate)} · splatnost ${fmtDay(inv.dueDate)}" +
                        (inv.paidDate?.let { " · uhrazeno ${fmtDay(it)}" } ?: "") +
                        (inv.reminderDate?.takeIf { inv.paidDate == null }?.let { " · upomínka ${fmtDay(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall)
                    if (supplierParty?.vatPayer == true) Text("DUZP ${fmtDay(inv.taxDate)}", style = MaterialTheme.typography.bodySmall)
                }
            }

            // hlavní akce v jednom řádku, ostatní v menu ⋮ nahoře
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val w = Modifier.weight(1f)
                val pdf = @Composable { ActionButton(Icons.Default.PictureAsPdf, "PDF", w, primary = false) { nav.navigate(Routes.invoicePreview(inv.id)) } }
                when {
                    inv.status == InvoiceStatus.DRAFT -> {
                        ActionButton(Icons.Default.Edit, "Upravit a vystavit", Modifier.weight(2f)) { nav.navigate(Routes.invoiceEdit(inv.id)) }
                        pdf()
                    }
                    inv.status == InvoiceStatus.ISSUED && inv.paidDate == null -> {
                        ActionButton(Icons.Default.CheckCircle, "Uhrazeno", w) { paying = true }
                        if (state == InvoiceState.OVERDUE) ActionButton(Icons.Default.NotificationsActive, "Upomínka", w, primary = false) { reminding = true }
                        pdf()
                    }
                    inv.status == InvoiceStatus.ISSUED -> {
                        ActionButton(Icons.Default.Undo, "Zrušit úhradu", w, primary = false) { unpaying = true }
                        pdf()
                    }
                    else -> pdf()
                }
            }

            if (inv.label.isNotBlank()) InvoiceLabelChip(inv.label)
            val qr = invoiceQrText(inv, totals.total, payInfo, supplierParty?.name.orEmpty(), state)
            if (qr != null) QrPayment(qr)
            if (InvoicePayments.open(inv)) PaymentMatchesCard(invoiceMatches(d, fin).filter { it.invoice.id == inv.id }, fin, false)
            if (inv.status != InvoiceStatus.DRAFT) InvoiceLinkBlock(inv)
            if (inv.status == InvoiceStatus.ISSUED && inv.kind != InvoiceKind.CREDIT_NOTE) RepeatBlock(inv, fin)

            BlockTitle("Platba")
            Text(listOfNotNull(
                inv.paymentMethod.label,
                payInfo?.let { listOf(it.accountNumber, it.iban.chunked(4).joinToString(" ")).filter(String::isNotBlank).joinToString(" · ") },
                (inv.variableSymbol.ifBlank { null } ?: inv.number.ifBlank { null })?.let { "VS $it" },
                inv.orderNumber.ifBlank { null }?.let { "objednávka $it" },
            ).joinToString("\n"))

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PartyBlock("Dodavatel", supplierParty, Modifier.weight(1f))
                PartyBlock("Odběratel", clientParty, Modifier.weight(1f))
            }

            BlockTitle("Položky")
            if (inv.introText.isNotBlank()) Text(inv.introText)
            totals.lines.forEach { l ->
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(l.item.name)
                        Text("${qtyText(l.item.quantity)} ${l.item.unit} × ${Money.format(l.item.unitPrice, inv.currency, dc)}" +
                            if (inv.vatMode != VatMode.NONE) " · DPH ${l.item.vatRate} %" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(Money.format(if (inv.vatMode == VatMode.WITH_VAT) l.total else l.base, inv.currency, dc), textAlign = TextAlign.End)
                }
            }
            HorizontalDivider()
            TotalsBlock(totals, inv.vatMode, inv.currency, dc)
            if (supplierParty?.vatPayer == false) Text("Nejsem plátce DPH.", style = MaterialTheme.typography.bodySmall)
            if (inv.note.isNotBlank()) Text(inv.note)
            if (inv.status == InvoiceStatus.DRAFT) Text("Koncept – údaje odběratele a dodavatele se zmrazí až při vystavení.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (paying) PayInvoiceDialog(inv, totals.total, clientParty?.name.orEmpty(), fin) { paying = false }
    if (unpaying) UnpayDialog(inv, fin) { unpaying = false }
    if (reminding) ReminderDialog(inv, supplierLive, InvoiceReminder.vars(inv, Money.format(totals.total, inv.currency, dc),
        supplierParty?.name.orEmpty(), clientParty?.name.orEmpty(), payInfo, container.invoicePublisher.link(inv), todayDay()),
        clientParty?.email.orEmpty()) { reminding = false }
    when (confirm) {
        "unlock" -> ConfirmDialog("Odemknout fakturu?",
            "Faktura ${inv.number} půjde znovu upravit. Pokud už ji odběratel má, změny mu pošli novým PDF nebo ji oprav dobropisem.", "Odemknout",
            { scope.launch { dao.updateInvoice(inv.copy(locked = false)) }; confirm = null }, { confirm = null })
        "delete" -> ConfirmDialog("Smazat koncept?", "Koncept faktury se smaže i s položkami.", "Smazat",
            { scope.launch { dao.deleteInvoice(inv); nav.popBackStack() } }, { confirm = null })
        "cancel" -> ConfirmDialog("Stornovat fakturu?",
            "Faktura ${inv.number} zůstane v evidenci jako stornovaná (číslo se nepoužije znovu). " +
                "Pokud už ji odběratel dostal a zaúčtoval, vystav raději dobropis.", "Stornovat",
            { scope.launch { dao.updateInvoice(inv.copy(status = InvoiceStatus.CANCELLED)) }; confirm = null }, { confirm = null })
    }
}

@Composable
internal fun BlockTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp))

@Composable
private fun PartyBlock(title: String, p: InvoiceParty?, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (p == null) { Text("—"); return@Column }
        Text(p.name, fontWeight = FontWeight.SemiBold)
        listOf(p.street, listOf(p.zip, p.city).filter(String::isNotBlank).joinToString(" "), p.country.takeIf { it != "CZ" }.orEmpty(),
            p.ico.ifBlank { null }?.let { "IČ $it" }.orEmpty(), p.dic.ifBlank { null }?.let { "DIČ $it" }.orEmpty())
            .filter { it.isNotBlank() }.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun QrPayment(text: String) = QrWithContent(text, "QR Platba")

/** QR kód; klepnutím se vedle ukáže, co v něm opravdu je (přečteno zpět z obrázku). */
@Composable
internal fun QrWithContent(text: String, label: String) {
    val bmp = remember(text) { runCatching { qrBitmap(text, 600) }.getOrNull() }
    if (bmp == null) { Text("QR kód se nepodařilo ověřit, proto se nezobrazuje.", color = MaterialTheme.colorScheme.error); return }
    val image = remember(bmp) { bmp.asImageBitmap() }
    var open by remember { mutableStateOf(false) }
    val content = remember(bmp, open) {
        if (!open) null else cz.natsu.accountant.data.QrCodes.decodeBitmap(bmp).let { t -> t?.let { Spayd.parse(it) ?: listOf("Obsah" to it) } }
    }
    Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, if (open) Alignment.Start else Alignment.CenterHorizontally)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(image, label, Modifier.size(if (open) 150.dp else 200.dp))
            Text(if (open) label else "$label · klepni pro obsah", style = MaterialTheme.typography.labelMedium)
        }
        if (open) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (content == null) Text("Kód se nepodařilo přečíst.", color = MaterialTheme.colorScheme.error)
            else content.forEach { (k, v) ->
                Column {
                    Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Veřejný odkaz na fakturu: vytvoření, sdílení, QR, platnost a zrušení. */
@Composable
private fun InvoiceLinkBlock(inv: Invoice) {
    val c = LocalContainer.current
    val pub = c.invoicePublisher
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var confirmRevoke by remember { mutableStateOf(false) }
    fun run(block: suspend () -> String?) = scope.launch {
        busy = true
        message = runCatching { block() }.getOrElse { "Nepodařilo se: ${it.message ?: it.javaClass.simpleName}" }
        busy = false
    }

    BlockTitle("Odkaz na web")
    if (!pub.canPublish) {
        Text("Odkaz jde vytvořit, když je zapnutá synchronizace (Více → Synchronizace).", style = MaterialTheme.typography.bodySmall)
        return
    }
    val link = pub.link(inv)
    if (link == null) {
        Text("Odběratel uvidí fakturu v prohlížeči i s aktuálním stavem (uhrazeno, stornováno). Faktura je zašifrovaná klíčem, " +
            "který je jen v odkazu, server ji přečíst neumí.", style = MaterialTheme.typography.bodySmall)
        ActionButton(Icons.Default.Link, "Vytvořit odkaz", enabled = !busy) { run { pub.create(inv); "Odkaz vytvořen." } }
    } else {
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(link, style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tonal = Modifier
            androidx.compose.material3.FilledTonalIconButton(onClick = {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Odkaz na fakturu", link))
                message = "Odkaz zkopírován."
            }, tonal) { Icon(Icons.Default.ContentCopy, "Kopírovat") }
            androidx.compose.material3.FilledTonalIconButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, inv.title())
                    putExtra(android.content.Intent.EXTRA_TEXT, link)
                }
                context.startActivity(android.content.Intent.createChooser(send, "Sdílet odkaz"))
            }, tonal) { Icon(Icons.Default.Share, "Sdílet") }
            androidx.compose.material3.FilledTonalIconToggleButton(showQr, { showQr = it }, tonal) { Icon(Icons.Default.QrCode2, "QR kód odkazu") }
            androidx.compose.material3.FilledTonalIconButton(enabled = !busy, onClick = { run { pub.upload(inv, force = true); "Na webu je aktuální verze." } },
                modifier = tonal) { Icon(Icons.Default.Refresh, "Aktualizovat na webu") }
            Spacer(Modifier.weight(1f))
            TextButton(enabled = !busy, onClick = { confirmRevoke = true }) {
                Icon(Icons.Default.LinkOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.size(6.dp)); Text("Zrušit", color = MaterialTheme.colorScheme.error)
            }
        }
        if (showQr) QrWithContent(link, "Odkaz na fakturu")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val exp = inv.publicExpires
            if (exp == null) {
                Text("Platí bez omezení", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = !busy, onClick = { run { pub.setExpiry(inv, todayDay() + 30); "Platnost nastavena." } }) { Text("Omezit platnost") }
            } else {
                DateField(dayToMillis(exp), { ms -> run { pub.setExpiry(inv, millisToDay(ms)); "Platnost nastavena." } },
                    Modifier.weight(1f), label = "Platí do")
                TextButton(enabled = !busy, onClick = { run { pub.setExpiry(inv, null); "Platnost bez omezení." } }) { Text("Bez omezení") }
            }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    if (confirmRevoke) ConfirmDialog("Zrušit odkaz?", "Faktura z webu zmizí a starý odkaz přestane fungovat. Nový odkaz bude mít jinou adresu.",
        "Zrušit odkaz", onConfirm = { confirmRevoke = false; run { pub.revoke(inv); "Odkaz zrušen." } }, onDismiss = { confirmRevoke = false })
}
