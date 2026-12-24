@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.InvoiceFiles
import cz.natsu.accountant.data.InvoiceImport
import cz.natsu.accountant.data.ReceivedDoc
import cz.natsu.accountant.data.ReceivedDocs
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
import java.time.LocalDate

/** Přijaté doklady: seznam po letech a import z ISDOC ([ReceivedDocs]). Odpočet a výdaje z nich počítá TaxReport. */
@Composable
fun ReceivedDocsScreen(nav: NavController) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val st = rememberSettings()
    val context = LocalContext.current
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var chosenYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var parsed by remember { mutableStateOf<InvoiceImport.Parsed?>(null) }
    var off by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val plan = remember(parsed, d, fin) { val p = parsed; if (p == null || d == null) emptyList() else ReceivedDocs.import(p.docs, d.suppliers, d.received, fin) }
    val chosen = plan.filterIndexed { i, r -> r.skip == null && i !in off }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true; message = null; off = emptySet()
            runCatching { withContext(Dispatchers.IO) { InvoiceImport.parse(InvoiceFiles.read(context, uris)) } }
                .onSuccess { parsed = it; if (it.docs.isEmpty() && it.errors.isEmpty()) message = "V souboru není žádný doklad." }
                .onFailure { message = it.message ?: "Soubor se nepodařilo přečíst." }
            busy = false
        }
    }
    fun money(v: Long) = Money.format(v, "CZK", st.decimalComma)

    AppScaffold(title = "Přijaté doklady", onBack = { nav.popBackStack() }) { padding ->
        if (d == null || !fin.loaded) { Loading(); return@AppScaffold }
        val years = d.received.map { LocalDate.ofEpochDay(it.taxDate).year }.distinct().sortedDescending()
        val year = chosenYear?.takeIf { it in years } ?: years.firstOrNull()
        val list = d.received.filter { LocalDate.ofEpochDay(it.taxDate).year == year }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (parsed == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(Icons.Default.Add, "Nový doklad", Modifier.weight(1f)) { nav.navigate(Routes.receivedDoc()) }
                        ActionButton(Icons.Default.FileUpload, "Ze souboru", Modifier.weight(1f), primary = false, enabled = !busy) { pick.launch(arrayOf("*/*")) }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(Icons.Default.Check, "Uložit ${chosen.size}", Modifier.weight(1f), enabled = chosen.isNotEmpty() && !busy) {
                            busy = true
                            scope.launch {
                                val n = chosen.size
                                runCatching { dao.insertReceived(chosen.map { it.doc.copy(id = 0) }) }
                                    .onSuccess { message = "Uloženo dokladů: $n."; parsed = null }.onFailure { message = "Uložení se nepovedlo: ${it.message}" }
                                busy = false
                            }
                        }
                        ActionButton(Icons.Default.Close, "Zrušit", Modifier.weight(1f), primary = false) { parsed = null }
                    }
                    message?.let { Text(it, fontWeight = FontWeight.SemiBold) }
                    parsed?.errors?.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (parsed == null && list.isEmpty()) Text("Sem patří faktury a účtenky, které platíš za podnikání. Počítá se z nich odpočet DPH a skutečné výdaje. Ze souboru umím ISDOC a Peppol UBL, i víc dokladů v ZIPu.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (parsed == null && years.size > 1) Dropdown("Rok", years, year, { "$it" }, { chosenYear = it }, Modifier.fillMaxWidth())
                    if (parsed == null && list.isNotEmpty()) Text("Celkem ${money(list.sumOf { it.total })} · nezaplaceno ${money(list.filter { ReceivedDocs.paidDay(it, fin) == null }.sumOf { it.total })}",
                        fontWeight = FontWeight.SemiBold)
                }
            }
            if (parsed != null) itemsIndexed(plan) { i, r ->
                val toggle = { off = if (i in off) off - i else off + i }
                ListItem(
                    modifier = if (r.skip == null) Modifier.clickable(onClick = toggle) else Modifier,
                    leadingContent = { Checkbox(r.skip == null && i !in off, { toggle() }, enabled = r.skip == null) },
                    headlineContent = { Text(r.doc.partner.ifBlank { "Bez dodavatele" }) },
                    supportingContent = {
                        Column {
                            Text("${r.doc.number} · ${fmtDay(r.doc.taxDate)}")
                            r.skip?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            r.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    },
                    trailingContent = { Text(money(r.doc.total), fontWeight = FontWeight.SemiBold) },
                )
            } else items(list, key = { it.id }) { x ->
                val paid = ReceivedDocs.paidDay(x, fin)
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.receivedDoc(x.id)) },
                    headlineContent = { Text(x.partner) },
                    supportingContent = { Text("${x.number} · ${fmtDay(x.taxDate)} · ${if (paid == null) "nezaplaceno" else "zaplaceno ${fmtDay(paid)}"}") },
                    trailingContent = { Text(money(x.total), fontWeight = FontWeight.SemiBold) },
                )
            }
        }
    }
}

@Composable
fun ReceivedDocScreen(nav: NavController, id: Long) {
    val d = rememberInvoiceData()
    AppScaffold(title = if (id == 0L) "Nový doklad" else "Přijatý doklad", onBack = { nav.popBackStack() }) { padding ->
        if (d == null) { Loading(); return@AppScaffold }
        val old = d.received.firstOrNull { it.id == id }
        if (id != 0L && old == null) return@AppScaffold
        ReceivedDocEditor(nav, d, old, Modifier.padding(padding))
    }
}

@Composable
private fun ReceivedDocEditor(nav: NavController, d: InvoiceData, old: ReceivedDoc?, modifier: Modifier) {
    val fin = rememberFinance()
    val st = rememberSettings()
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    var f by remember(old?.id) { mutableStateOf(old ?: ReceivedDoc(supplierId = d.suppliers.firstOrNull()?.id, partner = "", number = "", taxDate = todayDay())) }
    /** Částky tak, jak je uživatel píše. */
    var texts by remember(old?.id) { mutableStateOf(mapOf("base21" to f.base21, "vat21" to f.vat21, "base12" to f.base12, "vat12" to f.vat12, "base0" to f.base0).mapValues { ReceivedDocs.input(it.value) }) }
    var percent by remember(old?.id) { mutableStateOf(f.percent.toString()) }
    var tried by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    fun amount(k: String) = ReceivedDocs.parse(texts.getValue(k))
    val bad = texts.keys.any { amount(it) == null }
    val payer = d.suppliers.firstOrNull { it.id == f.supplierId }?.vatPayer == true
    val doc = f.copy(base21 = amount("base21") ?: 0, vat21 = amount("vat21") ?: 0, base12 = amount("base12") ?: 0, vat12 = amount("vat12") ?: 0, base0 = amount("base0") ?: 0, percent = percent.toIntOrNull() ?: 0)
    val check = ReceivedDocs.check(doc, payer, d.received)
    // neplátce zadává jen celkovou částku, rozpis daně potřebuje jen u nákupů, kde ji přiznává sám
    val split = payer || doc.selfAssessed || doc.vat != 0L

    fun base(k: String, vatKey: String, rate: Int, v: String) {
        val before = amount(k); val auto = before != null && ReceivedDocs.vatOf(before, rate) == amount(vatKey)
        texts = texts + (k to v)
        // dokud daň nikdo nepřepsal, počítá se ze základu
        ReceivedDocs.parse(v)?.let { if (auto) texts = texts + (vatKey to ReceivedDocs.input(ReceivedDocs.vatOf(it, rate))) }
    }

    Column(modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SField("Dodavatel", f.partner) { f = f.copy(partner = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SField("IČ", f.ico, KeyboardType.Number, modifier = Modifier.weight(1f)) { v -> f = f.copy(ico = v.filter(Char::isDigit).take(8)) }
            SField("DIČ", f.dic, modifier = Modifier.weight(1f)) { f = f.copy(dic = ReceivedDocs.cleanDic(it)) }
        }
        SField("Číslo dokladu", f.number) { f = f.copy(number = it) }
        DateField(dayToMillis(f.taxDate), { f = f.copy(taxDate = millisToDay(it)) }, Modifier.fillMaxWidth(), "Datum plnění")
        if (payer || f.kind != ReceivedDocs.DOMESTIC || split) Dropdown("Druh", ReceivedDocs.KINDS.map { it.first }, f.kind, { k -> ReceivedDocs.KINDS.first { it.first == k }.second }, { f = f.copy(kind = it) }, Modifier.fillMaxWidth())
        else TextButton(onClick = { f = f.copy(kind = ReceivedDocs.FOREIGN) }) { Text("Nákup z EU nebo ciziny, daň přiznávám já") }
        val codes = ReceivedDocs.codes(f.kind)
        if (codes.isNotEmpty() && (payer || f.kind == ReceivedDocs.FOREIGN)) Dropdown(if (f.kind == ReceivedDocs.REVERSE) "Předmět plnění" else "Co nakupuješ", codes,
            codes.firstOrNull { it.first == f.vatCode } ?: codes.first(), { it.second }, { f = f.copy(vatCode = it.first) }, Modifier.fillMaxWidth())

        if (split) for ((rate, b, v) in listOf(Triple(21, "base21", "vat21"), Triple(12, "base12", "vat12"))) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SField("Základ $rate %", texts.getValue(b), KeyboardType.Decimal, modifier = Modifier.weight(1f)) { base(b, v, rate, it) }
            SField("Daň $rate %", texts.getValue(v), KeyboardType.Decimal, modifier = Modifier.weight(1f)) { texts = texts + (v to it) }
        }
        SField(if (split) "Bez daně" else "Částka celkem", texts.getValue("base0"), KeyboardType.Decimal) { texts = texts + ("base0" to it) }
        Text("K úhradě ${Money.format(doc.total, "CZK", st.decimalComma)}", fontWeight = FontWeight.Bold)
        Text("Všechno v Kč, cizí měnu přepočti. Dobropis zadej s mínusem.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SField("Podíl pro podnikání (%)", percent, KeyboardType.Number) { percent = it.filter(Char::isDigit).take(3) }

        // úhrada: bez platby, jen datum, nebo konkrétní pohyb
        val linked = f.transactionId?.let { id -> fin.transactions.firstOrNull { it.id == id } }
        val offers = remember(doc, fin, d.received) { ReceivedDocs.payments(doc, fin, d.received).take(10) }
        val options = listOf(0L, -1L) + (listOfNotNull(linked) + offers).map { it.id }.distinct()
        val now = linked?.id ?: if (f.paidDate != null) -1L else 0L
        Dropdown("Úhrada", options, now, { o ->
            when (o) {
                0L -> "Nezaplaceno"; -1L -> "Zaplaceno, bez pohybu v aplikaci"
                else -> fin.transactions.first { it.id == o }.let { "${fmtDay(ReceivedDocs.payDay(it))} · ${it.title}" }
            }
        }, { o ->
            f = when (o) {
                0L -> f.copy(transactionId = null, paidDate = null)
                -1L -> f.copy(transactionId = null, paidDate = f.paidDate ?: f.taxDate)
                else -> f.copy(transactionId = o, paidDate = ReceivedDocs.payDay(fin.transactions.first { it.id == o }))
            }
        }, Modifier.fillMaxWidth())
        if (now == -1L) DateField(dayToMillis(f.paidDate!!), { f = f.copy(paidDate = millisToDay(it)) }, Modifier.fillMaxWidth(), "Zaplaceno dne")

        if (payer && f.kind == ReceivedDocs.DOMESTIC) {
            DateField(dayToMillis(f.claimDate ?: f.taxDate), { v -> f = f.copy(claimDate = millisToDay(v).takeIf { it != f.taxDate }) }, Modifier.fillMaxWidth(), "Odpočet uplatnit k")
            Text("Když doklad dostaneš až v dalším období, dej sem den, kdy ti přišel.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (d.suppliers.size > 1) Dropdown("Moje podnikání", d.suppliers, d.suppliers.firstOrNull { it.id == f.supplierId }, { it.name }, { f = f.copy(supplierId = it.id) }, Modifier.fillMaxWidth())
        SField("Poznámka", f.note, singleLine = false) { f = f.copy(note = it) }

        check.warnings.forEach { Text(it, color = MaterialTheme.colorScheme.tertiary) }
        if (tried) { if (bad) Text("Některá částka není číslo.", color = MaterialTheme.colorScheme.error); check.errors.forEach { Text(it, color = MaterialTheme.colorScheme.error) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(Icons.Default.Check, "Uložit", Modifier.weight(1f), enabled = !saving) {
                tried = true
                if (!bad && check.errors.isEmpty()) {
                    saving = true
                    val out = doc.copy(partner = doc.partner.trim(), number = doc.number.trim(), claimDate = doc.claimDate.takeIf { doc.kind == ReceivedDocs.DOMESTIC }, vatCode = ReceivedDocs.cleanCode(doc))
                    scope.launch { if (old == null) dao.insertReceived(out) else dao.updateReceived(out); nav.popBackStack() }
                }
            }
            if (old != null) IconButton({ delete = true }) { Icon(Icons.Default.Delete, "Smazat doklad", tint = MaterialTheme.colorScheme.error) }
        }
    }
    if (delete && old != null) AlertDialog(
        onDismissRequest = { delete = false }, title = { Text("Smazat doklad?") }, text = { Text("${old.partner}, ${old.number}. Platba v pohybech zůstane.") },
        confirmButton = { TextButton({ delete = false; scope.launch { nav.popBackStack(); dao.deleteReceived(old) } }) { Text("Smazat") } },
        dismissButton = { TextButton({ delete = false }) { Text("Zrušit") } },
    )
}
