@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.AliasTakenException
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.DebtItem
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.data.Person
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.ColorPicker
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Součet položek dluhu v [currency] (dluhy kladně, splátky záporně) + měny bez kurzu. */
fun debtSum(items: List<DebtItem>, currency: String, rates: RateProvider): Pair<Long, List<String>> =
    cz.natsu.accountant.data.DebtMath.sum(items, currency, rates)

@Composable
fun DirectionSwitch(direction: DebtDirection, onChange: (DebtDirection) -> Unit, modifier: Modifier = Modifier) {
    val all = DebtDirection.entries
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        all.forEachIndexed { i, d ->
            SegmentedButton(
                selected = direction == d, onClick = { onChange(d) },
                shape = SegmentedButtonDefaults.itemShape(i, all.size),
            ) { Text(d.label) }
        }
    }
}

// ---------------- Seznam lidí ----------------

@Composable
fun PeopleScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val cur = s.defaultCurrency
    // po osobách: kdo poslal dopředu (záporný zůstatek), nesnižuje to, co dluží ostatní
    val owedPer = fin.debtItems.filter { it.direction == DebtDirection.OWED_TO_ME }.groupBy { it.personId }.values.map { debtSum(it, cur, rates) }
    val owedToMe = owedPer.sumOf { it.first.coerceAtLeast(0) }
    val m1 = owedPer.flatMap { it.second }
    val (iOwe, m2) = debtSum(fin.debtItems.filter { it.direction == DebtDirection.I_OWE }, cur, rates)
    val missing = (m1 + m2).distinct()
    var query by rememberSaveable { mutableStateOf("") }
    var state by rememberSaveable { mutableStateOf(0) } // 0 všichni, 1 dluží mi, 2 dlužím, 3 vyrovnáno
    var dueOnly by rememberSaveable { mutableStateOf(false) }
    var hideArchived by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val allTags = remember(fin.debtItems) { cz.natsu.accountant.data.Tags.parse(fin.debtItems.joinToString(",") { it.tags })
        .let { l -> l } }
    val today0 = java.time.LocalDate.now()
    val shownPersons = fin.persons.filter { p ->
        val its = fin.debtItems.filter { it.personId == p.id }
        val (a, _) = debtSum(its.filter { it.direction == DebtDirection.OWED_TO_ME }, cur, rates)
        val (b, _) = debtSum(its.filter { it.direction == DebtDirection.I_OWE }, cur, rates)
        (!hideArchived || !p.archived) &&
            when (state) { 1 -> a > 0; 2 -> b > 0; 3 -> a == 0L && b == 0L; else -> true } &&
            (!dueOnly || cz.natsu.accountant.data.DebtDue.entries(its, fin.debtItems, today0).any { it.state != cz.natsu.accountant.data.DebtDue.State.UPCOMING }) &&
            (tag == null || its.any { cz.natsu.accountant.data.Tags.has(it.tags, tag!!) }) &&
            cz.natsu.accountant.ui.matchesQuery(query, p.name, p.alias, p.note, its.joinToString(" ") { it.title + " " + it.tags + " " + it.note })
    }
    val active = cz.natsu.accountant.ui.activeCount(state != 0, dueOnly, hideArchived, tag != null)

    AppScaffold(
        title = "Lidé a dluhy",
        tab = true,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.debtExport()) }) {
                Icon(androidx.compose.material.icons.Icons.Default.Download, "Exportovat dluhy")
            }
            IconButton(onClick = { nav.navigate(Routes.history()) }) { Icon(Icons.Default.History, "Historie") }
        },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.personEdit()) }) { Icon(Icons.Default.PersonAdd, "Nová osoba") }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(Modifier.padding(16.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Dluží mi celkem", style = MaterialTheme.typography.labelLarge)
                            MoneyText(owedToMe, cur, s.decimalComma, color = IncomeColor,
                                style = MaterialTheme.typography.titleLarge)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text("Dlužím celkem", style = MaterialTheme.typography.labelLarge)
                            MoneyText(iOwe, cur, s.decimalComma, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    if (missing.isNotEmpty()) Text(
                        "Bez kurzu (nezapočteno): ${missing.joinToString()}",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
                    )
                }
            }
            if (fin.loaded && fin.persons.isEmpty()) item {
                Text("Zatím tu nikdo není. Přidej osobu tlačítkem dole.", Modifier.padding(16.dp))
            }
            if (fin.persons.isNotEmpty()) item {
                cz.natsu.accountant.ui.SearchFilterBar(query, { query = it }, "Hledá ve jménu, přezdívce a poznámce osoby i v názvech, poznámkách a štítcích jejích položek.", active,
                    { state = 0; dueOnly = false; hideArchived = false; tag = null },
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp)) {
                    Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        cz.natsu.accountant.ui.ChoiceChips(listOf(0, 1, 2, 3), state,
                            { listOf("Všichni", "Dluží mi", "Dlužím", "Vyrovnáno")[it] }, { state = it })
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            androidx.compose.material3.FilterChip(dueOnly, { dueOnly = !dueOnly }, label = { Text("Splatné dnes / po splatnosti") })
                            androidx.compose.material3.FilterChip(hideArchived, { hideArchived = !hideArchived }, label = { Text("Skrýt archiv") })
                        }
                        cz.natsu.accountant.ui.TagFilterChips(allTags, tag, { tag = it })
                    }
                }
            }
            if (query.isNotBlank() || active > 0) item { cz.natsu.accountant.ui.ResultCount(shownPersons.size, fin.persons.size) }
            items(shownPersons, key = { it.id }) { p ->
                val items = fin.debtItems.filter { it.personId == p.id }
                val (a, _) = debtSum(items.filter { it.direction == DebtDirection.OWED_TO_ME }, cur, rates)
                val (b, _) = debtSum(items.filter { it.direction == DebtDirection.I_OWE }, cur, rates)
                val due = cz.natsu.accountant.data.DebtDue.entries(items, fin.debtItems)
                val overdue = due.count { it.state == cz.natsu.accountant.data.DebtDue.State.OVERDUE }
                val today = due.count { it.state == cz.natsu.accountant.data.DebtDue.State.TODAY }
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.person(p.id)) },
                    colors = when {
                        overdue > 0 -> androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        today > 0 -> androidx.compose.material3.ListItemDefaults.colors(containerColor = DueTodayColor.copy(alpha = 0.25f))
                        else -> androidx.compose.material3.ListItemDefaults.colors()
                    },
                    leadingContent = { ColorDot(p.color, 16.dp) },
                    headlineContent = { Text(if (p.archived) "${p.name} (archiv)" else p.name) },
                    supportingContent = {
                        Text(buildList {
                            add("@${p.alias}")
                            if (overdue > 0) add("⚠ po splatnosti: $overdue")
                            if (today > 0) add("splatné dnes: $today")
                            if (overdue == 0 && today == 0) due.firstOrNull()?.let { add(cz.natsu.accountant.data.DebtDue.label(it)) }
                        }.joinToString(" · "))
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            if (a > 0L) MoneyText(a, cur, s.decimalComma, color = IncomeColor, prefix = "dluží mi ",
                                style = MaterialTheme.typography.bodyMedium)
                            // splátka přišla dřív než dluh (např. podíl na předplatném poslaný dopředu)
                            if (a < 0L) MoneyText(-a, cur, s.decimalComma, prefix = "zaplaceno dopředu ",
                                style = MaterialTheme.typography.bodyMedium)
                            if (b != 0L) MoneyText(b, cur, s.decimalComma, color = MaterialTheme.colorScheme.error,
                                prefix = "dlužím ", style = MaterialTheme.typography.bodyMedium)
                            if (a == 0L && b == 0L) Text("vyrovnáno", style = MaterialTheme.typography.bodyMedium)
                        }
                    },
                )
            }
        }
    }
}

// ---------------- Osoba ----------------

@Composable
fun PersonScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val person = fin.personById[id]
    val financeRepo = LocalContainer.current.finance
    val imports by remember { financeRepo.observeDebtImports() }.collectAsStateWithLifecycle(emptyList())
    val hasImports = imports.any { it.personId == id }
    if (person == null) {
        AppScaffold(title = "Osoba", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    var direction by rememberSaveable { mutableStateOf(DebtDirection.OWED_TO_ME) }
    val items = fin.debtItems.filter { it.personId == id && it.direction == direction }
    var iQuery by rememberSaveable { mutableStateOf("") }
    var iType by rememberSaveable { mutableStateOf(0) }
    var iStatus by rememberSaveable { mutableStateOf(0) }
    var iTag by rememberSaveable { mutableStateOf<String?>(null) }
    val itemTags = remember(items) { cz.natsu.accountant.data.Tags.parse(items.joinToString(",") { it.tags }) }
    val shownItems = items.filter { d ->
        val due = cz.natsu.accountant.data.DebtDue.entry(d, fin.debtItems)
        when (iType) { 1 -> !d.isRepayment; 2 -> d.isRepayment; else -> true } &&
            when (iStatus) {
                1 -> !d.isRepayment && !d.paid
                2 -> !d.isRepayment && d.paid
                3 -> due != null && due.state != cz.natsu.accountant.data.DebtDue.State.UPCOMING
                4 -> due != null
                else -> true
            } &&
            (iTag == null || cz.natsu.accountant.data.Tags.has(d.tags, iTag!!)) &&
            cz.natsu.accountant.ui.matchesQuery(iQuery, d.title, d.note, d.tags,
                Money.toInput(kotlin.math.abs(d.amount), d.currency, s.decimalComma))
    }
    val iActive = cz.natsu.accountant.ui.activeCount(iType != 0, iStatus != 0, iTag != null)
    val (sum, missing) = debtSum(items, s.defaultCurrency, rates)

    AppScaffold(
        title = person.name,
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { nav.navigate(Routes.history(personId = id)) }) { Icon(Icons.Default.History, "Historie") }
            IconButton(onClick = { nav.navigate(Routes.debtExport(id)) }) {
                Icon(androidx.compose.material.icons.Icons.Default.Download, "Exportovat dluhy")
            }
            // Už nějaký import byl → seznam importů (odtud i nový), jinak rovnou nový import
            IconButton(onClick = { nav.navigate(if (hasImports) Routes.personImports(id) else Routes.personImport(id)) }) {
                Icon(androidx.compose.material.icons.Icons.Default.FileUpload, if (hasImports) "Importy z CSV" else "Importovat z CSV")
            }
            IconButton(onClick = { nav.navigate(Routes.personEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") }
        },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.debtEdit(personId = id, direction = direction)) }) {
                Icon(Icons.Default.Add, "Nový dluh")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            item { DirectionSwitch(direction, { direction = it }, Modifier.padding(16.dp)) }
            item {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (direction == DebtDirection.OWED_TO_ME && sum < 0) "${person.name} má zaplaceno dopředu"
                            else if (direction == DebtDirection.OWED_TO_ME) "${person.name} mi dluží" else "Dlužím osobě ${person.name}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        MoneyText(
                            if (direction == DebtDirection.OWED_TO_ME && sum < 0) -sum else sum, s.defaultCurrency, s.decimalComma, style = MaterialTheme.typography.headlineMedium,
                            color = if (direction == DebtDirection.OWED_TO_ME) IncomeColor else MaterialTheme.colorScheme.error,
                        )
                        if (missing.isNotEmpty()) Text("Bez kurzu: ${missing.joinToString()}",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Text("@${person.alias} · v poznámkách vrací „dluží mně“ minus „dlužím já“",
                            style = MaterialTheme.typography.bodySmall)
                        if (person.note.isNotBlank()) Text(person.note)
                        val due = cz.natsu.accountant.data.DebtDue.entries(items, fin.debtItems)
                        val overdue = due.filter { it.state == cz.natsu.accountant.data.DebtDue.State.OVERDUE }
                        if (overdue.isNotEmpty()) Text(
                            "⚠ Po splatnosti: ${overdue.size} · zbývá " + overdue.groupBy { it.item.currency }
                                .map { (c, l) -> Money.format(l.sumOf { it.remaining }, c, s.decimalComma) }.joinToString(" + "),
                            color = MaterialTheme.colorScheme.error, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        )
                        due.firstOrNull { it.state != cz.natsu.accountant.data.DebtDue.State.OVERDUE }?.let { e ->
                            Text("Další očekávaná splátka: ${e.item.title} – " + Money.format(e.remaining, e.item.currency, s.decimalComma) +
                                ", " + cz.natsu.accountant.data.DebtDue.label(e))
                        }
                        OutlinedButton(onClick = {
                            nav.navigate(Routes.debtEdit(personId = id, direction = direction, repayment = true))
                        }) { Text("Zapsat splátku") }
                    }
                }
            }
            if (items.isEmpty()) item { Text("Žádné položky.", Modifier.padding(16.dp)) }
            else {
                item { SectionTitle("Položky") }
                item {
                    cz.natsu.accountant.ui.SearchFilterBar(iQuery, { iQuery = it }, "Hledá v názvu, poznámce, štítcích a částce položky.", iActive,
                        { iType = 0; iStatus = 0; iTag = null },
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
                        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            cz.natsu.accountant.ui.ChoiceChips(listOf(0, 1, 2), iType, { listOf("Vše", "Dluhy", "Splátky")[it] }, { iType = it })
                            cz.natsu.accountant.ui.ChoiceChips(listOf(0, 1, 2, 3, 4), iStatus,
                                { listOf("Jakékoli", "Nezaplacené", "Zaplacené", "Po splatnosti / dnes", "S očekávanou splátkou")[it] },
                                { iStatus = it })
                            cz.natsu.accountant.ui.TagFilterChips(itemTags, iTag, { iTag = it })
                        }
                    }
                }
                if (iQuery.isNotBlank() || iActive > 0) item {
                    cz.natsu.accountant.ui.ResultCount(shownItems.size, items.size,
                        shownItems.groupBy { it.currency }.map { (c, l) -> "součet " + Money.format(l.sumOf { it.amount }, c, s.decimalComma) }
                            .joinToString(" · "))
                }
                if (shownItems.isEmpty()) item { Text("Nic neodpovídá hledání a filtrům.", Modifier.padding(16.dp)) }
            }
            items(shownItems, key = { it.id }) { d -> DebtRow(d, fin, s.decimalComma) { nav.navigate(Routes.debt(d.id)) } }
        }
    }
}

@Composable
fun DebtRow(d: DebtItem, fin: FinanceState, decimalComma: Boolean, showPerson: Boolean = false, onClick: () -> Unit) {
    val related = d.relatedItemId?.let { fin.debtItemById[it] }
    val due = cz.natsu.accountant.data.DebtDue.entry(d, fin.debtItems)
    val info = buildList {
        if (showPerson) fin.personById[d.personId]?.let { add(it.name) }
        add(formatDate(d.timestamp))
        if (d.isRepayment) add(if (related != null) "splátka k: ${related.title}" else "splátka")
        if (d.paid) add("✓ zaplaceno")
        due?.let { add(cz.natsu.accountant.data.DebtDue.label(it)) }
    }
    // Zvýraznění: splatné dnes = oranžová, po splatnosti = červená
    val highlight = when (due?.state) {
        cz.natsu.accountant.data.DebtDue.State.OVERDUE -> MaterialTheme.colorScheme.errorContainer
        cz.natsu.accountant.data.DebtDue.State.TODAY -> DueTodayColor.copy(alpha = 0.25f)
        else -> null
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = if (highlight != null) androidx.compose.material3.ListItemDefaults.colors(containerColor = highlight)
            else androidx.compose.material3.ListItemDefaults.colors(),
        headlineContent = { Text(d.title) },
        supportingContent = {
            Column {
                Text(info.joinToString(" · "), color = when (due?.state) {
                    cz.natsu.accountant.data.DebtDue.State.OVERDUE -> MaterialTheme.colorScheme.error
                    else -> androidx.compose.ui.graphics.Color.Unspecified
                })
                cz.natsu.accountant.ui.TagLine(d.tags)
            }
        },
        trailingContent = {
            // Dluh červeně, splátka (a dluh označený jako zaplacený) zeleně
            MoneyText(
                d.amount, d.currency, decimalComma, prefix = if (d.amount > 0) "+" else "",
                color = if (d.isRepayment || d.paid) IncomeColor else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/** Oranžová pro „splatné dnes“. */
val DueTodayColor = androidx.compose.ui.graphics.Color(0xFFF59E0B)

// ---------------- Úprava osoby ----------------

@Composable
fun PersonEditScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    if (!fin.loaded) {
        AppScaffold(title = "Osoba", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val existing = fin.personById[id]
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var alias by remember { mutableStateOf(existing?.alias ?: "") }
    var aliasEdited by remember { mutableStateOf(existing != null) }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[(fin.persons.size * 7) % Palette.colors.size]) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(name) { if (!aliasEdited) alias = if (name.isBlank()) "" else repo.suggestAlias(name) }

    AppScaffold(
        title = if (existing == null) "Nová osoba" else "Upravit osobu",
        onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Jméno") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                alias, { alias = it.trim(); aliasEdited = true }, label = { Text("ID pro výpočty") },
                prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("Barva", style = MaterialTheme.typography.labelLarge)
            ColorPicker(color) { color = it }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) SwitchRow("Archivovaná", archived) { archived = it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                if (name.isBlank()) { error = "Vyplň jméno"; return@Button }
                if (alias.isBlank()) { error = "Vyplň ID"; return@Button }
                scope.launch {
                    try {
                        repo.savePerson(
                            Person(id = existing?.id ?: 0, alias = alias, name = name.trim(), color = color,
                                note = note.trim(), archived = archived, createdAt = existing?.createdAt ?: System.currentTimeMillis())
                        )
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
        val count = fin.debtItems.count { it.personId == existing.id }
        ConfirmDialog(
            "Smazat osobu?",
            "Smaže se „${existing.name}“" + (if (count > 0) " i s $count položkami dluhů a celou historií" else "") +
                ". Nejde to vrátit. Pokud ji jen nechceš vidět, zapni „Archivovaná“.",
            "Smazat",
            {
                scope.launch {
                    repo.deletePerson(existing)
                    nav.popBackStack(Routes.PEOPLE, inclusive = false)
                }
            },
            { confirmDelete = false },
        )
    }
}
