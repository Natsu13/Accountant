@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.House
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationImportant
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Sekce aplikace, které jdou připnout do dolní lišty. Co v liště není, je v nabídce „Více“.
 * [short] = popisek pod ikonou v liště, [group] = skupina v nabídce Více.
 */
enum class NavSection(
    val key: String, val label: String, val short: String, val icon: ImageVector, val route: String, val group: String,
) {
    HOME("home", "Přehled", "Přehled", Icons.Default.Dashboard, Routes.HOME, "Hlavní"),
    ACCOUNTS("accounts", "Účty", "Účty", Icons.Default.AccountBalanceWallet, Routes.ACCOUNTS, "Hlavní"),
    TXS("txs", "Pohyby", "Pohyby", Icons.AutoMirrored.Filled.ReceiptLong, Routes.TXS, "Hlavní"),
    CALENDAR("calendar", "Kalendář", "Kalendář", Icons.Default.CalendarMonth, Routes.CALENDAR, "Hlavní"),
    PEOPLE("people", "Lidé a dluhy", "Lidé", Icons.Default.People, Routes.PEOPLE, "Hlavní"),
    PLANNED("planned", "Plánované pohyby", "Plány", Icons.Default.EventRepeat, Routes.PLANNED, "Plánování"),
    BUDGETS("budgets", "Rozpočty", "Rozpočty", Icons.Default.Savings, Routes.BUDGETS, "Plánování"),
    GOALS("goals", "Spořicí cíle", "Cíle", Icons.Default.Flag, Routes.GOALS, "Plánování"),
    TRIPS("trips", "Výlety a projekty", "Výlety", Icons.Default.Luggage, Routes.TRIPS, "Plánování"),
    RECURRING("recurring", "Opakované platby", "Opakované", Icons.Default.Autorenew, Routes.RECURRING, "Plánování"),
    SUBSCRIPTIONS("subscriptions", "Předplatné", "Předplatné", Icons.Default.Subscriptions, Routes.SUBSCRIPTIONS, "Plánování"),
    INVOICES("invoices", "Faktury", "Faktury", Icons.Default.Description, Routes.INVOICES, "Fakturace"),
    CLIENTS("clients", "Odběratelé", "Odběratelé", Icons.Default.Groups, Routes.INVOICE_CLIENTS, "Fakturace"),
    PRICE_LIST("price_list", "Ceník", "Ceník", Icons.Default.Sell, Routes.PRICE_LIST, "Fakturace"),
    TAXES("taxes", "Daně a DPH", "Daně", Icons.Default.Gavel, Routes.TAXES, "Fakturace"),
    FORECAST("forecast", "Výhled zůstatku", "Výhled", Icons.AutoMirrored.Filled.ShowChart, Routes.forecast(), "Přehledy"),
    NET_WORTH("networth", "Vývoj majetku", "Majetek", Icons.AutoMirrored.Filled.TrendingUp, Routes.NET_WORTH, "Přehledy"),
    FLOW("flow", "Tok peněz", "Tok", Icons.Default.AccountTree, Routes.FLOW, "Přehledy"),
    REPORT("report", "Měsíční přehled", "Report", Icons.Default.Assessment, Routes.REPORT, "Přehledy"),
    YEAR_REPORT("year_report", "Roční přehled", "Rok", Icons.Default.Insights, Routes.YEAR_REPORT, "Přehledy"),
    MONTH_CLOSE("month_close", "Měsíční uzávěrka", "Uzávěrka", Icons.Default.TaskAlt, Routes.MONTH_CLOSE, "Přehledy"),
    UNUSUAL("unusual", "Neobvyklé platby", "Neobvyklé", Icons.Default.NotificationImportant, Routes.UNUSUAL, "Přehledy"),
    PRICES("prices", "Ceny z účtenek", "Ceny", Icons.Default.ShoppingCart, Routes.PRICES, "Přehledy"),
    INFLATION("inflation", "Osobní inflace", "Inflace", Icons.Default.Percent, Routes.INFLATION, "Přehledy"),
    DAILY("daily", "Kolik můžu dnes utratit", "Dnes", Icons.Default.Today, Routes.DAILY, "Plánování"),
    LOANS("loans", "Půjčky a hypotéka", "Půjčky", Icons.Default.House, Routes.LOANS, "Plánování"),
    METERS("meters", "Energie a zálohy", "Energie", Icons.Default.Bolt, Routes.METERS, "Přehledy"),
    SHOPPING("shopping", "Nákupní kalkulačka", "Nákup", Icons.Default.ShoppingBasket, Routes.SHOPPING, "Nástroje"),
    VOUCHERS("vouchers", "Poukazy a karty", "Poukazy", Icons.Default.CardGiftcard, Routes.VOUCHERS, "Nástroje"),
    WARRANTIES("warranties", "Záruky", "Záruky", Icons.Default.VerifiedUser, Routes.WARRANTIES, "Přehledy"),
    SEARCH("search", "Hledat", "Hledat", Icons.Default.Search, Routes.SEARCH, "Nástroje"),
    NOTES("notes", "Poznámky", "Poznámky", Icons.Default.Calculate, Routes.NOTES, "Nástroje"),
    BANK_IMPORT("bank_import", "Import výpisu", "Import", Icons.Default.UploadFile, Routes.bankImport(), "Nástroje"),
    VAT("vat", "Sazby DPH", "Sazby DPH", Icons.Default.Percent, Routes.VAT, "Nástroje"),
    RATES("rates", "Kurzy měn", "Kurzy", Icons.Default.CurrencyExchange, Routes.RATES, "Nástroje"),
    BACKUP("backup", "Export a import", "Záloha", Icons.Default.ImportExport, Routes.BACKUP, "Nástroje"),
    CATEGORIES("categories", "Kategorie", "Kategorie", Icons.Default.Category, Routes.CATEGORIES, "Nastavení"),
    SYNC("sync", "Synchronizace", "Sync", Icons.Default.Sync, Routes.SYNC, "Nastavení"),
    SETTINGS("settings", "Nastavení", "Nastavení", Icons.Default.Settings, Routes.SETTINGS, "Nastavení");

    /** Cesta bez parametrů – podle ní se pozná, že je sekce otevřená. */
    val base: String get() = route.substringBefore('?')

    companion object {
        /** Kolik sekcí jde připnout; páté místo je vždy „Více“. */
        const val MAX = 4
        const val MIN = 2
        val DEFAULT = listOf(HOME, ACCOUNTS, TXS, CALENDAR)
        private val byKey = entries.associateBy { it.key }

        /** Přehled je vždy první a nejde odebrat ani přesunout. */
        fun parse(s: String): List<NavSection> =
            (listOf(HOME) + s.split(',').mapNotNull { byKey[it.trim()] }.filter { it != HOME }).distinct().take(MAX)
                .takeIf { it.size >= MIN } ?: DEFAULT

        fun forRoute(route: String?): NavSection? = route?.substringBefore('?')?.let { r -> entries.firstOrNull { it.base == r } }
    }
}

fun rememberNavBarSave(container: cz.natsu.accountant.AppContainer): (List<NavSection>) -> Unit = { list ->
    val fixed = listOf(NavSection.HOME) + list.filter { it != NavSection.HOME }
    container.settings.update { it.copy(navBar = fixed.joinToString(",") { s -> s.key }) }
}

/**
 * Otevře sekci jako tab: z lišty, z nabídky Více i tlačítkem v jiné sekci (Kalendář → Plány). Původní sekce si pamatuje stav, Zpět vede na přehled.
 * Obyčejné navigate patří tam, kde má Zpět vrátit na výchozí místo (hledání, uzávěrka → měsíční přehled) nebo sekce dostává parametry.
 */
fun NavController.switchTab(route: String) {
    val home = graph.findStartDestination()
    val start = home.id
    // Sekce otevřená tlačítkem z jiné sekce (Kalendář → Plány) leží nad ní. Takový zásobník se neukládá,
    // jinak by se při návratu na původní sekci obnovila ta druhá a z lišty by se nedalo odejít.
    val above = currentBackStack.value.dropWhile { it.destination.id != start }.drop(1)
    // Totéž platí pro sekci otevřenou z nabídky nahoře na přehledu (Více → Uzávěrka).
    val single = above.count { NavSection.forRoute(it.destination.route) != null } <= 1 &&
        NavSection.forRoute(above.firstOrNull()?.destination?.route) != null
    navigate(route) {
        popUpTo(start) { saveState = single }
        launchSingleTop = true
        // Přehled zůstává dole v zásobníku. Obnovení by na něj vrátilo sekci, ze které se právě odchází.
        restoreState = route != home.route
    }
}

/**
 * Dolní lišta: připnuté sekce + „Více“ (výsuvný panel se vším ostatním).
 * Dlouhé podržení kterékoli položky otevře úpravu lišty.
 */
@Composable
fun AppBottomBar(nav: NavController, current: NavSection?) {
    val pinned = NavSection.parse(rememberSettings().navBar)
    var more by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val edit = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); nav.navigate(Routes.NAV_BAR) }

    NavigationBar {
        pinned.forEach { s ->
            NavigationBarItem(
                selected = current == s,
                onClick = { nav.switchTab(s.route) },
                icon = { Icon(s.icon, null) },
                label = { Text(s.short, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.onLongPress(edit),
            )
        }
        val elsewhere = current != null && current !in pinned
        NavigationBarItem(
            selected = elsewhere || more,
            onClick = { more = true },
            icon = { Icon(if (elsewhere) current!!.icon else Icons.Default.Apps, null) },
            label = { Text(if (elsewhere) current!!.short else "Více", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.onLongPress(edit),
        )
    }
    if (more) MoreSheet(nav, pinned, current) { more = false }
}

/** Panel „Více“: hledání a dlaždice všech nepřipnutých sekcí po skupinách. */
@Composable
private fun MoreSheet(nav: NavController, pinned: List<NavSection>, current: NavSection?, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    fun close(then: () -> Unit) = scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); then() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp).navigationBarsPadding()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Všechny sekce", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { close { nav.navigate(Routes.NAV_BAR) } }) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text(" Upravit lištu")
                }
            }
            OutlinedTextField(
                query, { query = it }, singleLine = true, placeholder = { Text("Hledat sekci…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val q = query.trim()
            val shown = NavSection.entries.filter { s ->
                if (q.isNotEmpty()) s.label.contains(q, true) || s.short.contains(q, true)
                else s !in pinned
            }
            if (q.isNotEmpty()) TextButton(onClick = { close { nav.navigate(Routes.search(q)) } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Text(" Hledat „$q“ v pohybech, fakturách, poznámkách…")
            }
            if (shown.isEmpty()) Text("Žádná sekce", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            shown.groupBy { it.group }.forEach { (group, list) ->
                SectionTitle(group)
                list.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                        row.forEach { s ->
                            Tile(s, s == current, Modifier.weight(1f)) { close { nav.switchTab(s.route) } }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Tip: podrž položku v liště a upravíš, co v ní je.", Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Tile(s: NavSection, selected: Boolean, modifier: Modifier, onClick: () -> Unit) = IconTile(s.label, s.icon, modifier,
    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer, onClick = onClick)

/** Dlaždice: ikona v zaobleném čtverci, pod ní název a případně [caption] menším písmem. */
@Composable
fun IconTile(
    label: String, icon: ImageVector, modifier: Modifier, color: Color, caption: String? = null, size: Dp = 52.dp, onClick: () -> Unit,
) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = RoundedCornerShape(16.dp), color = color, contentColor = contentColorFor(color), modifier = Modifier.size(size)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null) }
        }
        Text(
            label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
        if (caption != null) Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * Dlouhé podržení nad prvkem, který má vlastní klepnutí (NavigationBarItem). Sleduje dotyk dřív než prvek
 * (Initial pass) a po podržení spotřebuje zbytek gesta, aby se už neprovedlo i klepnutí.
 */
private fun Modifier.onLongPress(action: () -> Unit) = pointerInput(action) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            waitForUpOrCancellation(PointerEventPass.Initial)
        }
        if (up == null) {
            action()
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.forEach { it.consume() }
            } while (e.changes.any { it.pressed })
        }
    }
}

/** Úprava dolní lišty: náhled, připnuté sekce (pořadí tažením), přidání z ostatních. */
@Composable
fun NavBarEditScreen(nav: NavController) {
    val container = LocalContainer.current
    val saved = NavSection.parse(rememberSettings().navBar)
    val save = rememberNavBarSave(container)
    var local by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { local = saved }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.key == from.key }
        val t = local.indexOfFirst { it.key == to.key }
        if (f > 0 && t > 0) local = local.toMutableList().apply { add(t, removeAt(f)) }
    }
    val full = local.size >= NavSection.MAX

    AppScaffold(title = "Dolní lišta", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(Modifier.padding(padding), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Surface(
                    Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        Text("Náhled", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            (local.map { it.icon to it.short } + (Icons.Default.Apps to "Více")).forEachIndexed { i, (icon, l) ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.clip(RoundedCornerShape(16.dp))
                                            .background(if (i == 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                            .padding(horizontal = 16.dp, vertical = 4.dp),
                                    ) { Icon(icon, null) }
                                    Text(l, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            item { SectionTitle("V liště (${local.size} z ${NavSection.MAX})") }
            item {
                Text("Pořadí změníš tažením za úchyt ≡. Poslední místo patří tlačítku „Více“, kde je všechno ostatní.",
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            item(key = NavSection.HOME.key) {
                ListItem(
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, Modifier.padding(end = 12.dp), tint = MaterialTheme.colorScheme.outline)
                            Icon(NavSection.HOME.icon, null)
                        }
                    },
                    headlineContent = { Text(NavSection.HOME.label) },
                    supportingContent = { Text("Vždy první, nejde odebrat ani přesunout") },
                )
            }
            items(local.drop(1), key = { it.key }) { s ->
                ReorderableItem(reorder, key = s.key) { dragging ->
                    val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "drag")
                    ListItem(
                        modifier = Modifier.longPressDraggableHandle(onDragStopped = { save(local) }),
                        tonalElevation = elevation, shadowElevation = elevation,
                        leadingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.DragHandle, "Přesunout ${s.label}",
                                    Modifier.draggableHandle(onDragStopped = { save(local) }).padding(end = 12.dp))
                                Icon(s.icon, null)
                            }
                        },
                        headlineContent = { Text(s.label) },
                        supportingContent = { Text(s.group) },
                        trailingContent = {
                            IconButton(enabled = local.size > NavSection.MIN, onClick = { save(local - s) }) {
                                Icon(Icons.Default.RemoveCircleOutline, "Odebrat ${s.label} z lišty")
                            }
                        },
                    )
                }
            }
            item {
                SectionTitle("Přidat do lišty")
                if (full) Text("Lišta je plná – nejdřív něco odeber.", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(NavSection.entries.filter { it !in local }, key = { "add" + it.key }) { s ->
                ListItem(
                    leadingContent = { Icon(s.icon, null) },
                    headlineContent = { Text(s.label) },
                    supportingContent = { Text(s.group) },
                    trailingContent = {
                        IconButton(enabled = !full, onClick = { save(local + s) }) { Icon(Icons.Default.Add, "Přidat ${s.label} do lišty") }
                    },
                )
            }
            item {
                TextButton(onClick = { save(NavSection.DEFAULT) }, modifier = Modifier.padding(8.dp)) {
                    Icon(Icons.Default.PushPin, null, Modifier.size(18.dp)); Text(" Výchozí lišta")
                }
            }
        }
    }
}
