package cz.natsu.accountant.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import cz.natsu.accountant.payment.PaymentQr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Přečte QR kódy z obrázku (v telefonu, bez internetu). */
private suspend fun readQr(context: android.content.Context, uri: Uri): List<String> =
    readCodes(context, uri, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_AZTEC).mapNotNull { it.rawValue }

private suspend fun readCodes(context: android.content.Context, uri: Uri, format: Int, vararg more: Int): List<Barcode> {
    val bmp = withContext(Dispatchers.IO) {
        val r = context.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2400) sample *= 2
        r.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("Obrázek nejde načíst")
    }
    val client = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(format, *more).build()
    )
    return suspendCancellableCoroutine { cont ->
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { codes -> client.close(); cont.resume(codes) }
            .addOnFailureListener { e -> client.close(); cont.resumeWithException(e) }
    }
}

/**
 * Tlačítko „QR platba“: vyfotit nebo vybrat obrázek s QR kódem (QR Platba, QR Faktura, EPC).
 * Platba se vrátí v [onPayment]; jiný QR kód (text) v [onOther].
 */
@Composable
fun QrPaymentButton(onPayment: (PaymentQr) -> Unit, onOther: (String) -> Unit, autoOpen: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = LocalContainer.current.receipts
    // Přežije ukončení aplikace během focení; [autoOpen] = otevřít hned (rychlá akce z přehledu)
    var open by rememberSaveable { mutableStateOf(autoOpen) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun handle(uri: Uri) {
        busy = true
        message = null
        scope.launch {
            try {
                val codes = readQr(context, uri)
                val pay = codes.firstNotNullOfOrNull { PaymentQr.parse(it) }
                when {
                    pay != null -> { onPayment(pay); open = false }
                    codes.isNotEmpty() -> { onOther(codes.first()); open = false }
                    else -> message = "Na obrázku se nenašel QR kód. Zkus ho vyfotit zblízka a ostře."
                }
            } catch (e: Exception) {
                message = "Nepovedlo se: ${e.message}"
            }
            busy = false
        }
    }

    val cameraUri = remember { FileProvider.getUriForFile(context, context.packageName + ".files", store.cameraFile()) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) handle(cameraUri) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { handle(it) } }

    IconButton(onClick = { open = true; message = null }) { Icon(Icons.Default.QrCodeScanner, "Načíst QR platbu") }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("QR platba") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Vyfoť QR kód z faktury nebo složenky, nebo vyber obrázek (třeba snímek obrazovky). " +
                    "Doplní se částka a do poznámky účet, symboly a zpráva.")
                if (busy) CircularProgressIndicator()
                else {
                    Button(onClick = { takePicture.launch(cameraUri) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Vyfotit QR kód")
                    }
                    OutlinedButton(
                        onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Vybrat obrázek") }
                }
                message?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("Zavřít") } },
    )
}

private val CARD_FORMATS = mapOf(Barcode.FORMAT_CODE_128 to "CODE_128", Barcode.FORMAT_EAN_13 to "EAN_13", Barcode.FORMAT_EAN_8 to "EAN_8", Barcode.FORMAT_QR_CODE to "QR_CODE",
    Barcode.FORMAT_CODE_39 to "CODE_39", Barcode.FORMAT_ITF to "ITF", Barcode.FORMAT_CODABAR to "CODABAR", Barcode.FORMAT_AZTEC to "AZTEC", Barcode.FORMAT_PDF417 to "PDF_417",
    Barcode.FORMAT_DATA_MATRIX to "DATA_MATRIX")

/** Vyfotit nebo vybrat obrázek karty; vrátí číslo a druh kódu ([cz.natsu.accountant.data.Barcodes]). */
@Composable
fun CardCodeButton(onCode: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = LocalContainer.current.receipts
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun handle(uri: Uri) {
        busy = true
        message = null
        scope.launch {
            try {
                val found = readCodes(context, uri, Barcode.FORMAT_ALL_FORMATS).firstNotNullOfOrNull { b -> CARD_FORMATS[b.format]?.let { f -> b.rawValue?.let { it to f } } }
                if (found != null) onCode(found.first, found.second) else message = "Na obrázku se nenašel žádný kód. Zkus ho vyfotit zblízka a ostře."
            } catch (e: Exception) {
                message = "Nepovedlo se: ${e.message}"
            }
            busy = false
        }
    }
    val cameraUri = remember { FileProvider.getUriForFile(context, context.packageName + ".files", store.cameraFile()) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) handle(cameraUri) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { handle(it) } }
    // i v úzkém dialogu se musí vejít celý popisek
    val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ takePicture.launch(cameraUri) }, Modifier.weight(1f), enabled = !busy, contentPadding = tight) {
                Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Vyfotit", maxLines = 1)
            }
            OutlinedButton({ pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), enabled = !busy, contentPadding = tight) {
                Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Obrázek", maxLines = 1)
            }
        }
        message?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
    }
}
