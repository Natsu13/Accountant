@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.bank.BankCsv
import cz.natsu.accountant.bank.BankCsvMapping
import cz.natsu.accountant.bank.BankStatement
import cz.natsu.accountant.data.DebtCsvImport
import cz.natsu.accountant.data.decode
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import java.time.format.DateTimeFormatter

private enum class CsvFilter(val label: String) { ALL("Vše"), OK("K importu"), ERRORS("Chyby") }

/**
 * Nastavení CSV výpisu: sloupce, formát, náhled. [onDone] dostane výpis k párování (jako u PDF).
 * [currency] = měna účtu, do kterého se importuje.
 */
@Composable
fun BankCsvSetup(
    fileName: String, bytes: ByteArray, currency: String, decimalComma: Boolean, padding: PaddingValues,
    onDone: (BankStatement) -> Unit,
) {
    var encoding by remember { mutableStateOf(DebtCsvImport.Encoding.AUTO) }
    var delimiter by remember { mutableStateOf(DebtCsvImport.Delimiter.AUTO) }
    val text = remember(bytes, encoding) { DebtCsvImport.decode(bytes, encoding) }
    val delim = remember(text, delimiter) { delimiter.char ?: DebtCsvImport.detectDelimiter(text) }
    val table = remember(text, delim) { DebtCsvImport.parse(text, delim) }
    var mapping by remember(table) {
        mutableStateOf(BankCsv.guess(table, BankCsvMapping(skipRows = if (DebtCsvImport.looksLikeHeader(table)) 1 else 0)))
    }
    var filter by remember { mutableStateOf(CsvFilter.ALL) }
    var showAll by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf("") }
    val calcCtx = rememberCalcContext()

    val rows = remember(table, mapping, currency) { BankCsv.evaluate(table, mapping, currency) }
    val ok = rows.filter { it.status == BankCsv.Status.OK }
    val errors = rows.filter { it.status == BankCsv.Status.ERROR }
    val dateFmt = remember { DateTimeFormatter.ofPattern("d. M. yyyy") }
    fun money(v: Long) = Money.format(v, currency, decimalComma)

    val colCount = table.maxOfOrNull { it.size } ?: 0
    val header = if (mapping.skipRows > 0) table.getOrNull(mapping.skipRows - 1) else null
    val firstData = table.drop(mapping.skipRows).firstOrNull { r -> r.any { it.isNotBlank() } }
    fun colLabel(i: Int): String = if (i < 0) "— nepoužít" else buildString {
        append("${i + 1}. sloupec")
        header?.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" „$it“") }
        firstData?.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { append(": ${it.take(24)}") }
    }
    val required = (0 until maxOf(colCount, 1)).toList()
    val optional = listOf(-1) + required

    LazyColumn(Modifier.padding(padding).imePadding(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            val bad = errors.isNotEmpty()
            Card(colors = CardDefaults.cardColors(
                containerColor = if (bad) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(fileName, style = MaterialTheme.typography.labelLarge)
                    Text(if (ok.isEmpty()) "Není co importovat" else if (bad) "Připraveno ${ok.size} pohybů, ${errors.size} řádků s chybou"
                        else "Vše v pořádku – ${ok.size} pohybů", style = MaterialTheme.typography.titleMedium)
                    if (ok.isNotEmpty()) {
                        val inc = ok.sumOf { r -> r.bank!!.amount.coerceAtLeast(0) }
                        val exp = ok.sumOf { r -> r.bank!!.amount.coerceAtMost(0) }
                        Text("Příjmy ${money(inc)} · výdaje ${money(exp)}")
                        Text("Období: ${ok.minOf { it.bank!!.booked }.format(dateFmt)} – ${ok.maxOf { it.bank!!.booked }.format(dateFmt)}")
                    }
                    if (bad) Text("Chyby – nenaimportují se: řádek " + errors.take(12).joinToString { it.line.toString() } +
                        if (errors.size > 12) "…" else "", fontWeight = FontWeight.SemiBold)
                    Text("Řádků: ${table.size}, sloupců: $colCount, oddělovač: " + when (delim) { '\t' -> "tabulátor"; else -> "„$delim“" },
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CsvFilter.entries.forEach { f ->
                    val n = when (f) { CsvFilter.ALL -> rows.size; CsvFilter.OK -> ok.size; CsvFilter.ERRORS -> errors.size }
                    FilterChip(filter == f, { filter = f; showAll = false }, label = { Text("${f.label} $n") })
                }
            }
        }
        val shown = when (filter) { CsvFilter.ALL -> rows; CsvFilter.OK -> ok; CsvFilter.ERRORS -> errors }
        val limit = if (showAll) shown.size else 8
        items(shown.take(limit), key = { "c${it.line}" }) { r -> CsvRowView(r, ::money, dateFmt) }
        if (shown.size > limit) item { TextButton(onClick = { showAll = true }) { Text("Zobrazit všech ${shown.size} řádků") } }

        item { Text("Sloupce", style = MaterialTheme.typography.titleSmall) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Datum *", required, mapping.dateCol, ::colLabel, { mapping = mapping.copy(dateCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Částka *", required, mapping.amountCol, ::colLabel, { mapping = mapping.copy(amountCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Název / protistrana", optional, mapping.titleCol, ::colLabel, { mapping = mapping.copy(titleCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Číslo protiúčtu (pozná převody mezi tvými účty)", optional, mapping.counterAccountCol, ::colLabel,
                    { mapping = mapping.copy(counterAccountCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Poznámka / zpráva", optional, mapping.noteCol, ::colLabel, { mapping = mapping.copy(noteCol = it) }, Modifier.fillMaxWidth())
                Dropdown("ID transakce (pozná už importované)", optional, mapping.codeCol, ::colLabel,
                    { mapping = mapping.copy(codeCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Typ pohybu", optional, mapping.typeCol, ::colLabel, { mapping = mapping.copy(typeCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Poplatek", optional, mapping.feeCol, ::colLabel, { mapping = mapping.copy(feeCol = it) }, Modifier.fillMaxWidth())
                Dropdown("Datum zaúčtování (když je jiné)", optional, mapping.bookedCol, ::colLabel,
                    { mapping = mapping.copy(bookedCol = it) }, Modifier.fillMaxWidth())
            }
        }
        item { Text("Formát", style = MaterialTheme.typography.titleSmall) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Znaménko částky", listOf(false, true), mapping.invertSign,
                    { if (it) "+ výdaj, − příjem" else "− výdaj, + příjem" }, { mapping = mapping.copy(invertSign = it) }, Modifier.fillMaxWidth())
                Dropdown("Formát data", DebtCsvImport.DateFormat.entries, mapping.dateFormat, { it.label },
                    { mapping = mapping.copy(dateFormat = it) }, Modifier.fillMaxWidth())
                Dropdown("Přeskočit řádky na začátku (záhlaví)", (0..10).toList(), mapping.skipRows,
                    { if (it == 0) "Žádné" else if (it == 1) "1 řádek (záhlaví)" else "$it řádky" },
                    { n -> mapping = BankCsv.guess(table, mapping.copy(skipRows = n)) }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Dropdown("Oddělovač", DebtCsvImport.Delimiter.entries, delimiter, { it.label }, { delimiter = it }, Modifier.weight(1f))
                    Dropdown("Kódování", DebtCsvImport.Encoding.entries, encoding, { it.label }, { encoding = it }, Modifier.weight(1f))
                }
                AmountField(closing, { closing = it }, currency, "Konečný zůstatek podle banky (nepovinné)", Modifier.fillMaxWidth(),
                    allowNegative = true, hint = "Když ho vyplníš, zkontroluje se, jestli po importu sedí.")
            }
        }
        item {
            Button(enabled = ok.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                val closingMinor = closing.takeIf { it.isNotBlank() }?.let { evaluateAmount(it, currency, calcCtx).minor }
                onDone(BankCsv.statement(rows, fileName, currency, closingMinor))
            }) { Text("Pokračovat ke spárování (${ok.size})") }
        }
    }
}

@Composable
private fun CsvRowView(r: BankCsv.Row, money: (Long) -> String, fmt: DateTimeFormatter) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ř. ${r.line}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.width(40.dp))
        when (r.status) {
            BankCsv.Status.OK -> {
                val b = r.bank!!
                Column(Modifier.weight(1f)) {
                    Text(b.name.ifBlank { b.type }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(b.executed.format(fmt), b.type, b.counterAccount, b.details.firstOrNull().orEmpty())
                        .filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(money(b.amount), fontWeight = FontWeight.SemiBold, color = if (b.amount > 0) Color(0xFF43A047) else cs.onSurface)
            }
            BankCsv.Status.ERROR -> Column(Modifier.weight(1f)) {
                Text(r.errors.joinToString("; "), color = cs.error, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text(r.cells.filter { it.isNotBlank() }.joinToString(" | "), style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BankCsv.Status.EMPTY -> Text("prázdný řádek", Modifier.weight(1f), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
