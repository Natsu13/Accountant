package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.MonthClose
import cz.natsu.accountant.data.MonthlyReport
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.CenteredListItem
import cz.natsu.accountant.ui.IconBadge
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.LeadSlot
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.accountIcon
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.YearMonth

/** Měsíční uzávěrka: pohyby bez kategorie, nepotvrzené termíny, rozpočty, kontrola zůstatků a shrnutí. */
@Composable
fun MonthCloseScreen(nav: NavController) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val dc = s.decimalComma
    val t = today()
    val current = Budgets.monthOf(t, s.budgetStartDay)
    var monthText by rememberSaveable { mutableStateOf(MonthClose.lastFinished(t, s.budgetStartDay).toString()) }
    val month = YearMonth.parse(monthText)
    val range = Budgets.period(month, s.budgetStartDay)
    val running = month >= current

    val occ = rememberOccurrences(range.start, range.endInclusive)
    val waiting = remember(occ, range, t) { MonthClose.waiting(occ, range, t) }
    val uncategorized = remember(fin, range) {
        MonthClose.uncategorized(fin, range).map { it to MonthClose.suggestCategory(it, fin) }
    }
    val budgets = remember(fin, rates, month, s.budgetStartDay) { Budgets.compute(fin, month, rates, s.budgetStartDay, t) }
    val over = budgets.filter { it.spent > it.limit }
    val accounts = fin.accounts.filter { it.inOverview && !it.archived }
    val checked = MonthClose.checkedAccounts(s.closeChecked, month)
    val closedSet = MonthClose.closedMonths(s.closedMonths)
    val closed = month.toString() in closedSet
    val totals = remember(fin, rates, range, s.defaultCurrency) { MonthlyReport.totals(fin, range, rates, s.defaultCurrency) }

    var pick by remember { mutableStateOf<Transaction?>(null) }
    var adjust by remember { mutableStateOf<Account?>(null) }

    fun setCategories(list: List<Pair<Transaction, Long>>) = scope.launch {
        for ((tx, cat) in list) container.finance.saveTransaction(tx.copy(categoryId = cat), container.finance.items(tx.id))
    }
    fun setChecked(id: Long, on: Boolean) = container.settings.update {
        val ids = MonthClose.checkedAccounts(it.closeChecked, month)
        it.copy(closeChecked = MonthClose.saveChecked(month, if (on) ids + id else ids - id))
    }
    fun setClosed(on: Boolean) = container.settings.update {
        val m = MonthClose.closedMonths(it.closedMonths)
        it.copy(closedMonths = (if (on) m + month.toString() else m - month.toString()).sortedDescending().joinToString(","))
    }

    val categoriesDone = uncategorized.isEmpty()
    val waitingDone = waiting.isEmpty()
    // Uzavřený měsíc už zůstatky znovu kontrolovat nechce (zaškrtnutí patří jen rozdělané uzávěrce)
    val balancesDone = closed || accounts.all { it.id in checked }
    val done = listOf(categoriesDone, waitingDone, balancesDone).count { it }

    AppScaffold(title = "Měsíční uzávěrka", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { monthText = month.minusMonths(1).toString() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí měsíc")
                    }
                    Text(budgetPeriodLabel(month, s.budgetStartDay), Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium)
                    IconButton(enabled = !running, onClick = { monthText = month.plusMonths(1).toString() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další měsíc")
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    LinearProgressIndicator(progress = { done / 3f }, modifier = Modifier.fillMaxWidth())
                    Text(
                        when {
                            closed -> "Měsíc je uzavřený"
                            running -> "Období ještě běží, uzavřít půjde až po jeho konci"
                            else -> "Hotovo $done ze 3 kontrol"
                        },
                        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                StepHeader("Pohyby bez kategorie", categoriesDone,
                    if (categoriesDone) "Všechny pohyby mají kategorii" else "Zbývá ${uncategorized.size} – klepnutím vybereš kategorii")
            }
            val suggested = uncategorized.mapNotNull { (tx, c) -> c?.let { tx to it } }
            if (suggested.size > 1) item {
                ActionButton(Icons.Default.AutoFixHigh, "Doplnit navržené (${suggested.size})",
                    Modifier.padding(horizontal = 16.dp), primary = false) { setCategories(suggested) }
            }
            items(uncategorized, key = { "tx${it.first.id}" }) { (tx, suggestion) ->
                val cat = suggestion?.let { fin.categoryById[it] }
                CenteredListItem(
                    modifier = Modifier.clickable { pick = tx },
                    headlineContent = { Text(tx.title) },
                    supportingContent = {
                        Column {
                            Text("${formatDate(tx.timestamp)} · ${fin.accountById[tx.accountId]?.name ?: "?"}")
                            if (cat != null) TextButton(onClick = { setCategories(listOf(tx to cat.id)) },
                                contentPadding = PaddingValues(0.dp)) {
                                BtnIcon(Icons.Default.Check)
                                Text(categoryLabel(cat, fin))
                            }
                        }
                    },
                    trailingContent = {
                        Text((if (tx.kind == TxKind.INCOME) "+" else "−") + Money.format(tx.amount, fin.currencyOf(tx), dc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (tx.kind == TxKind.INCOME) IncomeColor else MaterialTheme.colorScheme.error)
                    },
                )
            }

            item {
                StepHeader("Nepotvrzené termíny", waitingDone,
                    if (waitingDone) "Nic nečeká na potvrzení" else "Zbývá ${waiting.size} – potvrď, spáruj s pohybem nebo zruš")
            }
            items(waiting, key = { "occ${it.key}" }) { o ->
                OccurrenceRow(o, fin, dc, onOpen = { nav.navigate(Routes.planned(o.planned.id)) }, confirmOnDate = true)
            }

            item {
                StepHeader("Zůstatky účtů", balancesDone,
                    "Porovnej dnešní zůstatek s bankou nebo peněženkou")
            }
            if (!closed) items(accounts, key = { "acc${it.id}" }) { a ->
                val ok = a.id in checked
                CenteredListItem(
                    leadingContent = { IconBadge(accountIcon(a, fin), a.color) },
                    headlineContent = { Text(a.name) },
                    supportingContent = { Text(Money.format(fin.balance(a.id), a.currency, dc)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { adjust = a }) { Icon(Icons.Default.Edit, "Opravit zůstatek") }
                            TextButton(onClick = { setChecked(a.id, !ok) }) {
                                BtnIcon(if (ok) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked)
                                Text("Sedí")
                            }
                        }
                    },
                )
            }

            if (budgets.isNotEmpty()) {
                item {
                    StepHeader("Rozpočty", over.isEmpty(),
                        if (over.isEmpty()) "Žádný rozpočet nebyl překročen" else "Překročeno: ${over.size} z ${budgets.size}", warning = true)
                }
                items(over, key = { "bud${it.category.id}" }) { b ->
                    BudgetRow(b, dc, compact = false, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }

            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Shrnutí měsíce", style = MaterialTheme.typography.titleMedium)
                        fun money(v: Long) = Money.format(v, s.defaultCurrency, dc)
                        SummaryRow("Příjmy", money(totals.income))
                        SummaryRow("Výdaje", money(totals.expense))
                        SummaryRow("Bilance", (if (totals.net > 0) "+" else "") + money(totals.net), bold = true)
                        totals.byCategory.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let { (id, v) ->
                            SummaryRow("Nejvíc za: ${id?.let { fin.categoryById[it]?.name } ?: "bez kategorie"}", money(v))
                        }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton(Icons.Default.Assessment, "Report", Modifier.weight(1f), primary = false) {
                                nav.navigate(Routes.report(month.toString()))
                            }
                            if (closed) ActionButton(Icons.Default.LockOpen, "Otevřít", Modifier.weight(1f), primary = false) { setClosed(false) }
                            else ActionButton(Icons.Default.TaskAlt, if (done == 3) "Uzavřít" else "Uzavřít i tak",
                                Modifier.weight(1f), enabled = !running) { setClosed(true) }
                        }
                    }
                }
            }
        }
    }

    pick?.let { tx ->
        CategoryPickDialog(tx, fin, onOpen = { pick = null; nav.navigate(Routes.txEdit(tx.id)) },
            onPick = { pick = null; setCategories(listOf(tx to it)) }, onDismiss = { pick = null })
    }
    adjust?.let { a -> AdjustBalanceDialog(a, fin, onSaved = { setChecked(a.id, true) }) { adjust = null } }
}

@Composable
private fun StepHeader(title: String, done: Boolean, text: String, warning: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // [warning] = jen informace, nedá se „dodělat“ (překročený rozpočet)
        Icon(if (done) Icons.Default.CheckCircle else if (warning) Icons.Default.Warning else Icons.Default.RadioButtonUnchecked,
            if (done) "Hotovo" else if (warning) "Upozornění" else "Zbývá",
            tint = if (done) IncomeColor else if (warning) budgetColor(0.9) else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, bold: Boolean = false) {
    Row {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = if (bold) FontWeight.SemiBold else null)
    }
}

@Composable
private fun CategoryPickDialog(tx: Transaction, fin: FinanceState, onOpen: () -> Unit, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val kind = if (tx.kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tx.title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(categoryTree(fin, kind), key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(c.id) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeadSlot(c.color, indent = c.parentId != null)
                        Spacer(Modifier.width(12.dp))
                        Text(c.name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { BtnIcon(Icons.Default.Edit); Text("Upravit pohyb") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
