@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Recurrence
import cz.natsu.accountant.data.ScenarioChange
import cz.natsu.accountant.data.ScenarioKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Karta „Co když“ ve výhledu: seznam změn scénáře, přidání, úprava a zrušení. */
@Composable
internal fun ScenarioCard(changes: List<ScenarioChange>, fin: FinanceState, currency: String, decimalComma: Boolean, onChange: (List<ScenarioChange>) -> Unit) {
    // null = zavřeno, -1 = nová změna, jinak pořadí upravované
    var editing by remember { mutableStateOf<Int?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Co když…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("Zkus novou platbu nebo výpadek příjmu. Nic se nezapíše, po odchodu z výhledu scénář zmizí.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            changes.forEachIndexed { i, c ->
                Row(Modifier.fillMaxWidth().clickable { editing = i }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (c.kind == ScenarioKind.DROP) "Bez: ${fin.planned.firstOrNull { it.id == c.planId }?.title ?: "smazaný plán"}" else c.title,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(c.period(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (c.kind != ScenarioKind.DROP)
                        Text((if (c.kind == ScenarioKind.INCOME) "+" else "−") + Money.format(c.amount, currency, decimalComma))
                    IconButton({ onChange(changes.filterIndexed { n, _ -> n != i }) }) { Icon(Icons.Default.Close, "Odebrat ze scénáře") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(Icons.Default.Add, "Přidat změnu", primary = changes.isEmpty()) { editing = -1 }
                if (changes.isNotEmpty()) ActionButton(Icons.Default.Delete, "Zrušit scénář", primary = false) { onChange(emptyList()) }
            }
        }
    }
    editing?.let { i ->
        ScenarioDialog(changes.getOrNull(i), fin, currency, { editing = null }) { c ->
            onChange(if (i < 0) changes + c else changes.mapIndexed { n, old -> if (n == i) c else old })
            editing = null
        }
    }
}

private fun millis(day: Long) = LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
private fun epochDay(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

@Composable
private fun ScenarioDialog(initial: ScenarioChange?, fin: FinanceState, currency: String, onDismiss: () -> Unit, onSave: (ScenarioChange) -> Unit) {
    val today = remember { LocalDate.now().toEpochDay() }
    val ctx = rememberCalcContext()
    val plans = remember(fin) { fin.planned.filter { it.active }.sortedBy { it.title.lowercase() } }
    var kind by remember { mutableStateOf(initial?.kind ?: ScenarioKind.EXPENSE) }
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var amount by remember { mutableStateOf(initial?.takeIf { it.amount > 0 }?.let { Money.fromMinor(it.amount, currency).toPlainString() } ?: "") }
    var from by remember { mutableStateOf(initial?.from ?: today) }
    var until by remember { mutableStateOf(initial?.until) }
    var recurrence by remember { mutableStateOf(initial?.recurrence ?: Recurrence.NONE) }
    var planId by remember { mutableStateOf(initial?.planId) }
    val drop = kind == ScenarioKind.DROP
    val ranged = drop || recurrence != Recurrence.NONE
    val minor = evaluateAmount(amount, currency, ctx).minor
    val badEnd = ranged && until?.let { it < from } == true
    val valid = !badEnd && if (drop) plans.any { it.id == planId } else (minor ?: 0) > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Co když…") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScenarioKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, label = { Text(k.label) }) }
                }
                if (drop) Dropdown("Plán", plans, plans.firstOrNull { it.id == planId }, { it.title }, { planId = it.id }, Modifier.fillMaxWidth())
                else {
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Název (nepovinný)") }, singleLine = true)
                    AmountField(amount, { amount = it }, currency, "Částka", Modifier.fillMaxWidth())
                    Dropdown("Opakování", listOf(Recurrence.NONE, Recurrence.WEEKLY, Recurrence.MONTHLY, Recurrence.YEARLY), recurrence,
                        { it.label }, { recurrence = it }, Modifier.fillMaxWidth())
                }
                DateField(millis(from), { from = maxOf(epochDay(it), today) }, Modifier.fillMaxWidth(), if (ranged) "Od" else "Datum")
                if (ranged) {
                    FilterChip(until != null, { until = if (until == null) LocalDate.ofEpochDay(from).plusMonths(3).toEpochDay() else null },
                        label = { Text("Jen do určitého dne") }, leadingIcon = if (until != null) ({ Icon(Icons.Default.Check, null) }) else null)
                    until?.let { u -> DateField(millis(u), { until = epochDay(it) }, Modifier.fillMaxWidth(), "Do (včetně)") }
                    if (badEnd) Text("Konec je dřív než začátek.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(if (drop) ScenarioChange(kind, from, until = until, planId = planId)
                else ScenarioChange(kind, from, title.trim().ifEmpty { kind.label }, minor ?: 0, recurrence, until.takeIf { ranged }))
            }) { Text(if (initial == null) "Přidat" else "Uložit") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}
