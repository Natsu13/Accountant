@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.BookmarkAdd
import cz.natsu.accountant.settings.QuickTemplate
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.QrCodeScanner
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
import androidx.compose.material.icons.filled.People
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.AliasTakenException
import cz.natsu.accountant.data.Category
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TransactionItem
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.data.Warranties
import androidx.compose.material.icons.filled.VerifiedUser
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.LeadSlot
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.formatDay
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.toLocalDate
import kotlinx.coroutines.launch
import cz.natsu.accountant.ui.ReceiptPreview
import cz.natsu.accountant.ui.ReceiptScannerDialog
import cz.natsu.accountant.receipt.Box as ReceiptBox
import androidx.compose.material.icons.filled.ReceiptLong

// ---------------- Seznam pohybů ----------------

private val ALL_CATEGORIES = Category(id = -1, name = "Všechny kategorie", color = 0)
private val ALL_ACCOUNTS = Account(id = -1, alias = "", name = "Všechny účty", typeId = 0, currency = "", color = 0)

@Composable
fun TransactionsScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    var filter by remember { mutableStateOf(ALL_ACCOUNTS) }
    // Hledání a filtry (přežijí návrat z detailu)
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<TxKind?>(null) }
    var categoryId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1L) }
    var tag by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var period by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<cz.natsu.accountant.data.Period?>(null) }
    var withReceipt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val allTags = remember(fin.transactions) { fin.transactions.flatMap { cz.natsu.accountant.data.Tags.parse(it.tags) }
        .groupingBy { it.lowercase() }.eachCount().entries.sortedByDescending { it.value }
        .map { e -> fin.transactions.firstNotNullOf { t -> cz.natsu.accountant.data.Tags.parse(t.tags).firstOrNull { it.lowercase() == e.key } } } }
    // Kategorie včetně podkategorií
    val catIds = remember(categoryId, fin.categories) {
        if (categoryId < 0) emptySet() else setOf(categoryId) + fin.categories.filter { it.parentId == categoryId }.map { it.id }
    }
    val range = period?.range(java.time.LocalDate.now())
    val byAccount = if (filter.id < 0) fin.transactions
    else fin.transactions.filter { it.accountId == filter.id || it.toAccountId == filter.id }
    val txs = byAccount.filter { t ->
        (kind == null || t.kind == kind) &&
            (catIds.isEmpty() || t.categoryId in catIds) &&
            (tag == null || cz.natsu.accountant.data.Tags.has(t.tags, tag!!)) &&
            (range == null || t.timestamp.toLocalDate() in range) &&
            (!withReceipt || t.receiptImage != null || t.attachments.isNotBlank()) &&
            cz.natsu.accountant.ui.matchesQuery(query, t.title, t.note, t.tags, t.alias, t.expression,
                t.categoryId?.let { fin.categoryById[it]?.name }, fin.accountById[t.accountId]?.name,
                Money.toInput(t.amount, fin.accountById[t.accountId]?.currency ?: "CZK", s.decimalComma))
    }
    val active = cz.natsu.accountant.ui.activeCount(kind != null, categoryId >= 0, tag != null, period != null, withReceipt)
    val grouped = txs.groupBy { it.timestamp.toLocalDate() }

    AppScaffold(
        title = "Pohyby",
        tab = true,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.RECEIPT_SEARCH) }) {
                Icon(Icons.Default.QrCodeScanner, "Najít účtenku podle kódu")
            }
        },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.txEdit(accountId = filter.id.coerceAtLeast(0))) }) {
                Icon(Icons.Default.Add, "Nový pohyb")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            item {
                AccountDropdown(
                    "Účet", listOf(ALL_ACCOUNTS) + fin.accounts, filter, { filter = it },
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                )
            }
            item {
                cz.natsu.accountant.ui.SearchFilterBar(
                    query, { query = it }, "Hledá v názvu, poznámce, štítcích, kategorii, účtu, ID a částce (např. „970“).", active,
                    { kind = null; categoryId = -1; tag = null; period = null; withReceipt = false },
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                ) {
                    Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        cz.natsu.accountant.ui.ChoiceChips(listOf(null, TxKind.EXPENSE, TxKind.INCOME, TxKind.TRANSFER), kind,
                            { it?.label ?: "Vše" }, { kind = it })
                        cz.natsu.accountant.ui.ChoiceChips(listOf<cz.natsu.accountant.data.Period?>(null) + cz.natsu.accountant.data.Period.entries
                            .filter { it != cz.natsu.accountant.data.Period.ALL }, period, { it?.label ?: "Kdykoli" }, { period = it })
                        val cats = listOf(ALL_CATEGORIES) + categoryTree(fin, CategoryKind.EXPENSE) + categoryTree(fin, CategoryKind.INCOME)
                        CategoryDropdown("Kategorie", cats, fin.categoryById[categoryId] ?: ALL_CATEGORIES, fin,
                            { categoryId = it.id }, Modifier.fillMaxWidth(), specialIcon = Icons.Default.Category)
                        cz.natsu.accountant.ui.TagFilterChips(allTags, tag, { tag = it })
                        androidx.compose.material3.FilterChip(withReceipt, { withReceipt = !withReceipt },
                            label = { Text("Jen s účtenkou / přílohou") })
                    }
                }
            }
            if (query.isNotBlank() || active > 0) item {
                val sums = txs.filter { it.kind == TxKind.EXPENSE || it.kind == TxKind.INCOME }
                    .groupBy { (fin.accountById[it.accountId]?.currency ?: "CZK") to it.kind }
                    .map { (k, l) -> (if (k.second == TxKind.EXPENSE) "výdaje " else "příjmy ") + Money.format(l.sumOf { it.amount }, k.first, s.decimalComma) }
                cz.natsu.accountant.ui.ResultCount(txs.size, byAccount.size, sums.joinToString(" · "))
            }
            if (fin.loaded && txs.isEmpty()) item {
                Text(if (byAccount.isEmpty()) "Žádné pohyby." else "Nic neodpovídá hledání a filtrům.", Modifier.padding(16.dp))
            }
            grouped.forEach { (day, list) ->
                item(key = "d$day") { SectionTitle(formatDay(day)) }
                items(list, key = { it.id }) { t ->
                    TxRow(t, fin, s.decimalComma, perspective = filter.id.takeIf { it >= 0 }) {
                        nav.navigate(Routes.txEdit(t.id))
                    }
                }
            }
        }
    }
}

// ---------------- Úprava pohybu ----------------

@Composable
fun TransactionEditScreen(
    nav: NavController, id: Long, presetAccount: Long,
    presetKind: String = "", templateId: Long = 0, start: String = "", notice: String = "", tripId: Long = 0,
) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val container = LocalContainer.current
    if (!fin.loaded) {
        AppScaffold(title = "Pohyb", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val existing = fin.transactions.firstOrNull { it.id == id }
    // Šablona (rychlá platba) nebo aspoň předvolený typ – jen u nového pohybu
    val fromNotice = container.bankNotices.get(notice)?.takeIf { existing == null }
    val preset = if (existing != null) null else fromNotice?.let { p ->
        // návrh z oznámení banky: částka v měně platby (cizí se v editoru přepočte), kategorie podle obchodníka
        val kind = if (p.income) TxKind.INCOME else TxKind.EXPENSE
        val title = cz.natsu.accountant.notify.BankNoticeFlow.title(p)
        val accId = container.bankNotices.accountOf(p)
        val accCur = fin.accountById[accId]?.currency
        QuickTemplate(0, "", kind = kind.name, title = title, accountId = accId,
            amount = cz.natsu.accountant.money.Money.toInput(p.amount, p.currency, s.decimalComma) + if (p.currency != accCur) " ${p.currency}" else "",
            categoryId = cz.natsu.accountant.notify.BankNoticeFlow.categoryFor(fin, kind, title) ?: -1)
    } ?: s.quick.template(templateId)
        ?: presetKind.takeIf { k -> TxKind.entries.any { it.name == k } }?.let { QuickTemplate(0, "", kind = it) }
    TransactionEditor(nav, fin, existing, presetAccount, preset, if (existing == null) start else "",
        source = fromNotice?.let { cz.natsu.accountant.bank.NoticeSource.of(it.bank) },
        onSaved = { if (fromNotice != null) cz.natsu.accountant.notify.BankNoticeFlow.dismiss(container, fromNotice.id) }, tripId = tripId)
}

private class ItemForm(name: String, expr: String, val box: String? = null, qty: String = "", personId: Long = -1, part: String = "", warranty: Int? = null) {
    var name by mutableStateOf(name)
    var expr by mutableStateOf(expr)
    /** Množství: „2“, „0,931 kg“; prázdné = 1 kus. */
    var qty by mutableStateOf(qty)
    /** Komu položka patří (platí ji jiná osoba); -1 = mně. */
    var personId by mutableStateOf(personId)
    /** Kolik z ceny platí osoba (výraz); prázdné = celá položka. */
    var part by mutableStateOf(part)
    /** Záruka v měsících; null = nehlídá se. */
    var warranty by mutableStateOf(warranty)
}

private val UNITS = listOf("ks", "kg", "g", "l", "ml", "bal", "m")

/** Nabídka položky (klepnutí nebo podržení na množství): počet a jednotka, záruka, komu položka patří a kolik z ní. */
@Composable
private fun ItemOptionsDialog(f: ItemForm, fin: FinanceState, currency: String, timestamp: Long, onDismiss: () -> Unit) {
    val q0 = cz.natsu.accountant.data.ItemNames.parseQty(f.qty)
    var count by remember { mutableStateOf(q0?.first?.let { cz.natsu.accountant.data.ItemNames.formatQty(it, null) } ?: "") }
    var unit by remember { mutableStateOf(q0?.second ?: "ks") }
    var personId by remember { mutableStateOf(f.personId) }
    var whole by remember { mutableStateOf(f.part.isBlank()) }
    var part by remember { mutableStateOf(f.part) }
    // Záruka: „“ = nehlídat, jinak měsíce; vlastní délka se píše do pole
    var warranty by remember { mutableStateOf(f.warranty?.toString() ?: "") }
    var ownWarranty by remember { mutableStateOf(f.warranty != null && f.warranty !in Warranties.PRESETS) }
    val warrantyMonths = warranty.trim().toIntOrNull()?.takeIf { it in 1..Warranties.MAX_MONTHS }
    val warrantyOk = warrantyMonths != null || warranty.isBlank() && !ownWarranty
    val ctx = cz.natsu.accountant.ui.rememberCalcContext()
    val partEval = if (whole) null else cz.natsu.accountant.ui.evaluateAmount(
        cz.natsu.accountant.data.Repayments.partExpr(part, f.expr), currency, ctx)
    val countOk = count.isBlank() || count.replace(',', '.').toDoubleOrNull()?.let { it > 0 } == true
    fun step(d: Int) {
        val n = (count.replace(',', '.').toDoubleOrNull() ?: 1.0) + d
        if (n > 0) count = cz.natsu.accountant.data.ItemNames.formatQty(n, null)
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(f.name.ifBlank { "Položka" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Množství", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.FilledTonalIconButton(onClick = { step(-1) }) { Icon(Icons.Default.Remove, "Méně") }
                    OutlinedTextField(count, { count = it }, singleLine = true, isError = !countOk,
                        placeholder = { Text("1", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                        textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                        suffix = { Text(unit) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.weight(1f))
                    androidx.compose.material3.FilledTonalIconButton(onClick = { step(1) }) { Icon(Icons.Default.Add, "Více") }
                }
                cz.natsu.accountant.ui.ChoiceChips(UNITS, unit, { it }, { unit = it })
                Text("Záruka", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // 0 = nehlídat, −1 = vlastní délka
                cz.natsu.accountant.ui.ChoiceChips(listOf(0) + Warranties.PRESETS + -1, if (ownWarranty) -1 else warrantyMonths ?: 0,
                    { when (it) { 0 -> "Nehlídat"; -1 -> "Jiná"; else -> Warranties.length(it) } },
                    { ownWarranty = it == -1; if (it >= 0) warranty = if (it == 0) "" else "$it" })
                if (ownWarranty) OutlinedTextField(warranty, { warranty = it }, label = { Text("Délka záruky") }, singleLine = true,
                    isError = warranty.isNotBlank() && warrantyMonths == null, suffix = { Text("měsíců") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                if (warrantyMonths != null) Text("Platí do ${cz.natsu.accountant.ui.formatDate(Warranties.until(timestamp, warrantyMonths))}. Měsíc předem přijde upozornění.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (fin.persons.any { !it.archived } || personId > 0) {
                    val none = remember { cz.natsu.accountant.data.Person(id = -1, alias = "", name = "Já – neplatí nikdo jiný", color = 0xFF9E9E9E.toInt()) }
                    val persons = listOf(none) + fin.persons.filter { !it.archived || it.id == personId }
                    cz.natsu.accountant.ui.Dropdown("Platí", persons, fin.personById[personId] ?: none, { it.name }, { personId = it.id },
                        Modifier.fillMaxWidth(), leading = { cz.natsu.accountant.ui.ColorDot(it.color, 12.dp) })
                    if (personId > 0) {
                        cz.natsu.accountant.ui.ChoiceChips(listOf(true, false), whole, { if (it) "Celá položka" else "Jen část" }, { whole = it })
                        if (!whole) OutlinedTextField(part, { part = it }, label = { Text("Kolik platí") }, singleLine = true,
                            isError = part.isNotBlank() && partEval?.minor == null,
                            supportingText = { Text(partEval?.text?.let { "= $it" } ?: partEval?.error ?: "Např. 50, / 2 nebo 50 % – počítá se z ceny položky") },
                            modifier = Modifier.fillMaxWidth())
                        Text("Osobě se zapíše dluh „dluží mně“ s rozpisem položek.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = countOk && warrantyOk && (whole || personId <= 0 || (partEval?.minor ?: 0) > 0), onClick = {
                val c = count.trim().replace('.', ',')
                // Prázdný počet = 1 (placeholder); jiná jednotka než ks se musí uložit i bez změny počtu.
                f.qty = if (unit == "ks") c else "${c.ifBlank { "1" }} $unit"
                f.personId = personId
                f.part = if (personId > 0 && !whole) part else ""
                f.warranty = warrantyMonths
                onDismiss()
            }) { Text("Hotovo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Kategorie seřazené jako strom: rodič, pod ním jeho podkategorie. */
fun categoryTree(fin: FinanceState, kind: CategoryKind): List<Category> {
    val all = fin.categories.filter { it.kind == kind }
    val roots = all.filter { it.parentId == null || fin.categoryById[it.parentId]?.kind != kind }
    return roots.flatMap { r -> listOf(r) + all.filter { it.parentId == r.id } }
}

fun categoryLabel(c: Category, fin: FinanceState): String =
    c.parentId?.let { fin.categoryById[it] }?.let { "${it.name} › ${c.name}" } ?: c.name

/**
 * Výběr kategorie: barevné tečky, podkategorie v nabídce odsazené jako v seznamu kategorií.
 * Položky se záporným id (např. „Bez kategorie“, „Všechny“) mají místo tečky [specialIcon].
 */
@Composable
fun CategoryDropdown(
    label: String, options: List<Category>, selected: Category?, fin: FinanceState, onSelect: (Category) -> Unit,
    modifier: Modifier = Modifier, specialIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    @Composable
    fun lead(c: Category, indent: Boolean) =
        if (c.id < 0 && specialIcon != null) LeadSlot(icon = specialIcon) else LeadSlot(c.color, indent = indent && c.parentId != null)
    Dropdown(
        label, options, selected, { if (it.id < 0) it.name else categoryLabel(it, fin) }, onSelect, modifier,
        leading = { lead(it, false) }, itemLabel = { it.name }, itemLeading = { lead(it, true) },
    )
}

/** Výběr účtu s barevnými tečkami a měnou; položka se záporným id („Všechny účty“) má ikonu. */
@Composable
fun AccountDropdown(
    label: String, options: List<Account>, selected: Account?, onSelect: (Account) -> Unit,
    modifier: Modifier = Modifier, showCurrency: Boolean = true,
) {
    Dropdown(
        label, options, selected, { if (it.id < 0 || !showCurrency) it.name else "${it.name} (${it.currency})" }, onSelect, modifier,
        leading = { a -> if (a.id < 0) LeadSlot(icon = Icons.Default.AccountBalanceWallet) else LeadSlot(a.color) },
    )
}

private val NO_CATEGORY = Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt())

@Composable
private fun TransactionEditor(
    nav: NavController, fin: FinanceState, existing: Transaction?, presetAccount: Long,
    preset: QuickTemplate? = null, start: String = "", source: String? = null, onSaved: () -> Unit = {}, tripId: Long = 0,
) {
    val container = LocalContainer.current
    val repo = container.finance
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()

    val defaultAccount = fin.accountById[presetAccount] ?: fin.accountById[preset?.accountId ?: 0]
        ?: fin.accounts.firstOrNull { !it.archived && it.inOverview } ?: fin.accounts.firstOrNull()

    var kind by remember {
        mutableStateOf(existing?.kind ?: preset?.kind?.let { k -> TxKind.entries.firstOrNull { it.name == k } } ?: TxKind.EXPENSE)
    }
    var title by remember { mutableStateOf(existing?.title ?: preset?.title ?: "") }
    var accountId by remember { mutableStateOf(existing?.accountId ?: defaultAccount?.id ?: 0L) }
    var toAccountId by remember {
        mutableStateOf(existing?.toAccountId ?: preset?.toAccountId?.takeIf { it in fin.accountById } ?: 0L)
    }
    val startCurrency = fin.accountById[accountId]?.currency ?: "CZK"
    var amount by remember {
        // platba v cizí měně: jen částka v měně účtu, jinak by ji výraz „50 USD“ při uložení přepočítal novým kurzem
        mutableStateOf(existing?.let { (if (it.foreignCurrency != null) "" else it.expression).ifBlank { Money.toInput(it.amount, startCurrency, s.decimalComma) } }
            ?: preset?.amount ?: "")
    }
    // Zaplaceno v cizí měně („50 USD“): kurz banky a srovnání s ČNB
    var foreignText by remember {
        mutableStateOf(existing?.let { cz.natsu.accountant.data.ForeignPay.of(it) }?.let { Money.toInput(it.amount, it.currency, s.decimalComma) + " " + it.currency } ?: "")
    }
    var showForeign by remember { mutableStateOf(foreignText.isNotEmpty()) }
    var realAmount by remember { mutableStateOf(false) }
    var realDialog by remember { mutableStateOf(false) }
    var saveTemplate by remember { mutableStateOf(false) }
    // vazba na termín plánu (plán, původní datum termínu) – štítek nahoře ji ukazuje a jde odpojit
    var link by remember { mutableStateOf(existing?.plannedId?.let { it to existing.occurrenceDate }) }
    // Příjem od osoby = splátka dluhu; u nového příjmu se nabídne podle minulých příjmů se stejným názvem
    var personId by remember { mutableStateOf(existing?.personId ?: -1L) }
    var personTouched by remember { mutableStateOf(existing != null) }
    var toAmount by remember {
        mutableStateOf(existing?.toAmount?.let { m ->
            Money.toInput(m, fin.accountById[existing.toAccountId]?.currency ?: "CZK", s.decimalComma)
        } ?: "")
    }
    var categoryId by remember { mutableStateOf(existing?.categoryId ?: preset?.categoryId ?: -1L) }
    var timestamp by remember { mutableStateOf(existing?.timestamp ?: System.currentTimeMillis()) }
    var note by remember { mutableStateOf(existing?.note ?: preset?.note ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: preset?.tags ?: "") }
    // Nový výdaj během výletu dostane jeho štítek, dokud na štítky uživatel nesáhne
    var tagsTouched by remember { mutableStateOf(existing != null) }
    val trips = rememberTrips()
    var alias by remember { mutableStateOf(existing?.alias ?: "") }
    var aliasEdited by remember { mutableStateOf(existing != null) }
    val items = remember { mutableStateListOf<ItemForm>() }
    var error by remember { mutableStateOf<String?>(null) }
    var aliasError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var receiptImage by remember { mutableStateOf(existing?.receiptImage) }
    var showItems by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<ItemForm?>(null) }
    val attachments = remember { mutableStateListOf<String>().apply { existing?.attachmentList?.let { addAll(it) } } }
    var scanning by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start == "scan") }
    var qrInfo by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(existing?.id) {
        if (existing != null) {
            items.clear()
            repo.items(existing.id).forEach {
                items.add(ItemForm(it.name, it.expression.ifBlank { Money.toInput(it.amount, startCurrency, s.decimalComma) }, it.receiptBox,
                    cz.natsu.accountant.data.ItemNames.formatQty(it.quantity, it.unit, s.decimalComma), it.personId ?: -1,
                    it.personExpression.ifBlank { it.personAmount?.let { a -> Money.toInput(a, startCurrency, s.decimalComma) } ?: "" }, it.warrantyMonths))
            }
        }
    }

    val account = fin.accountById[accountId]
    val toAccount = fin.accountById[toAccountId]
    val currency = account?.currency ?: "CZK"
    val categoryKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    val categories = listOf(NO_CATEGORY) + categoryTree(fin, categoryKind)
    val category = fin.categoryById[categoryId]?.takeIf { it.kind == categoryKind } ?: NO_CATEGORY
    val crossCurrency = kind == TxKind.TRANSFER && toAccount != null && toAccount.currency != currency

    LaunchedEffect(title, category.id, kind) {
        if (!aliasEdited) {
            val base = title.ifBlank { category.takeIf { it.id >= 0 }?.name ?: kind.label }
            alias = repo.suggestAlias(base)
        }
    }

    val amountEval = evaluateAmount(amount, currency, ctx)
    val amountForeign = cz.natsu.accountant.data.ForeignPay.ofExpression(amount, currency, ctx)
    val foreign = (amountForeign ?: cz.natsu.accountant.data.ForeignPay.ofExpression(foreignText, currency, ctx))
        .takeIf { kind == TxKind.EXPENSE || kind == TxKind.INCOME }
    // odhad podle ČNB, dokud uživatel částku v měně účtu nepřepíše podle banky
    val estimate = amountForeign != null || (existing?.foreignEstimate == true && !realAmount && amountEval.minor == existing.amount)
    val itemEvals = items.map { evaluateAmount(it.expr, currency, ctx) }
    val itemsSum = itemEvals.sumOf { it.minor ?: 0L }

    AppScaffold(
        title = if (existing == null) "Nový pohyb" else "Upravit pohyb",
        onBack = { nav.popBackStack() },
        actions = {
            if (kind != TxKind.ADJUSTMENT) cz.natsu.accountant.ui.QrPaymentButton(
                onPayment = { q ->
                    if (existing == null && kind == TxKind.INCOME) kind = TxKind.EXPENSE
                    q.amount?.let { a ->
                        // Jiná měna než účet → zapíše se výraz s měnou a přepočítá kurzem
                        amount = if (q.currency == null || q.currency == currency) Money.toInput(Money.toMinor(a, currency), currency, s.decimalComma)
                        else a.toPlainString().let { if (s.decimalComma) it.replace('.', ',') else it } + " " + q.currency
                    }
                    if (title.isBlank()) (q.recipient ?: q.message)?.let { title = it.take(60) }
                    note = listOf(note.trim(), q.noteText()).filter { it.isNotBlank() }.joinToString("\n")
                    qrInfo = "Načteno z QR: " + listOfNotNull(
                        q.amount?.let { Money.formatAmount(it, q.currency ?: currency, s.decimalComma) },
                        q.vs?.let { "VS $it" }, q.czAccount ?: q.iban,
                    ).joinToString(" · ")
                },
                onOther = { text ->
                    note = listOf(note.trim(), text).filter { it.isNotBlank() }.joinToString("\n")
                    qrInfo = "QR kód neobsahuje platbu – jeho text je v poznámce."
                },
                autoOpen = start == "qr",
            )
            if (kind != TxKind.ADJUSTMENT) IconButton(onClick = { saveTemplate = true }) {
                Icon(Icons.Default.BookmarkAdd, "Uložit jako šablonu")
            }
            if (existing != null) DeleteAction { confirmDelete = true }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (kind == TxKind.ADJUSTMENT) {
                Text(TxKind.ADJUSTMENT.label, style = MaterialTheme.typography.titleMedium)
            } else {
                val kinds = listOf(TxKind.EXPENSE, TxKind.INCOME, TxKind.TRANSFER)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { i, k ->
                        SegmentedButton(
                            selected = kind == k, onClick = { kind = k },
                            shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                        ) { Text(k.label) }
                    }
                }
            }
            if (fin.accounts.isEmpty()) {
                Text("Nejdřív založ účet v záložce Účty.", color = MaterialTheme.colorScheme.error)
            }
            qrInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            TxLinkChips(nav, fin, link, existing?.externalId, existing?.source ?: source, onUnlink = { link = null },
                repayment = existing?.let { e -> fin.debtItems.firstOrNull { it.source == cz.natsu.accountant.data.Repayments.source(e) } })
            OutlinedTextField(title, { title = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            AccountDropdown(if (kind == TxKind.TRANSFER) "Z účtu" else "Účet", fin.accounts, account,
                { accountId = it.id }, Modifier.fillMaxWidth())
            // U převodu malý zůstatek pod výběrem účtu (z účtu i na účet).
            @Composable fun BalanceHint(a: Account?) {
                if (a != null) Text("Zůstatek: " + Money.format(fin.balance(a.id), a.currency, s.decimalComma),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp))
            }
            if (kind == TxKind.TRANSFER) {
                BalanceHint(account)
                AccountDropdown("Na účet", fin.accounts.filter { it.id != accountId }, toAccount,
                    { toAccountId = it.id }, Modifier.fillMaxWidth())
                BalanceHint(toAccount)
            }
            AmountField(amount, { amount = it }, currency, "Částka", allowNegative = kind == TxKind.ADJUSTMENT)
            if (kind == TxKind.EXPENSE || kind == TxKind.INCOME) {
                val dayRates = rememberRatesOn(timestamp)
                if (showForeign && amountForeign == null) OutlinedTextField(
                    foreignText, { foreignText = it }, label = { Text("Zaplaceno v cizí měně") }, placeholder = { Text("např. 50 USD") }, singleLine = true,
                    isError = foreignText.isNotBlank() && foreign == null,
                    supportingText = if (foreignText.isNotBlank() && foreign == null) { { Text("Napiš částku i s měnou, třeba 50 USD") } } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                else if (amountForeign == null) TextButton(onClick = { showForeign = true }) { Icon(Icons.Default.CurrencyExchange, null); Text("  Zaplaceno v cizí měně") }
                if (foreign != null) amountEval.minor?.let { m ->
                    cz.natsu.accountant.data.ForeignPay.rate(foreign, m, currency, kind == TxKind.INCOME, estimate, dayRates)?.let { PayRateLines(it, s.decimalComma) }
                    if (estimate) RealAmountButton { realDialog = true }
                }
                if (realDialog) RealAmountDialog(currency, "", { realDialog = false }) { v ->
                    // původní částka se z pole Částka přesune do cizí měny
                    if (amountForeign != null) { foreignText = Money.toInput(amountForeign.amount, amountForeign.currency, s.decimalComma) + " " + amountForeign.currency; showForeign = true }
                    amount = v; realAmount = true; realDialog = false
                }
            }
            if (crossCurrency) {
                AmountField(
                    toAmount, { toAmount = it }, toAccount!!.currency, "Připsáno na cílový účet",
                    hint = "Prázdné = přepočet kurzem ČNB",
                )
                val got = evaluateAmount(toAmount, toAccount.currency, ctx).minor
                val dayRates = rememberRatesOn(timestamp)
                if (got != null) amountEval.minor?.let { m ->
                    (if (toAccount.currency == "CZK") cz.natsu.accountant.data.ForeignPay.rate(cz.natsu.accountant.data.ForeignAmount(m, currency), got, "CZK", true, false, dayRates)
                    else cz.natsu.accountant.data.ForeignPay.rate(cz.natsu.accountant.data.ForeignAmount(got, toAccount.currency), m, currency, false, false, dayRates))
                        ?.let { PayRateLines(it, s.decimalComma) }
                }
            }
            if (kind == TxKind.EXPENSE || kind == TxKind.INCOME) {
                CategoryDropdown("Kategorie", categories, category, fin, { categoryId = it.id }, Modifier.fillMaxWidth())
            }
            if (kind == TxKind.INCOME && (fin.persons.any { !it.archived } || personId > 0)) {
                LaunchedEffect(title, accountId) {
                    if (!personTouched) personId = cz.natsu.accountant.data.Repayments.guessPayer(title, accountId, fin.transactions)
                        ?.takeIf { fin.personById[it] != null } ?: -1L
                }
                PayerDropdown(fin, personId, { personId = it; personTouched = true }, Modifier.fillMaxWidth())
            }
            DateField(timestamp, { timestamp = it }, Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            LaunchedEffect(trips, timestamp, kind) {
                if (!tagsTouched) tags = cz.natsu.accountant.data.Tags.join(listOf(preset?.tags ?: "", trips.firstOrNull { it.id == tripId }?.tag ?: "")).let { if (kind == TxKind.EXPENSE) cz.natsu.accountant.data.Trips.autoTags(trips, timestamp, it) else it }
            }
            cz.natsu.accountant.ui.TagsField(tags, { tags = it; tagsTouched = true }, remember(fin.transactions, fin.debtItems, fin.planned) {
                cz.natsu.accountant.data.Tags.all(fin) }, Modifier.fillMaxWidth())
            OutlinedTextField(
                alias, { alias = it.trim(); aliasEdited = true; aliasError = null },
                label = { Text("ID pro výpočty") }, prefix = { Text("@") }, singleLine = true,
                isError = aliasError != null,
                supportingText = aliasError?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )

            if (kind == TxKind.EXPENSE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Položky účtenky", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { scanning = true }) {
                        Icon(Icons.Default.ReceiptLong, null)
                        Text(if (receiptImage == null) " Naskenovat účtenku" else " Upravit z účtenky")
                    }
                }
                receiptImage?.let { path ->
                    ReceiptPreview(
                        path, items.mapIndexed { i, f -> Triple(f.name, itemEvals.getOrNull(i)?.text ?: f.expr, ReceiptBox.decode(f.box)) },
                        MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth(),
                    )
                }
                // S účtenkou jsou položky vidět na ní – políčka k úpravě jen na požádání
                if (receiptImage != null) TextButton(onClick = { showItems = !showItems }) {
                    Text(if (showItems) "Skrýt položky" else "Zobrazit položky (${items.size})")
                }
                if (receiptImage == null || showItems) {
                optionsFor?.let { f -> ItemOptionsDialog(f, fin, currency, timestamp) { optionsFor = null } }
                items.forEachIndexed { i, it ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(it.name, { v -> it.name = v }, label = { Text("Položka") }, singleLine = true,
                                modifier = Modifier.weight(1f))
                            IconButton(onClick = { items.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat") }
                        }
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(end = 56.dp)) {
                            // Množství a komu položka patří: tlačítko vedle ceny, nabídka po klepnutí / podržení
                            val who = fin.personById[it.personId]
                            val badQty = cz.natsu.accountant.data.ItemNames.parseQty(it.qty) == null
                            androidx.compose.material3.Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (who != null) androidx.compose.ui.graphics.Color(who.color).copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.weight(0.8f).padding(top = 8.dp).height(56.dp).clip(MaterialTheme.shapes.small)
                                    .combinedClickable(onClick = { optionsFor = it }, onLongClick = { optionsFor = it }),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(it.qty.ifBlank { "1 ks" }, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                            color = if (badQty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                                        Text(who?.let { p -> p.name + (if (it.part.isNotBlank()) " · část" else "") } ?: "jen já",
                                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (it.warranty != null) Icon(Icons.Default.VerifiedUser, "Záruka", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Icon(Icons.Default.ExpandMore, "Množství, záruka a kdo platí", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            AmountField(it.expr, { v -> it.expr = v }, currency, "Cena", Modifier.weight(1f), hint = "", allowNegative = true)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { items.add(ItemForm("", "")) }) {
                        Icon(Icons.Default.Add, null)
                        Text("Přidat položku")
                    }
                    if (items.isNotEmpty()) {
                        TextButton(onClick = { amount = Money.toInput(itemsSum, currency, s.decimalComma) }) {
                            Text("Částka = součet (${Money.format(itemsSum, currency, s.decimalComma)})")
                        }
                    }
                }
                }
            }

            cz.natsu.accountant.ui.AttachmentsSection(attachments, Modifier.fillMaxWidth())

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val minor = amountEval.minor
                error = when {
                    account == null -> "Vyber účet"
                    amountEval.error != null -> "Částka: ${amountEval.error}"
                    minor == null -> "Vyplň částku"
                    kind != TxKind.ADJUSTMENT && minor <= 0 -> "Částka musí být kladná"
                    kind == TxKind.ADJUSTMENT && minor == 0L -> "Oprava nesmí být nulová"
                    kind == TxKind.TRANSFER && toAccount == null -> "Vyber cílový účet"
                    showForeign && foreignText.isNotBlank() && foreign == null && (kind == TxKind.EXPENSE || kind == TxKind.INCOME) -> "Zaplaceno v cizí měně: napiš i měnu, třeba 50 USD"
                    alias.isBlank() -> "Vyplň ID"
                    kind == TxKind.EXPENSE && items.any { it.name.isBlank() } -> "Každá položka musí mít název"
                    kind == TxKind.EXPENSE && itemEvals.any { it.minor == null } -> "Každá položka musí mít platnou cenu"
                    else -> null
                }
                if (error?.contains("položk") == true) showItems = true
                if (error != null) return@Button

                var toMinor: Long? = null
                if (crossCurrency) {
                    val toEval = evaluateAmount(toAmount, toAccount!!.currency, ctx)
                    toMinor = toEval.minor ?: try {
                        Money.toMinor(
                            convert(Money.fromMinor(minor!!, currency), currency, toAccount.currency, ctx.rates),
                            toAccount.currency,
                        )
                    } catch (e: CalcException) {
                        error = "Připsaná částka: ${e.message}"
                        return@Button
                    }
                }
                val finalTitle = title.trim().ifBlank { category.takeIf { it.id >= 0 }?.name ?: kind.label }
                val tx = cz.natsu.accountant.data.EditorSave.transaction(
                    existing, newSource = source, alias = alias, kind = kind, accountId = account!!.id, toAccountId = toAccount?.id,
                    amount = minor!!, toAmount = toMinor, categoryId = category.id.takeIf { it >= 0 },
                    timestamp = timestamp, title = finalTitle, note = note,
                    expression = if (foreign != null && amountForeign != null) Money.toInput(minor, currency, s.decimalComma) else amount, receiptImage = receiptImage,
                    tags = tags, attachments = attachments.toList(), link = link, personId = personId.takeIf { it > 0 },
                    foreign = foreign, foreignEstimate = estimate,
                )
                val txItems = if (kind == TxKind.EXPENSE) items.mapIndexed { i, f ->
                    val q = cz.natsu.accountant.data.ItemNames.parseQty(f.qty)
                    TransactionItem(transactionId = 0, name = f.name.trim(), amount = itemEvals[i].minor!!, expression = f.expr,
                        receiptBox = f.box, quantity = q?.first, unit = q?.second,
                        personId = f.personId.takeIf { it > 0 && fin.personById[it] != null },
                        personAmount = if (f.personId > 0 && f.part.isNotBlank())
                            evaluateAmount(cz.natsu.accountant.data.Repayments.partExpr(f.part, f.expr), currency, ctx).minor else null,
                        personExpression = if (f.personId > 0) f.part.trim() else "", warrantyMonths = f.warranty)
                } else emptyList()
                scope.launch {
                    try {
                        repo.saveTransaction(tx, txItems)
                        // nově spárovaný termín plánu s podíly lidí → dluhy (už existující se nezdvojí)
                        link?.let { (pid, occ) -> if (occ != null) fin.plannedById[pid]?.let { repo.addShareDebts(it, occ, tx.amount, tx.timestamp) } }
                        onSaved()
                        // Výdaj v kategorii s rozpočtem: hned zkontrolovat čerpání
                        if (tx.kind == TxKind.EXPENSE && tx.categoryId != null) {
                            val c = fin.categoryById[tx.categoryId]
                            if (c?.budget != null || c?.parentId?.let { fin.categoryById[it]?.budget } != null)
                                cz.natsu.accountant.notify.ReminderWorker.runNow(appContext)
                        }
                        nav.popBackStack()
                    } catch (e: AliasTakenException) {
                        aliasError = e.message
                    } catch (e: IllegalArgumentException) {
                        aliasError = e.message
                    }
                }
            }) { Text("Uložit") }
        }
    }

    if (saveTemplate) cz.natsu.accountant.ui.SaveTemplateDialog(
        QuickTemplate(
            0, title.ifBlank { category.takeIf { it.id >= 0 }?.name ?: kind.label }, kind.name, title,
            accountId, if (kind == TxKind.TRANSFER) toAccountId else 0, amount.trim(), category.id, note.trim(), tags,
        ),
        onDismiss = { saveTemplate = false },
    )
    if (scanning) ReceiptScannerDialog(currency, onDismiss = { scanning = false }, initialPath = receiptImage) { r ->
        scanning = false
        receiptImage = r.imagePath
        r.pdfPath?.let { if (it !in attachments) attachments += it }
        items.clear()
        r.items.forEach { p ->
            items.add(ItemForm(p.name, p.amount?.let { Money.toInput(it, currency, s.decimalComma) } ?: "", p.box?.encode(),
                cz.natsu.accountant.data.ItemNames.formatQty(p.qty, p.unit, s.decimalComma)))
        }
        val sum = r.items.sumOf { it.amount ?: 0L }
        // Celá účtenka → zaplacená celková částka, jinak součet vybraných položek
        val total = r.total?.takeIf { r.allIncluded } ?: sum
        if (amount.isBlank()) amount = Money.toInput(total, currency, s.decimalComma)
        if (title.isBlank()) r.shop?.let { title = it }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog("Smazat pohyb?", "„${existing.title}“ se smaže. Nejde to vrátit.", "Smazat", {
            scope.launch { repo.deleteTransaction(existing); nav.popBackStack() }
        }, { confirmDelete = false })
    }
}

/**
 * Štítky s vazbami pohybu: potvrzený termín plánu (klik = plán, × = odpojit), kód z bankovního výpisu
 * a původ z oznámení banky.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** „Od osoby“ u příjmu: vybraná osoba = příjem se zapíše jako splátka jejího dluhu. */
@Composable
internal fun PayerDropdown(fin: FinanceState, personId: Long, onSelect: (Long) -> Unit, modifier: Modifier = Modifier) {
    val none = remember { cz.natsu.accountant.data.Person(id = -1, alias = "", name = "Nikdo – běžný příjem", color = 0xFF9E9E9E.toInt()) }
    val persons = listOf(none) + fin.persons.filter { !it.archived || it.id == personId }
    cz.natsu.accountant.ui.Dropdown("Od osoby – splátka dluhu", persons, fin.personById[personId] ?: none, { it.name },
        { onSelect(it.id) }, modifier, leading = { cz.natsu.accountant.ui.ColorDot(it.color, 12.dp) })
}

@Composable
private fun TxLinkChips(
    nav: NavController, fin: FinanceState, link: Pair<Long, Long?>?, externalId: String?, source: String?, onUnlink: () -> Unit,
    repayment: cz.natsu.accountant.data.DebtItem? = null,
) {
    val plan = link?.first?.let { fin.plannedById[it] }
    val notice = cz.natsu.accountant.bank.NoticeSource.bank(source)
    val auto = cz.natsu.accountant.bank.NoticeSource.isAuto(source)
    if (link == null && externalId == null && notice == null && repayment == null) return
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (link != null) {
            val term = link.second?.let { java.time.LocalDate.ofEpochDay(it) }?.let { " · termín ${it.dayOfMonth}. ${it.monthValue}." } ?: ""
            androidx.compose.material3.InputChip(
                selected = false,
                onClick = { if (plan != null) nav.navigate(Routes.planned(plan.id)) },
                label = { Text("Plán: ${plan?.title ?: "smazaný"}$term") },
                leadingIcon = { Icon(Icons.Default.Event, null, Modifier.size(18.dp)) },
                trailingIcon = {
                    Icon(Icons.Default.Close, "Odpojit od plánu", Modifier.size(18.dp).clickable(onClick = onUnlink))
                },
            )
        }
        if (repayment != null) fin.personById[repayment.personId]?.let { p ->
            val paid = repayment.relatedItemId?.let { fin.debtItemById[it] }
            androidx.compose.material3.AssistChip(
                onClick = { nav.navigate(Routes.person(p.id)) },
                label = { Text("Splátka dluhu · ${p.name}" + (paid?.let { " · za ${it.title}" } ?: "")) },
                leadingIcon = { Icon(Icons.Default.People, null, Modifier.size(18.dp)) },
            )
        }
        if (notice != null) androidx.compose.material3.AssistChip(
            onClick = {}, label = { Text((if (auto) "Zapsáno automaticky z oznámení" else "Z oznámení") + " · $notice") },
            leadingIcon = { Icon(if (auto) Icons.Default.Bolt else Icons.Default.Notifications, null, Modifier.size(18.dp)) },
        )
        if (externalId != null) androidx.compose.material3.AssistChip(
            onClick = {},
            label = { Text("Z výpisu · " + externalId.substringBefore(':') + " " + externalId.substringAfter(':').takeLast(6)) },
            leadingIcon = { Icon(Icons.Default.AccountBalance, null, Modifier.size(18.dp)) },
        )
    }
}
