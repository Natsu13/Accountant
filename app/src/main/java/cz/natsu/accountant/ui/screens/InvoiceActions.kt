package cz.natsu.accountant.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
                    TextButton(onClick = { scope.launch { pairPayment(dao, m) } }) { Text("Spárovat") }
                }
            }
            if (matches.size > 1 && matches.all { it.byVs }) OutlinedButton(onClick = { scope.launch { matches.forEach { pairPayment(dao, it) } } }) {
                Text("Spárovat vše")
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

/** Upomínka e-mailem (otevře poštovní aplikaci s předvyplněným textem) a poznamená datum. */
internal fun sendReminder(context: Context, inv: Invoice, email: String, subject: String, body: String): Boolean {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(email))).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email).filter(String::isNotBlank).toTypedArray())
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    return runCatching { context.startActivity(Intent.createChooser(intent, "Upomínka faktury ${inv.number}")) }.isSuccess
}

/** Opakování faktury: interval, další vystavení, konec, rovnou vystavit. */
@Composable
internal fun RepeatBlock(inv: Invoice) {
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    BlockTitle("Opakování")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (inv.repeatMonths <= 0) "Neopakuje se"
            else "${InvoiceRepeat.label(inv.repeatMonths).replaceFirstChar { it.uppercase() }}, další ${inv.repeatNext?.let(::fmtDay) ?: "–"}" +
                (inv.repeatUntil?.let { " · do ${fmtDay(it)}" } ?: "") + if (inv.repeatIssue) " · rovnou vystavit" else " · jako koncept",
            Modifier.weight(1f),
        )
        TextButton(onClick = { editing = true }) { Text(if (inv.repeatMonths <= 0) "Nastavit" else "Upravit") }
    }
    if (!editing) return
    var months by remember { mutableStateOf(inv.repeatMonths.takeIf { it > 0 } ?: 1) }
    var next by remember { mutableStateOf(dayToMillis(inv.repeatNext ?: InvoiceRepeat.next(inv.issueDate, months))) }
    var limited by remember { mutableStateOf(inv.repeatUntil != null) }
    var until by remember { mutableStateOf(dayToMillis(inv.repeatUntil ?: InvoiceRepeat.next(inv.issueDate, 12))) }
    var issue by remember { mutableStateOf(inv.repeatIssue) }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Opakovaná faktura") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Další faktura vznikne jako kopie této (položky, odběratel, splatnost) s novým datem.",
                    style = MaterialTheme.typography.bodySmall)
                Dropdown("Interval", InvoiceRepeat.INTERVALS.map { it.first }, months, { InvoiceRepeat.label(it) }, {
                    months = it; next = dayToMillis(InvoiceRepeat.next(inv.issueDate, it))
                }, Modifier.fillMaxWidth())
                DateField(next, { next = it }, Modifier.fillMaxWidth(), label = "Další vystavení")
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
            TextButton(onClick = {
                scope.launch { dao.updateInvoice(inv.copy(repeatMonths = months, repeatNext = millisToDay(next),
                    repeatUntil = if (limited) millisToDay(until) else null, repeatIssue = issue)) }
                editing = false
            }) { Text("Uložit") }
        },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (inv.repeatMonths > 0) TextButton(onClick = {
                    scope.launch { dao.updateInvoice(inv.copy(repeatMonths = 0, repeatNext = null, repeatUntil = null, repeatIssue = false)) }
                    editing = false
                }) { Text("Vypnout") }
                TextButton(onClick = { editing = false }) { Text("Zrušit") }
            }
        },
    )
}
