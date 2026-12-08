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
private suspend fun readQr(context: android.content.Context, uri: Uri): List<String> {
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
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_AZTEC).build()
    )
    return suspendCancellableCoroutine { cont ->
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { codes -> client.close(); cont.resume(codes.mapNotNull { it.rawValue }) }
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
