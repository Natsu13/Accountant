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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.DebtHistory
import cz.natsu.accountant.data.DebtItem
import cz.natsu.accountant.data.DebtSubItem
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.HistoryAction
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.formatDay
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.toLocalDate
import kotlinx.coroutines.launch
import cz.natsu.accountant.ui.ReceiptPreview
import cz.natsu.accountant.ui.ReceiptScannerDialog
import cz.natsu.accountant.receipt.Box as ReceiptBox
import androidx.compose.material.icons.filled.ReceiptLong
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// ---------------- Detail položky ----------------

@Composable
fun DebtItemScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val item = fin.debtItemById[id]
    if (item == null) {
        AppScaffold(title = "Položka", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val sub by remember(id) { repo.observeSubItems(id) }.collectAsStateWithLifecycle(emptyList())
    val history by remember(id) { repo.observeHistory(itemId = id) }.collectAsStateWithLifecycle(emptyList())
    val imports by remember { repo.observeDebtImports() }.collectAsStateWithLifecycle(emptyList())
    val person = fin.personById[item.personId]
    val related = item.relatedItemId?.let { fin.debtItemById[it] }
    val repayments = fin.debtItems.filter { it.relatedItemId == id }
    var confirmDelete by remember { mutableStateOf(false) }

    AppScaffold(
        title = item.title,
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { nav.navigate(Routes.debtEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") }
            DeleteAction { confirmDelete = true }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            listOfNotNull(person?.name, item.direction.label, if (item.isRepayment) "splátka" else "dluh")
                                .joinToString(" · "),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        MoneyText(item.amount, item.currency, s.decimalComma, style = MaterialTheme.typography.headlineMedium,
                            color = if (item.isRepayment || item.paid) IncomeColor else MaterialTheme.colorScheme.error)
                        Text(formatDate(item.timestamp))
                        item.dueDate?.let { day ->
                            val e = cz.natsu.accountant.data.DebtDue.entry(item, fin.debtItems)
                            val d = java.time.LocalDate.ofEpochDay(day)
                            Text(
                                "Očekávaná splátka: ${d.dayOfMonth}. ${d.monthValue}. ${d.year}" +
                                    (e?.let { " · " + cz.natsu.accountant.data.DebtDue.label(it) +
                                        " · zbývá " + Money.format(it.remaining, item.currency, s.decimalComma) } ?: ""),
                                color = when (e?.state) {
                                    cz.natsu.accountant.data.DebtDue.State.OVERDUE -> MaterialTheme.colorScheme.error
                                    cz.natsu.accountant.data.DebtDue.State.TODAY -> DueTodayColor
                                    else -> androidx.compose.ui.graphics.Color.Unspecified
                                },
                                fontWeight = if (e != null && e.state != cz.natsu.accountant.data.DebtDue.State.UPCOMING)
                                    androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                            )
                        }
                        if (item.note.isNotBlank()) Text(item.note)
                        imports.firstOrNull { it.id == item.importId }?.let { imp ->
                            TextButton(onClick = { nav.navigate(Routes.personImports(item.personId)) }) {
                                Text("Z importu: ${imp.fileName} (${formatDate(imp.timestamp)})")
                            }
                        }
                        if (related != null) TextButton(onClick = { nav.navigate(Routes.debt(related.id)) }) {
                            Text("Splátka k: ${related.title}")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (item.paid) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                                tint = if (item.paid) IncomeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(if (item.paid) " Zaplaceno" else " Nezaplaceno", Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { repo.setPaid(item, !item.paid) } }) {
                                Text(if (item.paid) "Zrušit značku" else "Označit jako zaplacené")
                            }
                        }
                        Text("Značka je jen informační, zůstatek mění jen splátky.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (sub.isNotEmpty()) {
                item { SectionTitle("Rozpis") }
                items(sub, key = { "s${it.id}" }) { si ->
                    ListItem(
                        headlineContent = { Text(si.name) },
                        trailingContent = { MoneyText(si.amount, item.currency, s.decimalComma) },
                    )
                }
            }
            if (!item.isRepayment) {
                item { SectionTitle("Splátky") }
                items(repayments, key = { "r${it.id}" }) { r ->
                    DebtRow(r, fin, s.decimalComma) { nav.navigate(Routes.debt(r.id)) }
                }
                item {
                    val (left, _) = debtSum(listOf(item) + repayments, item.currency, rates)
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        if (repayments.isNotEmpty()) MoneyText(left, item.currency, s.decimalComma, prefix = "Zbývá: ")
                        OutlinedButton(onClick = {
                            nav.navigate(Routes.debtEdit(personId = item.personId, direction = item.direction,
                                repayment = true, relatedId = item.id))
                        }) { Text("Zapsat splátku k této položce") }
                    }
                }
            }
            item.receiptImage?.let { path ->
                item { SectionTitle("Účtenka – co z ní dluží") }
                item {
                    ReceiptPreview(
                        path, sub.map { Triple(it.name, Money.format(it.amount, item.currency, s.decimalComma), ReceiptBox.decode(it.receiptBox)) },
                        MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
            }
            if (history.isNotEmpty()) {
                item { SectionTitle("Historie položky") }
                items(history, key = { "h${it.id}" }) { h -> HistoryRow(h, fin, showPerson = false) }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            "Smazat položku?",
            "„${item.title}“ se smaže. V historii zůstane záznam o smazání." +
                if (repayments.isNotEmpty()) " Splátky k ní zůstanou, jen se od ní odpojí." else "",
            "Smazat", { scope.launch { repo.deleteDebtItem(item); nav.popBackStack() } }, { confirmDelete = false },
        )
    }
}

// ---------------- Úprava položky ----------------

private class SubForm(name: String, expr: String, val box: String? = null) {
    var name by mutableStateOf(name)
    var expr by mutableStateOf(expr)
}

@Composable
fun DebtItemEditScreen(
    nav: NavController, id: Long, personId: Long, direction: DebtDirection, repayment: Boolean, relatedId: Long, tripId: Long = 0,
) {
    val fin = rememberFinance()
    val trips = loadTrips()
    if (!fin.loaded || trips == null) {
        AppScaffold(title = "Položka", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val existing = fin.debtItemById[id]
    DebtItemEditor(
        nav, fin, existing,
        personId = existing?.personId ?: personId,
        startDirection = existing?.direction ?: direction,
        startRepayment = existing?.isRepayment ?: repayment,
        startRelated = existing?.relatedItemId ?: relatedId.takeIf { it > 0 },
        trips = trips, startTrip = trips.firstOrNull { it.id == tripId },
    )
}

@Composable
private fun DebtItemEditor(
    nav: NavController, fin: FinanceState, existing: DebtItem?, personId: Long,
    startDirection: DebtDirection, startRepayment: Boolean, startRelated: Long?,
    trips: List<cz.natsu.accountant.data.Trip>, startTrip: cz.natsu.accountant.data.Trip?,
) {
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val rates = rememberRates()
    val relatedStart = startRelated?.let { fin.debtItemById[it] }

    var repayment by remember { mutableStateOf(startRepayment) }
    var direction by remember { mutableStateOf(startDirection) }
    var title by remember { mutableStateOf(existing?.title ?: if (startRepayment) "Splátka" else "") }
    var currency by remember { mutableStateOf(existing?.currency ?: relatedStart?.currency ?: s.defaultCurrency) }
    var amount by remember {
        mutableStateOf(existing?.let { it.expression.ifBlank { Money.toInput(kotlin.math.abs(it.amount), it.currency, s.decimalComma) } } ?: "")
    }
    var timestamp by remember { mutableStateOf(existing?.timestamp ?: System.currentTimeMillis()) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: startTrip?.tag ?: "") }
    // Nový dluh během výletu dostane jeho štítek sám (podle data), dokud ho uživatel nezmění
    var tagsTouched by remember { mutableStateOf(existing != null || startTrip != null) }
    LaunchedEffect(timestamp, repayment) {
        if (!tagsTouched) tags = if (repayment) "" else cz.natsu.accountant.data.Trips.autoTags(trips, timestamp)
    }
    var paid by remember { mutableStateOf(existing?.paid ?: false) }
    var dueDate by remember { mutableStateOf(existing?.dueDate) }
    var relatedId by remember { mutableStateOf(startRelated ?: -1L) }
    val subs = remember { mutableStateListOf<SubForm>() }
    var error by remember { mutableStateOf<String?>(null) }
    var receiptImage by remember { mutableStateOf(existing?.receiptImage) }
    var showItems by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var scanning by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(existing?.id) {
        if (existing != null) {
            subs.clear()
            repo.subItems(existing.id).forEach {
                subs.add(SubForm(it.name, it.expression.ifBlank { Money.toInput(it.amount, existing.currency, s.decimalComma) }, it.receiptBox))
            }
        }
    }

    val none = remember { DebtItem(id = -1, personId = 0, direction = direction, title = "—", amount = 0, currency = "", timestamp = 0) }
    val relatedOptions = listOf(none) + fin.debtItems.filter {
        it.personId == personId && it.direction == direction && !it.isRepayment && it.id != existing?.id
    }
    val related = relatedOptions.firstOrNull { it.id == relatedId } ?: none
    val currencies = (listOf(currency) + Currencies.common + (rates?.rates?.keys ?: emptySet())).distinct()
    val amountEval = evaluateAmount(amount, currency, ctx)
    val subEvals = subs.map { evaluateAmount(it.expr, currency, ctx) }
    val subSum = subEvals.sumOf { it.minor ?: 0L }
    val person = fin.personById[personId]

    AppScaffold(
        title = when {
            existing != null -> "Upravit položku"
            repayment -> "Nová splátka"
            else -> "Nový dluh"
        },
        onBack = { nav.popBackStack() },
        actions = {
            cz.natsu.accountant.ui.QrPaymentButton(
                onPayment = { q ->
                    q.currency?.let { currency = it }
                    q.amount?.let { a -> amount = Money.toInput(Money.toMinor(a, currency), currency, s.decimalComma) }
                    if (title.isBlank() || title == "Splátka") (q.message ?: q.recipient)?.let { title = it.take(60) }
                    note = listOf(note.trim(), q.noteText()).filter { it.isNotBlank() }.joinToString("\n")
                },
                onOther = { text -> note = listOf(note.trim(), text).filter { it.isNotBlank() }.joinToString("\n") },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            person?.let { Text(it.name, style = MaterialTheme.typography.titleMedium) }
            DirectionSwitch(direction, { direction = it; relatedId = -1 })
            val kinds = listOf(false to "Dluh", true to "Splátka")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                kinds.forEachIndexed { i, (rep, label) ->
                    SegmentedButton(
                        selected = repayment == rep, onClick = { repayment = rep },
                        shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                    ) { Text(label) }
                }
            }
            OutlinedTextField(title, { title = it }, label = { Text("Za co") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(amount, { amount = it }, currency, if (repayment) "Splaceno" else "Částka", Modifier.weight(2f))
                Dropdown("Měna", currencies, currency, { it }, { currency = it }, Modifier.weight(1f))
            }
            if (repayment) {
                Dropdown(
                    "Splátka k položce (nepovinné)", relatedOptions, related,
                    { if (it.id < 0) "—" else "${it.title} (${Money.format(it.amount, it.currency, s.decimalComma)})" },
                    { relatedId = it.id; if (it.id > 0) currency = it.currency }, Modifier.fillMaxWidth(),
                )
            }
            DateField(timestamp, { timestamp = it }, Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            // Splátka přiřazená k dluhu patří k výletu spolu s ním
            val currentTrip = cz.natsu.accountant.data.TripDebts.tripOf(trips, tags)
            val tripOptions = trips.filter { !it.archived || it.id == currentTrip?.id }
            if (tripOptions.isNotEmpty() && !(repayment && related.id > 0)) Dropdown(
                "Výlet", listOf(0L) + tripOptions.map { it.id }, currentTrip?.id ?: 0L,
                { id -> tripOptions.firstOrNull { it.id == id }?.name ?: "Žádný" },
                { id -> tagsTouched = true; tags = cz.natsu.accountant.data.TripDebts.withTrip(trips, tags, trips.firstOrNull { it.id == id }) },
                Modifier.fillMaxWidth(),
            )
            cz.natsu.accountant.ui.TagsField(tags, { tagsTouched = true; tags = it }, remember(fin.transactions, fin.debtItems, fin.planned) {
                cz.natsu.accountant.data.Tags.all(fin) }, Modifier.fillMaxWidth())
            if (!repayment) {
                DueDateField(dueDate) { dueDate = it }
                SwitchRow("Zaplaceno (jen informační)", paid) { paid = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rozpis – za co to je", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { scanning = true }) {
                        Icon(Icons.Default.ReceiptLong, null)
                        Text(if (receiptImage == null) " Z účtenky" else " Znovu z účtenky")
                    }
                }
                receiptImage?.let { path ->
                    ReceiptPreview(
                        path, subs.mapIndexed { i, f -> Triple(f.name, subEvals.getOrNull(i)?.text ?: f.expr, ReceiptBox.decode(f.box)) },
                        MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth(),
                    )
                }
                // S účtenkou jsou položky vidět na ní – políčka k úpravě jen na požádání
                if (receiptImage != null) TextButton(onClick = { showItems = !showItems }) {
                    Text(if (showItems) "Skrýt položky" else "Zobrazit položky (${subs.size})")
                }
                if (receiptImage == null || showItems) {
                subs.forEachIndexed { i, f ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(f.name, { f.name = it }, label = { Text("Položka") }, singleLine = true,
                            modifier = Modifier.weight(1f))
                        AmountField(f.expr, { f.expr = it }, currency, "Částka", Modifier.weight(1f), hint = "")
                        IconButton(onClick = { subs.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { subs.add(SubForm("", "")) }) {
                        Icon(Icons.Default.Add, null)
                        Text("Přidat do rozpisu")
                    }
                    if (subs.isNotEmpty()) TextButton(onClick = { amount = Money.toInput(subSum, currency, s.decimalComma) }) {
                        Text("Částka = součet (${Money.format(subSum, currency, s.decimalComma)})")
                    }
                }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val minor = amountEval.minor
                error = when {
                    title.isBlank() -> "Vyplň, za co to je"
                    amountEval.error != null -> "Částka: ${amountEval.error}"
                    minor == null || minor <= 0 -> "Částka musí být kladná"
                    !repayment && subs.any { it.name.isBlank() } -> "Každá položka rozpisu musí mít název"
                    !repayment && subEvals.any { it.minor == null } -> "Každá položka rozpisu musí mít platnou částku"
                    else -> null
                }
                if (error?.contains("rozpisu") == true) showItems = true
                if (error != null) return@Button
                val item = DebtItem(
                    id = existing?.id ?: 0, personId = personId, direction = direction, title = title.trim(),
                    amount = if (repayment) -minor!! else minor!!, currency = currency, timestamp = timestamp,
                    note = note.trim(), expression = amount, paid = if (repayment) false else paid,
                    relatedItemId = if (repayment) related.id.takeIf { it > 0 } else null,
                    receiptImage = if (repayment) null else receiptImage,
                    dueDate = if (repayment) null else dueDate,
                    tags = cz.natsu.accountant.data.Tags.join(listOf(tags)),
                    importId = existing?.importId,
                    // bez značky by se dluh z účtenky při další úpravě pohybu založil podruhé
                    source = existing?.source,
                )
                val subItems = if (repayment) emptyList() else subs.mapIndexed { i, f ->
                    DebtSubItem(debtItemId = 0, name = f.name.trim(), amount = subEvals[i].minor!!, expression = f.expr,
                        receiptBox = f.box)
                }
                scope.launch {
                    repo.saveDebtItem(item, subItems)
                    nav.popBackStack()
                }
            }) { Text("Uložit") }
        }
    }

    // Účtenka: vybrané řádky se zapíšou do rozpisu (co z účtenky osoba dluží)
    if (scanning) ReceiptScannerDialog(currency, onDismiss = { scanning = false }, initialPath = receiptImage) { r ->
        scanning = false
        receiptImage = r.imagePath
        subs.clear()
        r.items.forEach { p ->
            subs.add(SubForm(p.name, p.amount?.let { Money.toInput(it, currency, s.decimalComma) } ?: "", p.box?.encode()))
        }
        amount = Money.toInput(r.items.sumOf { it.amount ?: 0L }, currency, s.decimalComma)
        if (title.isBlank()) r.shop?.let { title = it }
    }
}

// ---------------- Historie ----------------

private val TIME = DateTimeFormatter.ofPattern("H:mm")

private fun actionIcon(a: HistoryAction): ImageVector = when (a) {
    HistoryAction.CREATED -> Icons.Default.AddCircle
    HistoryAction.UPDATED -> Icons.Default.Edit
    HistoryAction.DELETED -> Icons.Default.Delete
    HistoryAction.PAID -> Icons.Default.CheckCircle
    HistoryAction.UNPAID -> Icons.Default.RadioButtonUnchecked
}

@Composable
fun HistoryRow(h: DebtHistory, fin: FinanceState, showPerson: Boolean, onClick: (() -> Unit)? = null) {
    val time = Instant.ofEpochMilli(h.timestamp).atZone(ZoneId.systemDefault()).format(TIME)
    val who = if (showPerson) fin.personById[h.personId]?.name else null
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = { Icon(actionIcon(h.action), null) },
        overlineContent = { Text(listOfNotNull(time, who, h.direction.label).joinToString(" · ")) },
        headlineContent = { Text("${h.action.label}: ${h.itemTitle}") },
        supportingContent = { Text(h.details) },
    )
}

/** Historie dluhů: vše, jedné osoby ([personId] > 0), nebo jedné položky ([itemId] > 0). */
@Composable
fun HistoryScreen(nav: NavController, personId: Long, itemId: Long) {
    val fin = rememberFinance()
    val repo = LocalContainer.current.finance
    val pid = personId.takeIf { it > 0 }
    val iid = itemId.takeIf { it > 0 }
    val history by remember(pid, iid) { repo.observeHistory(pid, iid) }.collectAsStateWithLifecycle(emptyList())
    val title = when {
        pid != null -> "Historie: ${fin.personById[pid]?.name ?: ""}"
        else -> "Historie dluhů"
    }
    AppScaffold(title = title, onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            if (history.isEmpty()) item { Text("Zatím žádná historie.", Modifier.padding(16.dp)) }
            history.groupBy { it.timestamp.toLocalDate() }.forEach { (day, list) ->
                item(key = "d$day") { SectionTitle(formatDay(day)) }
                items(list, key = { it.id }) { h ->
                    val exists = h.itemId != null && fin.debtItemById.containsKey(h.itemId)
                    HistoryRow(h, fin, showPerson = pid == null,
                        onClick = if (exists) ({ nav.navigate(Routes.debt(h.itemId!!)) }) else null)
                }
            }
        }
    }
}

/** Očekávaná splátka (splatnost): datum nebo nic, s rychlou volbou za týden / 14 dní / měsíc. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DueDateField(epochDay: Long?, onChange: (Long?) -> Unit) {
    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (epochDay != null) Row(verticalAlignment = Alignment.CenterVertically) {
            DateField(
                java.time.LocalDate.ofEpochDay(epochDay).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                { ms -> onChange(java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()) },
                Modifier.weight(1f), label = "Očekávaná splátka",
            )
            IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, "Bez očekávané splátky") }
        } else Text("Očekávaná splátka", style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Dnes" to today, "Za týden" to today.plusWeeks(1), "Za 14 dní" to today.plusDays(14),
                "Za měsíc" to today.plusMonths(1)).forEach { (label, d) ->
                androidx.compose.material3.FilterChip(epochDay == d.toEpochDay(), { onChange(d.toEpochDay()) }, label = { Text(label) })
            }
        }
    }
}
