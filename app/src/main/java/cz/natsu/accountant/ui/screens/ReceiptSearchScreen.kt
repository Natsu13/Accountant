@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.imePadding
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.DebtItem
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.receipt.ReceiptMeta
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.ReceiptPreview
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch

/** Čtení kódu z papírové účtenky: vyfocením nebo z obrázku. */
class ReceiptCodeScan(val busy: Boolean, val message: String?, val takePhoto: () -> Unit, val pickImage: () -> Unit)

/** [onCode] dostane přečtený kód; z více kódů ten, ke kterému existuje uložená účtenka. */
@Composable
fun rememberReceiptCodeScan(onCode: (String) -> Unit): ReceiptCodeScan {
    val context = LocalContext.current
    val store = LocalContainer.current.receipts
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun handle(uri: Uri) {
        busy = true
        message = null
        scope.launch {
            try {
                val codes = store.readCodes(uri)
                if (codes.isEmpty()) message = "Na obrázku se nenašel žádný kód. Vyfoť ho zblízka a ostře."
                else onCode(codes.firstOrNull { store.findByCode(it).isNotEmpty() } ?: codes.first())
            } catch (e: Exception) {
                message = "Nepovedlo se: ${e.message}"
            }
            busy = false
        }
    }

    val cameraUri = remember { FileProvider.getUriForFile(context, context.packageName + ".files", store.cameraFile()) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) handle(cameraUri) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { handle(it) } }
    return ReceiptCodeScan(busy, message, { takePicture.launch(cameraUri) },
        { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
}

/**
 * Najít účtenku podle kódu, který je na ní vytištěný (čárový / QR): vyfotit kód, vybrat obrázek
 * nebo kód napsat. Ukáže, kde je fotka uložená, u kterých plateb a dluhů je a její položky.
 * [file] = cesta k fotce: ukáže rovnou tuhle účtenku (z hledání v celé aplikaci).
 */
@Composable
fun ReceiptSearchScreen(nav: NavController, file: String = "") {
    val store = LocalContainer.current.receipts
    val fin = rememberFinance()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<String, ReceiptMeta>>?>(null) }
    val scan = rememberReceiptCodeScan { query = it }

    LaunchedEffect(query, file) {
        results = if (file.isNotEmpty()) store.all().filter { it.first == file } else if (query.isBlank()) null else store.findByCode(query)
    }

    AppScaffold(title = if (file.isNotEmpty()) "Účtenka" else "Najít účtenku", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (file.isEmpty()) {
            item {
                Text("Vyfoť čárový nebo QR kód z papírové účtenky (nebo vyber obrázek) a najde se uložená fotka, " +
                    "platby a dluhy, ke kterým patří.", style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !scan.busy, onClick = scan.takePhoto, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("Vyfotit kód")
                    }
                    OutlinedButton(enabled = !scan.busy, onClick = scan.pickImage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("Z obrázku")
                    }
                }
            }
            item {
                OutlinedTextField(
                    query, { query = it }, label = { Text("Kód z účtenky") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Smazat") } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (scan.busy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("  Hledám kód…") } }
            scan.message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error) } }
            }
            results?.let { list ->
                if (list.isEmpty()) item {
                    if (file.isNotEmpty()) Text("Fotka účtenky už v telefonu není.")
                    else Text("Účtenka s tímhle kódem není uložená. (Kód se ukládá při čtení účtenky – starší účtenky " +
                        "ho mít nemusí, pomůže u nich „Přečíst znovu“.)")
                }
                items(list, key = { it.first }) { (path, meta) -> ReceiptResult(nav, fin, path, meta) }
            }
        }
    }
}

@Composable
private fun ReceiptResult(nav: NavController, fin: FinanceState, path: String, meta: ReceiptMeta) {
    val s = rememberSettings()
    val txs = fin.transactions.filter { it.receiptImage == path }
    val debts = fin.debtItems.filter { it.receiptImage == path }
    // Všechny položky účtenky (zaškrtnutí platí jen pro poslední použití ve skeneru)
    val items = meta.items
    var showItems by rememberSaveable(path) { mutableStateOf(false) }
    val file = remember(path) { java.io.File(path) }
    fun amountText(v: String): String {
        val t = runCatching { java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() }.getOrDefault(v)
        return if (s.decimalComma) t.replace('.', ',') else t
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(meta.shop.ifBlank { "Účtenka" } + (meta.total.takeIf { it.isNotBlank() }?.let { " · ${amountText(it)}" } ?: ""),
                style = MaterialTheme.typography.titleMedium)
            Text("Uložená ${formatDate(file.lastModified())} · ${file.name}\n${file.parent}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ReceiptPreview(path, emptyList(), MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth())

            SectionTitle(if (txs.isEmpty()) "Platby: u žádné není" else "Platby", Modifier.padding(0.dp))
            txs.forEach { t -> TxRow(t, fin, s.decimalComma) { nav.navigate(Routes.txEdit(t.id)) } }

            if (debts.isNotEmpty()) {
                SectionTitle("Dluhy (lidé)", Modifier.padding(0.dp))
                debts.forEach { d -> DebtResult(nav, fin, d, s.decimalComma) }
            }

            if (items.isNotEmpty()) TextButton(onClick = { showItems = !showItems }) {
                Text(if (showItems) "Skrýt položky účtenky" else "Zobrazit položky účtenky (${items.size})")
            }
            if (showItems) items.forEach { it ->
                Row {
                    Text(it.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(amountText(it.amount), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Dluh z účtenky: kdo, kolik, jestli je zaplaceno, a za které položky. */
@Composable
private fun DebtResult(nav: NavController, fin: FinanceState, d: DebtItem, decimalComma: Boolean) {
    val repo = LocalContainer.current.finance
    val sub by remember(d.id) { repo.observeSubItems(d.id) }.collectAsStateWithLifecycle(emptyList())
    DebtRow(d, fin, decimalComma, showPerson = true) { nav.navigate(Routes.debt(d.id)) }
    Text(
        if (d.paid) "✓ Zaplaceno" else "Nezaplaceno",
        color = if (d.paid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp),
    )
    var open by rememberSaveable(d.id) { mutableStateOf(false) }
    if (sub.isNotEmpty()) TextButton(onClick = { open = !open }, modifier = Modifier.padding(start = 8.dp)) {
        Text(if (open) "Skrýt, za co dluží" else "Za co dluží (${sub.size} položek)")
    }
    if (open) sub.forEach { si ->
        Row(Modifier.padding(start = 24.dp, end = 16.dp)) {
            Text("• ${si.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            MoneyText(si.amount, d.currency, decimalComma)
        }
    }
}
