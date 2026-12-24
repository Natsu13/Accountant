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
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Groups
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
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Luggage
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
/** Přehled k otevření při příchodu na domovskou obrazovku. */
internal val requestedBoard = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

@Composable
fun HomeScreen(nav: NavController) {
    val container = LocalContainer.current
    val dao = container.db.dashboard()
    val scope = rememberCoroutineScope()
    val stored by remember { dao.observeAll() }.collectAsStateWithLifecycle(emptyList())
    // Více přehledů (záložek): dlaždice nesou název přehledu v config["board"]. Nový prázdný přehled
    // existuje jen v [pendingBoard], dokud do něj nepřibude dlaždice.
    var selectedBoard by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var pendingBoard by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val boards = remember(stored, pendingBoard) {
        DashboardWidget.boards(stored).let { b -> if (pendingBoard != null && pendingBoard !in b) b + pendingBoard!! else b }
    }
    val board = selectedBoard?.takeIf { it in boards } ?: boards.first()
    // Přehled, který chce ukázat jiná obrazovka (výlet)
    val requested by requestedBoard.collectAsStateWithLifecycle()
    LaunchedEffect(requested) { requested?.let { selectedBoard = it; requestedBoard.value = null } }
    var list by remember { mutableStateOf<List<DashboardWidget>>(emptyList()) }
    LaunchedEffect(stored, board) { list = stored.filter { it.board == board } }
    // Termíny pro podání daní: jen když je vyplněný dodavatel, na přehledu s dlaždicemi faktur
    val invoiceDao = container.db.invoices()
    val supplier = remember { invoiceDao.observeSuppliers() }.collectAsStateWithLifecycle(emptyList()).value.firstOrNull()
    val taxYears = rememberTaxYears()
    val today = LocalDate.now().toEpochDay()
    val deadlines = remember(supplier?.taxData, taxYears, today, stored, board) {
        supplier?.takeIf { stored.isNotEmpty() && cz.natsu.accountant.data.TaxDeadlines.onBoard(stored, board) }?.let { cz.natsu.accountant.data.TaxDeadlines.current(it.taxData, taxYears, today) }
    }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var configuring by remember { mutableStateOf<DashboardWidget?>(null) }
    var boardDialog by remember { mutableStateOf<String?>(null) } // null = zavřený, "" = nový, jinak přejmenování
    var deletingBoard by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(gridState) { from, to ->
        list = list.toMutableList().apply {
            val f = indexOfFirst { it.id == from.key }
            val t = indexOfFirst { it.id == to.key }
            if (f >= 0 && t >= 0) add(t, removeAt(f))
        }
    }
    // Pořadí v přehledu: dlaždice si mezi sebou vymění svoje sortOrder (pořadí přehledů se tím nezmění)
    fun persistOrder() = scope.launch {
        val orders = list.map { it.sortOrder }.sorted().let { o -> if (o.toSet().size == o.size) o else o.indices.map { o.first() + it } }
        dao.updateAll(list.mapIndexed { i, w -> w.copy(sortOrder = orders[i]) })
    }
    fun withBoard(c: Map<String, String>, name: String) =
        if (name == DashboardWidget.DEFAULT_BOARD) c - "board" else c + ("board" to name)
    // Zpět při úpravách jen ukončí úpravy (nezavře aplikaci)
    androidx.activity.compose.BackHandler(enabled = editing) { editing = false }

    AppScaffold(
        title = if (boards.size > 1) board else "Přehled",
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
        val hasNotices = LocalContainer.current.bankNotices.pending.collectAsStateWithLifecycle().value.isNotEmpty()
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = gridState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            if (boards.size > 1 || editing) item(key = "boards", span = { GridItemSpan(4) }) {
                BoardTabs(boards, board, editing, onSelect = { selectedBoard = it },
                    onAdd = { boardDialog = "" }, onRename = { boardDialog = board },
                    onDelete = if (boards.size > 1) ({ deletingBoard = true }) else null)
            }
            if (!editing) item(key = "rates", span = { GridItemSpan(4) }) { StaleRatesBar() }
            if (!editing && hasNotices) item(key = "bank_notices", span = { GridItemSpan(4) }) { BankNoticesCard(nav) }
            if (!editing && deadlines != null) item(key = "tax_deadlines", span = { GridItemSpan(4) }) {
                TaxDeadlinesCard(deadlines, onOpen = { nav.navigate(Routes.TAX_RETURN) }) { key, value ->
                    scope.launch { invoiceDao.setTaxData(supplier!!.id, cz.natsu.accountant.data.TaxReturn.set(supplier.taxData, deadlines.year, key, value)) }
                }
            }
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
            if (list.isEmpty()) item(key = "empty", span = { GridItemSpan(4) }) {
                Text(if (editing) "Přehled je prázdný. Přidej dlaždice tlačítkem dole." else "Přehled je prázdný. Klepni na ✎ nahoře a přidej dlaždice.",
                    Modifier.padding(16.dp))
            }
        }
      }
    }

    if (adding) AddWidgetDialog(onDismiss = { adding = false }) { type ->
        adding = false
        scope.launch {
            val fin = container.finance.state.value
            val config = withBoard(buildMap {
                if (type == WidgetType.ACCOUNT) fin.accounts.firstOrNull()?.let { put("accountId", it.id.toString()) }
            }, board)
            // Za poslední dlaždici přehledu; když za ním jsou další přehledy, posunou se o jedno dál
            val after = (list.maxOfOrNull { it.sortOrder } ?: (stored.maxOfOrNull { it.sortOrder } ?: -1))
            val later = stored.filter { it.board != board && it.sortOrder > after }
            if (later.isNotEmpty()) dao.updateAll(later.map { it.copy(sortOrder = it.sortOrder + 1) })
            val w = DashboardWidget(type = type, width = type.defaultWidth, height = type.defaultHeight,
                sortOrder = after + 1, config = config)
            val id = dao.insert(w)
            if (type == WidgetType.NOTE || type == WidgetType.NOTE_TEXT || type == WidgetType.NOTE_VALUE || type == WidgetType.ACCOUNT) configuring = w.copy(id = id)
        }
    }
    configuring?.let { w ->
        ConfigDialog(w, boards, onDismiss = { configuring = null }) { updated ->
            configuring = null
            val current = list.firstOrNull { it.id == w.id } ?: w
            scope.launch {
                // Přesun do jiného přehledu: na jeho konec
                val moved = updated.board != current.board
                val order = if (moved) (stored.filter { it.board == updated.board }.maxOfOrNull { it.sortOrder } ?: stored.maxOf { it.sortOrder }) + 1
                    else current.sortOrder
                if (moved) dao.updateAll(stored.filter { it.id != current.id && it.board != updated.board && it.sortOrder >= order }
                    .map { it.copy(sortOrder = it.sortOrder + 1) })
                dao.update(current.copy(config = updated.config, sortOrder = order))
            }
        }
    }
    boardDialog?.let { old ->
        BoardDialog(old, boards, onDismiss = { boardDialog = null }) { name, preset ->
            boardDialog = null
            scope.launch {
                if (old.isNotEmpty()) {
                    dao.updateAll(stored.filter { it.board == old }.map { it.copy(config = withBoard(it.config, name)) })
                    if (pendingBoard == old) pendingBoard = name
                } else {
                    val start = (stored.maxOfOrNull { it.sortOrder } ?: -1) + 1
                    if (preset.isEmpty()) pendingBoard = name
                    else dao.insertAll(preset.mapIndexed { i, t ->
                        DashboardWidget(type = t, width = t.defaultWidth, height = t.defaultHeight, sortOrder = start + i, config = withBoard(emptyMap(), name))
                    })
                    editing = true
                }
                selectedBoard = name
            }
        }
    }
    if (deletingBoard) AlertDialog(
        onDismissRequest = { deletingBoard = false },
        title = { Text("Smazat přehled „$board“?") },
        text = { Text("Smažou se i jeho dlaždice (${list.size}). Data v aplikaci zůstanou.") },
        confirmButton = {
            TextButton(onClick = {
                deletingBoard = false
                val gone = list
                if (pendingBoard == board) pendingBoard = null
                selectedBoard = boards.firstOrNull { it != board }
                scope.launch { gone.forEach { dao.delete(it) } }
            }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { deletingBoard = false }) { Text("Zrušit") } },
    )
}

/** Záložky přehledů; v režimu úprav i přidání, přejmenování a smazání přehledu. */
@Composable
private fun BoardTabs(boards: List<String>, current: String, editing: Boolean, onSelect: (String) -> Unit,
                      onAdd: () -> Unit, onRename: () -> Unit, onDelete: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        boards.forEach { b ->
            FilterChip(selected = b == current, onClick = { onSelect(b) }, label = { Text(b) },
                leadingIcon = if (b == current) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null)
        }
        if (editing) {
            AssistChip(onClick = onAdd, label = { Text("Nový přehled") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) })
            IconButton(onClick = onRename) { Icon(Icons.Default.Edit, "Přejmenovat přehled") }
            if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Smazat přehled", tint = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Nový přehled (název + výchozí dlaždice) nebo přejmenování ([old] neprázdný). */
@Composable
private fun BoardDialog(old: String, boards: List<String>, onDismiss: () -> Unit, onSave: (String, List<WidgetType>) -> Unit) {
    var name by remember { mutableStateOf(old.ifEmpty { "Fakturace" }) }
    val presets = listOf(
        "Fakturace" to WidgetType.INVOICE_PRESET,
        "Výdaje a účty" to listOf(WidgetType.TOTAL, WidgetType.PIE_CATEGORIES, WidgetType.MONTHLY, WidgetType.BUDGETS, WidgetType.RECENT),
        "Prázdný" to emptyList(),
    )
    var preset by remember { mutableStateOf(presets.first()) }
    val clean = name.trim()
    val taken = clean != old && boards.any { it.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (old.isEmpty()) "Nový přehled" else "Přejmenovat přehled") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Název") }, singleLine = true, isError = taken,
                    supportingText = if (taken) ({ Text("Přehled s tímto názvem už je") }) else null, modifier = Modifier.fillMaxWidth())
                if (old.isEmpty()) Dropdown("Začít s dlaždicemi", presets, preset, { it.first }, { preset = it;
                    if (name.isBlank() || presets.any { p -> p.first == name }) name = if (it.second.isEmpty()) "" else it.first }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = clean.isNotEmpty() && !taken, onClick = { onSave(clean, preset.second) }) { Text("Uložit") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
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
/** Dlaždice, které si nadpis kreslí samy (vejdou se do jednoho řádku). */
private val NO_HEADER = setOf(WidgetType.TOTAL, WidgetType.ACCOUNT, WidgetType.NOTE_VALUE, WidgetType.INV_BILLED, WidgetType.INV_TURNOVER, WidgetType.DAILY)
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
    WidgetType.DAILY -> Icons.Default.Today
    WidgetType.VOUCHERS -> Icons.Default.CardGiftcard
    WidgetType.NOTE, WidgetType.NOTE_TEXT, WidgetType.NOTE_VALUE -> Icons.Default.Calculate
    WidgetType.DEBTS -> Icons.Default.People
    WidgetType.RECENT -> Icons.AutoMirrored.Filled.ReceiptLong
    WidgetType.MONTHLY, WidgetType.INV_MONTHLY -> Icons.Default.BarChart
    WidgetType.INV_OPEN, WidgetType.INV_BILLED -> Icons.Default.RequestQuote
    WidgetType.INV_DUE -> Icons.Default.Alarm
    WidgetType.INV_CLIENTS -> Icons.Default.Groups
    WidgetType.INV_TURNOVER -> Icons.Default.Speed
    WidgetType.INV_RECENT -> Icons.Default.Description
    WidgetType.TRIP_LEFT -> Icons.Default.Luggage
    WidgetType.TRIP_TODAY -> Icons.Default.Today
    WidgetType.TRIP_COUNTDOWN -> Icons.Default.Event
    WidgetType.TRIP_CONVERT -> Icons.Default.CurrencyExchange
    WidgetType.TRIP_RATE -> Icons.AutoMirrored.Filled.ShowChart
    WidgetType.TRIP_SPENDING -> Icons.AutoMirrored.Filled.ReceiptLong
    WidgetType.TRIP_CATEGORIES -> Icons.Default.PieChart
    WidgetType.TRIP_DAYS -> Icons.Default.BarChart
    WidgetType.TRIP_DEBTS -> Icons.Default.Group
}

@Composable
private fun AddWidgetDialog(onDismiss: () -> Unit, onPick: (WidgetType) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Přidat dlaždici") },
        text = {
            LazyColumn {
                listOf("Peníze" to WidgetType.entries.filter { !it.invoice && !it.trip }, "Výlety" to WidgetType.entries.filter { it.trip }, "Fakturace" to WidgetType.entries.filter { it.invoice })
                    .forEach { (section, types) ->
                        item { Text(section, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) }
                        lazyItems(types) { t ->
                            ListItem(
                                modifier = Modifier.clickable { onPick(t) },
                                leadingContent = { Icon(t.icon(), null) },
                                headlineContent = { Text(t.label) },
                                supportingContent = { Text(t.description) },
                            )
                        }
                    }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
private fun ConfigDialog(w: DashboardWidget, boards: List<String>, onDismiss: () -> Unit, onSave: (DashboardWidget) -> Unit) {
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
    var board by remember { mutableStateOf(w.board) }
    var limit by remember { mutableStateOf(w.config["limit"]?.toLongOrNull() ?: cz.natsu.accountant.data.InvoiceStats.DEFAULT_LIMIT) }
    var tripId by remember { mutableStateOf(w.tripId) }
    val trips = rememberTrips()
    var currency by remember { mutableStateOf(w.config["currency"]) }
    val rateCodes = (rememberRates()?.rates?.keys?.sorted() ?: cz.natsu.accountant.calc.Currencies.common.filter { it != "CZK" })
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
                if (boards.size > 1) Dropdown("Přehled", boards, board, { it }, { board = it }, Modifier.fillMaxWidth())
                if (w.type in BALANCE_TILES || w.type in TX_TILES) AccountScopePicker(scope, { scope = it }, Modifier.fillMaxWidth())
                if (w.type.trip && w.type != WidgetType.TRIP_RATE) Dropdown("Výlet", listOf(-1L) + trips.map { it.id }, tripId ?: -1L,
                    { id -> trips.firstOrNull { it.id == id }?.name ?: "Právě probíhající nebo nejbližší" }, { id -> tripId = id.takeIf { it > 0 } }, Modifier.fillMaxWidth())
                when (w.type) {
                    WidgetType.TRIP_RATE -> Dropdown("Měna", listOf("") + rateCodes, currency ?: "", { it.ifEmpty { "Podle výletu" } }, { c -> currency = c.ifEmpty { null } }, Modifier.fillMaxWidth())
                    WidgetType.TRIP_CATEGORIES -> Dropdown("Zobrazení", listOf(false, true), bars, { if (it) "Sloupce" else "Koláč" }, { bars = it }, Modifier.fillMaxWidth())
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
                    WidgetType.INV_BILLED -> Dropdown("Období", Period.entries, period, { it.label }, { period = it }, Modifier.fillMaxWidth())
                    WidgetType.INV_CLIENTS -> {
                        Dropdown("Období", Period.entries, period, { it.label }, { period = it }, Modifier.fillMaxWidth())
                        Dropdown("Zobrazení", listOf(false, true), bars, { if (it) "Sloupce" else "Koláč" }, { bars = it }, Modifier.fillMaxWidth())
                    }
                    WidgetType.INV_MONTHLY -> Dropdown("Měsíců zpět", listOf(3, 6, 12, 24), months, { "$it měsíců" }, { months = it }, Modifier.fillMaxWidth())
                    WidgetType.INV_DUE -> Dropdown("Splatné do", listOf(0, 7, 14, 30, 60), days,
                        { if (it == 0) "Jen po splatnosti a dnes" else "$it dní" }, { days = it }, Modifier.fillMaxWidth())
                    WidgetType.INV_TURNOVER -> Dropdown("Limit obratu", cz.natsu.accountant.data.InvoiceStats.LIMITS, limit,
                        { "${Money.formatAmount(BigDecimal(it), "CZK", true).substringBefore(",")} Kč" }, { limit = it }, Modifier.fillMaxWidth())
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
                if (w.type.trip) {
                    tripId.let { if (it == null) c.remove("tripId") else c["tripId"] = it.toString() }
                    currency.let { if (it == null) c.remove("currency") else c["currency"] = it }
                }
                c["period"] = period.name
                c["days"] = days.toString()
                if (w.type == WidgetType.NEXT_PAYMENT || w.type == WidgetType.DEBTS_DUE) c["count"] = count.toString()
                if (w.type == WidgetType.DEBTS_DUE) c["personId"] = personId.toString()
                c["kind"] = if (w.type == WidgetType.MONTHLY) kind else if (income) "INCOME" else "EXPENSE"
                c["style"] = if (bars) "bars" else "pie"
                c["months"] = months.toString()
                if (w.type == WidgetType.FORECAST) c["spend"] = spend
                if (w.type in BALANCE_TILES || w.type in TX_TILES) c["accounts"] = scope.encode()
                if (w.type == WidgetType.INV_TURNOVER) c["limit"] = limit.toString()
                if (board == DashboardWidget.DEFAULT_BOARD) c.remove("board") else c["board"] = board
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
        WidgetType.PIE_CATEGORIES, WidgetType.PIE_INCOME_EXPENSE, WidgetType.INV_CLIENTS -> w.period.label
        WidgetType.FORECAST -> "${w.days} dní" + when (w.config["spend"]) { "AVERAGE" -> " + útrata"; "BUDGET" -> " + rozpočty"; else -> "" }
        else -> null
    }
    val trip = if (w.type.trip) rememberTripTile(w) else null
    val tripTitle = trip?.title(w.type)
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
            if (w.type !in NO_HEADER && !(w.type == WidgetType.VOUCHERS && w.height <= 1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(w.type.icon(), null, Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(w.title ?: tripTitle ?: w.type.label, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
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
                            // Účet v cizí měně i ve výchozí: v nízké dlaždici vedle zůstatku, ve vyšší pod ním
                            val other = if (a.currency == cur) null else toCurrency(fin.balance(a.id), a.currency, cur, rates)?.let { "≈ " + fmt(it.toDouble()) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MoneyText(fin.balance(a.id), a.currency, dc,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                                if (other != null && w.height == 1 && w.width >= 3) Text(other, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (other != null && w.height > 1) Text(other, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1)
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
                WidgetType.DAILY -> DailyTile(nav, w.config["title"], compact = w.height <= 1, modifier = content)
                WidgetType.VOUCHERS -> VouchersTile(nav, maxRows = w.height.let { if (it <= 1) 1 else it * 2 - 2 }, modifier = content)
                WidgetType.NOTE_VALUE -> NoteSingleValue(w, nav)
                WidgetType.RECENT -> Column(content) {
                    fin.transactions.filter { it.accountId in scopedIds || it.toAccountId in scopedIds }.take(12).forEach { t -> TxRow(t, fin, dc) { nav.navigate(Routes.txEdit(t.id)) } }
                }
                WidgetType.TRIP_LEFT, WidgetType.TRIP_TODAY, WidgetType.TRIP_COUNTDOWN, WidgetType.TRIP_CONVERT, WidgetType.TRIP_RATE,
                WidgetType.TRIP_SPENDING, WidgetType.TRIP_CATEGORIES, WidgetType.TRIP_DAYS, WidgetType.TRIP_DEBTS -> TripTile(w, trip!!, nav, content)
                WidgetType.INV_OPEN, WidgetType.INV_DUE, WidgetType.INV_BILLED, WidgetType.INV_MONTHLY, WidgetType.INV_CLIENTS,
                WidgetType.INV_TURNOVER, WidgetType.INV_RECENT -> InvoiceTile(w, nav, cur, dc, rates, content)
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

// ---------------- Fakturace ----------------

@Composable
private fun InvoiceTile(w: DashboardWidget, nav: NavController, cur: String, dc: Boolean, rates: RateProvider, modifier: Modifier) {
    val d = rememberInvoiceData() ?: return
    val today = remember { LocalDate.now().toEpochDay() }
    val st = remember(d, cur, rates) {
        cz.natsu.accountant.data.InvoiceStats(d.invoices.map { cz.natsu.accountant.data.InvoiceStats.Row(it, d.total(it), d.clientName(it)) }, today, cur, rates)
    }
    val cs = MaterialTheme.colorScheme
    fun major(v: Long) = Money.fromMinor(v, cur).toDouble()
    val fmt = { v: Double -> Money.formatAmount(BigDecimal(v), cur, dc) }
    val strong = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val muted = cs.onSurfaceVariant
    when (w.type) {
        WidgetType.INV_OPEN -> {
            val o = st.open()
            Column(modifier.clickable { nav.navigate(Routes.INVOICES) }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Čeká na úhradu · ${o.count}", style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
                MoneyText(o.sum, cur, dc, style = strong)
                Text("Po splatnosti · ${o.overdueCount}", style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (o.overdueCount > 0) cs.error else muted)
                MoneyText(o.overdueSum, cur, dc, style = strong, color = if (o.overdueCount > 0) cs.error else androidx.compose.ui.graphics.Color.Unspecified)
                if (w.height >= 3 && o.avgPayDays != null) Text("Průměrně zaplaceno za ${o.avgPayDays} dní od vystavení",
                    style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        WidgetType.INV_DUE -> {
            val due = st.due(w.days)
            val limit = maxOf(1, (w.height - 1) * 2)
            Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (due.isEmpty()) Text("Nic nečeká na úhradu ✓", style = MaterialTheme.typography.bodyMedium, color = muted)
                due.take(limit).forEach { r ->
                    val over = r.invoice.dueDate < today
                    Row(Modifier.fillMaxWidth().background(if (over) cs.errorContainer else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(6.dp))
                        .clickable { nav.navigate(Routes.invoice(r.id)) }.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.invoice.number} · ${r.client}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(st.dueLabel(r), style = MaterialTheme.typography.labelSmall, color = if (over) cs.error else muted, maxLines = 1)
                        }
                        MoneyText(r.total, r.invoice.currency, dc, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
                    }
                }
                if (due.size > limit) Text("+ ${due.size - limit} další", style = MaterialTheme.typography.labelSmall, color = muted,
                    modifier = Modifier.clickable { nav.navigate(Routes.INVOICES) })
            }
        }
        WidgetType.INV_BILLED -> {
            val b = st.billed(w.period)
            Column(Modifier.fillMaxSize().clickable { nav.navigate(Routes.INVOICES) }, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(w.type.icon(), null, Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(w.title ?: "Vyfakturováno · ${w.period.label.lowercase()}", style = MaterialTheme.typography.labelLarge, color = muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MoneyText(b.sum, cur, dc, style = (if (w.height > 1 && w.width >= 2) MaterialTheme.typography.headlineSmall
                    else MaterialTheme.typography.titleLarge).copy(fontWeight = FontWeight.SemiBold))
                if (w.height > 1) {
                    Text("${b.count} ${if (b.count == 1) "faktura" else if (b.count in 2..4) "faktury" else "faktur"}",
                        style = MaterialTheme.typography.bodySmall, color = muted)
                    if (w.period != Period.ALL) {
                        val diff = b.sum - b.previous
                        val pct = if (b.previous > 0) " (${if (diff >= 0) "+" else ""}${(diff * 100 / b.previous)} %)" else ""
                        Text("Předtím ${Money.format(b.previous, cur, dc)}$pct", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            color = if (diff >= 0) IncomeColor else cs.error)
                    }
                }
            }
        }
        WidgetType.INV_MONTHLY -> {
            val m = st.monthly(w.months)
            ColumnChart(m.map { BarGroup("${it.month}/${it.year % 100}", listOf(major(it.billed), major(it.paid))) },
                listOf(BarSeries("Vyfakturováno", 0xFF1E88E5.toInt()), BarSeries("Uhrazeno", 0xFF43A047.toInt())), fmt, modifier)
        }
        WidgetType.INV_CLIENTS -> {
            val colors = cz.natsu.accountant.data.InvoiceStats.CLIENT_COLORS
            val slices = foldSlices(st.byClient(w.period).mapIndexed { i, (name, v) ->
                Slice(name, major(v), colors[i % colors.size], fmt(major(v)))
            }, 7, fmt)
            if (w.bars) HorizontalBars(slices, modifier)
            else DonutChart(slices, "Celkem", fmt(slices.sumOf { it.value }), wide = w.width >= 3, modifier = modifier)
        }
        WidgetType.INV_TURNOVER -> {
            val t = st.turnover(w.config["limit"]?.toLongOrNull() ?: cz.natsu.accountant.data.InvoiceStats.DEFAULT_LIMIT)
            val color = when { t.ratio >= 1 -> cs.error; t.ratio >= 0.8 -> DueTodayColor; else -> cs.primary }
            Column(Modifier.fillMaxSize().clickable { nav.navigate(Routes.INVOICES) }, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(w.type.icon(), null, Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(w.title ?: "Obrat ${t.year} · ${(t.ratio * 100).roundToInt()} % limitu", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MoneyText(t.sum, cur, dc, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                }
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { t.ratio.toFloat().coerceIn(0f, 1f) }, color = color, trackColor = cs.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), drawStopIndicator = {})
                if (w.height > 1) {
                    Spacer(Modifier.height(4.dp))
                    Text(if (t.sum >= t.limit) "Limit ${Money.format(t.limit, cur, dc)} překročen o ${Money.format(t.sum - t.limit, cur, dc)}"
                        else "Do limitu ${Money.format(t.limit, cur, dc)} zbývá ${Money.format(t.limit - t.sum, cur, dc)}",
                        style = MaterialTheme.typography.bodySmall, color = if (t.sum >= t.limit) cs.error else muted, maxLines = 1)
                }
            }
        }
        WidgetType.INV_RECENT -> Column(modifier) {
            if (st.rows.isEmpty()) Text("Zatím žádné faktury", style = MaterialTheme.typography.bodyMedium, color = muted)
            st.rows.take(maxOf(2, w.height * 2 + w.height / 2)).forEach { r ->
                val state = st.state(r)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { nav.navigate(Routes.invoice(r.id)) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.invoice.title(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.client, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        MoneyText(r.total, r.invoice.currency, dc, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                        Text(state.label, style = MaterialTheme.typography.labelSmall, color = stateColor(state))
                    }
                }
            }
        }
        else -> {}
    }
}
