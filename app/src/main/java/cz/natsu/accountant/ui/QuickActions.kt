@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Redeem
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.Tags
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.settings.QuickActions
import cz.natsu.accountant.settings.QuickTemplate
import cz.natsu.accountant.settings.ToolbarSlot
import cz.natsu.accountant.settings.updateQuick
import cz.natsu.accountant.ui.screens.categoryLabel
import cz.natsu.accountant.ui.screens.categoryTree

/**
 * Akce, které jdou dát do lišty přehledu. [route] = kam se přejde; null = zvláštní (převodník, úpravy přehledu).
 * [required] akce nejdou odebrat (nanejvýš schovat do nabídky ⋮), ať se k nim dá vždy dostat.
 */
enum class QuickAction(val key: String, val label: String, val icon: ImageVector, val route: String?, val required: Boolean = false) {
    SEARCH("search", "Hledat", Icons.Default.Search, Routes.SEARCH, required = true),
    CONVERT("convert", "Převod měn", Icons.Default.CurrencyExchange, null),
    NOTES("notes", "Poznámky", Icons.Default.Calculate, Routes.NOTES),
    EXPENSE("expense", "Nový výdaj", Icons.Default.RemoveCircleOutline, Routes.txEdit(kind = TxKind.EXPENSE.name)),
    INCOME("income", "Nový příjem", Icons.Default.AddCircleOutline, Routes.txEdit(kind = TxKind.INCOME.name)),
    TRANSFER("transfer", "Převod mezi účty", Icons.Default.SwapHoriz, Routes.txEdit(kind = TxKind.TRANSFER.name)),
    SCAN("scan", "Naskenovat účtenku", Icons.AutoMirrored.Filled.ReceiptLong, Routes.txEdit(start = "scan")),
    QR("qr", "Zaplatit podle QR kódu", Icons.Default.QrCodeScanner, Routes.txEdit(start = "qr")),
    PLANNED("planned", "Plánované pohyby", Icons.Default.EventRepeat, Routes.PLANNED),
    PLANNED_NEW("planned_new", "Nový plánovaný pohyb", Icons.Default.EditCalendar, Routes.plannedEdit()),
    RECEIPT_SEARCH("receipt_search", "Najít účtenku", Icons.Default.DocumentScanner, Routes.RECEIPT_SEARCH),
    DEBT_EXPORT("debt_export", "Export dluhů", Icons.Default.IosShare, Routes.debtExport()),
    RATES("rates", "Kurzy měn", Icons.AutoMirrored.Filled.ShowChart, Routes.RATES),
    CATEGORIES("categories", "Kategorie", Icons.Default.Category, Routes.CATEGORIES),
    BACKUP("backup", "Export a import", Icons.Default.ImportExport, Routes.BACKUP),
    SETTINGS("settings", "Nastavení", Icons.Default.Settings, Routes.SETTINGS),
    SYNC("sync", "Synchronizovat", Icons.Default.Sync, null),
    EDIT("edit", "Upravit přehled", Icons.Default.Edit, null, required = true),
    MORE("more", "Více", Icons.Default.Menu, Routes.MORE, required = true);

    companion object {
        private val byKey = entries.associateBy { it.key }
        fun of(key: String) = byKey[key]
        val keys = byKey.keys
        val requiredKeys = entries.filter { it.required }.map { it.key }
    }
}

/** Ikony, ze kterých si jde vybrat pro šablonu. */
val TEMPLATE_ICONS: List<Pair<String, ImageVector>> = listOf(
    "bolt" to Icons.Default.Bolt, "cafe" to Icons.Default.LocalCafe, "food" to Icons.Default.Fastfood,
    "restaurant" to Icons.Default.Restaurant, "cart" to Icons.Default.ShoppingCart, "fuel" to Icons.Default.LocalGasStation,
    "car" to Icons.Default.DirectionsCar, "bus" to Icons.Default.DirectionsBus, "home" to Icons.Default.Home,
    "phone" to Icons.Default.PhoneAndroid, "gift" to Icons.Default.Redeem, "pets" to Icons.Default.Pets,
    "health" to Icons.Default.LocalHospital, "sport" to Icons.Default.FitnessCenter, "child" to Icons.Default.ChildCare,
    "savings" to Icons.Default.Savings, "payments" to Icons.Default.Payments,
)

fun templateIcon(t: QuickTemplate): ImageVector = TEMPLATE_ICONS.firstOrNull { it.first == t.icon }?.second ?: when (t.kind) {
    TxKind.INCOME.name -> Icons.AutoMirrored.Filled.TrendingUp
    TxKind.TRANSFER.name -> Icons.Default.SwapHoriz
    else -> Icons.AutoMirrored.Filled.TrendingDown
}

/** Popisek a ikona slotu (akce nebo šablona); null = neznámý klíč. */
fun describeSlot(key: String, q: QuickActions): Pair<String, ImageVector>? {
    if (key.startsWith(QuickActions.TPL)) {
        val t = key.removePrefix(QuickActions.TPL).toLongOrNull()?.let { q.template(it) } ?: return null
        return t.name to templateIcon(t)
    }
    return QuickAction.of(key)?.let { it.label to it.icon }
}

fun quickSlots(q: QuickActions): List<ToolbarSlot> = q.normalized(QuickAction.keys, QuickAction.requiredKeys)

/** Lišta přehledu podle nastavení: ikony v pořadí, zbytek v nabídce ⋮. Při úpravách jen „Hotovo“. */
@Composable
fun HomeToolbar(nav: NavController, editing: Boolean, onToggleEdit: () -> Unit) {
    if (editing) {
        IconButton(onClick = onToggleEdit) { Icon(Icons.Default.Check, "Hotovo") }
        return
    }
    val q = rememberSettings().quick
    val slots = quickSlots(q)
    val container = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val syncing by container.sync.running.collectAsStateWithLifecycle()
    var convert by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    fun run(key: String) {
        if (key.startsWith(QuickActions.TPL)) {
            key.removePrefix(QuickActions.TPL).toLongOrNull()?.let { nav.navigate(Routes.txEdit(tpl = it)) }
            return
        }
        val a = QuickAction.of(key) ?: return
        when (a) {
            QuickAction.CONVERT -> convert = true
            QuickAction.EDIT -> onToggleEdit()
            QuickAction.SYNC -> if (!container.syncNow(context)) nav.navigate(Routes.SYNC)
            else -> a.route?.let { nav.navigate(it) }
        }
    }

    slots.filter { !it.menu }.forEach { slot ->
        val (label, icon) = describeSlot(slot.key, q) ?: return@forEach
        IconButton(onClick = { run(slot.key) }, enabled = !(slot.key == QuickAction.SYNC.key && syncing)) {
            if (slot.key == QuickAction.SYNC.key && syncing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else if (slot.key == QuickAction.SYNC.key) SyncStatusIcon(icon, label, syncing)
            else Icon(icon, label)
        }
    }
    val inMenu = slots.filter { it.menu }
    if (inMenu.isNotEmpty()) Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Další akce") }
        DropdownMenu(menu, { menu = false }) {
            inMenu.forEach { slot ->
                val (label, icon) = describeSlot(slot.key, q) ?: return@forEach
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = { menu = false; run(slot.key) })
            }
        }
    }
    if (convert) QuickConvertDialog { convert = false }
}

/**
 * Ikona synchronizace se štítkem: jak dávno proběhla (5s, 3m, 2h, datum), při chybě křížek.
 * Bez přihlášení k serveru jen ikona.
 */
@Composable
private fun SyncStatusIcon(icon: ImageVector, label: String, syncing: Boolean) {
    val account = LocalContainer.current.syncAccount
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val st = remember(syncing, now / 30_000) { account.state()?.takeIf { account.isLoggedIn } }
    val last = st?.lastSync ?: 0L
    LaunchedEffect(last) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(if (last > 0 && now - last < 60_000) 1_000 else 30_000)
        }
    }
    val desc = when {
        st == null -> label
        st.lastError != null -> "Chyba synchronizace: ${st.lastError}"
        last > 0 -> "Synchronizováno před ${cz.natsu.accountant.ui.screens.syncAgeShort(last, now)}"
        else -> label
    }
    androidx.compose.material3.BadgedBox(badge = {
        when {
            st == null -> {}
            st.lastError != null -> androidx.compose.material3.Badge { Icon(Icons.Default.Close, null, Modifier.size(10.dp)) }
            last > 0 -> androidx.compose.material3.Badge(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary,
            ) { Text(cz.natsu.accountant.ui.screens.syncAgeShort(last, now)) }
        }
    }) { Icon(icon, desc) }
}

/**
 * Úprava šablony pohybu (rychlé platby). [initial] s id 0 = nová. Uloží rovnou do nastavení;
 * u nové jde zaškrtnout „Tlačítko v liště přehledu“.
 */
@Composable
fun SaveTemplateDialog(initial: QuickTemplate, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val isNew = initial.id == 0L
    var t by remember { mutableStateOf(initial) }
    var toolbar by remember { mutableStateOf(true) }
    val kind = TxKind.entries.firstOrNull { it.name == t.kind } ?: TxKind.EXPENSE
    val accounts = fin.accounts.filter { !it.archived }
    val catKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    val cats = categoryTree(fin, catKind)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nová šablona pohybu" else "Upravit šablonu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Klepnutím na šablonu se otevře nový pohyb s těmito hodnotami – stačí potvrdit nebo doplnit částku.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(t.name, { t = t.copy(name = it) }, label = { Text("Název tlačítka") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Text("Ikona", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TEMPLATE_ICONS.forEach { (k, icon) ->
                        val on = t.icon == k
                        if (on) FilledTonalIconButton(onClick = { t = t.copy(icon = "") }) { Icon(icon, k) }
                        else IconButton(onClick = { t = t.copy(icon = k) }) { Icon(icon, k) }
                    }
                }
                val kinds = listOf(TxKind.EXPENSE, TxKind.INCOME, TxKind.TRANSFER)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { i, k ->
                        SegmentedButton(kind == k, { t = t.copy(kind = k.name, categoryId = -1) },
                            SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(k.label) }
                    }
                }
                Dropdown(if (kind == TxKind.TRANSFER) "Z účtu" else "Účet", listOf(0L) + accounts.map { it.id }, t.accountId,
                    { id -> if (id == 0L) "Výchozí" else fin.accountById[id]?.name ?: "?" }, { t = t.copy(accountId = it) },
                    Modifier.fillMaxWidth())
                if (kind == TxKind.TRANSFER) Dropdown("Na účet", listOf(0L) + accounts.map { it.id }, t.toAccountId,
                    { id -> if (id == 0L) "Vyberu při zadání" else fin.accountById[id]?.name ?: "?" }, { t = t.copy(toAccountId = it) },
                    Modifier.fillMaxWidth())
                else {
                    val none = cz.natsu.accountant.data.Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt())
                    cz.natsu.accountant.ui.screens.CategoryDropdown("Kategorie", listOf(none) + cats, fin.categoryById[t.categoryId] ?: none, fin,
                        { t = t.copy(categoryId = it.id) }, Modifier.fillMaxWidth())
                }
                OutlinedTextField(t.amount, { t = t.copy(amount = it) }, label = { Text("Částka (nepovinná)") }, singleLine = true,
                    supportingText = { Text("Prázdná = zadáš pokaždé. Jde i výpočet, např. 2*45.") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(t.title, { t = t.copy(title = it) }, label = { Text("Název pohybu") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(t.note, { t = t.copy(note = it) }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
                TagsField(t.tags, { t = t.copy(tags = it) }, Tags.all(fin))
                if (isNew) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(toolbar, { toolbar = it })
                    Text("Tlačítko v liště přehledu")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = t.name.isNotBlank(), onClick = {
                container.settings.updateQuick { it.withTemplate(t.copy(name = t.name.trim()), toolbar && isNew) }
                onDismiss()
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
