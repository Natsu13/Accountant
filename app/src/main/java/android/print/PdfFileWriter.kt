package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Zapíše tiskový dokument (např. z WebView) rovnou do PDF souboru bez systémového dialogu tisku.
 * Musí být v balíčku android.print: konstruktory callbacků nejsou ve veřejném SDK přístupné odjinud.
 */
class PdfFileWriter(private val attributes: PrintAttributes) {
    fun write(adapter: PrintDocumentAdapter, file: File, onDone: (error: String?) -> Unit) {
        adapter.onStart()
        adapter.onLayout(null, attributes, null, object : PrintDocumentAdapter.LayoutResultCallback() {
            override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) {
                val pfd = ParcelFileDescriptor.open(file,
                    ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
                adapter.onWrite(arrayOf(PageRange.ALL_PAGES), pfd, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                    override fun onWriteFinished(pages: Array<out PageRange>) { pfd.close(); adapter.onFinish(); onDone(null) }
                    override fun onWriteFailed(error: CharSequence?) { pfd.close(); adapter.onFinish(); onDone(error?.toString() ?: "zápis selhal") }
                    override fun onWriteCancelled() { pfd.close(); adapter.onFinish(); onDone("zrušeno") }
                })
            }
            override fun onLayoutFailed(error: CharSequence?) { adapter.onFinish(); onDone(error?.toString() ?: "rozvržení selhalo") }
            override fun onLayoutCancelled() { adapter.onFinish(); onDone("zrušeno") }
        }, null)
    }
}
