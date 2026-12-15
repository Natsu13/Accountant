package cz.natsu.accountant.ui.screens

import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.CzechIban
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceDocument
import cz.natsu.accountant.data.InvoiceItem
import cz.natsu.accountant.data.InvoiceKind
import cz.natsu.accountant.data.InvoiceParty
import cz.natsu.accountant.data.InvoiceStatus
import cz.natsu.accountant.data.InvoiceSupplier
import cz.natsu.accountant.data.InvoiceTemplates
import cz.natsu.accountant.data.Mustache
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.data.Spayd
import cz.natsu.accountant.data.VatMode
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class TemplateOption(val id: String, val name: String)

/** Vzhled faktury: šablona, barva, logo, stažení a nahrání vlastní šablony. Ukládá hned. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InvoiceAppearance(sup: InvoiceSupplier, nav: NavController) {
    val dao = LocalContainer.current.db.invoices()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    fun save(v: InvoiceSupplier) = scope.launch { dao.updateSupplier(v) }

    val options = InvoiceTemplates.BUILTIN.map { TemplateOption(it.id, it.name) } +
        if (sup.customTemplate.isNotBlank()) listOf(TemplateOption(InvoiceTemplates.CUSTOM, "Vlastní")) else emptyList()
    val currentHtml = if (sup.template == InvoiceTemplates.CUSTOM && sup.customTemplate.isNotBlank()) sup.customTemplate
        else InvoiceTemplates.builtin(sup.template).html

    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val logo = withContext(Dispatchers.IO) { InvoicePdf.logoFromUri(context, uri) }
            if (logo == null) message = "Obrázek se nepodařilo načíst." else save(sup.copy(logo = logo))
        }
    }
    val download = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(InvoiceTemplates.download(currentHtml).toByteArray()) }
                }
                "Šablona uložena. Uprav ji a nahraj zpět."
            }.getOrElse { "Uložení selhalo: ${it.message}" }
        }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.toString(Charsets.UTF_8) }.getOrNull()
            }
            val err = when {
                text == null -> "Soubor se nepodařilo přečíst."
                text.length > 300_000 -> "Šablona je moc velká (nejvýš 300 kB)."
                else -> Mustache.validate(text)?.let { "Chyba v šabloně: $it" }
            }
            if (err != null) message = err
            else { save(sup.copy(customTemplate = text!!, template = InvoiceTemplates.CUSTOM)); message = "Vlastní šablona nahrána a zapnutá." }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Dropdown("Šablona", options, options.firstOrNull { it.id == sup.template } ?: options.first(), { it.name },
            { save(sup.copy(template = it.id)) }, Modifier.fillMaxWidth())

        Text("Barva", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InvoiceTemplates.COLORS.forEach { c ->
                val selected = c.equals(sup.accentColor, ignoreCase = true)
                Box(
                    Modifier.size(36.dp).background(hexColor(c), CircleShape)
                        .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { save(sup.copy(accentColor = c)) },
                )
            }
        }
        var hex by remember(sup.accentColor) { mutableStateOf(sup.accentColor) }
        OutlinedTextField(hex, { v ->
            hex = v.trim()
            if (InvoiceTemplates.isColor(hex)) save(sup.copy(accentColor = hex.uppercase()))
        }, label = { Text("Vlastní barva (#RRGGBB)") }, singleLine = true, isError = !InvoiceTemplates.isColor(hex),
            modifier = Modifier.widthIn(max = 260.dp))

        Text("Logo", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val bmp = remember(sup.logo) { decodeDataUri(sup.logo) }
            if (bmp != null) Image(bmp, "Logo", Modifier.height(48.dp).widthIn(max = 160.dp))
            OutlinedButton(onClick = { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                BtnIcon(Icons.Default.Image); Text(if (bmp == null) "Vybrat logo" else "Změnit")
            }
            if (bmp != null) TextButton(onClick = { save(sup.copy(logo = "")) }) { Text("Odebrat") }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { nav.navigate(Routes.INVOICE_TEMPLATE_PREVIEW) }) { BtnIcon(Icons.Default.Visibility); Text("Náhled") }
            OutlinedButton(onClick = { download.launch("sablona-faktury.html") }) { BtnIcon(Icons.Default.Download); Text("Stáhnout šablonu") }
            OutlinedButton(onClick = { upload.launch(arrayOf("text/html", "text/plain", "application/octet-stream")) }) { BtnIcon(Icons.Default.Upload); Text("Nahrát vlastní") }
        }
        if (sup.customTemplate.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vlastní šablona: ${sup.customTemplate.length / 1024 + 1} kB", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                save(sup.copy(customTemplate = "", template = if (sup.template == InvoiceTemplates.CUSTOM) InvoiceTemplates.BUILTIN.first().id else sup.template))
            }) { Text("Smazat vlastní") }
        }
        Text(
            "Šablona je HTML s proměnnými ve složených závorkách (Mustache). Stáhni ji, uprav v libovolném editoru a nahraj zpět. " +
                "Seznam proměnných je na začátku staženého souboru. Šablona s chybou se nepoužije a faktura dostane vestavěnou.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
    }
}

private fun hexColor(s: String): Color = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(Color.Gray)

private fun decodeDataUri(s: String) = s.substringAfter("base64,", "").takeIf { it.isNotEmpty() }?.let { b64 ->
    runCatching {
        val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

/** Ukázková faktura pro náhled šablony. */
private fun sampleInput(sup: InvoiceSupplier, decimalComma: Boolean, today: Long): InvoiceDocument.Input {
    val vat = if (sup.vatPayer) VatMode.WITHOUT_VAT else VatMode.NONE
    val inv = Invoice(id = -1, kind = InvoiceKind.INVOICE, status = InvoiceStatus.ISSUED, supplierId = sup.id, number = "20260001",
        issueDate = today, taxDate = today, dueDate = today + sup.dueDays, currency = sup.currency, vatMode = vat,
        variableSymbol = "20260001", orderNumber = "OBJ-42", introText = "Fakturujeme vám za vývoj a provoz webu.")
    val items = listOf(
        InvoiceItem(invoiceId = -1, name = "Vývoj webové aplikace", quantity = 12.0, unit = "h", unitPrice = 1200_00, vatRate = 21),
        InvoiceItem(invoiceId = -1, name = "Hosting na rok", quantity = 1.0, unit = "ks", unitPrice = 2400_00, vatRate = 21, sortOrder = 1),
    )
    val iban = CzechIban.fromAccount("19-2000145399/0800").orEmpty()
    val pay = PaymentAccounts.Info("19-2000145399/0800", iban, "")
    val total = cz.natsu.accountant.data.InvoiceMath.totals(items, vat).total
    val qr = Spayd.build(iban, "", total, sup.currency, "20260001", inv.dueDate, "Faktura 20260001", sup.name)
    val supplier = InvoiceParty.of(sup).let { if (it.name.isBlank()) it.copy(name = "Tvoje jméno") else it }
    val client = InvoiceParty("Ukázkový odběratel s.r.o.", ico = "27082440", dic = "CZ27082440", street = "Jankovcova 1522/53",
        city = "Praha 7", zip = "170 00")
    return InvoiceDocument.Input(inv, items, supplier, client, pay, InvoicePdf.qrDataUri(qr), sup.accentColor, sup.logo, sup.footer,
        decimalComma, today)
}

@Composable
fun InvoiceTemplatePreviewScreen(nav: NavController) {
    val dao = LocalContainer.current.db.invoices()
    val suppliers = remember(dao) { dao.observeSuppliers() }.collectAsStateWithLifecycle(null).value
    val st = rememberSettings()
    val sup = suppliers?.firstOrNull()
    AppScaffold(title = "Náhled šablony", onBack = { nav.popBackStack() }) { padding ->
        if (sup == null) { Loading(); return@AppScaffold }
        val html = remember(sup, st.decimalComma) {
            InvoiceDocument.html(InvoiceTemplates.forSupplier(sup), sampleInput(sup, st.decimalComma, todayDay()))
        }
        Box(Modifier.padding(padding).fillMaxSize()) { HtmlPreview(html, Modifier.fillMaxSize()) }
    }
}
