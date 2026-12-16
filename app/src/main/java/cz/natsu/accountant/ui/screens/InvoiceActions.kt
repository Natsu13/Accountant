package cz.natsu.accountant.ui.screens

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.foundation.clickable
import cz.natsu.accountant.data.InvoiceClient
import androidx.compose.material.icons.filled.DoneAll
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Návrhy spárování příjmů s fakturami (podle VS, případně jména odběratele). */
internal fun invoiceMatches(d: InvoiceData, fin: FinanceState): List<InvoicePayments.Match> =
    InvoicePayments.matches(
        d.invoices, fin.transactions, d::total, { fin.accountById[it]?.currency },
        d.invoices.mapNotNull { it.paymentTxId }.toSet(), { d.clientName(it) },
    )

/** Spárovat fakturu s existujícím příjmem: uhrazeno dnem pohybu. */
internal suspend fun pairPayment(dao: InvoiceDao, m: InvoicePayments.Match) = withContext(NonCancellable) {
    dao.updateInvoice(m.invoice.copy(paidDate = txDay(m.tx), paymentTxId = m.tx.id))
}

private fun txDay(t: Transaction) = cz.natsu.accountant.time.dateOfMillis(t.timestamp).toEpochDay()

private fun txLine(t: Transaction, fin: FinanceState, dc: Boolean) =
    "${fmtDay(txDay(t))} · " +
        "${Money.format(t.amount, fin.accountById[t.accountId]?.currency ?: "CZK", dc)} · ${t.title} · ${fin.accountById[t.accountId]?.name.orEmpty()}"

/** Karta s nalezenými platbami (seznam faktur i detail). */
@Composable
internal fun PaymentMatchesCard(matches: List<InvoicePayments.Match>, fin: FinanceState, showInvoice: Boolean) {
    if (matches.isEmpty()) return
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val dc = rememberSettings().decimalComma
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (matches.size == 1) "Nalezená platba" else "Nalezené platby (${matches.size})", fontWeight = FontWeight.SemiBold)
            matches.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (showInvoice) Text("Faktura ${m.invoice.number}")
                        Text(txLine(m.tx, fin, dc), style = MaterialTheme.typography.bodySmall)
                        Text(if (m.byVs) "Sedí částka i variabilní symbol" else "Sedí částka a jméno, VS v platbě není",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (m.byVs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { scope.launch { pairPayment(dao, m) } }) {
                        Icon(Icons.Default.Link, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Spárovat")
                    }
                }
            }
            if (matches.size > 1 && matches.all { it.byVs }) OutlinedButton(onClick = { scope.launch { matches.forEach { pairPayment(dao, it) } } }) {
                BtnIcon(Icons.Default.DoneAll); Text("Spárovat vše")
            }
        }
    }
}

/** Dialog „Faktura uhrazena“: datum a volitelně zápis příjmu na účet. */
@Composable
internal fun PayInvoiceDialog(inv: Invoice, total: Long, clientName: String, fin: FinanceState, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val dc = rememberSettings().decimalComma
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("invoices", Context.MODE_PRIVATE) }
    val accounts = fin.accounts.filter { !it.archived && it.currency == inv.currency }
    var day by remember { mutableStateOf(dayToMillis(todayDay())) }
    var account by remember {
        mutableStateOf(accounts.firstOrNull { it.id == inv.bankAccountId }
            ?: accounts.firstOrNull { it.id == prefs.getLong("payAccount", -1) } ?: accounts.firstOrNull())
    }
    val noCategory = remember { Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt(), kind = CategoryKind.INCOME) }
    val cats = listOf(noCategory) + categoryTree(fin, CategoryKind.INCOME)
    var category by remember { mutableStateOf(cats.firstOrNull { it.id == prefs.getLong("payCategory", -1) } ?: noCategory) }
    var record by remember { mutableStateOf(prefs.getBoolean("payRecord", true) && account != null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Faktura uhrazena") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(day, { day = it }, Modifier.fillMaxWidth(), label = "Datum úhrady")
                if (accounts.isEmpty()) Text("Příjem nejde zapsat: žádný účet v měně ${inv.currency}.", style = MaterialTheme.typography.bodySmall)
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Zapsat příjem ${Money.format(total, inv.currency, dc)}", Modifier.weight(1f))
                        Switch(record, { record = it })
                    }
                    if (record) {
                        AccountDropdown("Na účet", accounts, account, { account = it }, Modifier.fillMaxWidth())
                        CategoryDropdown("Kategorie", cats, category, fin, { category = it }, Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val paid = millisToDay(day)
                val acc = account
                // dialog se hned zavře (a jeho scope zruší), zápis musí doběhnout
                scope.launch(NonCancellable) {
                    var txId: Long? = null
                    if (record && acc != null) {
                        val alias = container.finance.suggestAlias("faktura_${inv.number}")
                        txId = container.finance.saveTransaction(
                            InvoicePayments.incomeTx(inv, total, acc.id, category.id.takeIf { it > 0 }, paid, clientName, alias, dc), emptyList(),
                        )
                        prefs.edit().putLong("payAccount", acc.id).putLong("payCategory", category.id).apply()
                    }
                    prefs.edit().putBoolean("payRecord", record).apply()
                    container.db.invoices().updateInvoice(inv.copy(paidDate = paid, paymentTxId = txId))
                }
                onDismiss()
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Zrušit úhradu; s navázaným příjmem nabídne i jeho smazání. */
@Composable
internal fun UnpayDialog(inv: Invoice, fin: FinanceState, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val dc = rememberSettings().decimalComma
    val tx = inv.paymentTxId?.let { id -> fin.transactions.firstOrNull { it.id == id } }
    fun unpay(deleteTx: Boolean) = scope.launch(NonCancellable) {
        container.db.invoices().updateInvoice(inv.copy(paidDate = null, paymentTxId = null))
        if (deleteTx && tx != null) container.finance.deleteTransaction(tx)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zrušit úhradu?") },
        text = {
            Text(if (tx == null) "Faktura bude znovu čekat na úhradu."
            else "Faktura bude znovu čekat na úhradu. Navázaný příjem:\n${txLine(tx, fin, dc)}")
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (tx != null) TextButton(onClick = { unpay(true) }) { Text("Zrušit a smazat příjem") }
                TextButton(onClick = { unpay(false) }) { Text(if (tx != null) "Zrušit, příjem nechat" else "Zrušit úhradu") }
                TextButton(onClick = onDismiss) { Text("Zpět") }
            }
        },
    )
}

/** Ikona na začátku obsahu tlačítka. */
@Composable
internal fun BtnIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.size(8.dp))
}

/** Tlačítko s ikonou: hlavní (plné) nebo vedlejší (tónované). */
@Composable
internal fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier,
    primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit,
) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    if (primary) Button(onClick, modifier, enabled = enabled, contentPadding = pad, content = content)
    else FilledTonalButton(onClick, modifier, enabled = enabled, contentPadding = pad, content = content)
}

/** Upomínka: předvyplněný text ze šablony dodavatele, jde upravit před odesláním. */
@Composable
internal fun ReminderDialog(inv: Invoice, supplier: InvoiceSupplier?, vars: Map<String, String>, email: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var to by remember { mutableStateOf(email) }
    var subject by remember { mutableStateOf(InvoiceReminder.subject(inv, supplier, vars)) }
    var body by remember { mutableStateOf(InvoiceReminder.body(supplier, vars)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.NotificationsActive, null) },
        title = { Text("Upomínka") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(to, { to = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Komu") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email))
                OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), label = { Text("Předmět") })
                OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), label = { Text("Text") }, minLines = 6)
                Text("Výchozí text upravíš v Nastavení fakturace u dodavatele.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (sendReminder(context, inv, to, subject, body)) scope.launch(NonCancellable) { dao.updateInvoice(inv.copy(reminderDate = todayDay())) }
                onDismiss()
            }) { Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Odeslat e-mailem") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Upomínka e-mailem (otevře poštovní aplikaci s předvyplněným textem) a poznamená datum. */
internal fun sendReminder(context: Context, inv: Invoice, email: String, subject: String, body: String): Boolean {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(email))).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email).filter(String::isNotBlank).toTypedArray())
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    return runCatching { context.startActivity(Intent.createChooser(intent, "Upomínka faktury ${inv.number}")) }.isSuccess
}

/** Opakování faktury: podle intervalu, nebo podle plánovaného příjmu; konec, rovnou vystavit. */
@Composable
internal fun RepeatBlock(inv: Invoice, fin: FinanceState) {
    val container = LocalContainer.current
    val dao = container.db.invoices()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val plans = fin.planned.filter { it.kind == TxKind.INCOME && !it.isTransfer }
    val plan = inv.repeatPlannedId?.let { id -> fin.planned.firstOrNull { it.id == id } }
    BlockTitle("Opakování")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Repeat, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        Text(
            when {
                inv.repeatPlannedId != null -> "Podle plánu „${plan?.title ?: "smazaný plán"}“, ${inv.repeatDaysBefore} dní před platbou"
                inv.repeatMonths > 0 -> "${InvoiceRepeat.label(inv.repeatMonths).replaceFirstChar { it.uppercase() }}, další ${inv.repeatNext?.let(::fmtDay) ?: "–"}"
                else -> "Neopakuje se"
            } + (if (inv.repeatPlannedId != null || inv.repeatMonths > 0)
                (inv.repeatUntil?.let { " · do ${fmtDay(it)}" } ?: "") + if (inv.repeatIssue) " · rovnou vystavit" else " · jako koncept" else ""),
            Modifier.weight(1f),
        )
        TextButton(onClick = { editing = true }) { Text(if (inv.repeatMonths <= 0 && inv.repeatPlannedId == null) "Nastavit" else "Upravit") }
    }
    if (!editing) return
    var byPlan by remember { mutableStateOf(inv.repeatPlannedId != null) }
    var months by remember { mutableStateOf(inv.repeatMonths.takeIf { it > 0 } ?: 1) }
    var next by remember { mutableStateOf(dayToMillis(inv.repeatNext?.takeIf { inv.repeatMonths > 0 } ?: InvoiceRepeat.next(inv.issueDate, months))) }
    var planned by remember { mutableStateOf(plan ?: plans.firstOrNull()) }
    var daysBefore by remember { mutableStateOf(inv.repeatDaysBefore.toString()) }
    var limited by remember { mutableStateOf(inv.repeatUntil != null) }
    var until by remember { mutableStateOf(dayToMillis(inv.repeatUntil ?: InvoiceRepeat.next(inv.issueDate, 12))) }
    var issue by remember { mutableStateOf(inv.repeatIssue) }
    fun save(v: Invoice) = scope.launch(NonCancellable) {
        dao.updateInvoice(v)
        // bez synchronizace hned (se synchronizací se faktury vytvoří po ní, ať je nevystaví dvě zařízení)
        if (!container.syncAccount.isLoggedIn) container.invoiceRepeater.run()
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        icon = { Icon(Icons.Default.Repeat, null) },
        title = { Text("Opakovaná faktura") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Další faktura vznikne jako kopie této (položky, odběratel, odstup splatnosti) s novým datem.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!byPlan, { byPlan = false }, label = { Text("Interval") })
                    FilterChip(byPlan, { byPlan = true }, label = { Text("Plánovaný příjem") })
                }
                if (!byPlan) {
                    Dropdown("Interval", InvoiceRepeat.INTERVALS.map { it.first }, months, { InvoiceRepeat.label(it) }, {
                        months = it; next = dayToMillis(InvoiceRepeat.next(inv.issueDate, it))
                    }, Modifier.fillMaxWidth())
                    DateField(next, { next = it }, Modifier.fillMaxWidth(), label = "Další vystavení")
                } else if (plans.isEmpty()) {
                    Text("Nemáš žádný plánovaný příjem. Založ ho v Plánovaných platbách (třeba nájem nebo měsíční paušál).",
                        color = MaterialTheme.colorScheme.error)
                } else {
                    Dropdown("Plánovaný příjem", plans, planned, { it.title }, { planned = it }, Modifier.fillMaxWidth())
                    OutlinedTextField(daysBefore, { daysBefore = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                        label = { Text("Vystavit dní před platbou") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    Text("Splatnost faktury = den plánované platby. Když platbu v plánu potvrdíš, faktura se označí jako uhrazená " +
                        "(a zrušením potvrzení zase neuhrazená).", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Omezit do data", Modifier.weight(1f)); Switch(limited, { limited = it }) }
                if (limited) DateField(until, { until = it }, Modifier.fillMaxWidth(), label = "Naposledy")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Rovnou vystavit")
                        Text(if (issue) "Dostane číslo z řady" else "Vznikne koncept ke kontrole", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(issue, { issue = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !byPlan || planned != null, onClick = {
                val end = if (limited) millisToDay(until) else null
                save(
                    if (byPlan) inv.copy(repeatMonths = 0, repeatPlannedId = planned!!.id, repeatDaysBefore = daysBefore.toIntOrNull() ?: 7,
                        repeatNext = if (inv.repeatPlannedId == planned!!.id) inv.repeatNext ?: todayDay() else todayDay(),
                        repeatUntil = end, repeatIssue = issue)
                    else inv.copy(repeatMonths = months, repeatNext = millisToDay(next), repeatPlannedId = null, repeatUntil = end, repeatIssue = issue),
                )
                editing = false
            }) { Text("Uložit") }
        },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (inv.repeatMonths > 0 || inv.repeatPlannedId != null) TextButton(onClick = {
                    save(inv.copy(repeatMonths = 0, repeatNext = null, repeatUntil = null, repeatIssue = false, repeatPlannedId = null))
                    editing = false
                }) { Text("Vypnout") }
                TextButton(onClick = { editing = false }) { Text("Zrušit") }
            }
        },
    )
}

// ---------- splatnost, odběratel, štítek ----------

internal val DUE_PRESETS = listOf(1, 2, 7, 14)

internal fun dueLabel(days: Int) = when (days) { 1 -> "1 den"; in 2..4 -> "$days dny"; else -> "$days dní" }

/**
 * Splatnost na faktuře v jednom poli: vždy ukazuje datum, v popisku počet dní. Nabídka: 1 / 2 / 7 / 14 dní
 * (každá s datem), aktuální jiný počet dní a „Vlastní datum…“ (kalendář).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DueDatePicker(issueDate: Long, dueDate: Long, onChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    val days = (dueDate - issueDate).toInt()
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(fmtDay(dueDate), {}, readOnly = true, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(if (days >= 0) "Splatnost · ${dueLabel(days)}" else "Splatnost") })
        Box(Modifier.matchParentSize().clickable { menu = true })
        DropdownMenu(menu, { menu = false }) {
            (DUE_PRESETS + listOfNotNull(days.takeIf { it >= 0 })).distinct().sorted().forEach { d ->
                DropdownMenuItem(
                    text = {
                        Row(Modifier.width(200.dp)) {
                            Text(dueLabel(d), Modifier.weight(1f), fontWeight = if (d == days) FontWeight.SemiBold else null)
                            Text(fmtDay(issueDate + d), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(if (d == days) Icons.Default.CheckCircle else Icons.Default.Schedule, null) },
                    onClick = { onChange(issueDate + d); menu = false },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Vlastní datum…") }, leadingIcon = { Icon(Icons.Default.CalendarMonth, null) },
                onClick = { menu = false; picker = true })
        }
    }
    if (picker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = dueDate * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { picker = false },
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let { onChange(it / 86_400_000L) }; picker = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picker = false }) { Text("Zrušit") } },
        ) { DatePicker(state) }
    }
}

/** Výchozí splatnost (dny) v nastavení: předvolby nebo vlastní počet dní. */
@Composable
internal fun DueDaysSetting(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val n = value.toIntOrNull()
    var custom by remember { mutableStateOf(n != null && n !in DUE_PRESETS) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Dropdown("Výchozí splatnost", DUE_PRESETS + (-1), if (custom || n == null) -1 else n,
            { if (it < 0) "Vlastní" else dueLabel(it) }, { o -> if (o < 0) custom = true else { custom = false; onChange(o.toString()) } },
            Modifier.fillMaxWidth())
        if (custom) OutlinedTextField(value, { onChange(it.filter(Char::isDigit).take(3)) }, label = { Text("Počet dní") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
    }
}

/** Pole odběratele; klepnutí otevře okno s vyhledáváním (název, IČ, město, e-mail). */
@Composable
internal fun ClientPicker(clients: List<InvoiceClient>, selected: InvoiceClient?, onSelect: (InvoiceClient) -> Unit, onNew: () -> Unit,
                          modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(selected?.name.orEmpty(), {}, readOnly = true, label = { Text("Odběratel") },
            supportingText = selected?.let { c -> listOf(c.ico.ifBlank { null }?.let { "IČ $it" }, c.city.ifBlank { null }).filterNotNull().joinToString(" · ").ifBlank { null }?.let { { Text(it) } } },
            trailingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth())
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (open) {
        var q by remember { mutableStateOf("") }
        val found = remember(q, clients) {
            val t = q.trim().lowercase()
            clients.filter { c -> t.isEmpty() || listOf(c.name, c.ico, c.dic, c.city, c.email).any { t in it.lowercase() } }.sortedBy { it.name.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Odběratel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(q, { q = it }, placeholder = { Text("Hledat název, IČ, město…") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth())
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(found, key = { it.id }) { c ->
                            ListItem(
                                headlineContent = { Text(c.name) },
                                supportingContent = listOf(c.ico.ifBlank { null }?.let { "IČ $it" }, c.city.ifBlank { null }).filterNotNull()
                                    .joinToString(" · ").ifBlank { null }?.let { { Text(it) } },
                                leadingContent = { Icon(if (c.id == selected?.id) Icons.Default.CheckCircle else Icons.Default.Business, null) },
                                modifier = Modifier.clickable { onSelect(c); open = false },
                            )
                        }
                        if (found.isEmpty()) item { Text("Nic nenalezeno.", Modifier.padding(8.dp)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false; onNew() }) { BtnIcon(Icons.Default.PersonAdd); Text("Nový odběratel") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Zavřít") } },
        )
    }
}

/** Interní štítek faktury (netiskne se). */
@Composable
internal fun InvoiceLabelChip(label: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.Label, null, Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
