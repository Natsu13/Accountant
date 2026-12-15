package cz.natsu.accountant.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.print.PdfFileWriter
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.AccountType
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceDocument
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceMath
import cz.natsu.accountant.data.InvoiceParty
import cz.natsu.accountant.data.InvoiceTemplates
import cz.natsu.accountant.data.PaymentAccounts
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume

/** PDF, tisk a obrázky pro faktury. */
object InvoicePdf {
    private val A4: PrintAttributes = PrintAttributes.Builder()
        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
        .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
        .build()

    fun pngDataUri(bmp: Bitmap): String {
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return "data:image/png;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

    /** QR obrázek (ověřený zpětným čtením, viz QrCodes), nebo prázdné při chybě. */
    fun qrDataUri(text: String?): String = text?.let { runCatching { pngDataUri(qrBitmap(it, 480)) }.getOrNull() }.orEmpty()

    fun fileName(inv: Invoice): String = "${inv.kind.label.substringBefore(' ').let { if (it == "Zálohová") "Zalohova-faktura" else it }}-${inv.number.ifBlank { "koncept" }}.pdf"
        .replace(Regex("[^A-Za-z0-9._-]"), "_")

    /** Vykreslí HTML do PDF souboru. Vrací chybu, nebo null. */
    suspend fun toPdf(context: Context, html: String, file: File): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val web = WebView(context)
            web.settings.javaScriptEnabled = false
            var started = false
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    if (started) return
                    started = true
                    val adapter = view.createPrintDocumentAdapter(file.nameWithoutExtension)
                    PdfFileWriter(A4).write(adapter, file) { err ->
                        web.destroy()
                        if (cont.isActive) cont.resume(err)
                    }
                }
            }
            web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
    }

    /** Systémový dialog tisku (i „Uložit jako PDF“). */
    fun print(context: Context, html: String, job: String) {
        val web = WebView(context)
        Holder.view = web // tisk běží asynchronně, WebView musí přežít
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(job, view.createPrintDocumentAdapter(job), A4)
            }
        }
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private object Holder { var view: WebView? = null }

    /** Logo z obrázku: zmenšené na nejvýš 600 × 240 px, jako PNG data URI. */
    fun logoFromUri(context: Context, uri: Uri): String? = runCatching {
        val src = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) } ?: return null
        val scale = minOf(1f, 600f / src.width, 240f / src.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1),
            (src.height * scale).toInt().coerceAtLeast(1), true) else src
        pngDataUri(bmp)
    }.getOrNull()

    fun share(context: Context, file: File, subject: String, mime: String = "application/pdf") {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Sdílet PDF"))
    }

    fun exportFile(context: Context, name: String): File =
        File(context.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }.let { File(it, name) }
}

/** Vstup šablony pro fakturu: zmrazené údaje vystavené faktury, u konceptu aktuální. */
internal fun InvoiceData.documentInput(
    inv: Invoice, accounts: Map<Long, Account>, types: List<AccountType>, decimalComma: Boolean, today: Long,
): InvoiceDocument.Input {
    val supplierLive = supplier(inv)
    val supplierParty = InvoiceFlow.party(inv.supplierSnapshot) ?: supplierLive?.let(InvoiceParty::of)
    val clientParty = InvoiceFlow.party(inv.clientSnapshot) ?: inv.clientId?.let { clientById[it] }?.let(InvoiceParty::of)
    val items = items(inv.id)
    val pay = inv.bankAccountId?.let { accounts[it] }?.let { a -> PaymentAccounts.of(a, types.firstOrNull { it.id == a.typeId }) }
    val qr = invoiceQrText(inv, InvoiceMath.totals(items, inv.vatMode).total, pay, supplierParty?.name.orEmpty(), InvoiceFlow.state(inv, today))
    return InvoiceDocument.Input(
        inv, items, supplierParty, clientParty, pay, qrImage = InvoicePdf.qrDataUri(qr),
        accentColor = supplierLive?.accentColor ?: InvoiceTemplates.DEFAULT_COLOR, logo = supplierLive?.logo.orEmpty(),
        footer = supplierLive?.footer.orEmpty(), decimalComma = decimalComma, today = today,
    )
}

@Composable
fun HtmlPreview(html: String, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
            }
        },
        update = { it.loadDataWithBaseURL(null, previewHtml(html), "text/html", "utf-8", null) },
        modifier = modifier,
    )
}

/** Na obrazovce stránka A4 na šedém pozadí (šablona je psaná pro tisk). */
private fun previewHtml(html: String): String {
    val css = "<meta name=\"viewport\" content=\"width=840\"><style>@media screen { html { background: #e5e7eb; } " +
        "body { width: 794px; min-height: 1123px; margin: 16px auto !important; background: #fff; padding: 53px; box-sizing: border-box; " +
        "box-shadow: 0 1px 6px rgba(0,0,0,.25); } }</style>"
    return if (html.contains("</head>", ignoreCase = true)) html.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$css</head>") else css + html
}

@Composable
fun InvoicePreviewScreen(nav: NavController, id: Long) {
    val d = rememberInvoiceData()
    val fin = rememberFinance()
    val st = rememberSettings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inv = d?.invoices?.firstOrNull { it.id == id }
    if (d == null || inv == null) { AppScaffold(title = "PDF", onBack = { nav.popBackStack() }) { Loading() }; return }
    val html = remember(d, inv, fin, st.decimalComma) {
        val input = d.documentInput(inv, fin.accountById, fin.types, st.decimalComma, todayDay())
        InvoiceDocument.html(InvoiceTemplates.forSupplier(d.supplier(inv)), input)
    }
    val name = InvoicePdf.fileName(inv)
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun pdf(): File? {
        val f = InvoicePdf.exportFile(context, name)
        val err = InvoicePdf.toPdf(context, html, f)
        message = err?.let { "PDF se nepodařilo vytvořit: $it" }
        return f.takeIf { err == null }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val f = pdf() ?: return@launch
            message = runCatching {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } } }
                "Uloženo: $name"
            }.getOrElse { "Uložení selhalo: ${it.message}" }
        }
    }

    AppScaffold(
        title = inv.title(), onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { save.launch(name) }) { Icon(Icons.Default.Save, "Uložit PDF") }
            IconButton(onClick = { scope.launch { pdf()?.let { InvoicePdf.share(context, it, inv.title()) } } }) { Icon(Icons.Default.Share, "Sdílet PDF") }
            IconButton(onClick = { InvoicePdf.print(context, html, name.removeSuffix(".pdf")) }) { Icon(Icons.Default.Print, "Tisk") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            message?.let { Text(it, Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium) }
            HtmlPreview(html, Modifier.fillMaxSize())
        }
    }
}
