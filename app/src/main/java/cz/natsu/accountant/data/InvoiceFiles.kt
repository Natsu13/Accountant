package cz.natsu.accountant.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Soubory pro import a hromadný export faktur (ZIP, kódování, spojení PDF). */
object InvoiceFiles {
    private const val MAX_BYTES = 50_000_000

    /** XML soubory z výběru uživatele jako (název, text); ZIP a ISDOCX se rozbalí. */
    fun read(context: Context, uris: List<Uri>): List<Pair<String, String>> = uris.flatMap { uri ->
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "soubor"
        unpack(name, (context.contentResolver.openInputStream(uri) ?: error("Soubor nejde otevřít")).use { it.limited(MAX_BYTES) })
    }

    fun unpack(name: String, bytes: ByteArray, depth: Int = 0): List<Pair<String, String>> {
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return listOf(name to decode(bytes))
        val out = ArrayList<Pair<String, String>>()
        var left = MAX_BYTES
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val short = e.name.substringAfterLast('/')
                val ext = short.substringAfterLast('.', "").lowercase()
                if (e.isDirectory || short.startsWith(".")) continue
                if (ext in setOf("isdoc", "xml") && short != "manifest.xml") out += short to decode(zip.limited(left).also { left -= it.size })
                else if (ext in setOf("isdocx", "zip") && depth < 2) out += unpack(short, zip.limited(left).also { left -= it.size }, depth + 1)
            }
        }
        return out
    }

    private fun InputStream.limited(max: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) {
            val n = read(buf); if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= max) { "Soubor je moc velký (nejvýš 50 MB)" }
        }
        return out.toByteArray()
    }

    /** Text podle kódování v hlavičce XML (výchozí UTF-8). */
    fun decode(b: ByteArray): String {
        if (b.size >= 2 && ((b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) || (b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()))) return String(b, Charsets.UTF_16)
        val head = String(b, 0, minOf(b.size, 200), Charsets.ISO_8859_1)
        val cs = Regex("encoding=[\"']([^\"']+)").find(head)?.groupValues?.get(1)?.let { runCatching { charset(it) }.getOrNull() }
        return String(b, if (cs == null || cs == Charsets.UTF_16) Charsets.UTF_8 else cs)
    }

    fun zip(file: File, entries: List<Pair<String, ByteArray>>) = ZipOutputStream(file.outputStream().buffered()).use { z ->
        entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
    }

    fun mergePdf(context: Context, parts: List<File>, out: File) {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDFMergerUtility().apply { parts.forEach { addSource(it) }; destinationFileName = out.path }.mergeDocuments(MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir))
    }
}
