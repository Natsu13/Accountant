@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceDocument
import cz.natsu.accountant.data.InvoiceExport
import cz.natsu.accountant.data.InvoiceExport.Format
import cz.natsu.accountant.data.InvoiceFiles
import cz.natsu.accountant.data.InvoiceImport
import cz.natsu.accountant.data.InvoiceKind
import cz.natsu.accountant.data.InvoiceMath
import cz.natsu.accountant.data.InvoiceState
import cz.natsu.accountant.data.InvoiceTemplates
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

private val MONTHS = listOf("Celý rok", "Leden", "Únor", "Březen", "Duben", "Květen", "Červen", "Červenec", "Srpen", "Září", "Říjen", "Listopad", "Prosinec", "Vlastní od–do")
private const val CUSTOM = 13

private fun mime(f: Format) = when (f) {
    Format.PDF -> "application/pdf"
    Format.PDF_ZIP, Format.ISDOC -> "application/zip"
    Format.XLSX -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    Format.CSV -> "text/csv"
    Format.POHODA -> "text/xml"
}

private fun documents(n: Int) = when { n == 1 -> "1 doklad"; n in 2..4 -> "$n doklady"; else -> "$n dokladů" }

/** Hromadný export faktur za období do PDF, Excelu nebo účetního programu ([InvoiceExport]). */
@Composable
fun InvoiceExportScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val st = rememberSettings()
    val context = LocalContext.current
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val last = remember { LocalDate.now().minusMonths(1) }
    var format by rememberSaveable { mutableStateOf(Format.PDF) }
    var month by rememberSaveable { mutableStateOf(last.monthValue) }
    var year by rememberSaveable { mutableStateOf(last.year) }
    var from by rememberSaveable { mutableStateOf(last.withDayOfMonth(1).toEpochDay()) }
    var to by rememberSaveable { mutableStateOf(todayDay()) }
    var by by rememberSaveable { mutableStateOf(InvoiceExport.DateBy.ISSUE) }
    var states by rememberSaveable { mutableStateOf(InvoiceExport.STATES.map { it.name }) }
    var kind by rememberSaveable { mutableStateOf<InvoiceKind?>(null) }
    var clientId by rememberSaveable { mutableStateOf(0L) } // 0 = všichni
    var lock by rememberSaveable { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val filter = when (month) {
        0 -> InvoiceExport.Filter(LocalDate.of(year, 1, 1).toEpochDay(), LocalDate.of(year, 12, 31).toEpochDay())
        CUSTOM -> InvoiceExport.Filter(minOf(from, to), maxOf(from, to))
        else -> YearMonth.of(year, month).let { InvoiceExport.Filter(it.atDay(1).toEpochDay(), it.atEndOfMonth().toEpochDay()) }
    }.copy(by = by, states = states.map(InvoiceState::valueOf).toSet(), clients = setOf(clientId) - 0L, kinds = setOfNotNull(kind))
    val chosen = remember(d, filter, format) { d?.let { InvoiceExport.select(it.invoices, filter, format, todayDay()) }.orEmpty() }
    val name = InvoiceExport.fileName(format, filter)

    /** Vytvoří soubor v dočasné složce; null = chyba (je v [message]). */
    suspend fun create(list: List<Invoice>): File? {
        val data = d ?: return null
        val today = todayDay()
        val out = InvoicePdf.exportFile(context, name)
        val temp = File(context.cacheDir, "export-parts").apply { deleteRecursively(); mkdirs() }
        progress = 0 to list.size; message = null
        return try {
            val docs = withContext(Dispatchers.Default) { list.map { data.documentInput(it, fin.accountById, fin.types, st.decimalComma, today) } }
            if (format == Format.PDF || format == Format.PDF_ZIP) {
                val parts = docs.mapIndexed { n, doc ->
                    val f = File(temp, "$n.pdf")
                    InvoicePdf.toPdf(context, InvoiceDocument.html(InvoiceTemplates.forSupplier(data.supplier(doc.invoice)), doc), f)?.let { error("${doc.invoice.number}: $it") }
                    progress = n + 1 to list.size
                    InvoicePdf.fileName(doc.invoice) to f
                }
                withContext(Dispatchers.IO) {
                    if (format == Format.PDF) InvoiceFiles.mergePdf(context, parts.map { it.second }, out)
                    else InvoiceFiles.zip(out, InvoiceExport.unique(parts).map { (n, f) -> n to f.readBytes() })
                }
            } else withContext(Dispatchers.IO) {
                fun zip(files: List<Pair<String, String>>) = InvoiceFiles.zip(out, files.map { (n, x) -> n to x.toByteArray() })
                when (format) {
                    Format.XLSX -> zip(InvoiceExport.xlsx(docs, today))
                    Format.ISDOC -> zip(InvoiceExport.isdoc(docs) { i -> i.relatedInvoiceId?.let { r -> data.invoices.firstOrNull { it.id == r } } })
                    Format.CSV -> out.writeText(InvoiceExport.csv(docs, today))
                    else -> out.writeText(InvoiceExport.pohoda(docs, "accountant-${System.currentTimeMillis()}"))
                }
            }
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            message = "Export se nepovedl: ${e.message}"; null
        } finally { progress = null; temp.deleteRecursively() }
    }
    suspend fun done(list: List<Invoice>, text: String) {
        val n = if (lock) list.map { it.id }.also { ids -> ids.chunked(500).forEach { dao.lockInvoices(it) } }.size else 0
        message = text + if (n > 0) " Vystavené faktury jsou zamčené." else ""
    }
    // výběr se zapamatuje při otevření dialogu, aby se uložilo přesně to, co bylo vidět
    var pending by remember { mutableStateOf<List<Invoice>>(emptyList()) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime(format))) { uri: Uri? ->
        val list = pending
        if (uri != null) scope.launch {
            val f = create(list) ?: return@launch
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } } } }
                .onSuccess { done(list, "Uloženo: ${documents(list.size)}.") }.onFailure { message = "Uložení selhalo: ${it.message}" }
        }
    }

    AppScaffold(title = "Export faktur", onBack = { nav.popBackStack() }) { padding ->
        if (d == null || !fin.loaded) { Loading(); return@AppScaffold }
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Format.entries.forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { format = f }.padding(4.dp, 0.dp, 12.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(format == f, { format = f })
                        Column { Text(f.label); Text(f.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown("Za", MONTHS.indices.toList(), month, { MONTHS[it] }, { month = it }, Modifier.weight(1.6f))
                val first = minOf(year, d.invoices.minOfOrNull { LocalDate.ofEpochDay(it.issueDate).year } ?: year)
                if (month != CUSTOM) Dropdown("Rok", (LocalDate.now().year downTo first).toList(), year, { "$it" }, { year = it }, Modifier.weight(1f))
            }
            if (month == CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(dayToMillis(from), { from = millisToDay(it) }, Modifier.weight(1f), "Od")
                DateField(dayToMillis(to), { to = millisToDay(it) }, Modifier.weight(1f), "Do")
            }
            Chips("Podle data", InvoiceExport.DateBy.entries, { it.label }, { it == by }) { by = it }
            Dropdown("Odběratel", listOf(0L) + d.clients.map { it.id }, clientId, { id -> d.clientById[id]?.name ?: "Všichni" }, { clientId = it }, Modifier.fillMaxWidth())
            Chips("Stav", InvoiceExport.STATES, { it.label }, { it.name in states }) { s -> states = if (s.name in states) states - s.name else states + s.name }
            Chips("Doklady", listOf(null) + InvoiceKind.entries, { it?.label ?: "Vše" }, { it == kind }) { kind = it }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Zamknout exportované")
                    Text("Vystavené faktury pak nejde omylem změnit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(lock, { lock = it })
            }
            Text(if (chosen.isEmpty()) "Výběru neodpovídá žádný doklad." else documents(chosen.size) + " · " + chosen.groupBy { it.currency }
                .map { (c, l) -> Money.format(l.sumOf { d.total(it) }, c, st.decimalComma) }.joinToString(" + "), fontWeight = FontWeight.SemiBold)
            if (format == Format.POHODA && d.suppliers.none { it.ico.isNotBlank() })
                Text("Pohoda potřebuje tvoje IČ, doplň ho v nastavení fakturace.", color = MaterialTheme.colorScheme.error)
            val busy = progress != null
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(Icons.Default.Save, "Uložit", Modifier.weight(1f), enabled = chosen.isNotEmpty() && !busy) { pending = chosen; save.launch(name) }
                ActionButton(Icons.Default.Share, "Sdílet", Modifier.weight(1f), primary = false, enabled = chosen.isNotEmpty() && !busy) {
                    val list = chosen
                    scope.launch { create(list)?.let { done(list, "Připraveno: ${documents(list.size)}."); InvoicePdf.share(context, it, "Faktury", mime(format)) } }
                }
            }
            progress?.let { (n, all) -> LinearProgressIndicator({ n.toFloat() / all.coerceAtLeast(1) }, Modifier.fillMaxWidth()); Text("Vytvářím soubor ($n / $all)…") }
            message?.let { Text(it) }
        }
    }
}

@Composable
private fun <T> Chips(title: String, options: List<T>, label: (T) -> String, selected: (T) -> Boolean, onClick: (T) -> Unit) = Column {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected(o), { onClick(o) }, label = { Text(label(o)) }) }
    }
}

/** Import vydaných faktur z Fakturoidu nebo jiného programu ([InvoiceImport]): výběr souborů, náhled, uložení. */
@Composable
fun InvoiceImportScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val st = rememberSettings()
    val context = LocalContext.current
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<InvoiceImport.Parsed?>(null) }
    var off by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var markPaid by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val rows = remember(parsed, d) { val p = parsed; if (p == null || d == null) emptyList() else InvoiceImport.plan(p.docs, d.suppliers, d.clients, d.invoices) }
    val chosen = rows.filterIndexed { i, r -> r.selectable && i !in off }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && d != null) scope.launch {
            busy = true; message = null
            runCatching { withContext(Dispatchers.IO) { InvoiceImport.parse(InvoiceFiles.read(context, uris)) } }.onSuccess { p ->
                // doklady, které nesedí, se předem nezaškrtnou
                off = InvoiceImport.plan(p.docs, d.suppliers, d.clients, d.invoices).withIndex().filter { it.value.state == InvoiceImport.State.CHECK }.map { it.index }.toSet()
                parsed = p; if (p.docs.isEmpty() && p.errors.isEmpty()) message = "V souboru není žádná faktura."
            }.onFailure { message = it.message ?: "Soubor se nepodařilo přečíst." }
            busy = false
        }
    }

    AppScaffold(title = "Import faktur", onBack = { nav.popBackStack() }) { padding ->
        if (d == null || !fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (parsed == null) {
                        Text("Převede faktury, které jsi vystavil v jiném programu. Umí:")
                        Text("• Fakturoid XML (Faktury → Export), přenese i úhrady\n• ISDOC, i víc faktur v ZIPu\n• Peppol UBL, i víc faktur v ZIPu")
                    }
                    if (d.suppliers.isEmpty()) {
                        Text("Nejdřív vyplň svoje údaje (dodavatele).", color = MaterialTheme.colorScheme.error)
                        ActionButton(Icons.Default.Settings, "Nastavení fakturace") { nav.navigate(Routes.INVOICE_SETTINGS) }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(Icons.Default.FileUpload, "Vybrat soubory", Modifier.weight(1f), primary = chosen.isEmpty(), enabled = !busy) { pick.launch(arrayOf("*/*")) }
                        if (chosen.isNotEmpty()) ActionButton(Icons.Default.Check, "Uložit ${chosen.size}", Modifier.weight(1f), enabled = !busy) {
                            busy = true
                            scope.launch {
                                val b = InvoiceImport.build(chosen, d.series, d.clients, d.invoices, PaymentAccounts.list(fin.accounts, fin.types), markPaid, todayDay())
                                runCatching { dao.importInvoices(b) }.onSuccess {
                                    message = "Uloženo: ${documents(b.invoices.size)}" + if (b.clients.isNotEmpty()) ", nových odběratelů ${b.clients.size}." else "."
                                    parsed = null; off = emptySet()
                                }.onFailure { message = "Import se nepovedl, nic se neuložilo: ${it.message}" }
                                busy = false
                            }
                        }
                    }
                    message?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                    parsed?.errors?.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (chosen.any { !it.doc.paidKnown }) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Uložit jako uhrazené")
                            Text("Soubor neříká, co je zaplacené. Úhrada bude ke dni splatnosti.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(markPaid, { markPaid = it })
                    }
                    if (rows.isNotEmpty()) Text(rows.groupingBy { it.state }.eachCount().entries.sortedBy { it.key }.joinToString(" · ") { "${it.key.label}: ${it.value}" })
                }
            }
            itemsIndexed(rows) { i, r ->
                val inv = r.doc.invoice
                val toggle = { off = if (i in off) off - i else off + i }
                ListItem(
                    modifier = if (r.selectable) Modifier.clickable(onClick = toggle) else Modifier,
                    leadingContent = { Checkbox(r.selectable && i !in off, { toggle() }, enabled = r.selectable) },
                    headlineContent = { Text(r.doc.client.name.ifBlank { "Bez odběratele" }) },
                    supportingContent = {
                        Column {
                            Text(listOfNotNull(inv.kind.label.takeIf { inv.kind != InvoiceKind.INVOICE }, inv.number, fmtDay(inv.issueDate), "uhrazená".takeIf { inv.paidDate != null },
                                "nový odběratel".takeIf { r.selectable && r.clientId == null && r.doc.client.name.isNotBlank() }).joinToString(" · "))
                            if (r.state != InvoiceImport.State.NEW) Text(r.state.label, color = if (r.state == InvoiceImport.State.CHECK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
                            r.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    },
                    trailingContent = { Text(Money.format(InvoiceMath.totals(r.doc.items, inv.vatMode).total, inv.currency, st.decimalComma), fontWeight = FontWeight.SemiBold) },
                )
            }
        }
    }
}
