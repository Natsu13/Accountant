package cz.natsu.accountant.bank

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Text PDF v pořadí, jak je zapsaný v souboru (výpis tak má jeden údaj na řádek). Soubor se nikam nekopíruje. */
object PdfText {
    suspend fun read(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri) ?: error("Soubor nejde otevřít")
        input.use { s ->
            PDDocument.load(s).use { doc -> PDFTextStripper().apply { sortByPosition = false }.getText(doc) }
        }
    }
}
