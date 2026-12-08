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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.Goal
import cz.natsu.accountant.data.GoalProgress
import cz.natsu.accountant.data.GoalState
import cz.natsu.accountant.data.Goals
import cz.natsu.accountant.data.Palette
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
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun rememberGoals(): List<Goal> =
    LocalContainer.current.db.goals().let { dao -> remember(dao) { dao.observeAll() } }.collectAsStateWithLifecycle(emptyList()).value

private fun stateColor(s: GoalState): Color = when (s) {
    GoalState.REACHED, GoalState.ON_TRACK -> Color(0xFF43A047)
    GoalState.BEHIND -> Color(0xFFE53935)
    else -> Color(0xFF757575)
}

private fun dateText(d: LocalDate) = "${d.dayOfMonth}. ${d.monthValue}. ${d.year}"

/** Karta cíle: název, pruh, naspořeno / cíl a (když není [compact]) termín, potřebná měsíční částka a tempo. */
@Composable
internal fun GoalCard(p: GoalProgress, dc: Boolean, compact: Boolean, accountName: String?, modifier: Modifier = Modifier) {
    val g = p.goal
    val cs = MaterialTheme.colorScheme
    fun m(v: Long) = Money.format(v, g.currency, dc)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(g.color, 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${(p.ratio * 100).toInt().coerceAtMost(999)} %", style = MaterialTheme.typography.bodySmall,
                color = stateColor(p.state), fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { p.ratio.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(if (compact) 6.dp else 8.dp).clip(RoundedCornerShape(4.dp)),
            color = Color(g.color), trackColor = cs.surfaceContainerHighest, strokeCap = StrokeCap.Round,
            gapSize = 0.dp, drawStopIndicator = {},
        )
        Spacer(Modifier.height(4.dp))
        Text("${m(p.current)} z ${m(g.target)}" + if (p.remaining > 0) " · zbývá ${m(p.remaining)}" else "",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!compact) {
            val lines = buildList {
                if (p.state == GoalState.REACHED) add("Splněno 🎉")
                g.targetDate?.let { d ->
                    val date = LocalDate.ofEpochDay(d)
                    p.perMonthNeeded?.let { add("Do ${dateText(date)}: ${m(it)} měsíčně") } ?: if (p.state != GoalState.REACHED) add("Termín ${dateText(date)}") else Unit
                }
                if (p.state != GoalState.REACHED) {
                    p.pacePerMonth?.let { pace ->
                        if (pace > 0) add("Tempo ${m(pace)} měsíčně → hotovo ${p.eta?.let(::dateText) ?: "?"}")
                        else add("Za poslední 3 měsíce nepřibývá")
                    }
                }
                if (g.accountId == null) add("Naspořeno zadáváš ručně") else accountName?.let { add("Podle zůstatku účtu $it") }
            }
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
            if (p.state == GoalState.BEHIND) Text("Tímhle tempem to do termínu nestihneš.", style = MaterialTheme.typography.bodySmall,
                color = stateColor(GoalState.BEHIND))
        }
    }
}

@Composable
fun GoalsScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val goals = rememberGoals()
    var adjusting by remember { mutableStateOf<Goal?>(null) }
    AppScaffold(
        title = "Spořicí cíle", onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.goalEdit()) }) { Icon(Icons.Default.Add, "Nový cíl") } },
    ) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val list = remember(goals, fin, rates) { goals.map { Goals.progress(it, fin, rates) } }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.isEmpty()) item {
                Text("Zatím žádný cíl. Přidej třeba „Dovolená 40 000 Kč do června“ – napoj ho na spořicí účet, " +
                    "nebo zapisuj naspořenou částku ručně.", style = MaterialTheme.typography.bodyMedium)
            }
            items(list, key = { it.goal.id }) { p ->
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.goalEdit(p.goal.id)) }) {
                    Column(Modifier.padding(16.dp)) {
                        GoalCard(p, s.decimalComma, compact = false, accountName = p.goal.accountId?.let { fin.accountById[it]?.name })
                        if (p.goal.accountId == null && !p.goal.archived) {
                            OutlinedButton(onClick = { adjusting = p.goal }, modifier = Modifier.padding(top = 8.dp)) { Text("Přidat / ubrat") }
                        }
                        if (p.goal.archived) Text("Archivováno", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    adjusting?.let { g -> AdjustDialog(g, s.decimalComma) { adjusting = null } }
}

@Composable
private fun AdjustDialog(g: Goal, dc: Boolean, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = rememberCalcContext()
    var expr by remember { mutableStateOf("") }
    val v = evaluateAmount(expr, g.currency, ctx).minor
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(g.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Naspořeno ${Money.format(g.saved, g.currency, dc)}")
                AmountField(expr, { expr = it }, g.currency, "Přidat (záporně = ubrat)", Modifier.fillMaxWidth(), allowNegative = true)
            }
        },
        confirmButton = {
            TextButton(enabled = v != null && v != 0L, onClick = {
                scope.launch { container.db.goals().update(g.copy(saved = g.saved + v!!)); onDismiss() }
            }) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

@Composable
fun GoalEditScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val goals = rememberGoals()
    val container = LocalContainer.current
    val dao = container.db.goals()
    val scope = rememberCoroutineScope()
    val calcCtx = rememberCalcContext()
    val existing = goals.firstOrNull { it.id == id }
    if (id > 0 && existing == null) { AppScaffold(title = "Cíl", onBack = { nav.popBackStack() }) { Loading() }; return }
    val zone = ZoneId.systemDefault()

    var name by remember { mutableStateOf(existing?.name ?: "") }
    val currency = existing?.currency ?: s.defaultCurrency
    var target by remember { mutableStateOf(existing?.target?.let { Money.toInput(it, currency, s.decimalComma) } ?: "") }
    var linked by remember { mutableStateOf(existing?.accountId != null || existing == null) }
    var accountId by remember { mutableStateOf(existing?.accountId) }
    var saved by remember { mutableStateOf(existing?.saved?.takeIf { it != 0L }?.let { Money.toInput(it, currency, s.decimalComma) } ?: "") }
    var hasDate by remember { mutableStateOf(existing?.targetDate != null) }
    var date by remember {
        mutableStateOf((existing?.targetDate?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now().plusMonths(6))
            .atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
    }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[goals.size % Palette.colors.size]) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var archived by remember { mutableStateOf(existing?.archived ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val accounts = fin.accounts.filter { !it.archived }

    AppScaffold(
        title = if (existing == null) "Nový cíl" else "Upravit cíl", onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Název (např. Dovolená)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            AmountField(target, { target = it }, currency, "Cílová částka", Modifier.fillMaxWidth())
            Text("Naspořeno", style = MaterialTheme.typography.labelLarge)
            val modes = listOf(true, false)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, m ->
                    SegmentedButton(linked == m, { linked = m }, SegmentedButtonDefaults.itemShape(i, modes.size)) {
                        Text(if (m) "Zůstatek účtu" else "Ručně")
                    }
                }
            }
            if (linked) {
                Dropdown("Účet", accounts, accounts.firstOrNull { it.id == accountId }, { it.name }, { accountId = it.id }, Modifier.fillMaxWidth())
                TextButton(onClick = {
                    val accName = name.trim().ifBlank { "Spoření" }
                    val type = fin.types.firstOrNull { it.icon == "savings" } ?: fin.types.firstOrNull()
                    if (type == null) { error = "Nejdřív založ aspoň jeden typ účtu"; return@TextButton }
                    scope.launch {
                        val repo = container.finance
                        accountId = repo.saveAccount(Account(alias = repo.suggestAlias(accName), name = accName, typeId = type.id,
                            currency = currency, color = color, sortOrder = fin.accounts.size))
                        error = null
                    }
                }) { Text("+ Založit nový účet (obálku) pro tenhle cíl") }
                Text("Vklady na cíl pak zapisuj jako převod na tenhle účet. Import výpisu je pozná podle čísla účtu (doplň ho v úpravě účtu).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else AmountField(saved, { saved = it }, currency, "Už naspořeno", Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Termín", Modifier.weight(1f))
                Switch(hasDate, { hasDate = it })
            }
            if (hasDate) DateField(date, { date = it }, Modifier.fillMaxWidth(), label = "Do kdy")
            Text("Barva", style = MaterialTheme.typography.labelLarge)
            ColorPicker(color) { color = it }
            OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Archivovat (splněné nebo zrušené)", Modifier.weight(1f))
                Switch(archived, { archived = it })
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                val t = evaluateAmount(target, currency, calcCtx).minor
                val sv = if (saved.isBlank()) 0L else evaluateAmount(saved, currency, calcCtx).minor
                error = when {
                    name.isBlank() -> "Vyplň název"
                    t == null || t <= 0 -> "Zadej cílovou částku"
                    linked && accountId == null -> "Vyber účet"
                    !linked && sv == null -> "Naspořená částka není platná"
                    else -> null
                }
                if (error != null) return@Button
                val g = Goal(
                    id = existing?.id ?: 0, name = name.trim(), target = t!!, currency = currency,
                    accountId = if (linked) accountId else null, saved = if (linked) 0 else sv!!,
                    targetDate = if (hasDate) java.time.Instant.ofEpochMilli(date).atZone(zone).toLocalDate().toEpochDay() else null,
                    color = color, note = note.trim(), archived = archived, sortOrder = existing?.sortOrder ?: goals.size,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                )
                scope.launch { if (existing == null) dao.insert(g) else dao.update(g); nav.popBackStack() }
            }) { Text("Uložit") }
        }
    }
    if (confirmDelete && existing != null) ConfirmDialog("Smazat cíl?", "„${existing.name}“ se smaže. Peníze na účtu zůstanou.", "Smazat",
        { scope.launch { dao.delete(existing); nav.popBackStack() } }, { confirmDelete = false })
}

/** Obsah dlaždice „Spořicí cíle“. */
@Composable
internal fun GoalsTile(nav: NavController, maxRows: Int, modifier: Modifier) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val goals = rememberGoals().filter { !it.archived }
    val list = remember(goals, fin, rates) { goals.map { Goals.progress(it, fin, rates) } }
    Column(modifier.clickable { nav.navigate(Routes.GOALS) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (list.isEmpty()) Text("Přidej cíl (Více → Spořicí cíle).", style = MaterialTheme.typography.bodySmall)
        list.take(maxRows).forEach { GoalCard(it, s.decimalComma, compact = true, accountName = null) }
        if (list.size > maxRows) Text("a další ${list.size - maxRows}…", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Cíle napojené na účet [accountId] – do detailu účtu. */
@Composable
internal fun AccountGoals(nav: NavController, accountId: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val goals = rememberGoals().filter { it.accountId == accountId && !it.archived }
    goals.forEach { g ->
        val p = remember(g, fin, rates) { Goals.progress(g, fin, rates) }
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp).clickable { nav.navigate(Routes.goalEdit(g.id)) }) {
            GoalCard(p, s.decimalComma, compact = false, accountName = null, modifier = Modifier.padding(16.dp))
        }
    }
}
