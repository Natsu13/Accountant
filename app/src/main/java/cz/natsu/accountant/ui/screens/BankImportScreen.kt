@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.bank.AirBankPdf
import cz.natsu.accountant.bank.BalanceCheck
import cz.natsu.accountant.bank.BankImport
import cz.natsu.accountant.bank.BankStatement
import cz.natsu.accountant.bank.ImportRow
import cz.natsu.accountant.bank.PdfText
import cz.natsu.accountant.bank.RowStatus
import cz.natsu.accountant.bank.StatementFormatException
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun d(x: LocalDate) = "${x.dayOfMonth}. ${x.monthValue}."

@Composable
fun BankImportScreen(nav: NavController, initialAccountId: Long) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val calcCtx = rememberCalcContext()
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var statement by remember { mutableStateOf<BankStatement?>(null) }
    var accountId by remember { mutableStateOf(initialAccountId.takeIf { it > 0 }) }
    val rows = remember { mutableStateListOf<ImportRow>() }
    var fixOpening by remember { mutableStateOf(true) }
    var fixClosing by remember { mutableStateOf(false) }
    val expanded = remember { mutableStateMapOf(RowStatus.NEW to true, RowStatus.PLANNED to true) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf<Int?>(null) }
    var csvName by remember { mutableStateOf<String?>(null) }
    var csvBytes by remember { mutableStateOf<ByteArray?>(null) }

    fun rebuild(st: BankStatement, acc: Long) {
        val from = (st.from ?: st.rows.minOf { it.executed }).minusDays(40)
        val to = (st.to ?: st.rows.maxOf { it.booked }).plusDays(10)
        val occ = Occurrences.build(fin.planned, fin.plannedExceptions, fin.transactions, from, to, fin.priceChanges) { p, day ->
            formulaAmount(p, day, fin, calcCtx)
        }
        rows.clear()
        rows.addAll(BankImport.plan(st, acc, fin, occ))
        // oprava odhadu mění částku pohybu → ať je vidět
        expanded[RowStatus.MATCHED] = rows.any { it.correction != null }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        loading = true; error = null
        scope.launch {
            try {
                val st = AirBankPdf.parse(PdfText.read(context, uri))
                statement = st
                val acc = accountId ?: BankImport.findAccount(fin.accounts, st.accountNumber)?.id
                accountId = acc
                if (acc != null) rebuild(st, acc)
            } catch (e: StatementFormatException) {
                error = e.message
            } catch (e: Exception) {
                error = "PDF se nepodařilo přečíst: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading = false
            }
        }
    }

    val pickCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        error = null
        scope.launch {
            runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "výpis.csv"
                    name to context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                }
            }.onSuccess { (name, b) ->
                when {
                    b.size > 5_000_000 -> error = "Soubor je moc velký (max. 5 MB)."
                    b.take(4096).any { it == 0.toByte() } || (b.size > 1 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) ->
                        error = "„$name“ není textový CSV soubor. Z Excelu ho ulož jako „CSV (oddělený středníkem)“."
                    else -> { csvName = name; csvBytes = b }
                }
            }.onFailure { error = "Soubor nejde přečíst: ${it.message}" }
        }
    }

    val st = statement
    val acc = accountId?.let { fin.accountById[it] }
    val cur = acc?.currency ?: st?.currency ?: s.defaultCurrency
    val dc = s.decimalComma
    fun money(v: Long) = Money.format(v, cur, dc)

    // Kontroly zůstatku
    val stFrom = st?.from; val stOpening = st?.openingBalance; val stTo = st?.to; val stClosing = st?.closingBalance
    val opening: BalanceCheck? = if (stFrom != null && stOpening != null && acc != null)
        BalanceCheck(stFrom.minusDays(1), stOpening, BankImport.appBalance(fin, acc.id, stFrom.minusDays(1))) else null
    val openingFix = if (fixOpening) opening?.diff ?: 0 else 0
    val closing: BalanceCheck? = if (stTo != null && stClosing != null && acc != null)
        BalanceCheck(stTo, stClosing,
            BankImport.appBalance(fin, acc.id, stTo) + BankImport.importedEffect(rows, stTo) + openingFix) else null
    val count = rows.count { it.include && it.status != RowStatus.DUPLICATE }

    AppScaffold(
        title = "Import výpisu z banky",
        onBack = { nav.popBackStack() },
        fab = {
            if (st != null && acc != null && done == null) ExtendedFloatingActionButton(
                onClick = {
                    loading = true
                    scope.launch {
                        val adj = buildList {
                            if (opening != null && openingFix != 0L) add(opening.date to openingFix)
                            if (closing != null && fixClosing && closing.diff != 0L) add(closing.date to closing.diff)
                        }
                        done = container.finance.applyBankImport(acc.id, rows.toList(), adj,
                            "výpis ${st.bank} ${st.from?.let(::d) ?: ""}–${st.to?.let { "${d(it)} ${it.year}" } ?: ""}")
                        loading = false
                    }
                },
                icon = { Icon(Icons.Default.Check, null) },
                text = { Text("Importovat ($count)") },
            )
        },
    ) { padding ->
        if (!fin.loaded || loading) { Loading(); return@AppScaffold }
        done?.let { n ->
            Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Hotovo", style = MaterialTheme.typography.headlineSmall)
                Text("Zapsáno nebo upraveno $n pohybů. Soubor s výpisem aplikace nikam neukládá.")
                Button(onClick = { nav.popBackStack() }) { Text("Zpět") }
            }
            return@AppScaffold
        }
        val csv = csvBytes
        if (st == null && csv != null && acc != null) {
            BankCsvSetup(csvName ?: "výpis.csv", csv, acc.currency, dc, padding) { parsed ->
                statement = parsed
                rebuild(parsed, acc.id)
            }
            return@AppScaffold
        }
        if (st == null) {
            Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pohyby z výpisu se spárují s tím, co už v aplikaci máš. Před zápisem uvidíš, co je nové, " +
                    "co potvrdí plánovanou platbu a jestli sedí zůstatek.")
                Button(onClick = { pick.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text("PDF výpis Air Bank")
                }
                Text("Účet se najde podle čísla účtu ve výpisu.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(8.dp))
                Dropdown("Účet pro CSV", fin.accounts.filter { !it.archived }, acc, { it.name }, { accountId = it.id }, Modifier.fillMaxWidth())
                OutlinedButton(enabled = acc != null, modifier = Modifier.fillMaxWidth(),
                    onClick = { pickCsv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "*/*")) }) {
                    Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text("CSV z libovolné banky")
                }
                Text("U CSV vybereš sloupce a uvidíš náhled, stejně jako u importu dluhů.", style = MaterialTheme.typography.bodySmall)
                Text("Soubor se jen přečte, aplikace si ho nikam neukládá.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            return@AppScaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOfNotNull(st.bank, st.accountNumber).joinToString(" · "), style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${st.from?.let(::d) ?: "?"} – ${st.to?.let { "${d(it)} ${it.year}" } ?: "?"} · ${st.rows.size} pohybů",
                            style = MaterialTheme.typography.bodySmall)
                        Dropdown("Účet v aplikaci", fin.accounts.filter { !it.archived }, acc, { it.name },
                            { accountId = it.id; rebuild(st, it.id) }, Modifier.fillMaxWidth(), enabled = csvBytes == null)
                        if (acc == null) Text("Výpis jsem nespároval s žádným účtem – vyber ho. (Číslo účtu u účtu v aplikaci ho příště najde samo.)",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        if (acc != null && acc.currency != st.currency) Text("Pozor: výpis je v ${st.currency}, účet v ${acc.currency}.",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        opening?.let { o ->
                            BalanceLine("Počáteční zůstatek (${d(o.date.plusDays(1))})", o, ::money)
                            if (o.diff != 0L) CheckLine(fixOpening, { fixOpening = it },
                                "Zapsat opravu zůstatku k ${d(o.date)} (${if (o.diff > 0) "+" else ""}${money(o.diff)})")
                        }
                        closing?.let { c ->
                            BalanceLine("Konečný zůstatek po importu (${d(c.date)})", c, ::money)
                            if (c.diff != 0L) {
                                Text("Rozdíl vyřešíš úpravou řádků níže (odškrtnutí, spárování), nebo opravou zůstatku.",
                                    style = MaterialTheme.typography.bodySmall)
                                CheckLine(fixClosing, { fixClosing = it },
                                    "Zapsat opravu zůstatku k ${d(c.date)} (${if (c.diff > 0) "+" else ""}${money(c.diff)})")
                            }
                        }
                    }
                }
            }
            if (acc != null) RowStatus.entries.forEach { status ->
                val idx = rows.indices.filter { rows[it].status == status }
                if (idx.isEmpty()) return@forEach
                val open = expanded[status] == true
                item(key = "h$status") {
                    Row(Modifier.fillMaxWidth().clickable { expanded[status] = !open }.padding(top = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${status.label} (${idx.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                            color = if (status == RowStatus.NEW) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                }
                if (open) items(idx, key = { "r${rows[it].bank.code}" }) { i ->
                    ImportRowView(rows[i], fin, ::money, onToggle = { rows[i] = rows[i].copy(include = it) }, onClick = { editing = i })
                }
            }
        }
    }

    editing?.let { i ->
        RowEditDialog(rows[i], fin, cur, dc, onDismiss = { editing = null }) { rows[i] = it; editing = null }
    }
}

@Composable
private fun BalanceLine(label: String, c: BalanceCheck, money: (Long) -> String) {
    val ok = c.diff == 0L
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(
            if (ok) "Sedí: ${money(c.statement)} ✓"
            else "Výpis ${money(c.statement)} · aplikace ${money(c.app)} · rozdíl ${money(c.diff)}",
            color = if (ok) Color(0xFF43A047) else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CheckLine(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ImportRowView(r: ImportRow, fin: FinanceState, money: (Long) -> String, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dup = r.status == RowStatus.DUPLICATE
    Row(Modifier.fillMaxWidth().clickable(enabled = !dup, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(r.include, onToggle, enabled = !dup)
        Column(Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val what = when {
                r.kind == TxKind.TRANSFER -> "převod " + (if (r.bank.amount > 0) "z " else "na ") + (fin.accountById[r.otherAccountId ?: -1]?.name ?: "?")
                r.status == RowStatus.PLANNED -> "plán ${r.occurrence?.let { d(it.date) } ?: ""}"
                r.status == RowStatus.MATCHED && r.correction != null -> "opraví odhad ${r.matchedTx?.let { money(it.amount) } ?: ""}"
                r.status == RowStatus.MATCHED -> "už zapsáno"
                else -> r.categoryId?.let { fin.categoryById[it] }?.let { categoryLabel(it, fin) } ?: "bez kategorie"
            }
            Text("${d(r.bank.booked)} · ${r.bank.type} · $what", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(money(r.bank.amount), style = MaterialTheme.typography.bodyMedium,
            color = if (r.bank.amount > 0) Color(0xFF43A047) else cs.onSurface)
    }
}

@Composable
private fun RowEditDialog(r: ImportRow, fin: FinanceState, cur: String, dc: Boolean, onDismiss: () -> Unit, onSave: (ImportRow) -> Unit) {
    var title by remember { mutableStateOf(r.title) }
    var kind by remember { mutableStateOf(r.kind) }
    var categoryId by remember { mutableStateOf(r.categoryId) }
    var other by remember { mutableStateOf(r.otherAccountId) }
    var status by remember { mutableStateOf(r.status) }
    val incoming = r.bank.amount > 0
    val editable = status == RowStatus.NEW
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Money.format(r.bank.amount, cur, dc)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOf(r.bank.type, r.bank.name, r.bank.counterAccount).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
                r.bank.details.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                r.bank.foreign?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (!editable) {
                    Text(if (status == RowStatus.PLANNED) "Potvrdí plánovanou platbu „${r.title}“." else if (r.correction != null) "Spáruje se s „${r.title}“ a odhad podle ČNB ${r.matchedTx?.let { Money.format(it.amount, cur, dc) } ?: ""} opraví na skutečnou částku."
                        else "Spáruje se s „${r.title}“ (nic nového se nezapíše).")
                    OutlinedButton(onClick = { status = RowStatus.NEW; kind = if (incoming) TxKind.INCOME else TxKind.EXPENSE }) {
                        Text("Nepárovat, přidat jako nový")
                    }
                } else {
                    OutlinedTextField(title, { title = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val kinds = listOf(if (incoming) TxKind.INCOME else TxKind.EXPENSE, TxKind.TRANSFER)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        kinds.forEachIndexed { i, k ->
                            SegmentedButton(kind == k, { kind = k }, SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(k.label) }
                        }
                    }
                    if (kind == TxKind.TRANSFER) {
                        val accs = fin.accounts.filter { !it.archived }
                        AccountDropdown(if (incoming) "Z účtu" else "Na účet", accs, accs.firstOrNull { it.id == other },
                            { other = it.id }, Modifier.fillMaxWidth())
                    } else {
                        val cats = categoryTree(fin, if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE)
                        val none = cz.natsu.accountant.data.Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt())
                        CategoryDropdown("Kategorie", listOf(none) + cats, cats.firstOrNull { it.id == categoryId } ?: none, fin,
                            { categoryId = it.id.takeIf { id -> id > 0 } }, Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    if (status != r.status) r.copy(status = status, kind = kind, title = AirBankPdf.title(r.bank), categoryId = null,
                        matchedTx = null, occurrence = null, include = true)
                    else if (editable) r.copy(title = title.trim().ifBlank { r.title }, kind = kind, categoryId = categoryId,
                        otherAccountId = if (kind == TxKind.TRANSFER) other else null, include = true)
                    else r
                )
            }) { Text("Hotovo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
