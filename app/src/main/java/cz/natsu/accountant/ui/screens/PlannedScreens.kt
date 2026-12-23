@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.AliasTakenException
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.EndType
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.OccStatus
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.PlannedException
import cz.natsu.accountant.data.PlannedPayment
import cz.natsu.accountant.data.PlannedPriceChange
import cz.natsu.accountant.ui.StepChart
import cz.natsu.accountant.data.PlannedSubItem
import cz.natsu.accountant.data.Recurrence
import cz.natsu.accountant.data.Schedule
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.data.PlanShare
import cz.natsu.accountant.data.PlanShares
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.SearchFilterBar
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.ChoiceChips
import cz.natsu.accountant.ui.TagFilterChips
import cz.natsu.accountant.ui.TagLine
import cz.natsu.accountant.ui.ResultCount
import cz.natsu.accountant.ui.activeCount
import cz.natsu.accountant.ui.matchesQuery
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.switchTab
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.notify.dueDay
import cz.natsu.accountant.ui.toLocalDate
import kotlinx.coroutines.launch
import cz.natsu.accountant.notify.ReminderWorker
import java.time.LocalDate
import java.time.ZoneId

// ---------------- Výpočet výskytů ----------------

/** Částka výskytu se vzorcem: spočítá se k datu výskytu v měně účtu. */
fun formulaAmount(p: PlannedPayment, date: LocalDate, fin: FinanceState, base: CalcContext): Pair<Long?, String?> =
    cz.natsu.accountant.data.PlanAmount.formula(p, date, fin, base)

/** Výskyty všech plánů v [from, to]. */
@Composable
fun rememberOccurrences(from: LocalDate, to: LocalDate, plans: List<PlannedPayment>? = null): List<Occurrence> {
    val fin = rememberFinance()
    val ctx = rememberCalcContext()
    val list = plans ?: fin.planned
    return remember(fin, ctx, from, to, list) {
        Occurrences.build(list, fin.plannedExceptions, fin.transactions, from, to, fin.priceChanges, fin.planned) { p, d -> formulaAmount(p, d, fin, ctx) }
    }
}

fun today(): LocalDate = LocalDate.now()

private fun czDays(n: Int) = when (n) { 1 -> "1 den"; in 2..4 -> "$n dny"; else -> "$n dní" }

fun shortDate(d: LocalDate) = "${d.dayOfMonth}. ${d.monthValue}."

fun occurrenceWhen(o: Occurrence): String =
    if (o.windowEnd != o.date) "${shortDate(o.date)}–${shortDate(o.windowEnd)} ${o.windowEnd.year}"
    else "${shortDate(o.date)} ${o.date.year}"

// ---------------- Řádek výskytu (přehled, kalendář, detail) ----------------

/** [confirmOnDate] = potvrzení předvyplní den termínu místo dneška (uzávěrka: platba má zůstat ve svém měsíci). */
@Composable
fun OccurrenceRow(
    o: Occurrence, fin: FinanceState, decimalComma: Boolean, onOpen: (() -> Unit)?, showActions: Boolean = true,
    confirmOnDate: Boolean = false,
) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val t = today()
    val status = o.status(t)
    val cur = fin.accountById[o.planned.accountId]?.currency ?: "CZK"
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var changeAmount by remember { mutableStateOf(false) }
    var pair by remember { mutableStateOf(false) }
    var unconfirm by remember { mutableStateOf(false) }

    val supporting: @Composable () -> Unit = {
        Text(
            listOfNotNull(
                occurrenceWhen(o), fin.accountById[o.planned.accountId]?.name?.let { a ->
                    if (o.planned.isTransfer) "$a → ${fin.accountById[o.planned.toAccountId!!]?.name ?: "?"}" else a }, status.label,
                o.amountError?.let { "chyba vzorce: $it" },
            ).joinToString(" · "),
            color = if (status == OccStatus.OVERDUE) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
    }
    val amountBlock: @Composable () -> Unit = {
        val live = o.planned.followsRate && o.confirmedTx == null && o.exception?.amount == null
        o.amount?.let {
            MoneyText(it, cur, decimalComma,
                prefix = (if (live) "≈ " else "") + if (o.planned.isTransfer) "" else if (o.planned.kind == TxKind.INCOME) "+" else "−",
                color = if (o.planned.isTransfer) MaterialTheme.colorScheme.primary
                    else if (o.planned.kind == TxKind.INCOME) IncomeColor else MaterialTheme.colorScheme.error)
        }
        // Původní zadání v cizí měně – částka se mění s kurzem až do potvrzení
        if (live) Text(o.planned.expression + " · podle kurzu", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val canConfirm = showActions && status != OccStatus.CONFIRMED && status != OccStatus.SKIPPED
    val action: @Composable (Boolean) -> Unit = { compact ->
        if (canConfirm) {
            TextButton(onClick = { confirm = true },
                contentPadding = if (compact) androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)
                    else androidx.compose.material3.ButtonDefaults.TextButtonContentPadding) {
                Text(if (o.planned.isTransfer) "Převedeno" else if (o.planned.kind == TxKind.INCOME) "Přišlo" else "Zaplaceno",
                    maxLines = 1, softWrap = false)
            }
        }
    }
    val menuButton: @Composable () -> Unit = {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Možnosti") }
        if (o.confirmedTx != null) DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Zrušit potvrzení – smazat pohyb") }, onClick = { menu = false; unconfirm = true })
            DropdownMenuItem(
                text = { Text("Zrušit potvrzení – pohyb ponechat") },
                onClick = { menu = false; scope.launch { container.finance.unlinkTransaction(o.confirmedTx!!) } },
            )
        } else DropdownMenu(menu, { menu = false }) {
            if (!o.skipped) DropdownMenuItem(text = { Text("Spárovat s pohybem…") }, onClick = { menu = false; pair = true })
            val ex = o.exception ?: PlannedException(plannedId = o.planned.id, occurrenceDate = o.original.toEpochDay())
            DropdownMenuItem(
                text = { Text(if (o.skipped) "Obnovit" else "Zrušit tento termín") },
                onClick = { menu = false; scope.launch { container.finance.setException(ex.copy(skip = !o.skipped)) } },
            )
            DropdownMenuItem(text = { Text("Posunout datum") }, onClick = { menu = false; move = true })
            DropdownMenuItem(text = { Text("Jiná částka pro tento termín") }, onClick = { menu = false; changeAmount = true })
            if (o.exception != null) DropdownMenuItem(
                text = { Text("Vrátit podle pravidla") },
                onClick = {
                    menu = false
                    scope.launch { container.finance.setException(ex.copy(skip = false, movedTo = null, amount = null)) }
                },
            )
        }
    }
    val click = if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier
    androidx.compose.foundation.layout.BoxWithConstraints {
        // Úzká dlaždice (např. 2 sloupce na přehledu): částka a tlačítka vedle názvu by ho stlačily na pár písmen,
        // proto název na celou šířku a částka s tlačítky pod ním.
        if (maxWidth < 300.dp) Row(click.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
            Box(Modifier.padding(top = 6.dp)) { ColorDot(planColor(o.planned, fin)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(o.planned.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                    ProvideTextStyle(MaterialTheme.typography.bodySmall) { supporting() }
                }
                amountBlock()
                if (showActions) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { action(true) }
                    Column { menuButton() }
                }
            }
        } else cz.natsu.accountant.ui.CenteredListItem(
            modifier = click,
            leadingContent = { ColorDot(planColor(o.planned, fin)) },
            headlineContent = { Text(o.planned.title) },
            supportingContent = supporting,
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.End) { amountBlock(); action(false) }
                    if (showActions) Column { menuButton() }
                }
            },
        )
    }

    if (confirm) ConfirmOccurrenceDialog(o, cur, confirmOnDate) { confirm = false }
    if (move) MoveDialog(o) { move = false }
    if (changeAmount) AmountDialog(o, cur) { changeAmount = false }
    if (pair) PairDialog(o, fin, cur, decimalComma) { pair = false }
    if (unconfirm) o.confirmedTx?.let { tx ->
        cz.natsu.accountant.ui.ConfirmDialog(
            "Zrušit potvrzení", "Pohyb „${tx.title}“ (${Money.format(tx.amount, cur, decimalComma)}, ${formatDate(tx.timestamp)}) " +
                "se smaže a termín bude znovu čekat na potvrzení.", "Smazat pohyb",
            onConfirm = { unconfirm = false; scope.launch { container.finance.deleteTransaction(tx); container.finance.deleteShareDebts(o.planned, o.original.toEpochDay()) } },
            onDismiss = { unconfirm = false },
        )
    }
}

/** Výběr už zapsaného pohybu k termínu: nenavázané pohyby stejného typu a účtu ±10 dní, nejdřív se stejnou částkou. */
@Composable
private fun PairDialog(o: Occurrence, fin: FinanceState, currency: String, dc: Boolean, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val list = remember(o, fin.transactions) { cz.natsu.accountant.data.OccurrencePairing.candidates(o, fin.transactions) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spárovat: ${o.planned.title} · ${occurrenceWhen(o)}") },
        text = {
            if (list.isEmpty()) Text("Žádný nenavázaný pohyb na účtu „${fin.accountById[o.planned.accountId]?.name ?: "?"}“ " +
                "±${cz.natsu.accountant.data.OccurrencePairing.DAYS} dní kolem termínu.")
            else androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(list, key = { it.id }) { t ->
                    ListItem(
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            scope.launch { container.finance.linkTransaction(t, o); onDismiss() }
                        },
                        headlineContent = { Text(t.title) },
                        supportingContent = { Text(formatDate(t.timestamp) + if (t.amount == o.amount) " · stejná částka" else "") },
                        trailingContent = { Text(Money.format(t.amount, currency, dc)) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
private fun ConfirmOccurrenceDialog(o: Occurrence, currency: String, onDate: Boolean, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val live = o.planned.followsRate && o.exception?.amount == null
    // Cizí měna: předvyplní se zadání (např. 50 USD) a přepočte dnešním kurzem; jde přepsat skutečnou částkou z banky
    var expr by remember {
        mutableStateOf(if (live) o.planned.expression else o.amount?.let { Money.toInput(it, currency, s.decimalComma) } ?: "")
    }
    var timestamp by remember {
        mutableStateOf(if (onDate && o.date < today()) o.date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            else System.currentTimeMillis())
    }
    val currentRates = rememberRates()
    // Po termínu jde u cizí měny použít kurz ze dne splatnosti
    val due = o.dueDay()
    val late = live && due < today()
    var useDue by remember { mutableStateOf(late && o.planned.dueDateRate) }
    var dueTable by remember { mutableStateOf<cz.natsu.accountant.rates.RateTable?>(null) }
    LaunchedEffect(useDue) { if (useDue && dueTable == null) dueTable = container.rates.ratesOn(due) }
    val rates = if (useDue) dueTable ?: currentRates else currentRates
    val eval = evaluateAmount(expr, currency, if (useDue && dueTable != null) ctx.copy(rates = dueTable!!) else ctx)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (o.planned.isTransfer) "Převedeno: " else if (o.planned.kind == TxKind.INCOME) "Přišlo: " else "Zaplaceno: ") + o.planned.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Zapíše se skutečný pohyb s tímto datem a časem.")
                if (late) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kurz ze dne splatnosti (${due.dayOfMonth}. ${due.monthValue}.)", Modifier.weight(1f))
                    androidx.compose.material3.Switch(useDue, { useDue = it })
                }
                if (live) Text("Částka se přepočítá kurzem ČNB" + (rates?.let { " ze dne ${it.date.dayOfMonth}. ${it.date.monthValue}." } ?: "") +
                    " jako odhad. Pokud už víš, kolik banka strhla, přepiš ji – uvidíš pak skutečný kurz.", style = MaterialTheme.typography.bodySmall)
                AmountField(expr, { expr = it }, currency, "Skutečná částka")
                DateField(timestamp, { timestamp = it }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = (eval.minor ?: 0) > 0, onClick = {
                scope.launch {
                    // Pohyb dostane pevnou částku v měně účtu (aby se později s kurzem neměnil); částka v cizí měně je zatím odhad
                    val foreign = cz.natsu.accountant.data.ForeignPay.ofExpression(expr, currency, ctx)
                    container.finance.confirmOccurrence(
                        o, eval.minor!!, timestamp,
                        if (foreign != null) Money.toInput(eval.minor, currency, s.decimalComma) else expr,
                        foreign = foreign, estimate = foreign != null,
                    )
                    onDismiss()
                }
            }) { Text("Potvrdit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

@Composable
private fun MoveDialog(o: Occurrence, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var millis by remember { mutableStateOf(o.date.atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3600_000) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Posunout termín") },
        text = { DateField(millis, { millis = it }, Modifier.fillMaxWidth(), label = "Nové datum") },
        confirmButton = {
            TextButton(onClick = {
                val d = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
                val ex = o.exception ?: PlannedException(plannedId = o.planned.id, occurrenceDate = o.original.toEpochDay())
                scope.launch {
                    container.finance.setException(ex.copy(movedTo = d.toEpochDay().takeIf { d != o.original }))
                    onDismiss()
                }
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

@Composable
private fun AmountDialog(o: Occurrence, currency: String, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    var expr by remember { mutableStateOf(o.amount?.let { Money.toInput(it, currency, s.decimalComma) } ?: "") }
    val eval = evaluateAmount(expr, currency, ctx)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Částka pro ${occurrenceWhen(o)}") },
        text = { AmountField(expr, { expr = it }, currency, "Částka") },
        confirmButton = {
            TextButton(enabled = (eval.minor ?: 0) > 0, onClick = {
                val ex = o.exception ?: PlannedException(plannedId = o.planned.id, occurrenceDate = o.original.toEpochDay())
                scope.launch { container.finance.setException(ex.copy(amount = eval.minor)); onDismiss() }
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

// ---------------- Seznam plánů ----------------

/** Barva plánu: kategorie, jinak podle typu (převod modrá, příjem zelená, výdaj červená). */
fun planColor(p: PlannedPayment, fin: FinanceState): Int =
    p.categoryId?.let { fin.categoryById[it]?.color }
        ?: if (p.isTransfer) 0xFF1E88E5.toInt() else if (p.kind == TxKind.INCOME) 0xFF43A047.toInt() else 0xFFE53935.toInt()

/**
 * Pole pro výběr plánu, podle jehož termínů se řídit. Otevře okno s hledáním,
 * barvami a částkami – přehledné i při velkém počtu plánů.
 */
@Composable
private fun PlanPickerField(
    label: String, none: PlannedPayment, plans: List<PlannedPayment>, selected: PlannedPayment, fin: FinanceState,
    decimalComma: Boolean, onSelect: (PlannedPayment) -> Unit, modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = if (selected.id < 0) selected.title else "Po: ${selected.title} (${Schedule.describe(selected)})",
            onValueChange = {}, readOnly = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { if (selected.id < 0) cz.natsu.accountant.ui.LeadSlot(icon = Icons.Default.EventRepeat)
                else cz.natsu.accountant.ui.LeadSlot(planColor(selected, fin)) },
            trailingIcon = { Icon(Icons.Default.Search, null) },
        )
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val shown = plans.filter { p ->
        matchesQuery(query, p.title, p.alias, p.note, p.tags, Schedule.describe(p), fin.accountById[p.accountId]?.name,
            p.categoryId?.let { fin.categoryById[it]?.name }, p.expression)
    }.sortedWith(compareBy({ it.kind != TxKind.INCOME }, { it.title.lowercase() }))
    // Hustý seznam: malé okraje, na řádku název + částka, pod tím přes celou šířku opakování a účet
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { open = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large, tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 640.dp),
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Řídit se termíny plánu", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { open = false }) { Icon(Icons.Default.Close, "Zavřít") }
                }
                OutlinedTextField(query, { query = it }, placeholder = { Text("Hledat…", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp))
                LazyColumn(Modifier.padding(top = 4.dp)) {
                    @Composable
                    fun Row2(color: Int?, icon: androidx.compose.ui.graphics.vector.ImageVector?, title: String, bold: Boolean,
                             sub: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
                        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
                            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                cz.natsu.accountant.ui.LeadSlot(color, icon)
                                Text(title, Modifier.weight(1f).padding(start = 10.dp, end = 8.dp), maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    fontWeight = if (bold) FontWeight.Bold else null)
                                trailing()
                            }
                            Text(sub, Modifier.padding(start = 30.dp), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (query.isBlank()) item {
                        Row2(null, Icons.Default.EventRepeat, none.title, selected.id < 0, "Vlastní opakování a datum",
                            { onSelect(none); open = false }) {}
                    }
                    if (shown.isEmpty()) item { Text("Nic nenalezeno.", Modifier.padding(16.dp)) }
                    items(shown, key = { it.id }) { p ->
                        val cur = fin.accountById[p.accountId]?.currency ?: "CZK"
                        Row2(planColor(p, fin), null, p.title, p.id == selected.id,
                            listOfNotNull(Schedule.describe(p), fin.accountById[p.accountId]?.name).joinToString(" · "),
                            { onSelect(p); open = false }) {
                            if (p.useFormula || p.followsRate) Text(if (p.useFormula) "vzorec" else p.expression,
                                style = MaterialTheme.typography.bodySmall)
                            else MoneyText(p.amount, cur, decimalComma, style = MaterialTheme.typography.bodyMedium,
                                color = if (p.isTransfer) MaterialTheme.colorScheme.primary
                                    else if (p.kind == TxKind.INCOME) IncomeColor else MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

/** Plán je vyřízený: už začal a nemá žádný nepotvrzený (nepřeskočený) termín – jednorázová po zaplacení, opakovaná po konci. */
fun isPlanFinished(p: PlannedPayment, occ: List<cz.natsu.accountant.data.Occurrence>, today: LocalDate): Boolean =
    p.startDate <= today.toEpochDay() &&
        (p.recurrence == Recurrence.NONE || p.endType != EndType.NEVER) &&
        occ.none { it.planned.id == p.id && it.confirmedTx == null && !it.skipped }

@Composable
fun PlannedListScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val t = today()
    val next = rememberOccurrences(t.minusDays(60), t.plusYears(2))
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<TxKind?>(null) }
    var state by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) } // 0 vše, 1 běží, 2 pozastavené/vypnuté
    var repeat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) } // 0 vše, 1 jednorázové, 2 opakované
    var accountId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1L) }
    var tag by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var showFinished by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var confirmCleanup by remember { mutableStateOf(false) }
    val allTags = remember(fin.planned) { cz.natsu.accountant.data.Tags.parse(fin.planned.joinToString(",") { it.tags }) }
    val dayNow = t.toEpochDay()

    val filtered = fin.planned.filter { p ->
        (kind == null || p.kind == kind) &&
            when (state) { 1 -> p.active && !p.isPausedOn(dayNow); 2 -> !p.active || p.isPausedOn(dayNow); else -> true } &&
            when (repeat) { 1 -> p.recurrence == Recurrence.NONE; 2 -> p.recurrence != Recurrence.NONE; else -> true } &&
            (accountId < 0 || p.accountId == accountId || (p.isTransfer && p.toAccountId == accountId)) &&
            (tag == null || cz.natsu.accountant.data.Tags.has(p.tags, tag!!)) &&
            matchesQuery(query, p.title, p.note, p.tags, p.alias, p.expression, fin.accountById[p.accountId]?.name,
                p.categoryId?.let { fin.categoryById[it]?.name }, Schedule.describe(p))
    }
    val (finished, current) = filtered.partition { isPlanFinished(it, next, t) }
    val active = activeCount(kind != null, state != 0, repeat != 0, accountId >= 0, tag != null)

    @Composable
    fun PlanRow(p: PlannedPayment, done: Boolean) {
        val cur = fin.accountById[p.accountId]?.currency ?: "CZK"
        val upcoming = next.firstOrNull { it.planned.id == p.id && it.confirmedTx == null && !it.skipped }
        val last = next.lastOrNull { it.planned.id == p.id && it.confirmedTx != null }
        ListItem(
            modifier = Modifier.clickable { nav.navigate(Routes.planned(p.id)) },
            headlineContent = {
                Text(when {
                    !p.active -> "${p.title} (vypnuto)"
                    p.isPausedOn(dayNow) -> "${p.title} (pozastaveno)"
                    else -> p.title
                }, color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified)
            },
            supportingContent = {
                Column {
                    Text(listOfNotNull(
                        p.followsPlanId?.let { fin.plannedById[it] }?.let { "po: ${it.title}" } ?: Schedule.describe(p),
                        fin.accountById[p.accountId]?.name?.let { a -> if (p.isTransfer) "$a → ${fin.accountById[p.toAccountId!!]?.name ?: "?"}" else a },
                        if (done) last?.let { (if (p.isTransfer) "převedeno " else if (p.kind == TxKind.INCOME) "přišlo " else "zaplaceno ") + formatDate(it.confirmedTx!!.timestamp) } ?: "vyřízeno"
                        else upcoming?.let { "další: ${occurrenceWhen(it)}" },
                    ).joinToString(" · "))
                    TagLine(p.tags)
                }
            },
            trailingContent = {
                if (p.useFormula || p.followsRate) Text(upcoming?.amount?.let { "≈ " + Money.format(it, cur, s.decimalComma) }
                    ?: if (p.useFormula) "vzorec" else p.expression)
                else MoneyText(p.amount, cur, s.decimalComma,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified)
            },
        )
    }

    AppScaffold(
        title = "Plánované pohyby",
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { nav.switchTab(Routes.SUBSCRIPTIONS) }) { Icon(Icons.Default.Subscriptions, "Předplatné – přehled") }
        },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.plannedEdit()) }) { Icon(Icons.Default.Add, "Nový plán") } },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            if (fin.loaded && fin.planned.isEmpty()) item {
                Text("Zatím nic. Přidej třeba nájem (výdaj každý měsíc 1.), výplatu (příjem 10.–15.) nebo převod části výplaty na spořicí účet.", Modifier.padding(16.dp))
            }
            item { RecurringBanner(nav, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
            if (fin.planned.isNotEmpty()) item {
                SearchFilterBar(query, { query = it }, "Hledá v názvu, poznámce, štítcích, účtu, kategorii a opakování (např. „měsíc“, „jednorázově“).", active,
                    { kind = null; state = 0; repeat = 0; accountId = -1; tag = null },
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
                    Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoiceChips(listOf(null, TxKind.EXPENSE, TxKind.INCOME, TxKind.TRANSFER), kind,
                            { when (it) { TxKind.EXPENSE -> "Platby"; TxKind.INCOME -> "Příjmy"; TxKind.TRANSFER -> "Převody"; else -> "Vše" } }, { kind = it })
                        ChoiceChips(listOf(0, 1, 2), state, { listOf("Jakýkoli stav", "Běží", "Pozastavené / vypnuté")[it] }, { state = it })
                        ChoiceChips(listOf(0, 1, 2), repeat, { listOf("Jednorázové i opakované", "Jednorázové", "Opakované")[it] }, { repeat = it })
                        val all = remember { cz.natsu.accountant.data.Account(id = -1, alias = "", name = "Všechny účty", typeId = 0, currency = "", color = 0) }
                        AccountDropdown("Účet", listOf(all) + fin.accounts, fin.accountById[accountId] ?: all,
                            { accountId = it.id }, Modifier.fillMaxWidth())
                        TagFilterChips(allTags, tag, { tag = it })
                    }
                }
            }
            if (query.isNotBlank() || active > 0) item { ResultCount(filtered.size, fin.planned.size) }
            for (k in listOf(TxKind.EXPENSE, TxKind.INCOME, TxKind.TRANSFER)) {
                val list = current.filter { it.kind == k }
                if (list.isEmpty()) continue
                item(key = "h$k") { SectionTitle(when (k) { TxKind.INCOME -> "Příjmy"; TxKind.TRANSFER -> "Převody"; else -> "Platby" }) }
                items(list, key = { it.id }) { p -> PlanRow(p, false) }
            }
            if (finished.isNotEmpty()) {
                item(key = "fin") {
                    Row(Modifier.fillMaxWidth().clickable { showFinished = !showFinished }.padding(start = 16.dp, end = 8.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Vyřízené (${finished.size}) – zaplacené jednorázové a ukončené",
                            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Icon(if (showFinished) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                }
                if (showFinished) {
                    items(finished, key = { "f${it.id}" }) { p -> PlanRow(p, true) }
                    item(key = "cleanup") {
                        TextButton(onClick = { confirmCleanup = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Smazat vyřízené plány (${finished.size})")
                        }
                    }
                }
            }
        }
    }
    if (confirmCleanup) ConfirmDialog(
        "Smazat vyřízené plány?",
        "Smaže se ${finished.size} plánů, které už nemají žádný termín k zaplacení. Zaplacené pohyby zůstanou v Pohybech, " +
            "jen už nebudou svázané s plánem.",
        "Smazat",
        { confirmCleanup = false; scope.launch { finished.forEach { repo.deletePlanned(it) } } },
        { confirmCleanup = false },
    )
}

// ---------------- Detail plánu ----------------

@Composable
fun PlannedDetailScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val p = fin.plannedById[id]
    if (p == null) {
        AppScaffold(title = "Plán", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val repo = LocalContainer.current.finance
    val sub by remember(id) { repo.observePlannedSubItems(id) }.collectAsStateWithLifecycle(emptyList())
    val t = today()
    val occ = rememberOccurrences(t.minusYears(1), t.plusYears(1), listOf(p))
    val past = occ.filter { it.windowEnd < t || it.confirmedTx != null }.takeLast(12).reversed()
    val future = occ.filter { it.windowEnd >= t && it.confirmedTx == null }.take(12)
    val cur = fin.accountById[p.accountId]?.currency ?: "CZK"
    val payTotal = rememberPayRateTotal(remember(fin.transactions, id) { fin.transactions.filter { it.plannedId == id } }, fin, cur, s.decimalComma)

    AppScaffold(
        title = p.title,
        onBack = { nav.popBackStack() },
        actions = { IconButton(onClick = { nav.navigate(Routes.plannedEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") } },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${p.kind.label} · ${fin.accountById[p.accountId]?.name ?: "?"}" +
                            (if (p.isTransfer) " → ${fin.accountById[p.toAccountId!!]?.name ?: "?"}" else "") + " · @${p.alias}",
                            style = MaterialTheme.typography.labelLarge)
                        if (p.useFormula) Text("Vzorec: ${p.expression}", style = MaterialTheme.typography.titleMedium)
                        else if (p.followsRate) {
                            Text(p.expression, style = MaterialTheme.typography.headlineSmall)
                            Text("≈ " + Money.format(future.firstOrNull()?.amount ?: p.amount, cur, s.decimalComma) +
                                " podle aktuálního kurzu – napevno se zapíše při potvrzení", style = MaterialTheme.typography.bodySmall)
                        }
                        else MoneyText(p.amount, cur, s.decimalComma, style = MaterialTheme.typography.headlineSmall)
                        val src = p.followsPlanId?.let { fin.plannedById[it] }
                        Text(if (src != null) (if (p.followDays > 0) "${czDays(p.followDays)} po" else "V den") + " „${src.title}“ (${Schedule.describe(src)})" +
                            if (!src.active) " – „${src.title}“ je vypnutý, proto neběží ani tohle" else ""
                            else Schedule.describe(p))
                        Text("Upozornění ${p.reminderDays ?: s.reminderDays} dní předem" +
                            if (p.reminderDays == null) " (výchozí)" else "")
                        if (p.note.isNotBlank()) Text(p.note)
                        sub.forEach { si -> Text("• ${si.name}: ${Money.format(si.amount, cur, s.decimalComma)}") }
                    }
                }
            }
            if (p.recurrence != Recurrence.NONE && p.active) item { PauseCard(p) }
            // rozdělení příjmu: plány, které se řídí jeho termíny
            if (p.followsPlanId == null && p.recurrence != Recurrence.NONE) item {
                val linked = fin.planned.filter { it.followsPlanId == p.id }
                if (linked.isNotEmpty() || p.kind == TxKind.INCOME) {
                    SectionTitle(if (p.kind == TxKind.INCOME) "Rozdělení – co z toho jde dál" else "Navázané plány")
                    linked.forEach { l ->
                        val lcur = fin.accountById[l.accountId]?.currency ?: cur
                        ListItem(
                            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { nav.navigate(Routes.planned(l.id)) },
                            headlineContent = { Text(l.title) },
                            supportingContent = {
                                Text((if (l.isTransfer) "${fin.accountById[l.accountId]?.name ?: "?"} → ${fin.accountById[l.toAccountId!!]?.name ?: "?"}"
                                    else fin.accountById[l.accountId]?.name ?: "?") + if (l.followDays > 0) " · +${czDays(l.followDays)}" else "")
                            },
                            trailingContent = { Text(if (l.useFormula) l.expression else Money.format(l.amount, lcur, s.decimalComma)) },
                        )
                    }
                    if (p.kind == TxKind.INCOME && !p.useFormula && linked.isNotEmpty()) {
                        val sent = linked.filter { it.accountId == p.accountId && !it.useFormula && (it.isTransfer || it.kind == TxKind.EXPENSE) }.sumOf { it.amount }
                        Text("Zůstane na účtu: ${Money.format(p.amount - sent, cur, s.decimalComma)}", Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall, color = if (p.amount - sent < 0) MaterialTheme.colorScheme.error else Color.Unspecified)
                    }
                    if (p.kind == TxKind.INCOME) TextButton(onClick = { nav.navigate(Routes.plannedEdit(0, follow = p.id)) },
                        modifier = Modifier.padding(horizontal = 8.dp)) { Icon(Icons.Default.Add, null); Text(" Přidat převod po výplatě") }
                }
            }
            payTotal?.let { item { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            val changes = fin.priceChanges.filter { it.plannedId == p.id }
            if (changes.isNotEmpty()) {
                item { SectionTitle("Historie ceny") }
                item { PriceHistoryCard(p, changes, cur, s.decimalComma) }
            }
            val shares = PlanShares.parse(p.shares)
            if (shares.isNotEmpty()) {
                item { SectionTitle("Podíly lidí") }
                items(shares, key = { "sh" + it.alias }) { sh ->
                    val person = fin.persons.firstOrNull { it.alias == sh.alias }
                    ListItem(
                        headlineContent = { Text(person?.name ?: "@${sh.alias} (osoba neexistuje)") },
                        supportingContent = { Text("za každý zaplacený termín dluží " +
                            (sh.percent?.let { "${fmtPct(it)} % částky" } ?: Money.format(sh.amount!!, cur, s.decimalComma))) },
                        leadingContent = person?.let { { ColorDot(it.color, 12.dp) } },
                        modifier = Modifier.clickable(enabled = person != null) { person?.let { nav.navigate(Routes.person(it.id)) } },
                    )
                }
            }
            item { SectionTitle("Nadcházející a čekající") }
            if (future.isEmpty()) item { Text("Žádné další termíny.", Modifier.padding(16.dp)) }
            items(future, key = { "f" + it.key }) { o -> OccurrenceRow(o, fin, s.decimalComma, onOpen = null) }
            if (past.isNotEmpty()) {
                item { SectionTitle("Proběhlé") }
                items(past, key = { "p" + it.key }) { o ->
                    OccurrenceRow(o, fin, s.decimalComma, onOpen = o.confirmedTx?.let { tx -> { nav.navigate(Routes.txEdit(tx.id)) } })
                }
            }
        }
    }
}

/** Pozastavení opakované platby: do odvolání nebo do data; termíny v pauze se nepočítají ani nepřipomínají. */
@Composable
private fun PauseCard(p: PlannedPayment) {
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    val paused = p.pausedFrom != null
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (paused) "Pozastaveno" else "Běží", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (!paused) "Platbu můžeš dočasně pozastavit."
                    else "od ${LocalDate.ofEpochDay(p.pausedFrom!!).format(PAUSE_FMT)}" +
                        (p.pausedUntil?.let { " do ${LocalDate.ofEpochDay(it).format(PAUSE_FMT)}" } ?: " do odvolání"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (paused) Button(onClick = { scope.launch { repo.pausePlanned(p, null, null) } }) { Text("Obnovit") }
            else OutlinedButton(onClick = { dialog = true }) { Text("Pozastavit") }
        }
    }
    if (dialog) {
        val t = today()
        var from by remember { mutableStateOf(t.toMillis()) }
        var untilOn by remember { mutableStateOf(false) }
        var until by remember { mutableStateOf(t.plusMonths(1).toMillis()) }
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Pozastavit „${p.title}“") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(from, { from = it }, label = "Od")
                    SwitchRow("Do data (jinak do odvolání)", untilOn) { untilOn = it }
                    if (untilOn) DateField(until, { until = it }, label = "Do (včetně)")
                    Text("Termíny v pauze se nebudou počítat do kalendáře ani připomínat.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = !untilOn || until >= from, onClick = {
                    scope.launch {
                        repo.pausePlanned(p, from.toLocalDate().toEpochDay(), if (untilOn) until.toLocalDate().toEpochDay() else null)
                    }
                    dialog = false
                }) { Text("Pozastavit") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Zrušit") } },
        )
    }
}

/** Vývoj ceny: schodový graf (jen pevné částky) a seznam změn s datem a rozdílem. */
@Composable
private fun PriceHistoryCard(p: PlannedPayment, changes: List<PlannedPriceChange>, cur: String, dc: Boolean) {
    val fixed = changes.filter { it.oldAmount != null && it.newAmount != null }.sortedBy { it.effectiveFrom }
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d. M. yyyy")
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (fixed.isNotEmpty()) {
                val first = maxOf(fixed.first().effectiveFrom - 60, p.startDate).coerceAtMost(fixed.first().effectiveFrom - 1)
                val steps = listOf(LocalDate.ofEpochDay(first) to fixed.first().oldAmount!!) +
                    fixed.map { LocalDate.ofEpochDay(it.effectiveFrom) to it.newAmount!! }
                StepChart(
                    steps, maxOf(today(), steps.last().first.plusDays(30)),
                    { Money.format(it, cur, dc) }, { it.format(fmt) },
                    if (p.kind == TxKind.INCOME) IncomeColor else MaterialTheme.colorScheme.error,
                )
            }
            changes.sortedByDescending { it.effectiveFrom }.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("od " + LocalDate.ofEpochDay(c.effectiveFrom).format(fmt), style = MaterialTheme.typography.labelLarge)
                        val oldT = c.oldAmount?.let { Money.format(it, cur, dc) } ?: "vzorec ${c.oldExpression}"
                        val newT = c.newAmount?.let { Money.format(it, cur, dc) } ?: "vzorec ${c.newExpression}"
                        Text("$oldT → $newT", style = MaterialTheme.typography.bodyMedium)
                        Text("změněno " + java.time.Instant.ofEpochMilli(c.changedAt).atZone(java.time.ZoneId.systemDefault()).format(fmt),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (c.oldAmount != null && c.newAmount != null && c.oldAmount != 0L) {
                        val diff = c.newAmount!! - c.oldAmount!!
                        val pct = Math.round(diff * 1000.0 / c.oldAmount!!) / 10.0
                        Text((if (diff > 0) "+" else "") + Money.format(diff, cur, dc) + "\n" + (if (diff > 0) "+" else "") + "$pct %",
                            style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
    }
}

private val PAUSE_FMT = java.time.format.DateTimeFormatter.ofPattern("d. M. yyyy")
private fun LocalDate.toMillis(): Long = atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

// ---------------- Úprava plánu ----------------

private class ShareRow(alias: String, value: String) {
    var alias by mutableStateOf(alias)
    var value by mutableStateOf(value)
}

private class SubRow(name: String, expr: String) {
    var name by mutableStateOf(name)
    var expr by mutableStateOf(expr)
}

@Composable
fun PlannedEditScreen(nav: NavController, id: Long, follow: Long = 0) {
    val fin = rememberFinance()
    if (!fin.loaded) {
        AppScaffold(title = "Plán", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    PlannedEditor(nav, fin, fin.plannedById[id], fin.plannedById[follow])
}

@Composable
private fun PlannedEditor(nav: NavController, fin: FinanceState, existing: PlannedPayment?, followInit: PlannedPayment? = null) {
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val context = androidx.compose.ui.platform.LocalContext.current
    val zone = ZoneId.systemDefault()
    fun toMillis(epochDay: Long) = LocalDate.ofEpochDay(epochDay).atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3600_000
    fun toEpochDay(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    var kind by remember { mutableStateOf(existing?.kind ?: if (followInit != null) TxKind.TRANSFER else TxKind.EXPENSE) }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var toAccountId by remember { mutableStateOf(existing?.toAccountId ?: -1L) }
    var followsId by remember { mutableStateOf(existing?.followsPlanId ?: followInit?.id ?: -1L) }
    var followDays by remember { mutableStateOf((existing?.followDays ?: 0).let { if (it == 0) "" else it.toString() }) }
    var accountId by remember { mutableStateOf(existing?.accountId ?: followInit?.accountId ?: fin.accounts.firstOrNull { it.inOverview }?.id ?: fin.accounts.firstOrNull()?.id ?: 0L) }
    var categoryId by remember { mutableStateOf(existing?.categoryId ?: -1L) }
    var useFormula by remember { mutableStateOf(existing?.useFormula ?: false) }
    val startCur = fin.accountById[accountId]?.currency ?: "CZK"
    var amount by remember {
        mutableStateOf(existing?.let { if (it.useFormula) "" else it.expression.ifBlank { Money.toInput(it.amount, startCur, s.decimalComma) } } ?: "")
    }
    var formula by remember { mutableStateOf(existing?.takeIf { it.useFormula }?.expression ?: "") }
    var priceFrom by remember { mutableStateOf(toMillis(LocalDate.now().toEpochDay())) }
    var start by remember { mutableStateOf(toMillis(existing?.startDate ?: LocalDate.now().toEpochDay())) }
    var recurrence by remember { mutableStateOf(existing?.recurrence ?: Recurrence.MONTHLY) }
    var interval by remember { mutableStateOf((existing?.interval ?: 1).toString()) }
    var window by remember { mutableStateOf((existing?.windowDays ?: 0).let { if (it == 0) "" else it.toString() }) }
    var endType by remember { mutableStateOf(existing?.endType ?: EndType.NEVER) }
    var endDate by remember { mutableStateOf(toMillis(existing?.endDate ?: LocalDate.now().plusYears(1).toEpochDay())) }
    var endCount by remember { mutableStateOf((existing?.endCount ?: 12).toString()) }
    var reminder by remember { mutableStateOf(existing?.reminderDays?.toString() ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: "") }
    var active by remember { mutableStateOf(existing?.active ?: true) }
    var workdayOnly by remember { mutableStateOf(existing?.workdayOnly ?: false) }
    var autoConfirm by remember { mutableStateOf(existing?.autoConfirmFrom != null) }
    var dueDateRate by remember { mutableStateOf(existing?.dueDateRate ?: true) }
    var alias by remember { mutableStateOf(existing?.alias ?: "") }
    var aliasEdited by remember { mutableStateOf(existing != null) }
    val subs = remember { mutableStateListOf<SubRow>() }
    val shareRows = remember {
        mutableStateListOf<ShareRow>().apply {
            PlanShares.parse(existing?.shares ?: "").forEach { sh ->
                add(ShareRow(sh.alias, sh.percent?.let { fmtPct(it) + " %" } ?: Money.toInput(sh.amount!!, startCur, s.decimalComma)))
            }
        }
    }
    var payerId by remember { mutableStateOf(existing?.payer?.takeIf { it.isNotBlank() }?.let { a -> fin.persons.firstOrNull { it.alias == a }?.id } ?: -1L) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(existing?.id) {
        if (existing != null) {
            subs.clear()
            repo.plannedSubItems(existing.id).forEach {
                subs.add(SubRow(it.name, it.expression.ifBlank { Money.toInput(it.amount, startCur, s.decimalComma) }))
            }
        }
    }
    LaunchedEffect(title) { if (!aliasEdited) alias = if (title.isBlank()) "" else repo.suggestAlias(title) }

    val account = fin.accountById[accountId]
    val currency = account?.currency ?: "CZK"
    val transfer = kind == TxKind.TRANSFER
    val targets = fin.accounts.filter { it.id != accountId && it.currency == currency && !it.archived }
    val toAccount = targets.firstOrNull { it.id == toAccountId }
    // plány, podle kterých se dá řídit (typicky výplata): jen nenavázané, ne tenhle
    val sources = fin.planned.filter { it.active && it.followsPlanId == null && it.id != existing?.id && it.recurrence != Recurrence.NONE }
        .sortedBy { if (it.kind == TxKind.INCOME) 0 else 1 }
    val followSrc = sources.firstOrNull { it.id == followsId }
    val catKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    val noCat = remember { cz.natsu.accountant.data.Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt()) }
    val categories = listOf(noCat) + categoryTree(fin, catKind)
    val category = fin.categoryById[categoryId]?.takeIf { it.kind == catKind } ?: noCat
    val amountEval = evaluateAmount(amount, currency, ctx)
    val subEvals = subs.map { evaluateAmount(it.expr, currency, ctx) }
    val subSum = subEvals.sumOf { it.minor ?: 0L }
    // Náhled vzorce pro první termín
    val previewDate = LocalDate.ofEpochDay(toEpochDay(start))
    val formulaPreview = if (useFormula && formula.isNotBlank()) {
        formulaAmount(
            PlannedPayment(alias = "", title = "", kind = kind, accountId = accountId, expression = formula, startDate = 0),
            previewDate, fin, ctx,
        )
    } else null

    AppScaffold(
        title = if (existing == null) "Nový plán" else "Upravit plán",
        onBack = { nav.popBackStack() },
        actions = {
            cz.natsu.accountant.ui.QrPaymentButton(
                onPayment = { q ->
                    if (existing == null) kind = TxKind.EXPENSE
                    q.amount?.let { a ->
                        useFormula = false
                        amount = if (q.currency == null || q.currency == currency) Money.toInput(Money.toMinor(a, currency), currency, s.decimalComma)
                        else a.toPlainString().let { if (s.decimalComma) it.replace('.', ',') else it } + " " + q.currency
                    }
                    if (title.isBlank()) (q.recipient ?: q.message)?.let { title = it.take(60) }
                    // Nový plán začíná dnem splatnosti z QR
                    if (existing == null) q.dueDate?.let { start = toMillis(it.toEpochDay()) }
                    note = listOf(note.trim(), q.noteText()).filter { it.isNotBlank() }.joinToString("\n")
                },
                onOther = { text -> note = listOf(note.trim(), text).filter { it.isNotBlank() }.joinToString("\n") },
            )
            if (existing != null) DeleteAction { confirmDelete = true }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val kinds = listOf(TxKind.EXPENSE to "Platba", TxKind.INCOME to "Příjem", TxKind.TRANSFER to "Převod")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                kinds.forEachIndexed { i, (k, label) ->
                    SegmentedButton(selected = kind == k, onClick = { kind = k },
                        shape = SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(label) }
                }
            }
            OutlinedTextField(title, { title = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            AccountDropdown(if (transfer) "Z účtu" else "Účet", fin.accounts, account, { accountId = it.id }, Modifier.fillMaxWidth())
            if (transfer) {
                if (targets.isEmpty()) Text("Žádný jiný účet ve stejné měně.", color = MaterialTheme.colorScheme.error)
                else AccountDropdown("Na účet", targets, toAccount, { toAccountId = it.id }, Modifier.fillMaxWidth())
            } else CategoryDropdown("Kategorie", categories, category, fin, { categoryId = it.id }, Modifier.fillMaxWidth())

            val modes = listOf(false to "Pevná částka", true to "Vzorec")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, (f, label) ->
                    SegmentedButton(selected = useFormula == f, onClick = { useFormula = f },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(label) }
                }
            }
            if (useFormula) {
                OutlinedTextField(
                    formula, { formula = it }, label = { Text("Vzorec") }, singleLine = true,
                    isError = formulaPreview?.second != null,
                    supportingText = {
                        Text(
                            formulaPreview?.second
                                ?: formulaPreview?.first?.let { "Pro ${shortDate(previewDate)}: ${Money.format(it, currency, s.decimalComma)}" }
                                ?: "Např. pracovni_dny(1) * 1200 – pracovní dny minulého měsíce (bez víkendů a svátků); pracovni_dny() = měsíc termínu"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                AmountField(amount, { amount = it }, currency, "Částka")
                if (amount.any { it.isLetter() || it in "€$¥£@" }) Text(
                    "Částka v cizí měně nebo s odkazem se přepočítává podle aktuálního kurzu, dokud platbu nepotvrdíš. " +
                        "Při potvrzení se zapíše skutečná částka.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
                // Změna ceny existujícího plánu → od kdy platí (starší termíny zůstanou za starou cenu)
                val newMinor = evaluateAmount(amount, currency, ctx).minor
                if (existing != null && !existing.useFormula && newMinor != null && newMinor != existing.amount &&
                    amount.trim() != existing.expression.trim()) {
                    DateField(priceFrom, { priceFrom = it }, Modifier.fillMaxWidth(), label = "Nová cena platí od")
                    Text("Změna ${Money.format(existing.amount, currency, s.decimalComma)} → ${Money.format(newMinor, currency, s.decimalComma)} " +
                        "se zapíše do historie ceny.", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (kind != TxKind.INCOME && sources.isNotEmpty()) {
                val own = remember { PlannedPayment(id = -1, alias = "", title = "Vlastní termíny", kind = TxKind.EXPENSE, accountId = 0, startDate = 0) }
                PlanPickerField("Termíny", own, sources, followSrc ?: own, fin, s.decimalComma, { followsId = it.id }, Modifier.fillMaxWidth())
            }
            if (followSrc != null) {
                OutlinedTextField(
                    followDays, { followDays = it.filter(Char::isDigit) }, label = { Text("Kolik dní po „${followSrc.title}“") },
                    supportingText = { Text("Prázdné = týž den. Posune se i s ním (pracovní dny, ruční posun, rozmezí).") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                DateField(start, { start = it }, Modifier.fillMaxWidth(), label = "Platí od")
            }
            if (followSrc == null) DateField(start, { start = it }, Modifier.fillMaxWidth(), label = if (recurrence == Recurrence.NONE) "Datum" else "První termín")
            if (followSrc == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Opakování", Recurrence.entries, recurrence, { it.label }, { recurrence = it }, Modifier.weight(1f))
                if (recurrence != Recurrence.NONE) OutlinedTextField(
                    interval, { interval = it.filter(Char::isDigit) }, label = { Text("Každých") },
                    suffix = { Text(recurrence.unit) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
            }
            if (followSrc == null) OutlinedTextField(
                window, { window = it.filter(Char::isDigit) }, label = { Text("Rozmezí – může přijít až o N dní později") },
                supportingText = {
                    val w = window.toIntOrNull() ?: 0
                    Text(if (w > 0) "Čeká se od ${shortDate(previewDate)} do ${shortDate(previewDate.plusDays(w.toLong()))}"
                    else "Prázdné = přesně v den termínu")
                },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            if (followSrc != null || recurrence != Recurrence.NONE) {
                Dropdown("Konec", EndType.entries.filter { followSrc == null || it != EndType.COUNT }, endType, { it.label }, { endType = it }, Modifier.fillMaxWidth())
                when (endType) {
                    EndType.DATE -> DateField(endDate, { endDate = it }, Modifier.fillMaxWidth(), label = "Poslední termín nejpozději")
                    EndType.COUNT -> OutlinedTextField(endCount, { endCount = it.filter(Char::isDigit) },
                        label = { Text("Počet opakování") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    EndType.NEVER -> {}
                }
            }
            if (followSrc == null) SwitchRow("Musí být pracovní den (so → pá, ne → po)", workdayOnly) { workdayOnly = it }
            SwitchRow("Automaticky potvrdit v den splatnosti", autoConfirm) { autoConfirm = it }
            if (autoConfirm) Text(
                "Pohyb se zapíše sám (u rozmezí poslední den). Platí pro termíny od zapnutí, starší zůstanou čekat.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!useFormula && amount.any { it.isLetter() || it in "€$¥£@" }) {
                SwitchRow("Kurz ze dne splatnosti", dueDateRate) { dueDateRate = it }
                Text(
                    if (dueDateRate) "Při potvrzení po termínu (ručním i automatickém) se použije kurz ČNB platný v den splatnosti."
                    else "Při potvrzení se použije aktuální kurz.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                reminder, { reminder = it.filter(Char::isDigit) }, label = { Text("Upozornit dní předem") },
                placeholder = { Text("výchozí ${s.reminderDays}") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            cz.natsu.accountant.ui.TagsField(tags, { tags = it }, remember(fin.transactions, fin.debtItems, fin.planned) {
                cz.natsu.accountant.data.Tags.all(fin) }, Modifier.fillMaxWidth())
            OutlinedTextField(alias, { alias = it.trim(); aliasEdited = true }, label = { Text("ID pro výpočty") },
                prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (existing != null) SwitchRow("Aktivní", active) { active = it }

            Text("Rozpis – z čeho se částka skládá", style = MaterialTheme.typography.titleSmall)
            subs.forEachIndexed { i, f ->
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(f.name, { f.name = it }, label = { Text("Položka") }, singleLine = true, modifier = Modifier.weight(1f))
                    AmountField(f.expr, { f.expr = it }, currency, "Částka", Modifier.weight(1f), hint = "")
                    IconButton(onClick = { subs.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { subs.add(SubRow("", "")) }) { Icon(Icons.Default.Add, null); Text("Přidat do rozpisu") }
                if (subs.isNotEmpty() && !useFormula) TextButton(onClick = { amount = Money.toInput(subSum, currency, s.decimalComma) }) {
                    Text("Částka = součet")
                }
            }

            if (kind == TxKind.INCOME && (fin.persons.any { !it.archived } || payerId > 0)) {
                PayerDropdown(fin, payerId, { payerId = it }, Modifier.fillMaxWidth())
                if (payerId > 0) Text("Potvrzený termín se zapíše jako splátka dluhu – i když přijde dřív, než dluh vznikne.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (kind == TxKind.EXPENSE && (fin.persons.any { !it.archived } || shareRows.isNotEmpty())) {
                Text("Podíly lidí – kolik ti z toho platí ostatní", style = MaterialTheme.typography.titleSmall)
                val persons = fin.persons.filter { !it.archived || shareRows.any { r -> r.alias == it.alias } }
                shareRows.forEachIndexed { i, r ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Dropdown("Osoba", persons, persons.firstOrNull { it.alias == r.alias }, { it.name }, { r.alias = it.alias },
                            Modifier.weight(1f), isError = r.alias.isNotBlank() && persons.none { it.alias == r.alias })
                        OutlinedTextField(r.value, { r.value = it }, label = { Text("Částka nebo %") }, singleLine = true,
                            placeholder = { Text("100 nebo 50 %") }, modifier = Modifier.weight(1f))
                        IconButton(onClick = { shareRows.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat") }
                    }
                }
                if (fin.persons.any { !it.archived }) OutlinedButton(onClick = { shareRows.add(ShareRow("", "")) }) { Icon(Icons.Default.PersonAdd, null); Text("Přidat podíl") }
                if (shareRows.isNotEmpty()) Text("Za každý zaplacený termín se osobě zapíše dluh „dluží mně“.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val shares = if (kind != TxKind.EXPENSE) emptyList() else shareRows.map { r ->
                    val v = r.value.trim()
                    if (r.alias.isBlank()) null
                    else if (v.endsWith("%")) v.dropLast(1).trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= 100 }
                        ?.let { PlanShare(r.alias, percent = it) }
                    else evaluateAmount(v, currency, ctx).minor?.takeIf { it > 0 }?.let { PlanShare(r.alias, amount = it) }
                }
                error = when {
                    title.isBlank() -> "Vyplň název"
                    account == null -> "Vyber účet"
                    transfer && toAccount == null -> "Vyber cílový účet"
                    !useFormula && amountEval.error != null -> "Částka: ${amountEval.error}"
                    !useFormula && (amountEval.minor ?: 0) <= 0 -> "Částka musí být kladná"
                    useFormula && formula.isBlank() -> "Vyplň vzorec"
                    useFormula && formulaPreview?.second != null -> "Vzorec: ${formulaPreview.second}"
                    alias.isBlank() -> "Vyplň ID"
                    subs.any { it.name.isBlank() } || subEvals.any { it.minor == null } -> "Doplň názvy a částky v rozpisu"
                    shares.any { it == null } -> "Podíly: vyber osobu a zadej částku nebo procenta (např. 50 %)"
                    else -> null
                }
                if (error != null) return@Button
                val p = PlannedPayment(
                    id = existing?.id ?: 0, alias = alias, title = title.trim(), kind = kind, accountId = account!!.id,
                    categoryId = if (transfer) null else category.id.takeIf { it >= 0 },
                    toAccountId = if (transfer) toAccount?.id else null,
                    followsPlanId = followSrc?.id, followDays = if (followSrc != null) followDays.toIntOrNull() ?: 0 else 0,
                    amount = if (useFormula) 0 else amountEval.minor!!,
                    expression = if (useFormula) formula else amount, useFormula = useFormula,
                    startDate = toEpochDay(start), recurrence = if (followSrc != null) followSrc.recurrence else recurrence,
                    interval = interval.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    windowDays = window.toIntOrNull() ?: 0,
                    endType = if (followSrc != null) (if (endType == EndType.COUNT) EndType.NEVER else endType)
                        else if (recurrence == Recurrence.NONE) EndType.NEVER else endType,
                    endDate = if (endType == EndType.DATE) toEpochDay(endDate) else null,
                    endCount = if (endType == EndType.COUNT) endCount.toIntOrNull()?.coerceAtLeast(1) ?: 1 else null,
                    reminderDays = reminder.toIntOrNull(), note = note.trim(), active = active, workdayOnly = workdayOnly,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    pausedFrom = existing?.pausedFrom, pausedUntil = existing?.pausedUntil,
                    autoConfirmFrom = if (autoConfirm) existing?.autoConfirmFrom ?: LocalDate.now().toEpochDay() else null,
                    dueDateRate = dueDateRate,
                    tags = cz.natsu.accountant.data.Tags.join(listOf(tags)),
                    shares = PlanShares.format(shares.filterNotNull()),
                    payer = if (kind == TxKind.INCOME) fin.personById[payerId]?.alias ?: "" else "",
                )
                val sub = subs.mapIndexed { i, f -> PlannedSubItem(plannedId = 0, name = f.name.trim(), amount = subEvals[i].minor!!, expression = f.expr) }
                scope.launch {
                    try {
                        repo.savePlanned(p, sub, toEpochDay(priceFrom))
                        ReminderWorker.runNow(context)
                        nav.popBackStack()
                    } catch (e: AliasTakenException) {
                        error = e.message
                    } catch (e: IllegalArgumentException) {
                        error = e.message
                    }
                }
            }) { Text("Uložit") }
        }
    }

    if (confirmDelete && existing != null) {
        val followers = fin.planned.count { it.followsPlanId == existing.id }
        ConfirmDialog("Smazat plán?", "„${existing.title}“ se smaže i s výjimkami. Už potvrzené pohyby zůstanou." +
            (if (followers > 0) " Navázané plány ($followers) poběží dál samy se stejným opakováním." else ""), "Smazat", {
            scope.launch {
                repo.deletePlanned(existing)
                if (!nav.popBackStack(Routes.PLANNED, inclusive = false)) nav.popBackStack()
            }
        }, { confirmDelete = false })
    }
}
