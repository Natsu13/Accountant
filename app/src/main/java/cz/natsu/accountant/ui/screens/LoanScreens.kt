@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun LoansScreen(nav: NavController) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    var change by remember { mutableStateOf<Loan?>(null) }
    var whatIf by remember { mutableStateOf<Loan?>(null) }
    var removing by remember { mutableStateOf<LoanEvent?>(null) }
    AppScaffold(
        title = "Půjčky a hypotéka", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.loanEdit()) }) { Icon(Icons.Default.Add, "Nová půjčka") } },
    ) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val t = today()
        val list = remember(fin.loans, fin.loanEvents, t) { fin.loans.map { Loans.status(it, fin.loanEvents, t) } }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.isEmpty()) item {
                Text("Zatím žádná půjčka. Přidej hypotéku nebo úvěr: stačí zbývající dluh, úrok a splátka. Uvidíš, kolik ještě dlužíš, " +
                    "kolik ze splátky je úrok a co udělá mimořádná splátka.")
            }
            items(list, key = { it.loan.id }) { s ->
                val l = s.loan
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.loanEdit(l.id)) }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ColorDot(l.color, 10.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(l.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${(s.ratio * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (s.done) "Splaceno 🎉" else "Zbývá ${Money.format(s.balance, l.currency, dc)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(progress = { s.ratio.toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = Color(l.color), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {})
                        Loans.rows(s, dc).forEach { (a, b) -> FactRow(a, b) }
                        fin.loanEvents.filter { it.loanId == l.id }.forEach { e ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${Loans.date(e.day)}  ${Loans.eventText(l, e, dc)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                IconButton({ removing = e }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Smazat změnu", Modifier.size(18.dp)) }
                            }
                        }
                        if (l.archived) Text("Archivováno", style = MaterialTheme.typography.labelSmall)
                        if (!s.done && !l.archived) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton(Icons.Default.Add, "Změna", Modifier.weight(1f)) { change = l }
                            ActionButton(Icons.Default.Calculate, "Co když", Modifier.weight(1f), primary = false) { whatIf = l }
                        }
                    }
                }
            }
        }
    }
    change?.let { l -> LoanChangeDialog(l) { change = null } }
    whatIf?.let { l -> WhatIfDialog(l, fin.loanEvents, dc) { whatIf = null } }
    removing?.let { e -> ConfirmDialog("Smazat změnu?", "Zbývající dluh se spočítá znovu bez ní.", "Smazat", { scope.launch { container.db.evidence().delete(e) } }, { removing = null }) }
}

@Composable
private fun LoanChangeDialog(l: Loan, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    var date by remember { mutableStateOf(System.currentTimeMillis()) }
    var amount by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("") }
    var payment by remember { mutableStateOf("") }
    val a = if (amount.isBlank()) 0L else evaluateAmount(amount, l.currency, ctx).minor
    val r = Loans.parse(rate)
    val p = if (payment.isBlank()) null else evaluateAmount(payment, l.currency, ctx).minor
    val ok = a != null && a >= 0 && (rate.isBlank() || r != null) && (payment.isBlank() || (p != null && p > 0)) &&
        (a > 0 || r != null || p != null) && millisToDay(date) >= l.startDate
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Změna půjčky") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vyplň jen to, co se změnilo. Třeba po konci fixace novou sazbu a splátku.", style = MaterialTheme.typography.bodySmall)
                DateField(date, { date = it }, Modifier.fillMaxWidth(), label = "Od kdy")
                AmountField(amount, { amount = it }, l.currency, "Mimořádná splátka", Modifier.fillMaxWidth(), hint = "Navíc k běžné splátce")
                OutlinedTextField(rate, { rate = it }, label = { Text("Nová sazba (% ročně)") }, singleLine = true, isError = rate.isNotBlank() && r == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                AmountField(payment, { payment = it }, l.currency, "Nová měsíční splátka", Modifier.fillMaxWidth(), hint = "Prázdné = stejná jako dosud")
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = {
            scope.launch { container.db.evidence().insert(LoanEvent(loanId = l.id, day = millisToDay(date), amount = a!!, rate = r, payment = p)); onDismiss() }
        }) { Text("Uložit") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}

@Composable
private fun WhatIfDialog(l: Loan, events: List<LoanEvent>, dc: Boolean, onDismiss: () -> Unit) {
    val ctx = rememberCalcContext()
    var extra by remember { mutableStateOf("") }
    var more by remember { mutableStateOf("") }
    fun v(s: String) = if (s.isBlank()) 0L else evaluateAmount(s, l.currency, ctx).minor?.takeIf { it >= 0 }
    val a = v(extra); val b = v(more)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Co když zaplatím víc?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(extra, { extra = it }, l.currency, "Jednorázově dnes", Modifier.fillMaxWidth(), hint = "Mimořádná splátka")
                AmountField(more, { more = it }, l.currency, "Měsíčně navíc", Modifier.fillMaxWidth(), hint = "O kolik zvýšit splátku")
                if (a != null && b != null && (a > 0 || b > 0)) Text(remember(a, b, l, events) { Loans.whatIfText(l, Loans.whatIf(l, events, a, b), dc) },
                    style = MaterialTheme.typography.titleSmall)
                Text("Nic se neuloží. Poplatek banky za předčasné splacení tu započítaný není.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Zavřít") } },
    )
}

@Composable
fun LoanEditScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val dao = LocalContainer.current.db.evidence()
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    val existing = fin.loans.firstOrNull { it.id == id }
    if (id > 0 && existing == null) { AppScaffold(title = "Půjčka", onBack = { nav.popBackStack() }) { Loading() }; return }
    val dc = s.decimalComma
    val currency = existing?.currency ?: s.defaultCurrency
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var principal by remember { mutableStateOf(existing?.let { Money.toInput(it.principal, currency, dc) } ?: "") }
    var start by remember { mutableStateOf(existing?.let { dayToMillis(it.startDate) } ?: System.currentTimeMillis()) }
    var rate by remember { mutableStateOf(existing?.let { Loans.number(it.rate, dc) } ?: "") }
    var payment by remember { mutableStateOf(existing?.let { Money.toInput(it.payment, currency, dc) } ?: "") }
    var payDay by remember { mutableStateOf((existing?.payDay ?: 15).toString()) }
    var hasFix by remember { mutableStateOf(existing?.fixUntil != null) }
    var fix by remember { mutableStateOf(dayToMillis(existing?.fixUntil ?: LocalDate.now().plusYears(3).toEpochDay())) }
    var worth by remember { mutableStateOf(existing?.inNetWorth ?: true) }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[fin.loans.size % Palette.colors.size]) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    AppScaffold(title = if (existing == null) "Nová půjčka" else "Upravit půjčku", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } }) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Název (např. Hypotéka)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            AmountField(principal, { principal = it }, currency, "Dluh k datu níže", Modifier.fillMaxWidth(), hint = "U běžící půjčky opiš zůstatek z banky")
            DateField(start, { start = it }, Modifier.fillMaxWidth(), label = "K datu (počítá se odtud)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(rate, { rate = it }, label = { Text("Úrok % ročně") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(payDay, { payDay = it.filter(Char::isDigit).take(2) }, label = { Text("Den splátky") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            AmountField(payment, { payment = it }, currency, "Měsíční splátka", Modifier.fillMaxWidth(), hint = "Bez pojištění a poplatků")
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Konec fixace", Modifier.weight(1f)); Switch(hasFix, { hasFix = it }) }
            if (hasFix) DateField(fix, { fix = it }, Modifier.fillMaxWidth(), label = "Fixace do")
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Odečíst dluh ve Vývoji majetku", Modifier.weight(1f)); Switch(worth, { worth = it }) }
            ColorPicker(color) { color = it }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Archivovat", Modifier.weight(1f)); Switch(archived, { archived = it }) }
            Text("Samotné splátky si dál zapisuj jako pohyb nebo plán. Tady se jen počítá, kolik ještě dlužíš.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val p = evaluateAmount(principal, currency, ctx).minor
                val m = evaluateAmount(payment, currency, ctx).minor
                val r = Loans.parse(rate)
                val d = payDay.toIntOrNull()
                error = when {
                    name.isBlank() -> "Vyplň název"
                    p == null || p <= 0 -> "Zadej dluh"
                    r == null || r > 100 -> "Zadej úrok v procentech (bezúročná půjčka = 0)"
                    d == null || d !in 1..31 -> "Den splátky je 1 až 31"
                    m == null || m <= 0 -> "Zadej měsíční splátku"
                    else -> null
                }
                if (error != null) return@Button
                val l = Loan(id = existing?.id ?: 0, name = name.trim(), currency = currency, principal = p!!, startDate = millisToDay(start), rate = r!!, payment = m!!,
                    payDay = d!!, fixUntil = if (hasFix) millisToDay(fix) else null, inNetWorth = worth, color = color, note = note.trim(), archived = archived,
                    sortOrder = existing?.sortOrder ?: fin.loans.size, createdAt = existing?.createdAt ?: System.currentTimeMillis())
                scope.launch { if (existing == null) dao.insert(l) else dao.update(l); nav.popBackStack() }
            }) { BtnIcon(Icons.Default.Check); Text("Uložit") }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat půjčku?", "„${existing.name}“ se smaže i se změnami. Zapsané pohyby zůstanou.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack() } }, { confirmDelete = false })
}
