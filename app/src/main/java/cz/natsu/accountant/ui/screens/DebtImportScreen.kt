@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.material.icons.filled.Clear
import androidx.compose.foundation.layout.imePadding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.data.DebtCsvImport
import cz.natsu.accountant.data.decode
import cz.natsu.accountant.data.DebtCsvImport.Status
import cz.natsu.accountant.data.DebtCsvMapping
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.DebtItem
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 1 položka, 2 položky, 5 položek. */
private fun plural(n: Int, one: String, few: String, many: String) = "$n " + when {
    n == 1 -> one
    n in 2..4 -> few
    else -> many
}
internal fun nItems(n: Int) = plural(n, "položka", "položky", "položek")
private fun nLines(n: Int) = plural(n, "řádek", "řádky", "řádků")

private enum class PreviewFilter(val label: String) { ALL("Vše"), ERRORS("Chyby"), DUPLICATES("Duplicity"), OK("K importu") }

/**
 * Import dluhů osoby z CSV: výběr souboru, nastavení sloupců a formátů, nahoře souhrn kontroly
 * a náhled řádků (co se naimportuje, co má chybu a proč).
 */
@Composable
fun DebtImportScreen(nav: NavController, personId: Long) {
    val context = LocalContext.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val person = fin.personById[personId]

    var fileName by remember { mutableStateOf<String?>(null) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var encoding by remember { mutableStateOf(DebtCsvImport.Encoding.AUTO) }
    var delimiter by remember { mutableStateOf(DebtCsvImport.Delimiter.AUTO) }
    var mapping by remember { mutableStateOf(DebtCsvMapping(defaultCurrency = s.defaultCurrency)) }
    var direction by remember { mutableStateOf(DebtDirection.OWED_TO_ME) }
    var skipDuplicates by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(PreviewFilter.ALL) }
    var showAll by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    val text = remember(bytes, encoding) { bytes?.let { DebtCsvImport.decode(it, encoding) } }
    val delim = remember(text, delimiter) { text?.let { delimiter.char ?: DebtCsvImport.detectDelimiter(it) } }
    val table = remember(text, delim) { if (text != null && delim != null) DebtCsvImport.parse(text, delim) else emptyList() }
    val existing = remember(fin.debtItems, personId, direction) {
        fin.debtItems.filter { it.personId == personId && it.direction == direction }.map {
            DebtCsvImport.key(java.time.Instant.ofEpochMilli(it.timestamp).atZone(ZoneId.systemDefault()).toLocalDate(),
                it.amount, it.currency, it.title)
        }.toSet()
    }
    val rows = remember(table, mapping, existing) { DebtCsvImport.evaluate(table, mapping, existing) }
    val ok = rows.filter { it.status == Status.OK }
    val errors = rows.filter { it.status == Status.ERROR }
    val dups = rows.filter { it.status == Status.DUPLICATE }
    val empty = rows.count { it.status == Status.EMPTY }
    val toImport = ok + if (skipDuplicates) emptyList() else dups

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loadError = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "soubor.csv"
                    name to context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                }
            }.onSuccess { (name, b) ->
                if (b.size > 5_000_000) { loadError = "Soubor je moc velký (max. 5 MB)."; return@onSuccess }
                // ZIP, XLSX, obrázek… (nulové bajty) – to není CSV
                if (b.take(4096).any { it == 0.toByte() } || (b.size > 1 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte())) {
                    loadError = "„$name“ není textový CSV soubor. Z Excelu ho ulož jako „CSV (oddělený středníkem)“."
                    return@onSuccess
                }
                fileName = name; bytes = b; showAll = false; filter = PreviewFilter.ALL
                // Odhad: záhlaví a sloupce podle obsahu
                val t = DebtCsvImport.decode(b, encoding).let { DebtCsvImport.parse(it, delimiter.char ?: DebtCsvImport.detectDelimiter(it)) }
                val base = mapping.copy(skipRows = if (DebtCsvImport.looksLikeHeader(t)) 1 else 0, extraNote = "Import z $name")
                mapping = DebtCsvImport.guessMapping(t, base)
            }.onFailure { loadError = "Soubor nejde přečíst: ${it.message}" }
        }
    }

    if (person == null) {
        AppScaffold(title = "Import dluhů", onBack = { nav.popBackStack() }) { Loading() }
        return
    }

    // Popisky sloupců: číslo + záhlaví nebo ukázka z prvního řádku s daty
    val colCount = table.maxOfOrNull { it.size } ?: 0
    val header = if (mapping.skipRows > 0) table.getOrNull(mapping.skipRows - 1) else null
    val firstData = table.drop(mapping.skipRows).firstOrNull { r -> r.any { it.isNotBlank() } }
    fun colLabel(i: Int): String = if (i < 0) "— nepoužít" else buildString {
        append("${i + 1}. sloupec")
        val h = header?.getOrNull(i)?.trim().orEmpty()
        val v = firstData?.getOrNull(i)?.trim().orEmpty()
        if (h.isNotEmpty()) append(" „$h“")
        if (v.isNotEmpty()) append(": ${v.take(24)}")
    }
    val requiredCols = (0 until maxOf(colCount, 1)).toList()
    val optionalCols = listOf(-1) + requiredCols
    val dateFmt = remember { DateTimeFormatter.ofPattern("d. M. yyyy") }
    fun money(minor: Long, cur: String) = Money.format(minor, cur, s.decimalComma)
    fun sumBy(list: List<DebtCsvImport.Row>, positive: Boolean) = list.filter { (it.amount ?: 0) > 0 == positive }
        .groupBy { it.currency }.map { (c, l) -> money(l.sumOf { it.amount!! }, c) }.joinToString(" + ").ifEmpty { "0" }

    AppScaffold(title = "Import dluhů – ${person.name}", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text("Kam se importuje", style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    DebtDirection.entries.forEachIndexed { i, d ->
                        SegmentedButton(
                            selected = direction == d, onClick = { direction = d },
                            enabled = d == DebtDirection.OWED_TO_ME,
                            shape = SegmentedButtonDefaults.itemShape(i, DebtDirection.entries.size),
                        ) { Text(if (d == DebtDirection.I_OWE) "${d.label} (zatím ne)" else d.label) }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { pick.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "*/*")) },
                    modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(8.dp))
                    Text(fileName?.let { "Soubor: $it (změnit)" } ?: "Vybrat CSV soubor")
                }
                loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (bytes == null) Text(
                    "CSV z tabulky (Excel, Google Tabulky): každý řádek = jedna položka. Po výběru se sloupce odhadnou " +
                        "samy, níž je jde změnit. Nahoře uvidíš kontrolu a náhled, nic se neuloží, dokud nedáš Importovat.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
                )
            }

            if (bytes != null) {
                // ---- Souhrn kontroly ----
                item {
                    val bad = errors.isNotEmpty()
                    Card(colors = CardDefaults.cardColors(
                        containerColor = if (bad) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    )) {
                        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (toImport.isEmpty()) "Není co importovat" else if (bad) "Připraveno ${nItems(toImport.size)}, ${nLines(errors.size)} s chybou"
                                else "Vše v pořádku – ${nItems(toImport.size)} k importu",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val debts = toImport.filter { (it.amount ?: 0) > 0 }
                            val repays = toImport.filter { (it.amount ?: 0) < 0 }
                            Text("Dluhy: ${debts.size} (${sumBy(toImport, true)}) · Splátky: ${repays.size} (${sumBy(toImport, false)})")
                            if (toImport.isNotEmpty()) {
                                val dates = toImport.mapNotNull { it.date }
                                Text("Období: ${dates.min().format(dateFmt)} – ${dates.max().format(dateFmt)}")
                            }
                            if (errors.isNotEmpty()) Text(
                                "Chyby (${errors.size}) – nenaimportují se: řádek " + errors.take(12).joinToString { it.line.toString() } +
                                    if (errors.size > 12) "…" else "",
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (dups.isNotEmpty()) Text("Už u osoby jsou (stejné datum, částka a název): ${dups.size}" +
                                if (skipDuplicates) " – přeskočí se" else " – naimportují se znovu")
                            if (empty > 0) Text("Prázdné řádky: $empty (přeskočí se)")
                            Text("Řádků v souboru: ${table.size}, sloupců: $colCount, oddělovač: " +
                                when (delim) { '\t' -> "tabulátor"; ' ' -> "mezera"; else -> "„$delim“" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // ---- Náhled ----
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PreviewFilter.entries.forEach { f ->
                            val n = when (f) { PreviewFilter.ALL -> rows.size; PreviewFilter.ERRORS -> errors.size
                                PreviewFilter.DUPLICATES -> dups.size; PreviewFilter.OK -> toImport.size }
                            FilterChip(filter == f, { filter = f; showAll = false }, label = { Text("${f.label} $n") })
                        }
                    }
                }
                val shown = when (filter) {
                    PreviewFilter.ALL -> rows
                    PreviewFilter.ERRORS -> errors
                    PreviewFilter.DUPLICATES -> dups
                    PreviewFilter.OK -> toImport
                }
                val limit = if (showAll) shown.size else 8
                items(shown.take(limit), key = { "r${it.line}" }) { r -> PreviewRow(r, ::money, dateFmt, skipDuplicates) }
                if (shown.size > limit) item {
                    TextButton(onClick = { showAll = true }) { Text("Zobrazit všech ${shown.size} řádků") }
                }

                // ---- Nastavení ----
                item { SectionTitle("Sloupce", Modifier.padding(0.dp)) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Dropdown("Datum *", requiredCols, mapping.dateCol, ::colLabel, { mapping = mapping.copy(dateCol = it) }, Modifier.fillMaxWidth())
                        Dropdown("Částka *", requiredCols, mapping.amountCol, ::colLabel, { mapping = mapping.copy(amountCol = it) }, Modifier.fillMaxWidth())
                        Dropdown("Název (za co)", optionalCols, mapping.titleCol, ::colLabel, { mapping = mapping.copy(titleCol = it) }, Modifier.fillMaxWidth())
                        Dropdown("Poznámka", optionalCols, mapping.noteCol, ::colLabel, { mapping = mapping.copy(noteCol = it) }, Modifier.fillMaxWidth())
                        Dropdown("Měna", optionalCols, mapping.currencyCol, ::colLabel, { mapping = mapping.copy(currencyCol = it) }, Modifier.fillMaxWidth())
                        Dropdown("Zaplaceno (ano / x / 1)", optionalCols, mapping.paidCol, ::colLabel, { mapping = mapping.copy(paidCol = it) }, Modifier.fillMaxWidth())
                    }
                }
                item { SectionTitle("Formát", Modifier.padding(0.dp)) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Dropdown("Znaménko částky", DebtCsvImport.SignMode.entries, mapping.signMode, { it.label },
                            { mapping = mapping.copy(signMode = it) }, Modifier.fillMaxWidth())
                        Dropdown("Formát data", DebtCsvImport.DateFormat.entries, mapping.dateFormat, { it.label },
                            { mapping = mapping.copy(dateFormat = it) }, Modifier.fillMaxWidth())
                        Dropdown("Měna, když u částky není", (Currencies.common + mapping.defaultCurrency).distinct(), mapping.defaultCurrency,
                            { it }, { mapping = mapping.copy(defaultCurrency = it) }, Modifier.fillMaxWidth())
                        Dropdown("Přeskočit řádky na začátku (záhlaví)", (0..5).toList(), mapping.skipRows,
                            { if (it == 0) "Žádné" else if (it == 1) "1 řádek (záhlaví)" else "$it řádky" },
                            { mapping = mapping.copy(skipRows = it) }, Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Dropdown("Oddělovač", DebtCsvImport.Delimiter.entries, delimiter, { it.label }, { delimiter = it }, Modifier.weight(1f))
                            Dropdown("Kódování", DebtCsvImport.Encoding.entries, encoding, { it.label }, { encoding = it }, Modifier.weight(1f))
                        }
                        OutlinedTextField(mapping.extraNote, { mapping = mapping.copy(extraNote = it) },
                            label = { Text("Připsat do poznámky (nepovinné)") }, modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                if (mapping.extraNote.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { mapping = mapping.copy(extraNote = "") }) {
                                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Clear, "Smazat poznámku")
                                }
                            })
                        SwitchRow("Přeskočit položky, které už u osoby jsou", skipDuplicates) { skipDuplicates = it }
                    }
                }
                item {
                    Button(
                        enabled = toImport.isNotEmpty() && !importing, onClick = { confirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Importovat ${nItems(toImport.size)}") }
                    if (errors.isNotEmpty()) Text("Řádky s chybou (${errors.size}) se přeskočí – oprav je v souboru nebo uprav nastavení.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirm) ConfirmDialog(
        "Importovat ${nItems(toImport.size)}?",
        "K osobě ${person.name} (${direction.label}) se přidá ${nItems(toImport.size)}" +
            (if (errors.isNotEmpty()) ", ${nLines(errors.size)} s chybou se přeskočí" else "") +
            ". Každou jde pak upravit nebo smazat; v historii budou označené jako import.",
        "Importovat",
        {
            confirm = false
            importing = true
            scope.launch {
                val zone = ZoneId.systemDefault()
                val items = toImport.map { r ->
                    DebtItem(
                        personId = personId, direction = direction, title = r.title, amount = r.amount!!, currency = r.currency,
                        timestamp = r.date!!.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                        note = r.note, paid = r.paid && r.amount!! > 0,
                    )
                }
                // Kopie souboru vedle účtenek (zálohuje se s nimi) – jde ji pak otevřít u záznamu importu
                val raw = bytes
                val stored = if (raw == null) null else withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = java.io.File(context.filesDir, "receipts").apply { mkdirs() }
                        val safe = (fileName ?: "import.csv").replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(80)
                        java.io.File(dir, "import_${System.currentTimeMillis()}_$safe").apply { writeBytes(raw) }.absolutePath
                    }.getOrNull()
                }
                repo.importDebtItems(items, fileName ?: "CSV", stored)
                importing = false
                android.widget.Toast.makeText(context, "Naimportováno: ${nItems(items.size)}", android.widget.Toast.LENGTH_SHORT).show()
                nav.popBackStack()
            }
        },
        { confirm = false },
    )
}

@Composable
private fun PreviewRow(
    r: DebtCsvImport.Row, money: (Long, String) -> String, dateFmt: DateTimeFormatter, skipDuplicates: Boolean,
) {
    val color = when (r.status) {
        Status.ERROR -> MaterialTheme.colorScheme.error
        Status.DUPLICATE, Status.EMPTY -> MaterialTheme.colorScheme.onSurfaceVariant
        Status.OK -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ř. ${r.line}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(40.dp))
            when (r.status) {
                Status.OK, Status.DUPLICATE -> {
                    Column(Modifier.weight(1f)) {
                        Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = color)
                        Text(buildList {
                            add(r.date!!.format(dateFmt))
                            add(if (r.amount!! < 0) "splátka" else "dluh")
                            if (r.paid) add("✓ zaplaceno")
                            if (r.status == Status.DUPLICATE) add(if (skipDuplicates) "už existuje – přeskočí se" else "už existuje")
                            if (r.note.isNotBlank()) add(r.note.lines().first())
                        }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text((if (r.amount!! > 0) "+" else "") + money(r.amount!!, r.currency), color = color, fontWeight = FontWeight.SemiBold)
                }
                Status.ERROR -> Column(Modifier.weight(1f)) {
                    Text(r.errors.joinToString("; "), color = color, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(r.cells.filter { it.isNotBlank() }.joinToString(" | "), style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Status.EMPTY -> Text("prázdný řádek", Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
