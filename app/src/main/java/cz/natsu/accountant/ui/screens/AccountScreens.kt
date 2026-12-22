package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.AliasTakenException
import cz.natsu.accountant.data.FieldKind
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.ColorPicker
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.IconBadge
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.typeIcon
import cz.natsu.accountant.ui.accountIcon
import cz.natsu.accountant.ui.IconPicker
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import sh.calvin.reorderable.ReorderableItem
import cz.natsu.accountant.settings.AccountSort
import cz.natsu.accountant.settings.AccountGroup
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton

// ---------------- Seznam účtů ----------------

@Composable
fun AccountsScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: cz.natsu.accountant.calc.NoRates
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var reordering by remember { mutableStateOf(false) }
    // Sbalené skupiny (přežijí otočení a návrat na obrazovku)
    var collapsed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(setOf<String>()) }

    val active = fin.accounts.filter { !it.archived }
    // Zůstatek ve výchozí měně pro řazení a součty skupin
    fun inDefault(a: Account): Double = runCatching {
        cz.natsu.accountant.calc.convert(Money.fromMinor(fin.balance(a.id), a.currency), a.currency, s.defaultCurrency, rates).toDouble()
    }.getOrElse { Money.fromMinor(fin.balance(a.id), a.currency).toDouble() }
    val sorted = when (s.accountSort) {
        AccountSort.CUSTOM -> active.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
        AccountSort.NAME -> active.sortedBy { it.name.lowercase() }
        AccountSort.BALANCE_DESC -> active.sortedByDescending { inDefault(it) }
        AccountSort.BALANCE_ASC -> active.sortedBy { inDefault(it) }
    }
    val groups: List<Pair<String, List<Account>>> = when (s.accountGroup) {
        AccountGroup.NONE -> listOf("" to sorted)
        AccountGroup.TYPE -> fin.types.map { t -> t.name to sorted.filter { it.typeId == t.id } }
        AccountGroup.CURRENCY -> sorted.groupBy { it.currency }.toList().sortedBy { it.first }
        AccountGroup.CUSTOM -> sorted.groupBy { it.groupName.ifBlank { "Bez skupiny" } }.toList()
            .sortedWith(compareBy({ it.first == "Bez skupiny" }, { it.first.lowercase() }))
        AccountGroup.BANK -> sorted.groupBy { a ->
            val t = fin.typeById[a.typeId]
            val bankKey = t?.fields?.firstOrNull { it.kind == cz.natsu.accountant.data.FieldKind.SELECT && it.key == "banka" }?.key
                ?: t?.fields?.firstOrNull { it.kind == cz.natsu.accountant.data.FieldKind.SELECT }?.key
            bankKey?.let { a.fieldValues[it] }?.takeIf { it.isNotBlank() } ?: "Bez banky"
        }.toList().sortedWith(compareBy({ it.first == "Bez banky" }, { it.first.lowercase() }))
    }.filter { it.second.isNotEmpty() }

    // Vlastní pořadí: plochý seznam s úchyty
    var order by remember { mutableStateOf<List<Account>>(emptyList()) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val reorderState = sh.calvin.reorderable.rememberReorderableLazyListState(listState) { from, to ->
        order = order.toMutableList().apply {
            val f = indexOfFirst { it.id == from.key }
            val t = indexOfFirst { it.id == to.key }
            if (f >= 0 && t >= 0) add(t, removeAt(f))
        }
    }

    androidx.activity.compose.BackHandler(reordering) { reordering = false }
    AppScaffold(
        title = if (reordering) "Pořadí účtů" else "Účty",
        tab = !reordering,
        onBack = if (reordering) ({ reordering = false }) else null,
        actions = {
            if (reordering) {
                IconButton(onClick = {
                    scope.launch { container.finance.reorderAccounts(order.map { it.id }) }
                    reordering = false
                }) { Icon(Icons.Default.Check, "Hotovo") }
            } else {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Řazení a seskupení") }
                    DropdownMenu(menu, { menu = false }) {
                        Text("Seřadit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        AccountSort.entries.forEach { o ->
                            DropdownMenuItem(
                                text = { Text(o.label) },
                                leadingIcon = { RadioButton(s.accountSort == o, null) },
                                onClick = { container.settings.update { it.copy(accountSort = o) }; menu = false },
                            )
                        }
                        HorizontalDivider()
                        Text("Seskupit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        AccountGroup.entries.forEach { o ->
                            DropdownMenuItem(
                                text = { Text(o.label) },
                                leadingIcon = { RadioButton(s.accountGroup == o, null) },
                                onClick = { container.settings.update { it.copy(accountGroup = o) }; menu = false },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Změnit vlastní pořadí") },
                            leadingIcon = { Icon(Icons.Default.DragHandle, null) },
                            onClick = {
                                menu = false
                                container.settings.update { it.copy(accountSort = AccountSort.CUSTOM) }
                                order = active.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
                                reordering = true
                            },
                        )
                    }
                }
                IconButton(onClick = { nav.navigate(Routes.TYPES) }) { Icon(Icons.Default.Tune, "Typy účtů") }
            }
        },
        fab = {
            if (!reordering) FloatingActionButton(onClick = { nav.navigate(Routes.accountEdit()) }) { Icon(Icons.Default.Add, "Nový účet") }
        },
    ) { padding ->
        if (reordering) {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
                item { Text("Táhni za úchyt vpravo. Pořadí platí ve všech skupinách.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
                items(order, key = { it.id }) { a ->
                    ReorderableItem(reorderState, key = a.id) { dragging ->
                        val elevation by androidx.compose.animation.core.animateDpAsState(if (dragging) 6.dp else 0.dp, label = "e")
                        androidx.compose.material3.Surface(shadowElevation = elevation) {
                            ListItem(
                                leadingContent = { IconBadge(accountIcon(a, fin), a.color) },
                                headlineContent = { Text(a.name) },
                                supportingContent = { Text(fin.typeById[a.typeId]?.name ?: "") },
                                trailingContent = {
                                    IconButton(onClick = {}, modifier = Modifier.draggableHandle()) {
                                        Icon(Icons.Default.DragHandle, "Přesunout")
                                    }
                                },
                            )
                        }
                    }
                }
            }
            return@AppScaffold
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            if (fin.loaded && fin.accounts.isEmpty()) item {
                Text("Zatím žádné účty. Přidej první tlačítkem +.", Modifier.padding(16.dp))
            }
            for ((name, list) in groups) {
                val key = "g:${s.accountGroup}:$name"
                val open = key !in collapsed
                if (s.accountGroup != AccountGroup.NONE) item(key = key) {
                    val (sum, _) = total(list, fin, s.defaultCurrency, rates)
                    Row(
                        Modifier.fillMaxWidth().clickable { collapsed = if (open) collapsed + key else collapsed - key }
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (open) Icons.Default.ExpandMore else Icons.Default.ChevronRight, null,
                            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f))
                        Text("${list.size} · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MoneyText(sum, s.defaultCurrency, s.decimalComma, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (open) items(list, key = { it.id }) { a -> AccountRow(a, fin, s.decimalComma) { nav.navigate(Routes.account(a.id)) } }
            }
            val archived = fin.accounts.filter { it.archived }
            if (archived.isNotEmpty()) {
                item(key = "archived") { SectionTitle("Archivované") }
                items(archived, key = { it.id }) { a -> AccountRow(a, fin, s.decimalComma) { nav.navigate(Routes.account(a.id)) } }
            }
        }
    }
}

// ---------------- Detail účtu ----------------

@Composable
fun AccountDetailScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val account = fin.accountById[id]
    if (account == null) {
        AppScaffold(title = "Účet", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val type = fin.typeById[account.typeId]
    val txs = fin.transactions.filter { it.accountId == id || it.toAccountId == id }
    var adjust by remember { mutableStateOf(false) }

    AppScaffold(
        title = account.name,
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { nav.navigate(Routes.bankImport(id)) }) {
                Icon(Icons.Default.UploadFile, "Import výpisu z banky")
            }
            IconButton(onClick = { nav.navigate(Routes.accountEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") }
        },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.txEdit(accountId = id)) }) { Icon(Icons.Default.Add, "Nový pohyb") }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(accountIcon(account, fin), account.color)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(type?.name ?: "", style = MaterialTheme.typography.labelLarge)
                                Text("@${account.alias} · ${account.currency}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        MoneyText(fin.balance(id), account.currency, s.decimalComma, style = MaterialTheme.typography.headlineMedium)
                        type?.fields?.forEach { f ->
                            val v = account.fieldValues[f.key]
                            if (!v.isNullOrBlank()) Text("${f.label}: $v", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (account.note.isNotBlank()) Text(account.note, style = MaterialTheme.typography.bodyMedium)
                        if (!account.inOverview) Text("Nezapočítává se do přehledu", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { adjust = true }) { Text("Opravit zůstatek") }
                    }
                }
            }
            item { AccountGoals(nav, id) }
            if (txs.isNotEmpty()) item { SectionTitle("Pohyby") }
            items(txs, key = { it.id }) { t ->
                TxRow(t, fin, s.decimalComma, perspective = id) { nav.navigate(Routes.txEdit(t.id)) }
            }
        }
    }
    if (adjust) AdjustBalanceDialog(account, fin) { adjust = false }
}

/** Zadáš skutečný zůstatek, aplikace dopočítá rozdíl a uloží ho jako „Oprava zůstatku“. */
@Composable
internal fun AdjustBalanceDialog(account: Account, fin: FinanceState, onSaved: () -> Unit = {}, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val current = fin.balance(account.id)
    var expr by remember { mutableStateOf(Money.toInput(current, account.currency, s.decimalComma)) }
    val ctx = rememberCalcContext()
    val eval = evaluateAmount(expr, account.currency, ctx)
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opravit zůstatek") },
        text = {
            Column {
                Text("Zadej skutečný zůstatek, rozdíl se uloží jako pohyb „Oprava zůstatku“.")
                AmountField(expr, { expr = it }, account.currency, "Skutečný zůstatek", allowNegative = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = eval.minor != null, onClick = {
                val diff = eval.minor!! - current
                if (diff == 0L) { onSaved(); onDismiss(); return@TextButton }
                scope.launch {
                    try {
                        val repo = container.finance
                        repo.saveTransaction(
                            Transaction(
                                alias = repo.suggestAlias("oprava_${account.alias}"),
                                kind = TxKind.ADJUSTMENT, accountId = account.id, amount = diff,
                                timestamp = System.currentTimeMillis(), title = "Oprava zůstatku", expression = expr,
                            ),
                            emptyList(),
                        )
                        onSaved()
                        onDismiss()
                    } catch (e: Exception) {
                        error = e.message
                    }
                }
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

// ---------------- Úprava účtu ----------------

@Composable
fun AccountEditScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    if (!fin.loaded) {
        AppScaffold(title = "Účet", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    AccountEditor(nav, fin, fin.accountById[id])
}

@Composable
private fun AccountEditor(nav: NavController, fin: FinanceState, existing: Account?) {
    val container = LocalContainer.current
    val repo = container.finance
    val s = rememberSettings()
    val rates = rememberRates()
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var alias by remember { mutableStateOf(existing?.alias ?: "") }
    var aliasEdited by remember { mutableStateOf(existing != null) }
    var typeId by remember { mutableStateOf(existing?.typeId ?: fin.types.firstOrNull()?.id ?: 0L) }
    var currency by remember { mutableStateOf(existing?.currency ?: s.defaultCurrency) }
    var icon by remember { mutableStateOf(existing?.icon) }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[(fin.accounts.size * 5) % Palette.colors.size]) }
    var initial by remember {
        mutableStateOf(
            existing?.let { it.initialExpression.ifBlank { Money.toInput(it.initialBalance, it.currency, s.decimalComma) } } ?: ""
        )
    }
    var inOverview by remember { mutableStateOf(existing?.inOverview ?: true) }
    var redBelow by remember { mutableStateOf(existing?.redBelow?.let { Money.toInput(it, existing.currency, s.decimalComma) } ?: "") }
    var greenAbove by remember { mutableStateOf(existing?.greenAbove?.let { Money.toInput(it, existing.currency, s.decimalComma) } ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var groupName by remember { mutableStateOf(existing?.groupName ?: "") }
    val fields = remember { mutableStateMapOf<String, String>().apply { existing?.fieldValues?.let { putAll(it) } } }
    var aliasError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(name) {
        if (!aliasEdited) alias = if (name.isBlank()) "" else repo.suggestAlias(name)
    }

    val ctx = rememberCalcContext()
    val initialEval = evaluateAmount(initial, currency, ctx)
    val type = fin.typeById[typeId]
    val currencies = (listOf(currency) + Currencies.common + (rates?.rates?.keys ?: emptySet())).distinct()

    AppScaffold(
        title = if (existing == null) "Nový účet" else "Upravit účet",
        onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                alias, { alias = it.trim(); aliasEdited = true; aliasError = null },
                label = { Text("ID pro výpočty") }, prefix = { Text("@") }, singleLine = true,
                isError = aliasError != null,
                supportingText = { Text(aliasError ?: "V poznámkách a výpočtech jako @$alias") },
                modifier = Modifier.fillMaxWidth(),
            )
            Dropdown(
                "Typ účtu", fin.types, type, { it.name }, { typeId = it.id },
                leading = { androidx.compose.material3.Icon(typeIcon(it.icon), null) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Ikona", style = MaterialTheme.typography.labelLarge)
            IconPicker(icon, { icon = it }, defaultIcon = typeIcon(type?.icon))
            type?.fields?.forEach { f ->
                if (f.kind == FieldKind.SELECT) {
                    val current = fields[f.key] ?: ""
                    val options = (listOf("") + f.options + current).distinct()
                    Dropdown(
                        f.label, options, current, { it.ifEmpty { "—" } }, { fields[f.key] = it },
                        Modifier.fillMaxWidth(),
                    )
                    return@forEach
                }
                OutlinedTextField(
                    fields[f.key] ?: "", { fields[f.key] = it },
                    label = { Text(f.label) }, singleLine = true,
                    placeholder = if (f.kind == FieldKind.DATE) ({ Text("d. m. rrrr") }) else null,
                    keyboardOptions = if (f.kind == FieldKind.NUMBER) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Dropdown("Měna", currencies, currency, { "$it (${Currencies.symbol(it)})" }, { currency = it }, Modifier.fillMaxWidth())
            AmountField(initial, { initial = it }, currency, "Počáteční zůstatek", allowNegative = true)
            Text("Barva", style = MaterialTheme.typography.labelLarge)
            ColorPicker(color) { color = it }
            SwitchRow("Zobrazit v přehledu a kalendáři", inOverview) { inOverview = it }
            Text("Barvy v kalendáři (nepovinné)", style = MaterialTheme.typography.labelLarge)
            AmountField(redBelow, { redBelow = it }, currency, "Červená pod", allowNegative = true, hint = "Prázdné = bez vlastní hranice")
            AmountField(greenAbove, { greenAbove = it }, currency, "Zelená nad", allowNegative = true, hint = "Mezi hranicemi přechod do oranžové")
            if (existing != null) SwitchRow("Archivovaný", archived) { archived = it }
            OutlinedTextField(groupName, { groupName = it }, label = { Text("Skupina (nepovinné)") }, singleLine = true,
                supportingText = { Text("Pro seskupení v seznamu účtů, např. Spoření nebo Rodina") }, modifier = Modifier.fillMaxWidth())
            val groups = fin.accounts.map { it.groupName }.filter { it.isNotBlank() && it != groupName.trim() }.distinct().sorted()
            if (groups.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEach { g -> androidx.compose.material3.SuggestionChip(onClick = { groupName = g }, label = { Text(g) }) }
            }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    error = when {
                        name.isBlank() -> "Vyplň název"
                        type == null -> "Vyber typ účtu"
                        alias.isBlank() -> "Vyplň ID"
                        initialEval.error != null -> "Počáteční zůstatek: ${initialEval.error}"
                        evaluateAmount(redBelow, currency, ctx).error != null ||
                            evaluateAmount(greenAbove, currency, ctx).error != null -> "Zkontroluj hranice barev"
                        else -> null
                    }
                    if (error != null) return@Button
                    val keys = type!!.fields.map { it.key }.toSet()
                    val acc = Account(
                        id = existing?.id ?: 0, alias = alias, name = name.trim(), typeId = typeId,
                        currency = currency, color = color, icon = icon, initialBalance = initialEval.minor ?: 0,
                        initialExpression = initial, inOverview = inOverview,
                        redBelow = evaluateAmount(redBelow, currency, ctx).minor,
                        greenAbove = evaluateAmount(greenAbove, currency, ctx).minor,
                        fieldValues = fields.filterKeys { it in keys }.filterValues { it.isNotBlank() },
                        note = note.trim(), archived = archived, groupName = groupName.trim(),
                        sortOrder = existing?.sortOrder ?: ((fin.accounts.maxOfOrNull { it.sortOrder } ?: 0) + 1), createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    )
                    scope.launch {
                        try {
                            repo.saveAccount(acc)
                            nav.popBackStack()
                        } catch (e: AliasTakenException) {
                            aliasError = e.message
                        } catch (e: IllegalArgumentException) {
                            aliasError = e.message
                        }
                    }
                },
            ) { Text("Uložit") }
        }
    }

    if (confirmDelete && existing != null) {
        val count = fin.transactions.count { it.accountId == existing.id || it.toAccountId == existing.id }
        ConfirmDialog(
            title = "Smazat účet?",
            text = "Smaže se účet „${existing.name}“" + (if (count > 0) " i s $count pohyby" else "") +
                ". Nejde to vrátit. Pokud ho jen nechceš vidět, zapni „Archivovaný“.",
            confirm = "Smazat",
            onConfirm = {
                scope.launch {
                    repo.deleteAccount(existing)
                    if (!nav.popBackStack(Routes.ACCOUNTS, inclusive = false)) {
                        nav.popBackStack(Routes.HOME, inclusive = false)
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        // Přepíná se klepnutím kamkoli na řádek, nejen na přepínač
        modifier = Modifier.clickable { onChange(!checked) },
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked, onChange) },
    )
}
