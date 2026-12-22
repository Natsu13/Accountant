package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.GlobalSearch
import cz.natsu.accountant.data.SearchGroup
import cz.natsu.accountant.data.SearchHit
import cz.natsu.accountant.data.SearchReceipt
import cz.natsu.accountant.data.SearchResult
import cz.natsu.accountant.time.todayDate
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.CenteredListItem
import cz.natsu.accountant.ui.IconTile
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.LeadSlot
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SearchPlace
import cz.natsu.accountant.ui.SearchPlaces
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Kolik nálezů skupiny se ukáže, než se rozbalí. */
private const val SHORT = 5
/** Víc řádků by se stejně neprohlíželo; hledání jde zpřesnit dalším slovem. */
private const val LONG = 200

/** Poslední index a data, ze kterých vznikl: znovu se staví, jen když se něco změnilo, a návrat z detailu je hned. */
@Volatile private var lastIndex: Pair<List<Any>, GlobalSearch>? = null

/** Index se skládá na pozadí; null = ještě se načítá. */
@Composable
private fun rememberSearchIndex(): GlobalSearch? {
    val db = LocalContainer.current.db
    val store = LocalContainer.current.receipts
    val fin = rememberFinance()
    val items by remember { db.transactions().observeAllItems() }.collectAsStateWithLifecycle(null)
    val notes by remember { db.notes().observeAll() }.collectAsStateWithLifecycle(null)
    val invoices by remember { db.invoices().observeInvoices() }.collectAsStateWithLifecycle(null)
    val invoiceItems by remember { db.invoices().observeAllItems() }.collectAsStateWithLifecycle(null)
    val clients by remember { db.invoices().observeClients() }.collectAsStateWithLifecycle(null)
    val goals by remember { db.goals().observeAll() }.collectAsStateWithLifecycle(null)
    val receipts by produceState<List<SearchReceipt>?>(null) {
        value = store.all().map { (path, m) ->
            SearchReceipt(path, m.shop, m.total, m.code?.value.orEmpty(), m.items.map { it.name }, java.io.File(path).lastModified())
        }
    }
    val index by produceState(lastIndex?.second, fin, items, notes, invoices, invoiceItems, clients, goals, receipts) {
        if (!fin.loaded) return@produceState
        val i = items ?: return@produceState
        val n = notes ?: return@produceState
        val f = invoices ?: return@produceState
        val fi = invoiceItems ?: return@produceState
        val c = clients ?: return@produceState
        val g = goals ?: return@produceState
        val r = receipts ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val key = listOf(fin, i, n, f, fi, c, g, r, todayDate())
            lastIndex?.takeIf { it.first == key }?.second ?: GlobalSearch(fin, i, n, f, fi, c, g, r).also { lastIndex = key to it }
        }
    }
    return index
}

/** Hledání napříč aplikací: pohyby, položky účtenek, plány, faktury, poznámky, lidé, účty… */
@Composable
fun SearchScreen(nav: NavController, initial: String = "") {
    val s = rememberSettings()
    val index = rememberSearchIndex()
    var query by rememberSaveable { mutableStateOf(initial) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // klávesnice hned po otevření, po návratu z detailu už ne
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!focused && query.isEmpty()) runCatching { focus.requestFocus() }; focused = true }
    val results by produceState<List<SearchResult>?>(null, index, query) {
        val i = index ?: return@produceState
        delay(120) // při psaní nehledat po každém písmenu
        value = withContext(Dispatchers.Default) { i.search(query, LONG) }
    }

    val places = remember(query) { SearchPlaces.find(query) }
    val scan = rememberReceiptCodeScan { query = it; open = null }

    AppScaffold(title = "Hledat", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                query, { query = it; open = null }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
                singleLine = true, placeholder = { Text("Název, částka, poznámka, položka…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = ""; open = null; focus.requestFocus() }) { Icon(Icons.Default.Clear, "Smazat") }
                    else IconButton(enabled = !scan.busy, onClick = scan.takePhoto) { Icon(Icons.Default.QrCodeScanner, "Vyfotit kód z účtenky") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            )
            if (scan.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            scan.message?.let { Text(it, Modifier.padding(16.dp, 4.dp), color = MaterialTheme.colorScheme.error) }
            if (places.isNotEmpty()) PlaceRow(places) { focusManager.clearFocus(); nav.navigate(it.route) }
            val found = results
            when {
                query.isBlank() -> Text(
                    "Hledá v pohybech, účtenkách a jejich položkách, plánech, fakturách, poznámkách, lidech, dluzích, účtech, kategoriích a cílech. " +
                        "Stačí začátek slova, háčky a čárky nevadí. Číslo najde i částku (třeba 89,90). " +
                        "Najde i sekce aplikace a jednotlivá nastavení. Papírovou účtenku najdeš vyfocením jejího kódu ikonou vpravo.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                found == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                found.isEmpty() -> Text(if (places.isEmpty()) "Nic nenalezeno." else "V datech nic nenalezeno.", Modifier.padding(16.dp))
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    found.forEach { r ->
                        val all = open == r.group.name
                        item(key = r.group.name) { SectionTitle("${r.group.label} (${r.count})") }
                        items(r.hits.take(if (all) LONG else SHORT)) { h -> HitRow(h, s.decimalComma) { nav.navigate(route(h)) } }
                        if (!all && r.count > SHORT) item(key = r.group.name + "+") {
                            TextButton(onClick = { focusManager.clearFocus(); open = r.group.name }, Modifier.padding(horizontal = 8.dp)) {
                                Text("Zobrazit další (${r.count - SHORT})")
                            }
                        }
                        if (all && r.count > LONG) item(key = r.group.name + "!") {
                            Text("Zobrazeno prvních $LONG. Přidej další slovo a hledání se zpřesní.", Modifier.padding(16.dp, 8.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Sekce a nastavení, které odpovídají dotazu: ikona a pod ní název, aby se nepletly s nalezenými záznamy. */
@Composable
private fun PlaceRow(places: List<SearchPlace>, onOpen: (SearchPlace) -> Unit) {
    SectionTitle("Přejít na")
    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
        items(places, key = { it.route + it.label }) { p ->
            IconTile(p.label, p.icon, Modifier.width(92.dp), caption = if (p.setting) "Nastavení" else "Sekce",
                color = if (p.setting) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                size = 44.dp) { onOpen(p) }
        }
    }
    HorizontalDivider(Modifier.padding(top = 4.dp))
}

@Composable
private fun HitRow(h: SearchHit, decimalComma: Boolean, onClick: () -> Unit) {
    CenteredListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { LeadSlot(icon = icon(h.group)) },
        headlineContent = { Text(h.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (h.subtitle.isBlank() && h.snippet.isBlank()) null else {
            {
                Column {
                    if (h.subtitle.isNotBlank()) Text(h.subtitle)
                    if (h.snippet.isNotBlank()) Text("„${h.snippet}“", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        trailingContent = h.amount?.let { a ->
            {
                MoneyText(a, h.currency, decimalComma, prefix = when (h.sign) { -1 -> "−"; 1 -> "+"; else -> "" },
                    color = when (h.sign) { -1 -> MaterialTheme.colorScheme.error; 1 -> IncomeColor; else -> Color.Unspecified })
            }
        },
    )
}

private fun route(h: SearchHit): String = when (h.group) {
    SearchGroup.TX, SearchGroup.ITEM -> Routes.txEdit(h.id)
    SearchGroup.RECEIPT -> Routes.receipt(h.image.orEmpty())
    SearchGroup.PLAN -> Routes.planned(h.id)
    SearchGroup.INVOICE -> Routes.invoice(h.id)
    SearchGroup.CLIENT -> Routes.client(h.id)
    SearchGroup.PERSON -> Routes.person(h.id)
    SearchGroup.DEBT -> Routes.debt(h.id)
    SearchGroup.NOTE -> Routes.note(h.id)
    SearchGroup.ACCOUNT -> Routes.account(h.id)
    SearchGroup.CATEGORY -> Routes.categoryEdit(h.id)
    SearchGroup.GOAL -> Routes.goalEdit(h.id)
}

private fun icon(g: SearchGroup): ImageVector = when (g) {
    SearchGroup.TX -> Icons.AutoMirrored.Filled.ReceiptLong
    SearchGroup.ITEM -> Icons.Default.ShoppingCart
    SearchGroup.RECEIPT -> Icons.Default.DocumentScanner
    SearchGroup.PLAN -> Icons.Default.EventRepeat
    SearchGroup.INVOICE -> Icons.Default.Description
    SearchGroup.CLIENT -> Icons.Default.Groups
    SearchGroup.PERSON -> Icons.Default.People
    SearchGroup.DEBT -> Icons.Default.Handshake
    SearchGroup.NOTE -> Icons.Default.Calculate
    SearchGroup.ACCOUNT -> Icons.Default.AccountBalanceWallet
    SearchGroup.CATEGORY -> Icons.Default.Category
    SearchGroup.GOAL -> Icons.Default.Flag
}
