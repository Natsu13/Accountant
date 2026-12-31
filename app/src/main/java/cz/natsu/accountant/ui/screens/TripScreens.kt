@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.DashboardWidget
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.data.Tags
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.Trip
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.DebtItem
import cz.natsu.accountant.data.DebtSubItem
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.data.TripDebts
import cz.natsu.accountant.data.TripMoney
import cz.natsu.accountant.data.TripSettlement
import cz.natsu.accountant.data.TripProgress
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.data.TripState
import cz.natsu.accountant.data.TripTiles
import cz.natsu.accountant.data.Trips
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.ColorPicker
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** null = ještě se načítá. */
@Composable
internal fun loadTrips(): List<Trip>? =
    LocalContainer.current.db.trips().let { dao -> remember(dao) { dao.observeAll() } }.collectAsStateWithLifecycle(null).value

@Composable
internal fun rememberTrips(): List<Trip> = loadTrips().orEmpty()

/** Utraceno z rozpočtu, pruh, zbytek a kolik jde utratit na den. */
@Composable
private fun TripSummary(p: TripProgress, dc: Boolean, today: LocalDate, debts: TripDebts? = null, detail: Boolean = false) {
    val x = TripTiles(p, rememberRates() ?: NoRates, dc, today, debts)
    val f = x.left()
    val t = p.trip
    val cs = MaterialTheme.colorScheme
    val over = f.bad
    val dates = Trips.dates(p, today)
    if (dates.isNotEmpty()) Text(dates, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    if (p.budget != null) {
        LinearProgressIndicator(
            progress = { p.ratio.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = if (over) cs.error else Color(t.color), trackColor = cs.surfaceContainerHighest, strokeCap = StrokeCap.Round,
            gapSize = 0.dp, drawStopIndicator = {},
        )
        Row {
            Text(listOfNotNull(f.title, f.main, f.local).joinToString(" "), Modifier.weight(1f),
                fontWeight = FontWeight.Medium, color = if (over) cs.error else cs.onSurface)
            Text("${(p.ratio * 100).toInt()} %", color = if (over) cs.error else cs.onSurfaceVariant)
        }
        // v detailu je každá měna na svém řádku
        val purses = if (detail) x.purses() else emptyList()
        f.lines.filter { purses.isEmpty() || !it.startsWith("Po měnách") }.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        purses.forEach { (text, bad) -> Text(text, style = MaterialTheme.typography.bodyMedium, color = if (bad) cs.error else cs.onSurface) }
    } else {
        Text(listOfNotNull(f.title, f.main, f.local).joinToString(" "), fontWeight = FontWeight.Medium)
        f.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
    }
    if (p.missingBudget.isNotEmpty()) Text("Do rozpočtu se nezapočítalo, chybí kurz: ${p.missingBudget.joinToString()}. Stáhni kurzy měn.",
        style = MaterialTheme.typography.bodySmall, color = cs.error)
    if (p.missingRates > 0) Text("Bez kurzu se nezapočítalo pohybů: ${p.missingRates}. Stáhni kurzy měn.",
        style = MaterialTheme.typography.bodySmall, color = cs.error)
}

@Composable
fun TripsScreen(nav: NavController) {
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    val rates = rememberRates() ?: NoRates
    val trips = loadTrips()
    val t = today()
    AppScaffold(
        title = "Výlety a projekty", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.tripEdit()) }) { Icon(Icons.Default.Add, "Nový výlet") } },
    ) { padding ->
        if (!fin.loaded || trips == null) { Loading(); return@AppScaffold }
        val list = remember(trips, fin, rates, t) { Trips.sort(trips.map { Trips.progress(it, fin, rates, t) }) }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.isEmpty()) item {
                Text("Zatím nic. Přidej třeba „Chorvatsko 2027“ s rozpočtem v eurech: během cesty uvidíš, kolik zbývá, a na konci, za co to bylo. " +
                    "Hodí se i na rekonstrukci nebo svatbu.", style = MaterialTheme.typography.bodyMedium)
            }
            items(list, key = { it.trip.id }) { p ->
                Card(onClick = { nav.navigate(Routes.trip(p.trip.id)) },
                    modifier = Modifier.fillMaxWidth().alpha(if (p.trip.archived || p.state == TripState.DONE) 0.7f else 1f)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ColorDot(p.trip.color, 10.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(p.trip.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TripSummary(p, dc, t)
                        if (p.trip.archived) Text("Archivováno", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun TripScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    val rates = rememberRates() ?: NoRates
    val trip = loadTrips()?.firstOrNull { it.id == id }
    val scope = rememberCoroutineScope()
    val repo = LocalContainer.current.finance
    val dashboard = LocalContainer.current.db.dashboard()
    val widgets by remember { dashboard.observeAll() }.collectAsStateWithLifecycle(emptyList())
    val board = widgets.firstOrNull { it.tripId == id && it.type.trip }?.board
    fun openBoard(t: Trip) {
        scope.launch {
            val name = board ?: run {
                val taken = DashboardWidget.boards(widgets).map { it.lowercase() }
                val free = (listOf(t.name) + (2..99).map { "${t.name} $it" }).first { it.lowercase() !in taken }
                val start = (widgets.maxOfOrNull { it.sortOrder } ?: -1) + 1
                dashboard.insertAll(TripTiles.board(t, free, repo.state.value.accounts).mapIndexed { i, w -> w.copy(sortOrder = start + i) })
                free
            }
            requestedBoard.value = name
            nav.popBackStack(Routes.HOME, false)
        }
    }
    val t = today()
    fun addTag(list: List<Transaction>, tag: String) {
        scope.launch { for (x in list) repo.saveTransaction(x.copy(tags = Tags.join(listOf(x.tags, tag))), repo.items(x.id)) }
    }
    fun addDebts(list: List<DebtItem>, tag: String) {
        scope.launch { for (i in list) repo.saveDebtItem(i.copy(tags = Tags.join(listOf(i.tags, tag))), repo.subItems(i.id)) }
    }
    var choosingPerson by remember { mutableStateOf(false) }
    if (choosingPerson) androidx.compose.material3.AlertDialog(
        onDismissRequest = { choosingPerson = false },
        title = { Text("Kdo ti dluží?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                fin.persons.filter { !it.archived }.sortedBy { it.name.lowercase() }.forEach { who ->
                    Row(Modifier.fillMaxWidth().clickable { choosingPerson = false; nav.navigate(Routes.debtEdit(personId = who.id, tripId = id)) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(who.color, 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(who.name)
                    }
                }
            }
        },
        confirmButton = { BtnTextIcon(Icons.Default.PersonAdd, "Nová osoba") { choosingPerson = false; nav.navigate(Routes.personEdit()) } },
        dismissButton = { BtnTextIcon(Icons.Default.Close, "Zrušit") { choosingPerson = false } },
    )
    AppScaffold(
        title = trip?.name ?: "Výlet", onBack = { nav.popBackStack() },
        actions = { IconButton(onClick = { nav.navigate(Routes.tripEdit(id)) }) { Icon(Icons.Default.Edit, "Upravit") } },
    ) { padding ->
        if (!fin.loaded || trip == null) { Loading(); return@AppScaffold }
        val p = remember(trip, fin, rates, t) { Trips.progress(trip, fin, rates, t) }
        val d = remember(trip, fin, rates) { TripDebts.build(trip, fin, rates) }
        val x = TripTiles(p, rates, dc, t, d)
        // výdaje výletu i označené směny a výběry
        val payTotal = rememberPayRateTotal(remember(trip, fin.transactions) { fin.transactions.filter { it.kind != TxKind.ADJUSTMENT && Tags.has(it.tags, trip.tag) } }, fin, trip.currency, dc)
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        TripSummary(p, dc, t, d, detail = true)
                        payTotal?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text("Štítek: ${trip.tag}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (trip.note.isNotBlank()) Text(trip.note, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                        ActionButton(Icons.Default.Dashboard, if (board == null) "Vytvořit přehled" else "Otevřít přehled",
                            Modifier.fillMaxWidth().padding(top = 12.dp), primary = false) { openBoard(trip) }
                    }
                }
            }
            if (p.categories.isNotEmpty()) {
                item { SectionTitle("Za co") }
                items(p.categories, key = { "c${it.categoryId}" }) { c -> TripCategoryRow(c.categoryId, c.amount, p, fin, dc) }
            }
            item {
                SectionTitle("Kdo mi dluží")
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(Icons.Default.Add, "Přidat dluh", Modifier.weight(1f), primary = false) { choosingPerson = true }
                    if (d.groups.isNotEmpty()) ActionButton(Icons.Default.Share, "Vyúčtování", Modifier.weight(1f), primary = false) {
                        nav.navigate(Routes.tripSettle(id, d.groups.first().person.id))
                    }
                }
                if (d.groups.isEmpty()) Text("Zatím nikdo. Patří sem dluhy se štítkem „${trip.tag}“ a z rozdělených účtenek výletu.", Modifier.padding(16.dp, 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d.missingRates > 0) Text("Bez kurzu se nezapočítalo: ${d.missingRates}", Modifier.padding(16.dp, 4.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            d.groups.forEach { g ->
                item(key = "g${g.person.id}${g.direction}") {
                    val f = x.debt(g)
                    Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.tripSettle(id, g.person.id)) }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(g.person.color, 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.person.name + if (g.direction == DebtDirection.I_OWE) " (dlužím já)" else "", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            f.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (g.remaining == 0L) f.title else "${f.title} ${f.main}", color = if (f.bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            if (g.remaining != 0L) f.local?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                items(g.rows, key = { "d${it.item.id}" }) { r -> Column(Modifier.padding(start = 24.dp)) { DebtRow(r.item, fin, dc) { nav.navigate(Routes.debt(r.item.id)) } } }
            }
            if (d.candidates.isNotEmpty()) {
                item {
                    SectionTitle("Dluhy v termínu mimo výlet (${d.candidates.size})")
                    if (d.candidates.size > 1) ActionButton(Icons.Default.Add, "Přidat všechny", Modifier.fillMaxWidth().padding(horizontal = 16.dp), primary = false) {
                        addDebts(d.candidates, trip.tag)
                    }
                }
                items(d.candidates, key = { "e${it.id}" }) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { DebtRow(i, fin, dc, showPerson = true) { nav.navigate(Routes.debt(i.id)) } }
                        IconButton(onClick = { addDebts(listOf(i), trip.tag) }) { Icon(Icons.Default.Add, "Přidat do výletu") }
                    }
                }
            }
            if (p.candidates.isNotEmpty()) {
                item {
                    SectionTitle("V termínu bez štítku (${p.candidates.size})")
                    if (p.candidates.size > 1) ActionButton(Icons.Default.Add, "Přidat všechny", Modifier.fillMaxWidth().padding(horizontal = 16.dp), primary = false) {
                        addTag(p.candidates, trip.tag)
                    }
                }
                items(p.candidates, key = { "n${it.id}" }) { x ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { TxRow(x, fin, dc) { nav.navigate(Routes.txEdit(x.id)) } }
                        IconButton(onClick = { addTag(listOf(x), trip.tag) }) { Icon(Icons.Default.Add, "Přidat do výletu") }
                    }
                }
            }
            item { SectionTitle("Pohyby (${p.transactions.size})") }
            if (p.transactions.isEmpty()) item {
                Text("Zatím žádný. Počítají se výdaje a příjmy se štítkem „${trip.tag}“.", Modifier.padding(16.dp, 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(p.transactions, key = { "t${it.id}" }) { x -> TxRow(x, fin, dc) { nav.navigate(Routes.txEdit(x.id)) } }
        }
    }
}

@Composable
private fun TripCategoryRow(categoryId: Long?, amount: Long, p: TripProgress, fin: FinanceState, dc: Boolean) {
    val c = categoryId?.let { fin.categoryById[it] }
    val total = p.categories.sumOf { it.amount }.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(16.dp, 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(c?.color ?: 0xFF9E9E9E.toInt(), 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(c?.name ?: "Bez kategorie", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${amount * 100 / total} %", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Money.format(amount, p.trip.currency, dc))
        }
    }
}

/** Rozepsané další peníze k rozpočtu. */
private data class ExtraRow(val amount: String = "", val currency: String, val label: String = "")

@Composable
fun TripEditScreen(nav: NavController, id: Long) {
    val s = rememberSettings()
    val trips = loadTrips()
    val dao = LocalContainer.current.db.trips()
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    val existing = trips?.firstOrNull { it.id == id }
    if (trips == null || id > 0 && existing == null) { AppScaffold(title = "Výlet", onBack = { nav.popBackStack() }) { Loading() }; return }
    val zone = ZoneId.systemDefault()
    fun millis(day: Long?, default: LocalDate) = (day?.let(LocalDate::ofEpochDay) ?: default).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var tag by remember { mutableStateOf(existing?.tag ?: "") }
    // dokud ho uživatel nezmění, je štítek stejný jako název
    var tagTouched by remember { mutableStateOf(existing != null) }
    var currency by remember { mutableStateOf(existing?.currency ?: s.defaultCurrency) }
    var budget by remember { mutableStateOf(existing?.budget?.let { Money.toInput(it, existing.currency, s.decimalComma) } ?: "") }
    var local by remember { mutableStateOf(existing?.local) }
    val extra = remember { mutableStateListOf<ExtraRow>().apply { addAll(TripMoney.parse(existing?.budgetExtra).map { ExtraRow(Money.toInput(it.amount, it.currency, s.decimalComma), it.currency, it.label) }) } }
    /** null = neplatná částka; prázdné řádky se přeskočí. */
    fun extraMoney() = extra.filter { it.amount.isNotBlank() }.map { x -> evaluateAmount(x.amount, x.currency, ctx).minor?.takeIf { it > 0 }?.let { TripMoney(it, x.currency, x.label.trim()) } }
    var rate by remember { mutableStateOf(existing?.let { t -> t.local?.let { Trips.rateInput(t.localRate, it, s.decimalComma) } } ?: "") }
    val currencies = (Currencies.common + s.defaultCurrency + currency + (rememberRates()?.rates?.keys?.sorted() ?: emptyList())).distinct()
    var hasDates by remember { mutableStateOf(existing?.startDay != null || existing == null) }
    var start by remember { mutableStateOf(millis(existing?.startDay, LocalDate.now())) }
    var end by remember { mutableStateOf(millis(existing?.endDay, LocalDate.now().plusDays(6))) }
    var autoTag by remember { mutableStateOf(existing?.autoTag ?: true) }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[(trips.size + 5) % Palette.colors.size]) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    AppScaffold(
        title = if (existing == null) "Nový výlet nebo projekt" else "Upravit výlet", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it; if (!tagTouched) tag = Trips.cleanTag(it) }, label = { Text("Název (např. Chorvatsko 2027)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tag, { tag = it; tagTouched = true }, label = { Text("Štítek") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Do výletu se počítají pohyby s tímhle štítkem.") })
            AmountField(budget, { budget = it }, currency, "Rozpočet (nepovinný)", Modifier.fillMaxWidth(), hint = "",
                currencies = currencies, onCurrency = { if (it != currency) rate = ""; currency = it })
            extra.forEachIndexed { i, x ->
                AmountField(x.amount, { extra[i] = x.copy(amount = it) }, x.currency, "Další peníze", Modifier.fillMaxWidth(), hint = "",
                    currencies = currencies, onCurrency = { extra[i] = x.copy(currency = it) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(x.label, { extra[i] = x.copy(label = it.take(40)) }, Modifier.weight(1f), label = { Text("Kde jsou (třeba hotovost)") }, singleLine = true)
                    IconButton({ extra.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat další peníze") }
                }
            }
            BtnTextIcon(Icons.Default.Add, "Přidat další peníze") {
                extra.add(ExtraRow(currency = local?.takeIf { it != currency } ?: currency))
            }
            if (extra.isNotEmpty()) {
                val abroad = local?.takeIf { it != currency }
                val parts = extraMoney()
                val draft = Trip(name = "", tag = "", color = 0, currency = currency, budget = evaluateAmount(budget, currency, ctx).minor?.takeIf { it > 0 },
                    localCurrency = abroad, localRate = abroad?.let { Trips.parseRate(rate, it) }, budgetExtra = TripMoney.text(parts.filterNotNull()))
                val sum = Trips.progress(draft, FinanceState(), rememberRates() ?: NoRates)
                Text("Celkem ${Money.format(sum.budget ?: 0, currency, s.decimalComma)}" + if (sum.missingBudget.isEmpty()) "" else " (chybí kurz ${sum.missingBudget.joinToString()})", fontWeight = FontWeight.Medium)
                Text("Uvidíš, kolik zbývá v každé měně. Platby se poznají podle měny účtu. Směně mezi měnami dej štítek výletu, peníze se pak přesunou.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Dropdown("Měna v cílové zemi", listOf("") + (currencies + listOfNotNull(local)).distinct().filter { it != currency },
                local?.takeIf { it != currency } ?: "", { it.ifEmpty { "Stejná jako rozpočet" } }, { v -> if (v != local) rate = ""; local = v.ifEmpty { null } }, Modifier.fillMaxWidth())
            local?.takeIf { it != currency }?.let { l ->
                OutlinedTextField(rate, { rate = it }, label = { Text("Vlastní kurz (nepovinný)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    prefix = { Text("${Currencies.rateUnit(l, true)} $l = ") }, suffix = { Text(currency) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    supportingText = { Text("Třeba ze směnárny. Prázdné = dnešní kurz ČNB.") })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Termín", Modifier.weight(1f))
                Switch(hasDates, { hasDates = it })
            }
            if (hasDates) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(start, { start = it; if (end < it) end = it }, Modifier.weight(1f), label = "Od")
                    DateField(end, { end = it }, Modifier.weight(1f), label = "Do")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Štítek přidávat sám")
                        Text("Dostane ho každý nový výdaj v termínu, i z oznámení banky. Pravidelné platby z plánů ne.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(autoTag, { autoTag = it }, Modifier.padding(start = 12.dp))
                }
            }
            Text("Barva", style = MaterialTheme.typography.labelLarge)
            ColorPicker(color) { color = it }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Archivovat", Modifier.weight(1f))
                Switch(archived, { archived = it })
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            ActionButton(Icons.Default.Save, "Uložit", Modifier.fillMaxWidth()) {
                val b = if (budget.isBlank()) null else evaluateAmount(budget, currency, ctx).minor
                val cleaned = Trips.cleanTag(tag)
                val abroad = local?.takeIf { it != currency }
                val own = abroad?.let { Trips.parseRate(rate, it) }
                error = when {
                    name.isBlank() -> "Vyplň název"
                    cleaned.isEmpty() -> "Vyplň štítek"
                    trips.any { it.id != id && it.tag.equals(cleaned, ignoreCase = true) } -> "Tenhle štítek už má jiný výlet"
                    budget.isNotBlank() && (b == null || b <= 0) -> "Rozpočet není platná částka"
                    extraMoney().any { it == null } -> "Další peníze nejsou platná částka"
                    abroad != null && rate.isNotBlank() && own == null -> "Vlastní kurz není platné číslo"
                    hasDates && end < start -> "Konec je dřív než začátek"
                    else -> null
                }
                if (error != null) return@ActionButton
                val t = Trip(
                    id = existing?.id ?: 0, name = name.trim(), tag = cleaned, budget = b, currency = currency,
                    startDay = if (hasDates) day(start) else null, endDay = if (hasDates) day(end) else null, autoTag = hasDates && autoTag,
                    color = color, note = note.trim(), archived = archived, localCurrency = abroad, localRate = own, createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    budgetExtra = TripMoney.text(extraMoney().filterNotNull()),
                )
                scope.launch { if (existing == null) dao.insert(t) else dao.update(t); nav.popBackStack() }
            }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat výlet?", "„${existing.name}“ se smaže. Pohyby i jejich štítky zůstanou.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack(Routes.TRIPS, false) || nav.popBackStack() } }, { confirmDelete = false })
}

@Composable
private fun BtnTextIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick) { Icon(icon, null, Modifier.width(18.dp)); Spacer(Modifier.width(6.dp)); Text(label) }
}

/** Vyúčtování výletu pro jednoho člověka: náhled a odeslání jako PDF nebo webová stránka. */
@Composable
fun TripSettleScreen(nav: NavController, id: Long, personId: Long) {
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    val rates = rememberRates() ?: NoRates
    val trip = loadTrips()?.firstOrNull { it.id == id }
    val repo = LocalContainer.current.finance
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    if (!fin.loaded || trip == null) { AppScaffold(title = "Vyúčtování", onBack = { nav.popBackStack() }) { Loading() }; return }
    val d = remember(trip, fin, rates) { TripDebts.build(trip, fin, rates) }
    val people = d.groups.map { it.person }.distinctBy { it.id }
    var who by remember { mutableStateOf(personId) }
    val person = people.firstOrNull { it.id == who } ?: people.firstOrNull()
    if (person == null) {
        AppScaffold(title = "Vyúčtování", onBack = { nav.popBackStack() }) { Text("Výlet nemá žádné dluhy.", Modifier.padding(it).padding(16.dp)) }
        return
    }
    var subItems by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf(false) }
    var accountId by remember { mutableStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    var sub by remember { mutableStateOf<Map<Long, List<DebtSubItem>>>(emptyMap()) }
    androidx.compose.runtime.LaunchedEffect(fin.debtItems) { sub = repo.allDebtSubItems() }
    val payable = remember(fin.accounts, fin.types) { PaymentAccounts.list(fin.accounts, fin.types).filter { it.second.iban.isNotBlank() } }
    val pay = payable.firstOrNull { it.first.id == accountId }
    val qr = pay?.let { (a, info) -> TripSettlement.qrText(trip, d, person, a, info, rates) }
    val html = remember(trip, d, person, sub, rates, subItems, notes, qr, dc) {
        TripSettlement.html(trip, d, person, sub, rates, TripSettlement.Options(subItems, notes, dc, if (qr != null) pay!!.second.text else "", InvoicePdf.qrDataUri(qr)))
    }
    fun send(pdf: Boolean) {
        scope.launch {
            val f = InvoicePdf.exportFile(context, TripSettlement.fileName(trip, person, if (pdf) "pdf" else "html"))
            val error = if (pdf) InvoicePdf.toPdf(context, html, f) else runCatching { f.writeText(html) }.exceptionOrNull()?.message
            if (error != null) message = "Soubor se nepodařilo vytvořit: $error"
            else InvoicePdf.share(context, f, "Vyúčtování – ${trip.name}", if (pdf) "application/pdf" else "text/html")
        }
    }
    AppScaffold(title = "Vyúčtování – ${trip.name}", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Dropdown("Pro koho", people.map { it.id }, person.id, { p -> people.first { it.id == p }.name }, { who = it }, Modifier.fillMaxWidth())
            if (payable.isNotEmpty()) Dropdown("QR platba na účet", listOf(0L) + payable.map { it.first.id }, accountId,
                { a -> payable.firstOrNull { it.first.id == a }?.first?.name ?: "Bez QR platby" }, { accountId = it }, Modifier.fillMaxWidth())
            if (pay != null && qr == null) Text("Není co zaplatit nebo chybí kurz, QR platba se nepřidá.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(subItems, { subItems = !subItems }, label = { Text("Rozpis položek") })
                androidx.compose.material3.FilterChip(notes, { notes = !notes }, label = { Text("Poznámky") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(Icons.Default.Share, "Poslat PDF", Modifier.weight(1f)) { send(true) }
                ActionButton(Icons.Default.OpenInBrowser, "Poslat stránku", Modifier.weight(1f), primary = false) { send(false) }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            HtmlPreview(html, Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp))
        }
    }
}
