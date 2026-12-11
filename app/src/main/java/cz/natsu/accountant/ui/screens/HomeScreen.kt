@file:OptIn(ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import cz.natsu.accountant.ui.BarGroup
import cz.natsu.accountant.ui.BarSeries
import cz.natsu.accountant.ui.ColumnChart
import cz.natsu.accountant.ui.HorizontalBars
import cz.natsu.accountant.ui.NoteRender
import cz.natsu.accountant.ui.rememberNoteColors
import java.time.YearMonth
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.CurrencyExchange
import cz.natsu.accountant.ui.AccountScope
import cz.natsu.accountant.ui.AccountScopePicker
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.DashboardWidget
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Note
import cz.natsu.accountant.data.Period
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.data.WidgetType
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.DonutChart
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.IconBadge
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.LineChart
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.Slice
import cz.natsu.accountant.ui.accountIcon
import cz.natsu.accountant.ui.foldSlices
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.toLocalDate
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import java.math.BigDecimal
import java.time.LocalDate
import androidx.compose.foundation.lazy.items as lazyItems

private val ROW = 72.dp
private val GAP = 10.dp

private fun tileHeight(rows: Int): Dp = ROW * rows + GAP * (rows - 1)

/** Přehled = poskládatelný dashboard z dlaždic (mřížka 4 sloupce). */
@Composable
fun HomeScreen(nav: NavController) {
    val container = LocalContainer.current
    val dao = container.db.dashboard()
    val scope = rememberCoroutineScope()
    val stored by remember { dao.observeAll() }.collectAsStateWithLifecycle(emptyList())
    var list by remember { mutableStateOf<List<DashboardWidget>>(emptyList()) }
    LaunchedEffect(stored) { list = stored }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var configuring by remember { mutableStateOf<DashboardWidget?>(null) }

    val gridState = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(gridState) { from, to ->
        list = list.toMutableList().apply {
            val f = indexOfFirst { it.id == from.key }
            val t = indexOfFirst { it.id == to.key }
            if (f >= 0 && t >= 0) add(t, removeAt(f))
        }
    }
    fun persistOrder() = scope.launch { dao.updateAll(list.mapIndexed { i, w -> w.copy(sortOrder = i) }) }
    // Zpět při úpravách jen ukončí úpravy (nezavře aplikaci)
    androidx.activity.compose.BackHandler(enabled = editing) { editing = false }

    AppScaffold(
        title = "Přehled",
        tab = true,
        // Tlačítka a jejich pořadí si uživatel nastaví (Nastavení → Lišta přehledu a rychlé akce)
        actions = { cz.natsu.accountant.ui.HomeToolbar(nav, editing) { editing = !editing } },
        fab = {
            if (editing) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Přidat dlaždici") })
            else ExtendedFloatingActionButton(onClick = { nav.navigate(Routes.txEdit()) }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Pohyb") })
        },
    ) { padding ->
      BoxWithConstraints(Modifier.padding(padding)) {
        // Šířka jednoho sloupce mřížky v px – podle ní se při tažení kuličky přichytává šířka dlaždice.
        val density = LocalDensity.current
        val colPx = with(density) { ((maxWidth - 24.dp - GAP * 3) / 4).toPx() }
        val rowPx = with(density) { ROW.toPx() }
        val gapPx = with(density) { GAP.toPx() }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = gridState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            if (!editing) item(key = "rates", span = { GridItemSpan(4) }) { StaleRatesBar() }
            if (editing) item(key = "hint", span = { GridItemSpan(4) }) {
                Text("Táhni za úchyt nahoře pro přesun, za kuličku vpravo dole pro velikost.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(list, key = { it.id }, span = { GridItemSpan(it.width.coerceIn(1, 4)) }) { w ->
                ReorderableItem(reorder, key = w.id) { dragging ->
                    if (editing) {
                        LiveEditTile(
                            w, nav, dragging,
                            moveHandle = Modifier.draggableHandle(onDragStopped = { persistOrder() }),
                            colPx = colPx, rowPx = rowPx, gapPx = gapPx,
                            onResize = { nw, nh ->
                                list = list.map { if (it.id == w.id) it.copy(width = nw, height = nh) else it }
                            },
                            onResizeEnd = {
                                list.firstOrNull { it.id == w.id }?.let { cur -> scope.launch { dao.update(cur) } }
                            },
                            onConfig = { configuring = w },
                            onDelete = { scope.launch { dao.delete(w) } },
                        )
                    } else {
                        WidgetTile(w, nav)
                    }
                }
            }
            if (stored.isEmpty()) item(key = "empty", span = { GridItemSpan(4) }) {
                Text("Přehled je prázdný. Klepni na ✎ nahoře a přidej dlaždice.", Modifier.padding(16.dp))
            }
        }
      }
    }

    if (adding) AddWidgetDialog(onDismiss = { adding = false }) { type ->
        adding = false
        scope.launch {
            val fin = container.finance.state.value
            val config = buildMap {
                if (type == WidgetType.ACCOUNT) fin.accounts.firstOrNull()?.let { put("accountId", it.id.toString()) }
            }
            val w = DashboardWidget(type = type, width = type.defaultWidth, height = type.defaultHeight,
                sortOrder = (list.maxOfOrNull { it.sortOrder } ?: 0) + 1, config = config)
            val id = dao.insert(w)
            if (type == WidgetType.NOTE || type == WidgetType.NOTE_TEXT || type == WidgetType.NOTE_VALUE || type == WidgetType.ACCOUNT) configuring = w.copy(id = id)
        }
    }
    configuring?.let { w ->
        ConfigDialog(w, onDismiss = { configuring = null }) { updated ->
            configuring = null
            val current = list.firstOrNull { it.id == w.id } ?: w
            scope.launch { dao.update(current.copy(config = updated.config)) }
        }
    }
}

/**
 * Nenápadný pruh nahoře, když kurzy ČNB nejsou z posledního vyhlášení a nějaký účet je v cizí měně.
 * Jedním klepnutím se stáhnou nové.
 */
@Composable
private fun StaleRatesBar() {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val table = rememberRates()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val now = remember(table) { java.time.LocalDateTime.now() }
    val notes by remember { container.db.notes().observeAll() }.collectAsStateWithLifecycle(emptyList())
    // Cizí měna v účtech, nebo aspoň v poznámkách / výpočtech (pak by bez kurzů nešly spočítat)
    val foreign = s.defaultCurrency != "CZK" || fin.accounts.any { !it.archived && it.currency != "CZK" } ||
        remember(notes, fin.transactions, fin.planned, fin.debtItems) {
            val c = cz.natsu.accountant.calc.Currencies
            notes.any { c.mentionsForeign(it.content) } || fin.planned.any { it.followsRate || c.mentionsForeign(it.expression) } ||
                fin.transactions.any { c.mentionsForeign(it.expression) } || fin.debtItems.any { c.mentionsForeign(it.expression) }
        }
    if (!foreign || !cz.natsu.accountant.rates.RateTable.isStale(table, now)) return
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(cs.secondaryContainer.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.CurrencyExchange, null, Modifier.size(16.dp), tint = cs.onSecondaryContainer)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                failed -> "Kurzy se nepodařilo stáhnout (jsi online?)"
                table == null -> "Kurzy ČNB zatím nejsou stažené"
                else -> "Kurzy ČNB z ${table.date.dayOfMonth}. ${table.date.monthValue}."
            },
            style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer, modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (busy) CircularProgressIndicator(Modifier.padding(10.dp).size(16.dp), strokeWidth = 2.dp)
        else TextButton(onClick = {
            busy = true
            scope.launch {
                failed = container.rates.sync().isFailure
                busy = false
            }
        }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Aktualizovat", style = MaterialTheme.typography.labelMedium) }
    }
}

// ---------------- Úprava rozložení ----------------

/**
 * Dlaždice v režimu úprav: obsah zůstává vidět, přes něj rámeček a ovládání.
 * Úchyt nahoře = přesun, kulička vpravo dole = tažením změna velikosti (přichytává se na mřížku).
 */
@Composable
private fun LiveEditTile(
    w: DashboardWidget, nav: NavController, dragging: Boolean, moveHandle: Modifier,
    colPx: Float, rowPx: Float, gapPx: Float,
    onResize: (Int, Int) -> Unit, onResizeEnd: () -> Unit, onConfig: () -> Unit, onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val current by rememberUpdatedState(w)
    val scale by animateFloatAsState(if (dragging) 1.03f else 1f, label = "scale")
    Box(Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }) {
        WidgetTile(w, nav)
        // Překryv: zachytí klepnutí na obsah a ukáže rámeček
        Box(
            Modifier.matchParentSize()
                .border(1.5.dp, cs.primary, TILE_SHAPE)
                .background(cs.primary.copy(alpha = 0.05f), TILE_SHAPE)
                .pointerInput(Unit) { detectTapGestures { } },
        )
        // Úchyt pro přesun
        Box(
            moveHandle.align(Alignment.TopCenter).padding(top = 4.dp)
                .background(cs.primaryContainer, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 2.dp),
        ) { Icon(Icons.Default.DragHandle, "Přesunout", tint = cs.onPrimaryContainer) }
        Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundAction(Icons.Default.Tune, "Nastavení dlaždice", onConfig)
            RoundAction(Icons.Default.Close, "Odebrat dlaždici", onDelete)
        }
        Text(
            "${w.width} × ${w.height}", style = MaterialTheme.typography.labelSmall, color = cs.onPrimary,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(cs.primary, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        // Kulička pro změnu velikosti
        Box(
            Modifier.align(Alignment.BottomEnd).padding(2.dp).size(36.dp)
                .pointerInput(w.id) {
                    var startW = 0
                    var startH = 0
                    var acc = Offset.Zero
                    detectDragGestures(
                        onDragStart = { startW = current.width; startH = current.height; acc = Offset.Zero },
                        onDragEnd = { onResizeEnd() },
                        onDragCancel = { onResizeEnd() },
                    ) { change, d ->
                        change.consume()
                        acc += d
                        val wPx = startW * colPx + (startW - 1) * gapPx + acc.x
                        val hPx = startH * rowPx + (startH - 1) * gapPx + acc.y
                        val nw = ((wPx + gapPx) / (colPx + gapPx)).roundToInt().coerceIn(1, 4)
                        val nh = ((hPx + gapPx) / (rowPx + gapPx)).roundToInt().coerceIn(1, 6)
                        if (nw != current.width || nh != current.height) onResize(nw, nh)
                    }
                }
                .semantics { contentDescription = "Změnit velikost" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(20.dp).background(cs.primary, CircleShape).border(3.dp, cs.surface, CircleShape))
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(icon, description, Modifier.size(18.dp))
    }
}

private val TILE_SHAPE = RoundedCornerShape(12.dp)

/** Dlaždice, kde jde vybrat účty. Zůstatky výchozí „v přehledu“, pohyby výchozí „všechny“. */
private val BALANCE_TILES = setOf(WidgetType.TOTAL, WidgetType.ACCOUNTS, WidgetType.PIE_ACCOUNTS, WidgetType.FORECAST, WidgetType.PENDING,
    WidgetType.NEXT_PAYMENT)
private val TX_TILES = setOf(WidgetType.PIE_CATEGORIES, WidgetType.PIE_INCOME_EXPENSE, WidgetType.MONTHLY, WidgetType.RECENT)

private fun DashboardWidget.scope(): AccountScope =
    AccountScope.decode(config["accounts"], if (type in TX_TILES) AccountScope.ALL else AccountScope.OVERVIEW)

/** Ikona v hlavičce dlaždice. */
private fun WidgetType.icon() = when (this) {
    WidgetType.TOTAL -> Icons.Default.AccountBalance
    WidgetType.ACCOUNT, WidgetType.ACCOUNTS -> Icons.Default.AccountBalanceWallet
    WidgetType.PIE_CATEGORIES, WidgetType.PIE_INCOME_EXPENSE, WidgetType.PIE_ACCOUNTS -> Icons.Default.PieChart
    WidgetType.FORECAST -> Icons.AutoMirrored.Filled.ShowChart
    WidgetType.PENDING -> Icons.Default.EventRepeat
    WidgetType.NEXT_PAYMENT -> Icons.Default.Event
    WidgetType.DEBTS_DUE -> Icons.Default.Alarm
    WidgetType.BUDGETS -> Icons.Default.Savings
    WidgetType.GOALS -> Icons.Default.Flag
    WidgetType.NOTE, WidgetType.NOTE_TEXT, WidgetType.NOTE_VALUE -> Icons.Default.Calculate
    WidgetType.DEBTS -> Icons.Default.People
    WidgetType.RECENT -> Icons.AutoMirrored.Filled.ReceiptLong
    WidgetType.MONTHLY -> Icons.Default.BarChart
}

@Composable
private fun AddWidgetDialog(onDismiss: () -> Unit, onPick: (WidgetType) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Přidat dlaždici") },
        text = {
            LazyColumn {
                lazyItems(WidgetType.entries) { t ->
                    ListItem(
                        modifier = Modifier.clickable { onPick(t) },
                        headlineContent = { Text(t.label) },
                        supportingContent = { Text(t.description) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
private fun ConfigDialog(w: DashboardWidget, onDismiss: () -> Unit, onSave: (DashboardWidget) -> Unit) {
    val fin = rememberFinance()
    val notesDao = LocalContainer.current.db.notes()
    val notes by remember { notesDao.observeAll() }.collectAsStateWithLifecycle(emptyList())
    var title by remember { mutableStateOf(w.config["title"] ?: "") }
    var accountId by remember { mutableStateOf(w.accountId) }
    var noteId by remember { mutableStateOf(w.noteId) }
    var period by remember { mutableStateOf(w.period) }
    var days by remember { mutableStateOf(w.days) }
    var count by remember { mutableStateOf(w.config["count"]?.toIntOrNull() ?: -1) }
    var personId by remember { mutableStateOf(w.config["personId"]?.toLongOrNull() ?: -1L) }
    var income by remember { mutableStateOf(w.config["kind"] == "INCOME") }
    var bars by remember { mutableStateOf(w.bars) }
    var months by remember { mutableStateOf(w.months) }
    var kind by remember { mutableStateOf(w.config["kind"] ?: "BOTH") }
    var scope by remember { mutableStateOf(w.scope()) }
    var valueKey by remember { mutableStateOf(w.config["value"]) }
    var spend by remember { mutableStateOf(w.config["spend"] ?: cz.natsu.accountant.data.SpendingMode.NONE.name) }
    val calcCtx = rememberCalcContext()
    val noteOptions = remember(noteId, notes, calcCtx) {
        notes.firstOrNull { it.id == noteId }?.let { noteValueOptions(it.content, calcCtx) } ?: emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(w.type.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Vlastní nadpis (nepovinné)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (w.type in BALANCE_TILES || w.type in TX_TILES) AccountScopePicker(scope, { scope = it }, Modifier.fillMaxWidth())
                when (w.type) {
                    WidgetType.ACCOUNT -> AccountDropdown("Účet", fin.accounts, fin.accountById[accountId],
                        { accountId = it.id }, Modifier.fillMaxWidth())
                    WidgetType.NOTE, WidgetType.NOTE_TEXT -> if (notes.isEmpty()) Text("Nejdřív vytvoř poznámku (Více → Poznámky).")
                    else Dropdown("Poznámka", notes, notes.firstOrNull { it.id == noteId }, { it.title.ifBlank { "Bez názvu" } },
                        { noteId = it.id }, Modifier.fillMaxWidth())
                    WidgetType.NOTE_VALUE -> if (notes.isEmpty()) Text("Nejdřív vytvoř poznámku (Více → Poznámky).")
                    else {
                        Dropdown("Poznámka", notes, notes.firstOrNull { it.id == noteId }, { it.title.ifBlank { "Bez názvu" } },
                            { noteId = it.id; valueKey = null }, Modifier.fillMaxWidth())
                        if (noteId != null) {
                            if (noteOptions.isEmpty()) Text("Poznámka nemá žádnou spočítanou hodnotu.", style = MaterialTheme.typography.bodySmall)
                            else Dropdown("Hodnota", noteOptions, noteOptions.firstOrNull { it.key == valueKey },
                                { "${it.label} = ${Money.formatAmount(it.value.amount, it.value.currency, calcCtx.decimalComma)}" },
                                { valueKey = it.key }, Modifier.fillMaxWidth())
                        }
                    }
                    WidgetType.PIE_CATEGORIES, WidgetType.PIE_INCOME_EXPENSE -> {
                        Dropdown("Období", Period.entries, period, { it.label }, { period = it }, Modifier.fillMaxWidth())
                        if (w.type == WidgetType.PIE_CATEGORIES) Dropdown("Co zobrazit", listOf(false, true), income,
                            { if (it) "Příjmy" else "Výdaje" }, { income = it }, Modifier.fillMaxWidth())
                        Dropdown("Zobrazení", listOf(false, true), bars, { if (it) "Sloupce" else "Koláč" }, { bars = it },
                            Modifier.fillMaxWidth())
                    }
                    WidgetType.PIE_ACCOUNTS -> Dropdown("Zobrazení", listOf(false, true), bars,
                        { if (it) "Sloupce" else "Koláč" }, { bars = it }, Modifier.fillMaxWidth())
                    WidgetType.MONTHLY -> {
                        Dropdown("Měsíců zpět", listOf(3, 6, 12, 24), months, { "$it měsíců" }, { months = it }, Modifier.fillMaxWidth())
                        Dropdown("Co zobrazit", listOf("BOTH", "EXPENSE", "INCOME"), kind,
                            { when (it) { "EXPENSE" -> "Výdaje"; "INCOME" -> "Příjmy"; else -> "Příjmy i výdaje" } },
                            { kind = it }, Modifier.fillMaxWidth())
                    }
                    WidgetType.NEXT_PAYMENT -> Dropdown("Kolik dalších plateb ukázat", listOf(-1, 0, 1, 2, 3, 4, 5, 6, 8, 10), count,
                        { if (it < 0) "Podle velikosti dlaždice" else if (it == 0) "Jen nejbližší" else "Nejvýš $it" },
                        { count = it }, Modifier.fillMaxWidth())
                    WidgetType.DEBTS_DUE -> {
                        Dropdown("Čí dluhy", listOf(-1L) + fin.persons.map { it.id }, personId,
                            { if (it < 0) "Všichni" else fin.personById[it]?.name ?: "?" }, { personId = it }, Modifier.fillMaxWidth())
                        Dropdown("Kolik položek ukázat", listOf(-1, 1, 2, 3, 4, 5, 6, 8, 10), count,
                            { if (it < 0) "Podle velikosti dlaždice" else "Nejvýš $it" }, { count = it }, Modifier.fillMaxWidth())
                    }
                    WidgetType.FORECAST -> {
                        Dropdown("Dní dopředu", listOf(7, 14, 30, 60, 90, 180, 365), days, { "$it dní" },
                            { days = it }, Modifier.fillMaxWidth())
                        Dropdown("Počítat s", cz.natsu.accountant.data.SpendingMode.entries.map { it.name }, spend,
                            { cz.natsu.accountant.data.SpendingMode.valueOf(it).label }, { spend = it }, Modifier.fillMaxWidth())
                    }
                    else -> Text("Velikost měníš kuličkou vpravo dole v režimu úprav.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val c = w.config.toMutableMap()
                if (title.isBlank()) c.remove("title") else c["title"] = title.trim()
                accountId?.let { c["accountId"] = it.toString() }
                noteId?.let { c["noteId"] = it.toString() }
                if (w.type == WidgetType.NOTE_VALUE) (valueKey ?: noteOptions.firstOrNull()?.key)?.let { c["value"] = it }
                c["period"] = period.name
                c["days"] = days.toString()
                if (w.type == WidgetType.NEXT_PAYMENT || w.type == WidgetType.DEBTS_DUE) c["count"] = count.toString()
                if (w.type == WidgetType.DEBTS_DUE) c["personId"] = personId.toString()
                c["kind"] = if (w.type == WidgetType.MONTHLY) kind else if (income) "INCOME" else "EXPENSE"
                c["style"] = if (bars) "bars" else "pie"
                c["months"] = months.toString()
                if (w.type == WidgetType.FORECAST) c["spend"] = spend
                if (w.type in BALANCE_TILES || w.type in TX_TILES) c["accounts"] = scope.encode()
                onSave(w.copy(config = c))
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

// ---------------- Obsah dlaždic ----------------

private fun toCurrency(minor: Long, from: String, to: String, rates: RateProvider): BigDecimal? = try {
    convert(Money.fromMinor(minor, from), from, to, rates)
} catch (e: CalcException) {
    null
}

@Composable
private fun WidgetTile(w: DashboardWidget, nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    val today = remember { LocalDate.now() }
    val fmt = { d: Double -> Money.formatAmount(BigDecimal(d), cur, dc) }
    val scope = w.scope()
    val scoped = scope.resolve(fin)
    val scopedIds = scoped.map { it.id }.toSet()
    // Pohyb patří do výběru, když se týká některého z vybraných účtů
    fun inScope(t: cz.natsu.accountant.data.Transaction) = t.accountId in scopedIds
    val subtitle = when (w.type) {
        WidgetType.PIE_CATEGORIES, WidgetType.PIE_INCOME_EXPENSE -> w.period.label
        WidgetType.FORECAST -> "${w.days} dní" + when (w.config["spend"]) { "AVERAGE" -> " + útrata"; "BUDGET" -> " + rozpočty"; else -> "" }
        else -> null
    }
    val cs = MaterialTheme.colorScheme
    // Hlavní součet je zvýrazněný (barva motivu), ostatní dlaždice jsou ploché s jemným okrajem.
    val hero = w.type == WidgetType.TOTAL
    Surface(
        Modifier.fillMaxWidth().height(tileHeight(w.height)),
        shape = TILE_SHAPE,
        color = if (hero) cs.primaryContainer else cs.surfaceContainerLow,
        contentColor = if (hero) cs.onPrimaryContainer else cs.onSurface,
        border = if (hero) null else androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (w.height == 1) 10.dp else 14.dp).clipToBounds()) {
            if (w.type != WidgetType.TOTAL && w.type != WidgetType.ACCOUNT && w.type != WidgetType.NOTE_VALUE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(w.type.icon(), null, Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(w.title ?: w.type.label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    subtitle?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                            modifier = Modifier.background(cs.surfaceContainerHighest, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            val content = Modifier.fillMaxWidth().weight(1f)
            when (w.type) {
                WidgetType.TOTAL -> {
                    val overview = scoped
                    val (sum, missing) = total(overview, fin, cur, rates)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(w.type.icon(), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(w.title ?: if (scope.kind == AccountScope.Kind.OVERVIEW) "Celkem v přehledu" else "Celkem · ${scope.label(fin)}",
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.weight(1f))
                    MoneyText(sum, cur, dc, color = cs.onPrimaryContainer, style = (when {
                        w.width < 2 -> MaterialTheme.typography.titleMedium
                        w.height == 1 -> MaterialTheme.typography.headlineSmall
                        else -> MaterialTheme.typography.headlineLarge
                    }).copy(fontWeight = FontWeight.SemiBold))
                    if (w.height > 1) Text(
                        if (missing.isNotEmpty()) "Bez kurzu: ${missing.joinToString()}"
                        else "${overview.size} ${if (overview.size in 2..4) "účty" else if (overview.size == 1) "účet" else "účtů"}" +
                            if (scope.kind == AccountScope.Kind.OVERVIEW) " v přehledu" else "",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = if (missing.isNotEmpty()) cs.error else cs.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                }
                WidgetType.ACCOUNT -> {
                    val a = fin.accountById[w.accountId ?: -1]
                    if (a == null) Text("Vyber účet v nastavení dlaždice", style = MaterialTheme.typography.bodySmall)
                    else Row(Modifier.fillMaxSize().clickable { nav.navigate(Routes.account(a.id)) }, verticalAlignment = Alignment.CenterVertically) {
                        if (w.width >= 2) { IconBadge(accountIcon(a, fin), a.color); Spacer(Modifier.width(10.dp)) }
                        Column {
                            Text(w.title ?: a.name, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MoneyText(fin.balance(a.id), a.currency, dc,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
                WidgetType.ACCOUNTS -> Column(content) {
                    scoped.forEach { a ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { nav.navigate(Routes.account(a.id)) }
                            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            ColorDot(a.color, 10.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(a.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MoneyText(fin.balance(a.id), a.currency, dc, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                        }
                    }
                }
                WidgetType.PIE_CATEGORIES -> {
                    val kind = if (w.config["kind"] == "INCOME") TxKind.INCOME else TxKind.EXPENSE
                    val range = w.period.range(today)
                    val sums = HashMap<Long, BigDecimal>()
                    fin.transactions.filter { it.kind == kind && inScope(it) && it.timestamp.toLocalDate() in range }.forEach { t ->
                        val c = t.categoryId?.let { fin.categoryById[it] }
                        val root = c?.parentId?.let { fin.categoryById[it] } ?: c
                        val v = toCurrency(t.amount, fin.currencyOf(t), cur, rates) ?: return@forEach
                        val key = root?.id ?: -1L
                        sums[key] = (sums[key] ?: BigDecimal.ZERO).add(v)
                    }
                    val slices = foldSlices(sums.map { (id, v) ->
                        val c = fin.categoryById[id]
                        Slice(c?.name ?: "Bez kategorie", v.toDouble(), c?.color ?: 0xFF9E9E9E.toInt(), fmt(v.toDouble()))
                    }, 7, fmt)
                    if (w.bars) HorizontalBars(slices, content)
                    else DonutChart(slices, if (kind == TxKind.INCOME) "Příjmy" else "Výdaje",
                        fmt(slices.sumOf { it.value }), wide = w.width >= 3, modifier = content)
                }
                WidgetType.PIE_INCOME_EXPENSE -> {
                    val range = w.period.range(today)
                    var inc = BigDecimal.ZERO
                    var exp = BigDecimal.ZERO
                    fin.transactions.filter { inScope(it) && it.timestamp.toLocalDate() in range }.forEach { t ->
                        val v = toCurrency(t.amount, fin.currencyOf(t), cur, rates) ?: return@forEach
                        when (t.kind) {
                            TxKind.INCOME -> inc = inc.add(v)
                            TxKind.EXPENSE -> exp = exp.add(v)
                            else -> {}
                        }
                    }
                    DonutChart(
                        listOf(
                            Slice("Příjmy", inc.toDouble(), 0xFF43A047.toInt(), fmt(inc.toDouble())),
                            Slice("Výdaje", exp.toDouble(), 0xFFE53935.toInt(), fmt(exp.toDouble())),
                        ).filter { it.value > 0 },
                        "Rozdíl", fmt(inc.subtract(exp).toDouble()), wide = w.width >= 3, modifier = content,
                    )
                }
                WidgetType.PIE_ACCOUNTS -> {
                    val slices = foldSlices(scoped.mapNotNull { a ->
                        val v = toCurrency(fin.balance(a.id), a.currency, cur, rates) ?: return@mapNotNull null
                        Slice(a.name, v.toDouble(), a.color, fmt(v.toDouble()))
                    }, 7, fmt)
                    if (w.bars) HorizontalBars(slices, content)
                    else DonutChart(slices, "Celkem", fmt(slices.sumOf { it.value }), wide = w.width >= 3, modifier = content)
                }
                WidgetType.FORECAST -> ForecastTile(scope, w.days, w.config["spend"], compact = w.height < 2, nav = nav, modifier = content)
                WidgetType.PENDING -> {
                    val occ = rememberOccurrences(today.minusYears(1), today.plusDays(7)).filter { it.touches(scopedIds) }
                    val list = occ.filter { it.needsAction(today) } +
                        occ.filter { it.date > today && it.confirmedTx == null && !it.skipped }
                    if (list.isEmpty()) Text("Nic nečeká ✓", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(content) {
                        list.forEach { o -> OccurrenceRow(o, fin, dc, onOpen = { nav.navigate(Routes.planned(o.planned.id)) }) }
                    }
                }
                WidgetType.NEXT_PAYMENT -> {
                    val next = rememberOccurrences(today, today.plusDays(180))
                        .filter { it.planned.accountId in scopedIds && it.planned.kind == TxKind.EXPENSE }
                        .filter { it.confirmedTx == null && !it.skipped && it.windowEnd >= today }
                        .sortedBy { it.date }
                    fun inDays(o: cz.natsu.accountant.data.Occurrence): String {
                        val d = java.time.temporal.ChronoUnit.DAYS.between(today, o.date)
                        return when {
                            d <= 0L -> "dnes"
                            d == 1L -> "zítra"
                            d < 5L -> "za $d dny"
                            else -> "za $d dní"
                        }
                    }
                    fun curOf(o: cz.natsu.accountant.data.Occurrence) = fin.accountById[o.planned.accountId]?.currency ?: cur
                    val first = next.firstOrNull()
                    if (first == null) Text("Žádná platba v příštím půlroce", style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant)
                    else Column(content) {
                        Column(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.planned(first.planned.id)) }) {
                            Text(first.planned.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            first.amount?.let { MoneyText(it, curOf(first), dc, style = MaterialTheme.typography.titleLarge) }
                            Text("${inDays(first)} · ${occurrenceWhen(first)}", style = MaterialTheme.typography.bodySmall,
                                color = if (first.date <= today) cs.error else cs.onSurfaceVariant, maxLines = 1)
                        }
                        // Další platby: nastavený počet, jinak kolik se vejde
                        val narrow = w.width < 3
                        val more = w.config["count"]?.toIntOrNull()?.takeIf { it >= 0 }
                            ?: if (narrow) maxOf(0, (w.height - 2) * 2) else maxOf(0, (w.height - 1) * 3 - 1)
                        if (more > 0) {
                            Spacer(Modifier.height(6.dp))
                            next.drop(1).take(more).forEach { o ->
                                // Úzká dlaždice: částka se nevejde vedle názvu → pod něj, vedle „za X dní“
                                if (narrow) Column(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.planned(o.planned.id)) }
                                    .padding(vertical = 2.dp)) {
                                    Text(o.planned.title, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(inDays(o), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant, maxLines = 1)
                                        o.amount?.let { MoneyText(it, curOf(o), dc, style = MaterialTheme.typography.labelMedium) }
                                    }
                                } else
                                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.planned(o.planned.id)) }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(o.planned.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(inDays(o), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                    if (w.width >= 3) o.amount?.let {
                                        Spacer(Modifier.width(8.dp))
                                        MoneyText(it, curOf(o), dc, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                WidgetType.DEBTS_DUE -> {
                    val pid = w.config["personId"]?.toLongOrNull() ?: -1L
                    val person = fin.personById[pid]
                    val due = cz.natsu.accountant.data.DebtDue.entries(
                        fin.debtItems.filter { pid < 0 || it.personId == pid }, fin.debtItems, today)
                    val overdue = due.count { it.state == cz.natsu.accountant.data.DebtDue.State.OVERDUE }
                    val limit = w.config["count"]?.toIntOrNull()?.takeIf { it > 0 } ?: maxOf(1, w.height * 3 - 2)
                    Column(content.clickable { nav.navigate(if (person != null) Routes.person(person.id) else Routes.PEOPLE) },
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (person != null) Text(person.name, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        if (due.isEmpty()) Text("Žádné očekávané splátky", style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant)
                        if (overdue > 0) Text("⚠ Po splatnosti: $overdue", color = cs.error,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        due.take(limit).forEach { e ->
                            val bg = when (e.state) {
                                cz.natsu.accountant.data.DebtDue.State.OVERDUE -> cs.errorContainer
                                cz.natsu.accountant.data.DebtDue.State.TODAY -> DueTodayColor.copy(alpha = 0.3f)
                                else -> androidx.compose.ui.graphics.Color.Transparent
                            }
                            Row(Modifier.fillMaxWidth().background(bg, RoundedCornerShape(6.dp))
                                .clickable { nav.navigate(Routes.debt(e.item.id)) }.padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text((if (person == null) fin.personById[e.item.personId]?.name?.let { "$it: " } ?: "" else "") + e.item.title,
                                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(cz.natsu.accountant.data.DebtDue.label(e), style = MaterialTheme.typography.labelSmall,
                                        color = if (e.state == cz.natsu.accountant.data.DebtDue.State.OVERDUE) cs.error else cs.onSurfaceVariant,
                                        maxLines = 1)
                                }
                                // Zbývá doplatit = červeně (jako v seznamu dluhů)
                                MoneyText(e.remaining, e.item.currency, dc, style = MaterialTheme.typography.bodySmall, color = cs.error)
                            }
                        }
                        if (due.size > limit) Text("+ ${due.size - limit} další", style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant)
                    }
                }
                WidgetType.NOTE -> NoteValues(w.noteId, fin, content, nav)
                WidgetType.DEBTS -> {
                    val (a, _) = debtSum(fin.debtItems.filter { it.direction == DebtDirection.OWED_TO_ME }, cur, rates)
                    val (b, _) = debtSum(fin.debtItems.filter { it.direction == DebtDirection.I_OWE }, cur, rates)
                    Column(content.clickable { nav.navigate(Routes.PEOPLE) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Dluží mi", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        MoneyText(a, cur, dc, color = IncomeColor, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text("Dlužím", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        MoneyText(b, cur, dc, color = cs.error, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
                WidgetType.MONTHLY -> {
                    val first = YearMonth.from(today).minusMonths((w.months - 1).toLong())
                    val ms = (0 until w.months).map { first.plusMonths(it.toLong()) }
                    val inc = HashMap<YearMonth, Double>()
                    val exp = HashMap<YearMonth, Double>()
                    fin.transactions.filter { inScope(it) }.forEach { t ->
                        val ym = YearMonth.from(t.timestamp.toLocalDate())
                        if (ym < first) return@forEach
                        val v = toCurrency(t.amount, fin.currencyOf(t), cur, rates)?.toDouble() ?: return@forEach
                        when (t.kind) {
                            TxKind.INCOME -> inc[ym] = (inc[ym] ?: 0.0) + v
                            TxKind.EXPENSE -> exp[ym] = (exp[ym] ?: 0.0) + v
                            else -> {}
                        }
                    }
                    val k = w.config["kind"] ?: "BOTH"
                    val series = buildList {
                        if (k != "EXPENSE") add(BarSeries("Příjmy", 0xFF43A047.toInt()))
                        if (k != "INCOME") add(BarSeries("Výdaje", 0xFFE53935.toInt()))
                    }
                    val groups = ms.map { ym ->
                        BarGroup("${ym.monthValue}/${ym.year % 100}", buildList {
                            if (k != "EXPENSE") add(inc[ym] ?: 0.0)
                            if (k != "INCOME") add(exp[ym] ?: 0.0)
                        })
                    }
                    ColumnChart(groups, series, fmt, content)
                }
                WidgetType.NOTE_TEXT -> NoteText(w.noteId, content, nav)
                WidgetType.BUDGETS -> BudgetsTile(nav, maxRows = (w.height * 2).coerceAtLeast(1), modifier = content)
                WidgetType.GOALS -> GoalsTile(nav, maxRows = w.height.coerceAtLeast(1) + w.height / 2, modifier = content)
                WidgetType.NOTE_VALUE -> NoteSingleValue(w, nav)
                WidgetType.RECENT -> Column(content) {
                    fin.transactions.filter { it.accountId in scopedIds || it.toAccountId in scopedIds }.take(12).forEach { t -> TxRow(t, fin, dc) { nav.navigate(Routes.txEdit(t.id)) } }
                }
            }
        }
    }
}

/** Hodnota z poznámky k výběru: [key] = jméno proměnné, u nepojmenovaného výsledku „#číslo řádku“. */
internal data class NoteValueOption(val key: String, val label: String, val value: cz.natsu.accountant.calc.Value)

internal fun noteValueOptions(content: String, ctx: cz.natsu.accountant.calc.CalcContext): List<NoteValueOption> {
    val lines = content.split('\n')
    return Calc.evaluateDocument(content, ctx).flatMapIndexed { i, r ->
        r.statements.filter { it.value != null }.map { st ->
            NoteValueOption(st.name ?: "#$i", st.name ?: lines[i].trim().take(40), st.value!!)
        }
    }.reversed().distinctBy { it.key }.reversed() // pro stejné jméno platí poslední výskyt
}

/** Jedna vybraná hodnota z poznámky velkým písmem. */
@Composable
private fun NoteSingleValue(w: DashboardWidget, nav: NavController) {
    val dao = LocalContainer.current.db.notes()
    val ctx = rememberCalcContext()
    val cs = MaterialTheme.colorScheme
    var note by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(w.noteId) { note = w.noteId?.let { dao.get(it) } }
    val n = note
    val key = w.config["value"]
    val opt = remember(n?.content, ctx, key) { n?.let { noteValueOptions(it.content, ctx).firstOrNull { o -> o.key == key } } }
    Column(Modifier.fillMaxSize().then(if (n != null) Modifier.clickable { nav.navigate(Routes.note(n.id)) } else Modifier),
        verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Calculate, null, Modifier.size(16.dp), tint = cs.primary)
            Spacer(Modifier.width(8.dp))
            Text(w.title ?: opt?.label ?: n?.title ?: "Hodnota z poznámky", style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            n == null || key == null -> Text("Vyber poznámku a hodnotu v nastavení dlaždice", style = MaterialTheme.typography.bodySmall)
            opt == null -> Text("Hodnota „${key.removePrefix("#")}“ už v poznámce není", style = MaterialTheme.typography.bodySmall,
                color = cs.error, maxLines = 2)
            else -> {
                Text(Money.formatAmount(opt.value.amount, opt.value.currency, ctx.decimalComma),
                    style = (if (w.width < 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                        .copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (w.height > 1) Text(n.title, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** Celá poznámka s dosazenými čísly místo proměnných. */
@Composable
private fun NoteText(noteId: Long?, modifier: Modifier, nav: NavController) {
    val dao = LocalContainer.current.db.notes()
    val ctx = rememberCalcContext()
    val colors = rememberNoteColors()
    var note by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(noteId) { note = noteId?.let { dao.get(it) } }
    val n = note
    if (n == null) {
        Text("Vyber poznámku v nastavení dlaždice", style = MaterialTheme.typography.bodySmall)
        return
    }
    val text = remember(n.content, ctx, colors) {
        NoteRender.render(n.content, Calc.evaluateDocument(n.content, ctx), ctx, colors)
    }
    Column(modifier.clickable { nav.navigate(Routes.note(n.id)) }) {
        Text(n.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}

/**
 * Hodnoty z poznámky: jen pojmenované výsledky. Tečka má barvu účtu/osoby, na kterou řádek odkazuje (@id);
 * text zůstává v barvě textu.
 */
@Composable
private fun NoteValues(noteId: Long?, fin: FinanceState, modifier: Modifier, nav: NavController) {
    val dao = LocalContainer.current.db.notes()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    var note by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(noteId) { note = noteId?.let { dao.get(it) } }
    val n = note
    if (n == null) {
        Text("Vyber poznámku v nastavení dlaždice", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lines = n.content.split('\n')
    val results = remember(n.content, ctx) { Calc.evaluateDocument(n.content, ctx) }
    Column(modifier.clickable { nav.navigate(Routes.note(n.id)) }) {
        Text(n.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        results.forEachIndexed { i, r ->
            r.statements.filter { it.name != null && it.value != null }.forEach { st ->
                val alias = Regex("@([\\p{L}\\p{N}_]+)").find(lines.getOrElse(i) { "" })?.groupValues?.get(1)
                val color = alias?.let { a ->
                    fin.accounts.firstOrNull { it.alias == a }?.color
                        ?: fin.persons.firstOrNull { it.alias == a }?.color
                        ?: fin.planned.firstOrNull { it.alias == a }?.categoryId?.let { fin.categoryById[it]?.color }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (color != null) ColorDot(color, 8.dp) else Spacer(Modifier.size(8.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(st.name!!, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(Money.formatAmount(st.value!!.amount, st.value!!.currency, s.decimalComma),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
