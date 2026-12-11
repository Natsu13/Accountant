package cz.natsu.accountant.web

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

private val Green = Color(0xFF2E7D32)
private val Red = Color(0xFFC62828)

@Composable
fun Dot(color: Int, size: Int = 12) =
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(color)))

// ---------- přehled ----------

@Composable
fun OverviewScreen(fin: Finance, onOpenTransactions: () -> Unit) {
    val visible = fin.accounts.filter { !it.archived }
    val totals = visible.filter { it.inOverview }.groupBy { it.currency }
        .mapValues { (_, l) -> l.sumOf { fin.balances[it.uid] ?: 0 } }
    LazyVerticalGrid(GridCells.Adaptive(260.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Celkem", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (totals.isEmpty()) Text("Žádné účty. Založ je v aplikaci.", style = MaterialTheme.typography.bodyLarge)
                for ((cur, sum) in totals) Text(Money.format(sum, cur), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold, color = if (sum < 0) Red else MaterialTheme.colorScheme.onSurface)
            }
        }
        val groups = visible.groupBy { it.group }
        for ((group, accounts) in groups.entries.sortedBy { it.key }) {
            if (group.isNotEmpty() || groups.size > 1) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(group.ifEmpty { "Bez skupiny" }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            }
            items(accounts, key = { it.uid }) { a ->
                val bal = fin.balances[a.uid] ?: 0
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(a.color); Spacer(Modifier.width(8.dp))
                            Text(a.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(Money.format(bal, a.currency), style = MaterialTheme.typography.headlineSmall,
                            color = if (bal < 0) Red else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Text("Poslední pohyby", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onOpenTransactions) { Text("Všechny pohyby") }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Card { Column { for (t in fin.txs.take(12)) TxRow(fin, t, false) {} } }
        }
    }
}

@Composable
private fun TxRow(fin: Finance, t: Tx, selected: Boolean, onClick: () -> Unit) {
    val acc = fin.accountByUid[t.accountUid]
    val cur = acc?.currency ?: "CZK"
    val sign = when (t.kind) { TxKind.EXPENSE -> -1; TxKind.TRANSFER -> 0; else -> 1 }
    Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(fin.categoryByUid[t.categoryUid]?.color ?: acc?.color ?: 0xFF9E9E9E.toInt(), 10)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title.ifBlank { fin.categoryPath(t.categoryUid).ifBlank { t.kind.label } }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                append(formatDate(t.timestamp)); append(" · "); append(acc?.name ?: "?")
                if (t.kind == TxKind.TRANSFER) { append(" → "); append(fin.accountByUid[t.toAccountUid]?.name ?: "?") }
                fin.categoryPath(t.categoryUid).takeIf { it.isNotEmpty() }?.let { append(" · "); append(it) }
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val amount = if (sign < 0) -t.amount else t.amount
        Text(Money.format(amount, cur), fontWeight = FontWeight.Medium,
            color = when { sign == 0 -> MaterialTheme.colorScheme.onSurface; amount < 0 -> Red; else -> Green })
    }
}

// ---------- pohyby: seznam + editor vedle sebe ----------

@Composable
fun TransactionsScreen(store: VaultStore, fin: Finance) {
    var selected by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var accountFilter by remember { mutableStateOf<String?>(null) }
    val list = remember(fin, query, accountFilter) {
        val q = query.trim().lowercase()
        fin.txs.filter { t ->
            (accountFilter == null || t.accountUid == accountFilter || t.toAccountUid == accountFilter) &&
                (q.isEmpty() || t.title.lowercase().contains(q) || t.note.lowercase().contains(q) ||
                    fin.categoryPath(t.categoryUid).lowercase().contains(q))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val editorWidth = if (maxWidth < 1000.dp) 340.dp else 420.dp
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Hledat") }, singleLine = true, modifier = Modifier.weight(1f))
                Picker("Účet", fin.accounts.filter { !it.archived }.map { it.uid to it.name }, accountFilter, "Všechny účty",
                    Modifier.width(180.dp)) { accountFilter = it }
                Button({ creating = true; selected = null }) { Text("+ Nový pohyb") }
            }
            Text("${list.size} pohybů", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.uid }) { t -> TxRow(fin, t, t.uid == selected) { selected = t.uid; creating = false } }
            }
        }
        val editing = selected?.let { uid -> fin.txs.firstOrNull { it.uid == uid } }
        Card(Modifier.width(editorWidth).fillMaxHeight()) {
            if (editing != null || creating) {
                key(editing?.uid ?: "new") {
                    TxEditor(store, fin, editing, onDone = { uid -> selected = uid; creating = false })
                }
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Vyber pohyb nebo založ nový", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    }
}

/** Jednoduchý výběr ze seznamu (tlačítko + menu). */
@Composable
fun Picker(label: String, options: List<Pair<String, String>>, value: String?, noneLabel: String?, modifier: Modifier = Modifier, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Text(options.firstOrNull { it.first == value }?.second ?: noneLabel ?: label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            if (noneLabel != null) DropdownMenuItem({ Text(noneLabel) }, { onPick(null); open = false })
            for ((id, name) in options) DropdownMenuItem({ Text(name) }, { onPick(id); open = false })
        }
    }
}

@Composable
private fun TxEditor(store: VaultStore, fin: Finance, tx: Tx?, onDone: (String?) -> Unit) {
    val accounts = fin.accounts.filter { !it.archived || it.uid == tx?.accountUid || it.uid == tx?.toAccountUid }
    var kind by remember { mutableStateOf(tx?.kind ?: TxKind.EXPENSE) }
    var accountUid by remember { mutableStateOf(tx?.accountUid ?: accounts.firstOrNull()?.uid) }
    var toAccountUid by remember { mutableStateOf(tx?.toAccountUid) }
    val currency = fin.accountByUid[accountUid]?.currency ?: "CZK"
    val toCurrency = fin.accountByUid[toAccountUid]?.currency
    var amount by remember { mutableStateOf(tx?.let { Money.toInput(it.amount, currency) } ?: "") }
    var toAmount by remember { mutableStateOf(tx?.toAmount?.let { Money.toInput(it, toCurrency ?: currency) } ?: "") }
    var title by remember { mutableStateOf(tx?.title ?: "") }
    var note by remember { mutableStateOf(tx?.note ?: "") }
    var categoryUid by remember { mutableStateOf(tx?.categoryUid) }
    var date by remember { mutableStateOf(formatDate(tx?.timestamp ?: nowMs())) }
    var receipt by remember { mutableStateOf(tx?.fields?.str("receiptImage")) }
    var attachments by remember { mutableStateOf(tx?.fields?.str("attachments").orEmpty().lines().filter { it.isNotBlank() }) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val crossCurrency = kind == TxKind.TRANSFER && toCurrency != null && toCurrency != currency

    fun save() {
        val acc = accountUid ?: return run { error = "Vyber účet" }
        val minor = Money.parse(amount, currency) ?: return run { error = "Neplatná částka" }
        if (kind != TxKind.ADJUSTMENT && minor < 0) return run { error = "Částka musí být kladná" }
        if (kind == TxKind.TRANSFER && (toAccountUid == null || toAccountUid == acc)) return run { error = "Vyber jiný cílový účet" }
        val toMinor = if (crossCurrency) Money.parse(toAmount, toCurrency!!) ?: return run { error = "Neplatná připsaná částka" } else null
        val (y, m, d) = parseDate(date) ?: return run { error = "Datum ve tvaru 31. 12. 2026" }
        val old = tx?.let { localParts(it.timestamp) }
        val ts = localMs(y, m, d, old?.hour ?: 12, old?.minute ?: 0)
        val validCategory = categoryUid?.takeIf { c -> fin.categoryByUid[c]?.income == (kind == TxKind.INCOME) && kind != TxKind.TRANSFER && kind != TxKind.ADJUSTMENT }
        val uid = tx?.uid ?: newUid()
        val f = LinkedHashMap<String, JsonElement>()
        if (tx != null) f.putAll(tx.fields) else {
            // všechna povinná pole jako v aplikaci (Entities.kt: Transaction)
            f["alias"] = JsonPrimitive(newAlias(title.ifBlank { kind.label }, store))
            for (k in listOf("plannedId", "occurrenceDate", "receiptImage", "externalId")) f[k] = JsonNull
            f["expression"] = JsonPrimitive(""); f["attachments"] = JsonPrimitive(""); f["tags"] = JsonPrimitive("")
        }
        f["kind"] = JsonPrimitive(kind.name)
        f["accountId"] = JsonPrimitive(acc)
        f["toAccountId"] = if (kind == TxKind.TRANSFER) JsonPrimitive(toAccountUid) else JsonNull
        f["amount"] = JsonPrimitive(minor)
        f["toAmount"] = toMinor?.let { JsonPrimitive(it) } ?: JsonNull
        f["categoryId"] = validCategory?.let { JsonPrimitive(it) } ?: JsonNull
        f["timestamp"] = JsonPrimitive(ts)
        f["title"] = JsonPrimitive(title.trim())
        f["note"] = JsonPrimitive(note)
        f["receiptImage"] = receipt?.let { JsonPrimitive(it) } ?: JsonNull
        f["attachments"] = JsonPrimitive(attachments.joinToString("\n"))
        if (tx != null && Money.toInput(tx.amount, currency) != amount.trim()) f["expression"] = JsonPrimitive("")
        store.put("transactions", uid, f)
        store.syncInBackground()
        onDone(uid)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (tx == null) "Nový pohyb" else "Úprava pohybu", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in TxKind.entries) FilterChip(kind == k, { kind = k }, label = { Text(k.label) })
        }
        OutlinedTextField(title, { title = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(amount, { amount = it }, label = { Text("Částka") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            suffix = { Text(Money.symbol(currency)) })
        LabeledPicker(if (kind == TxKind.TRANSFER) "Z účtu" else "Účet", accounts.map { it.uid to it.name }, accountUid, null) { accountUid = it }
        if (kind == TxKind.TRANSFER) {
            LabeledPicker("Na účet", accounts.filter { it.uid != accountUid }.map { it.uid to it.name }, toAccountUid, null) { toAccountUid = it }
            if (crossCurrency) OutlinedTextField(toAmount, { toAmount = it }, label = { Text("Připsáno") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), suffix = { Text(Money.symbol(toCurrency!!)) })
        }
        if (kind == TxKind.EXPENSE || kind == TxKind.INCOME) {
            LabeledPicker("Kategorie", fin.categoryTree(kind == TxKind.INCOME).map { it.uid to fin.categoryPath(it.uid) }, categoryUid, "Bez kategorie") { categoryUid = it }
        }
        OutlinedTextField(date, { date = it }, label = { Text("Datum") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        ReceiptSection(store, receipt, attachments, onReceipt = { receipt = it }, onAttachments = { attachments = it })
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(::save) { Text("Uložit") }
            OutlinedButton({ onDone(tx?.uid) }) { Text("Zrušit") }
            Spacer(Modifier.weight(1f))
            if (tx != null) TextButton({ confirmDelete = true }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmDelete && tx != null) AlertDialog({ confirmDelete = false },
        title = { Text("Smazat pohyb?") },
        text = { Text("„${tx.title.ifBlank { tx.kind.label }}“ se smaže i v ostatních zařízeních.") },
        confirmButton = {
            TextButton({
                // jako CASCADE v aplikaci: i položky účtenky
                store.all("transaction_items").filter { it.fields.str("transactionId") == tx.uid }.forEach { store.delete("transaction_items", it.uid) }
                store.delete("transactions", tx.uid)
                confirmDelete = false
                store.syncInBackground()
                onDone(null)
            }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Zrušit") } })
}

@Composable
fun LabeledPicker(label: String, options: List<Pair<String, String>>, value: String?, noneLabel: String?, onPick: (String?) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Picker(label, options, value, noneLabel, Modifier.fillMaxWidth(), onPick)
    }
}

/** Fotka účtenky a přílohy pohybu: zobrazení (dešifruje se v prohlížeči) a nahrání z počítače. */
@Composable
private fun ReceiptSection(store: VaultStore, receipt: String?, attachments: List<String>, onReceipt: (String?) -> Unit, onAttachments: (List<String>) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    fun upload(accept: String, done: (String) -> Unit) {
        scope.launch {
            val f = pickFile(accept) ?: return@launch
            busy = true; msg = null
            try {
                val safe = f.name.lowercase().replace(Regex("[^a-z0-9._-]+"), "_").takeLast(60)
                val name = "web_${nowMs()}_$safe"
                Files.upload(store, name, f.bytes)
                done(name)
            } catch (e: Throwable) {
                msg = "Nahrání selhalo: ${e.message ?: e}"
            } finally { busy = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Účtenka", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (receipt != null) {
            var bitmap by remember(receipt) { mutableStateOf<ImageBitmap?>(null) }
            var bytes by remember(receipt) { mutableStateOf<ByteArray?>(null) }
            var state by remember(receipt) { mutableStateOf("Načítám účtenku…") }
            LaunchedEffect(receipt) {
                state = try {
                    val b = Files.load(store, receipt)
                    if (b == null) "Účtenka ještě není na serveru (telefon ji nahraje při synchronizaci na Wi-Fi)."
                    else { bytes = b; bitmap = Files.image(b); if (bitmap == null) "Soubor nejde zobrazit jako obrázek." else "" }
                } catch (e: Throwable) { "Účtenku se nepodařilo načíst: ${e.message ?: e}" }
            }
            bitmap?.let { bm ->
                Image(bm, "Účtenka", Modifier.fillMaxWidth().heightIn(max = 420.dp).clickable { bytes?.let { Files.open(receipt, it) } },
                    contentScale = ContentScale.Fit)
            }
            if (state.isNotEmpty()) Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ upload("image/*") { onReceipt(it) } }, enabled = !busy) { Text(if (receipt == null) "Nahrát účtenku" else "Vyměnit") }
            if (receipt != null) TextButton({ onReceipt(null) }) { Text("Odebrat") }
        }
        Text("Přílohy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (a in attachments) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                scope.launch {
                    msg = null
                    try { Files.load(store, a)?.let { Files.open(a, it) } ?: run { msg = "Příloha ještě není na serveru." } }
                    catch (e: Throwable) { msg = "Přílohu se nepodařilo načíst: ${e.message ?: e}" }
                }
            }, Modifier.weight(1f)) { Text(a, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            TextButton({ onAttachments(attachments - a) }) { Text("Odebrat") }
        }
        OutlinedButton({ upload("image/*,application/pdf") { onAttachments(attachments + it) } }, enabled = !busy) { Text("Přidat přílohu") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        msg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("Rozpoznání položek (OCR) zůstává v telefonu.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
