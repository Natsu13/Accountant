@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.launch

@Composable
internal fun rememberPriceItems(): List<PriceItem>? {
    val dao = LocalContainer.current.db.evidence()
    return remember { dao.observePriceItems() }.collectAsStateWithLifecycle(null).value
}

private fun priceText(p: PriceItem, dc: Boolean) = Money.format(p.price, p.currency, dc) + if (p.unit.isBlank()) "" else " / ${p.unit}"
private fun groupsOf(l: List<PriceItem>) = l.filter { !it.archived }.map { it.category }.filter(String::isNotBlank).distinct().sortedWith(java.text.Collator.getInstance(java.util.Locale.forLanguageTag("cs")))
private fun parseQty(s: String) = s.replace(',', '.').filterNot(Char::isWhitespace).toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }

/** Ceník: klepáním na zboží se skládá rychlá faktura, tužka otevře úpravu. */
@Composable
fun PriceListScreen(nav: NavController) {
    val all = rememberPriceItems()
    val d = rememberInvoiceData()
    val dc = rememberSettings().decimalComma
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var old by rememberSaveable { mutableStateOf(false) }
    // výběr přežije odskok na úpravu položky nebo nového odběratele
    var picked by rememberSaveable { mutableStateOf(hashMapOf<Long, String>()) }
    var clientId by rememberSaveable { mutableStateOf(0L) }
    var method by rememberSaveable { mutableStateOf(PaymentMethod.TRANSFER) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    fun qty(id: Long, text: String?) { picked = HashMap(picked).apply { if (text == null) remove(id) else put(id, text) } }
    fun step(p: PriceItem, by: Int) {
        val q = (parseQty(picked[p.id].orEmpty()) ?: 0.0) + by
        qty(p.id, if (q <= 0) null else qtyText(Math.round(q * 1000) / 1000.0))
    }
    val chosen = all.orEmpty().filter { it.id in picked }
    val quick = d?.let { rememberQuickInvoice(it, chosen, picked, clientId, method) }
    AppScaffold(
        title = "Ceník", onBack = { nav.popBackStack() },
        actions = { if (chosen.isNotEmpty()) IconButton({ picked = hashMapOf() }) { Icon(Icons.Default.DeleteSweep, "Zrušit výběr") } },
        fab = { if (chosen.isEmpty()) FloatingActionButton({ nav.navigate(Routes.priceItem()) }) { Icon(Icons.Default.Add, "Nová položka") } },
    ) { padding ->
        if (all == null || d == null) { Loading(); return@AppScaffold }
        val groups = remember(all) { groupsOf(all) }
        val archive = all.count { it.archived }
        val onlyGroup = group?.takeIf { it in groups }
        val onlyOld = old && archive > 0
        val shown = all.filter { it.archived == onlyOld && (onlyGroup == null || it.category == onlyGroup) && matchesQuery(query, it.name, it.code, it.category) }
        val sections = (groups + "").map { g -> g to shown.filter { if (g.isEmpty()) it.category !in groups else it.category == g } }.filter { it.second.isNotEmpty() }
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (all.isEmpty()) Text("Zatím nic. Přidej zboží nebo služby, které prodáváš. Fakturu pak složíš pár klepnutími.", Modifier.padding(16.dp))
            else {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Hledat název nebo kód") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({ IconButton({ query = "" }) { Icon(Icons.Default.Close, "Smazat hledání") } }))
                if (groups.isNotEmpty() || archive > 0) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { g -> FilterChip(onlyGroup == g, { group = if (onlyGroup == g) null else g }, { Text(g) }) }
                    if (archive > 0) FilterChip(onlyOld, { old = !onlyOld }, { Text("Archiv ($archive)") })
                }
                LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, if (chosen.isEmpty()) 96.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    sections.forEach { (g, list) ->
                        if (groups.isNotEmpty()) item("g:$g", { GridItemSpan(maxLineSpan) }) {
                            Text(g.ifEmpty { "Ostatní" }, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        items(list, key = { it.id }) { p -> PriceTile(p, picked[p.id], d.suppliers.firstOrNull()?.vatPayer == true, dc, { step(p, 1) }) { nav.navigate(Routes.priceItem(p.id)) } }
                    }
                    if (shown.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Text("Nic nenalezeno.") }
                }
            }
            if (chosen.isNotEmpty()) Surface(tonalElevation = 3.dp) {
                ActionButton(Icons.Default.Description, "Faktura" + (quick?.let { " · " + Money.format(it.total, it.inv.currency, dc) } ?: ""),
                    Modifier.fillMaxWidth().padding(16.dp, 10.dp).height(48.dp)) { sheet = true }
            }
        }
    }
    if (sheet && d != null && chosen.isNotEmpty()) QuickInvoiceSheet(nav, d, quick, chosen, picked, dc, ::qty, ::step, { clientId = it }, { method = it }, { sheet = false }) {
        sheet = false; picked = hashMapOf(); clientId = 0; method = PaymentMethod.TRANSFER
    }
}

@Composable
private fun PriceTile(p: PriceItem, qty: String?, payer: Boolean, dc: Boolean, onAdd: () -> Unit, onEdit: () -> Unit) {
    val on = qty != null
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .clickable(enabled = !p.archived, onClickLabel = "Přidat na fakturu", onClick = onAdd).height(IntrinsicSize.Min).heightIn(min = 84.dp)) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(Color(p.color)))
        val ink = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        Column(Modifier.weight(1f).padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.name, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(priceText(p, dc), color = ink, style = MaterialTheme.typography.bodyMedium)
            if (payer) Text("${if (p.withVat) "s DPH" else "bez DPH"} ${p.vatRate} %", color = ink.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.fillMaxHeight(), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            IconButton(onEdit, Modifier.size(40.dp)) { Icon(Icons.Default.Edit, "Upravit ${p.name}", Modifier.size(18.dp), tint = ink) }
            if (qty != null) Text("$qty×", Modifier.padding(bottom = 10.dp), color = ink, fontWeight = FontWeight.Bold)
        }
    }
}

/** Rozpracovaná faktura z vybraného zboží. */
private class QuickInvoice(val inv: Invoice, val items: List<InvoiceItem>, val supplier: InvoiceSupplier, val client: InvoiceClient?, val series: InvoiceSeries?, val missing: List<String>, val badQty: Boolean) {
    val totals = InvoiceMath.totals(items, inv.vatMode)
    val total get() = totals.total
    /** U cizí měny se doplňuje kurz ČNB, to umí až podrobná úprava. */
    val foreign = inv.currency != "CZK"
}

@Composable
private fun rememberQuickInvoice(d: InvoiceData, chosen: List<PriceItem>, picked: Map<Long, String>, clientId: Long, method: PaymentMethod): QuickInvoice? {
    val rates = rememberRates() ?: NoRates
    val today = todayDay()
    return remember(d, chosen, picked, clientId, method, rates, today) {
        val supplier = d.suppliers.firstOrNull() ?: return@remember null
        if (chosen.isEmpty()) return@remember null
        val client = d.clientById[clientId]
        val series = InvoiceFlow.defaultSeries(d.series, supplier.id, InvoiceKind.INVOICE)
        val base = InvoiceFlow.draft(supplier, client, series, today)
        // všechno v jedné cizí měně = faktura v ní
        val currency = chosen.map { it.currency }.distinct().singleOrNull() ?: base.currency
        val r = PriceList.rows(chosen.map { it to (parseQty(picked[it.id].orEmpty()) ?: 0.0) }, supplier.vatPayer, null, currency, rates)
        QuickInvoice(base.copy(currency = currency, paymentMethod = method, vatMode = r.vatMode), r.items, supplier, client, series, r.missing,
            chosen.any { parseQty(picked[it.id].orEmpty()) == null })
    }
}

@Composable
private fun QuickInvoiceSheet(
    nav: NavController, d: InvoiceData, quick: QuickInvoice?, chosen: List<PriceItem>, picked: Map<Long, String>, dc: Boolean,
    onQty: (Long, String?) -> Unit, onStep: (PriceItem, Int) -> Unit, onClient: (Long) -> Unit, onMethod: (PaymentMethod) -> Unit, onDismiss: () -> Unit, onDone: () -> Unit,
) {
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var tried by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun basic(q: QuickInvoice) = buildList {
        if (q.badQty) add("Zkontroluj množství")
        if (q.missing.isNotEmpty()) add("Chybí kurz pro ${q.missing.joinToString()}")
    }
    fun numbers(q: QuickInvoice) = q.series?.let { d.numbers(it.id, 0) }.orEmpty()
    fun problems(q: QuickInvoice) = basic(q).ifEmpty { InvoiceFlow.problems(q.inv, q.items, q.client, q.series, numbers(q)) }
    fun save(q: QuickInvoice, issue: Boolean) {
        tried = true
        if (saving || (if (issue) problems(q) else basic(q)).isNotEmpty()) return
        saving = true
        val inv = if (issue) InvoiceFlow.issue(q.inv, q.supplier, q.client!!, q.series!!, numbers(q)) else q.inv
        scope.launch {
            val id = dao.saveInvoice(inv, q.items)
            onDone()
            nav.navigate(if (issue) Routes.invoice(id) else Routes.invoiceEdit(id))
        }
    }
    PickerSheet("Rychlá faktura", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            chosen.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.Medium)
                        Text(priceText(p, dc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ onStep(p, -1) }) { Icon(Icons.Default.Remove, "Ubrat ${p.name}") }
                    val text = picked[p.id].orEmpty()
                    OutlinedTextField(text, { onQty(p.id, it.take(9)) }, Modifier.width(76.dp), singleLine = true, isError = parseQty(text) == null,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    IconButton({ onStep(p, 1) }) { Icon(Icons.Default.Add, "Přidat ${p.name}") }
                }
            }
            if (quick == null) {
                Text("Nejdřív vyplň svoje údaje na fakturu.")
                ActionButton(Icons.Default.Settings, "Nastavení fakturace", Modifier.fillMaxWidth()) { nav.navigate(Routes.INVOICE_SETTINGS) }
                return@Column
            }
            ClientPicker(d.clients.filter { !it.archived }, quick.client, { onClient(it.id) }, { nav.navigate(Routes.clientEdit()) }, Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(PaymentMethod.TRANSFER, PaymentMethod.CASH, PaymentMethod.CARD).forEach { m -> FilterChip(quick.inv.paymentMethod == m, { onMethod(m) }, { Text(m.label) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Celkem", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(Money.format(quick.total, quick.inv.currency, dc), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (quick.inv.vatMode != VatMode.NONE) Text("z toho DPH ${Money.format(quick.totals.vatRows.sumOf { it.vat }, quick.inv.currency, dc)}",
                Modifier.fillMaxWidth(), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (if (!tried) emptyList() else if (quick.foreign) basic(quick) else problems(quick)).forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (quick.foreign) Text("U cizí měny se ještě doplní kurz ČNB, proto pokračuj podrobnou úpravou.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(Icons.Default.Edit, "Upravit", Modifier.weight(1f), primary = quick.foreign, enabled = !saving) { save(quick, false) }
                if (!quick.foreign) ActionButton(Icons.Default.Check, "Vystavit", Modifier.weight(1f), enabled = !saving) { save(quick, true) }
            }
        }
    }
}

/** Výběr z ceníku pro editor faktury; zůstává otevřený, aby šlo přidat víc věcí. */
@Composable
internal fun PricePickSheet(list: List<PriceItem>, dc: Boolean, onDismiss: () -> Unit, onPick: (PriceItem) -> Boolean) {
    var q by remember { mutableStateOf("") }
    var added by remember { mutableStateOf(mapOf<Long, Int>()) }
    var problem by remember { mutableStateOf<String?>(null) }
    PickerSheet("Z ceníku", onDismiss) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text("Hledat v ceníku") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
        problem?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
        val shown = list.filter { matchesQuery(q, it.name, it.code, it.category) }
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(shown, key = { it.id }) { p ->
                ListItem(modifier = Modifier.clickable {
                    if (onPick(p)) { added = added + (p.id to (added[p.id] ?: 0) + 1); problem = null } else problem = "Chybí kurz pro ${p.currency}"
                }, headlineContent = { Text(p.name) }, supportingContent = { Text(priceText(p, dc)) },
                    trailingContent = { added[p.id]?.let { Text("+$it", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) } })
            }
            if (shown.isEmpty()) item { Text("Nic nenalezeno.", Modifier.padding(20.dp)) }
        }
        ActionButton(Icons.Default.Check, "Hotovo", Modifier.fillMaxWidth().padding(16.dp, 8.dp), onClick = onDismiss)
    }
}

private val UNITS = listOf("ks", "hod", "kg", "m", "m²", "den")

@Composable
fun PriceItemEditScreen(nav: NavController, id: Long) {
    val all = rememberPriceItems()
    val d = rememberInvoiceData()
    val existing = all?.firstOrNull { it.id == id }
    if (all == null || d == null || (id > 0 && existing == null)) { AppScaffold(title = "Položka ceníku", onBack = { nav.popBackStack() }) { Loading() }; return }
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    val dc = rememberSettings().decimalComma
    val payer = d.suppliers.firstOrNull()?.vatPayer == true
    val last = remember { all.lastOrNull() }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var code by remember { mutableStateOf(existing?.code ?: "") }
    var unit by remember { mutableStateOf(existing?.unit ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: "CZK") }
    var price by remember { mutableStateOf(existing?.let { Money.toInput(it.price, it.currency, dc) } ?: "") }
    var withVat by remember { mutableStateOf(existing?.withVat ?: last?.withVat ?: true) }
    var vatRate by remember { mutableStateOf(existing?.vatRate ?: last?.vatRate ?: 21) }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[all.size % Palette.colors.size]) }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    fun save(more: Boolean) {
        val v = evaluateAmount(price, currency, ctx).minor
        error = if (name.isBlank()) "Vyplň název" else if (v == null || v <= 0) "Vyplň cenu" else null
        if (error != null || saving) return
        saving = true
        val x = PriceItem(id = existing?.id ?: 0, name = name.trim(), code = code.trim(), unit = unit.trim(), price = v!!, currency = currency, withVat = withVat, vatRate = vatRate,
            category = category.trim(), color = color, archived = archived, sortOrder = existing?.sortOrder ?: ((all.maxOfOrNull { it.sortOrder } ?: -1) + 1),
            createdAt = existing?.createdAt ?: System.currentTimeMillis())
        scope.launch {
            if (existing == null) dao.insert(x) else dao.update(x)
            if (!more) { nav.popBackStack(); return@launch }
            name = ""; code = ""; price = ""; saved++; saving = false
            color = Palette.colors[(all.size + 1) % Palette.colors.size]
        }
    }
    AppScaffold(title = if (existing == null) "Nová položka" else "Upravit položku", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } }) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (saved > 0) Text("Uloženo ($saved). Přidej další.", color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(name, { name = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Název") }, singleLine = true)
            AmountField(price, { price = it }, currency, if (!payer) "Cena" else if (withVat) "Cena s DPH" else "Cena bez DPH", Modifier.fillMaxWidth(), hint = "",
                currencies = INVOICE_CURRENCY_LIST, onCurrency = { currency = it })
            if (payer) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(true to "S DPH", false to "Bez DPH").forEachIndexed { i, (v, l) -> SegmentedButton(withVat == v, { withVat = v }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sazba DPH", Modifier.weight(1f))
                    VAT_RATES.forEach { r -> FilterChip(vatRate == r, { vatRate = r }, { Text("$r %") }) }
                }
            }
            OutlinedTextField(unit, { unit = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Jednotka") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UNITS.forEach { u -> FilterChip(unit == u, { unit = if (unit == u) "" else u }, { Text(u) }) }
            }
            CreatableField("Skupina", category, groupsOf(all), "Bez skupiny", Modifier.fillMaxWidth()) { category = it.take(40) }
            OutlinedTextField(code, { code = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Kód") }, singleLine = true)
            CardCodeButton { c, _ -> code = c.take(60) }
            ColorPicker(color) { color = it }
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Už neprodávám (do archivu)", Modifier.weight(1f)); Switch(archived, { archived = it }) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing == null) ActionButton(Icons.Default.Add, "Uložit a další", Modifier.weight(1f), primary = false, enabled = !saving) { save(true) }
                ActionButton(Icons.Default.Check, "Uložit", Modifier.weight(1f), enabled = !saving) { save(false) }
            }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat položku?", "„${existing.name}“ zmizí z ceníku. Vystavených faktur se to netýká.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack() } }, { confirmDelete = false })
}

/** Výběr z nabídky, do kterého jde napsat i vlastní hodnota. Prázdná hodnota = [empty]. */
@Composable
internal fun CreatableField(label: String, value: String, options: List<String>, empty: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(value.ifEmpty { empty }, {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text(label) }, singleLine = true, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
        Box(Modifier.matchParentSize().clickable(onClickLabel = "Vybrat: $label") { open = true })
    }
    if (open) PickerSheet(label, { open = false }) {
        var q by remember { mutableStateOf("") }
        val text = q.trim()
        val pick = { v: String -> onSelect(v); open = false }
        val all = remember(options, value) { (options + value).filter(String::isNotBlank).distinct() }
        OutlinedTextField(q, { q = it.take(40) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
            placeholder = { Text(if (all.isEmpty()) "Napiš vlastní" else "Hledat nebo napsat vlastní") }, leadingIcon = { Icon(Icons.Default.Search, null) })
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            if (text.isNotEmpty() && all.none { it.equals(text, true) }) item("new") {
                ListItem({ Text("Přidat „$text“") }, Modifier.clickable { pick(text) }, leadingContent = { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary) })
            }
            if (text.isEmpty()) item("empty") { ChoiceRow(empty, value.isEmpty()) { pick("") } }
            items(all.filter { matchesQuery(text, it) }, key = { "v:$it" }) { o -> ChoiceRow(o, o == value) { pick(o) } }
        }
    }
}

@Composable
private fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) =
    ListItem({ Text(text, fontWeight = if (selected) FontWeight.SemiBold else null) }, Modifier.clickable(onClick = onClick),
        leadingContent = { if (selected) Icon(Icons.Default.Check, "Vybráno", tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.size(24.dp)) })
