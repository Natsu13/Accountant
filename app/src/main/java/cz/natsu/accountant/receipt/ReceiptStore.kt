package cz.natsu.accountant.receipt

import cz.natsu.accountant.data.GlobalSearch
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fotky účtenek v telefonu + rozpoznání textu (ML Kit, bez internetu). */
class ReceiptStore(private val context: Context) {
    companion object {
        /** Kratší strana uloženého obrázku (šířka účtenky). */
        const val MAX_SHORT_SIDE = 2000
        /** Strop počtu pixelů (≈ 50 MB v paměti), dlouhé účtenky 1344×8762 projdou celé. */
        const val MAX_PIXELS = 13_000_000
    }

    private val dir = File(context.filesDir, "receipts").apply { mkdirs() }

    /** Soubor pro fotoaparát (FileProvider). */
    fun cameraFile(): File = File(context.cacheDir, "camera").apply { mkdirs() }.let { File(it, "photo.jpg") }

    /**
     * Načte obrázek, otočí ho podle EXIF na výšku, zmenší (kratší strana max. 2000 px, nejvýš
     * [MAX_PIXELS]) a uloží.
     * Souřadnice z OCR pak přesně sedí na uložený obrázek.
     */
    suspend fun import(uri: Uri): Pair<String, Bitmap> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        if (resolver.getType(uri) == "application/pdf") return@withContext importPdf(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        // Dlouhé účtenky (export z aplikace 1344×8762): zmenšuje se podle KRATŠÍ strany a počtu pixelů,
        // jinak by z šířky zbylo 300 px a OCR by drobné písmo nepřečetlo.
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / sample > 3200 ||
            bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > 4 * MAX_PIXELS) sample *= 2
        var bmp = resolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("Obrázek nejde načíst")
        val rotation = runCatching {
            resolver.openInputStream(uri)!!.use { ExifInterface(it) }
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (rotation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val scale = minOf(1f, MAX_SHORT_SIDE.toFloat() / minOf(bmp.width, bmp.height),
            kotlin.math.sqrt(MAX_PIXELS.toFloat() / (bmp.width.toFloat() * bmp.height)))
        if (degrees != 0f || scale < 1f) {
            val m = Matrix()
            if (scale < 1f) m.postScale(scale, scale)
            m.postRotate(degrees)
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        file.absolutePath to bmp
    }

    /**
     * PDF účtenka: stránky se vykreslí pod sebe do jednoho obrázku (šířka 1240 px) a PDF se
     * uloží vedle něj (`<id>.pdf`), aby šlo přiložit k platbě.
     */
    private fun importPdf(uri: Uri): Pair<String, Bitmap> {
        val id = UUID.randomUUID().toString()
        val pdf = File(dir, "$id.pdf")
        context.contentResolver.openInputStream(uri)!!.use { input -> pdf.outputStream().use { input.copyTo(it) } }
        val pages = mutableListOf<Bitmap>()
        android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { r ->
                for (i in 0 until minOf(r.pageCount, 6)) r.openPage(i).use { page ->
                    // Šířka 1240 px, u velmi dlouhé stránky užší, ať se nezdeformuje poměr stran
                    val w = minOf(1240, (10_000f * page.width / page.height).toInt()).coerceAtLeast(200)
                    val h = (w.toFloat() * page.height / page.width).toInt().coerceAtMost(10_000)
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    b.eraseColor(android.graphics.Color.WHITE)
                    page.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pages += b
                }
            }
        }
        require(pages.isNotEmpty()) { "PDF nemá žádnou stránku" }
        val out = Bitmap.createBitmap(pages.maxOf { it.width }, pages.sumOf { it.height }, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).apply {
            drawColor(android.graphics.Color.WHITE)
            var y = 0f
            pages.forEach { drawBitmap(it, 0f, y, null); y += it.height }
        }
        val file = File(dir, "$id.jpg")
        file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return file.absolutePath to out
    }

    /** Zkopíruje soubor (PDF, obrázek…) mezi přílohy; vrací cestu. Název: `<id>__<původní název>`. */
    suspend fun addAttachment(uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: "soubor"
        val safe = name.replace(Regex("""[\\/:*?"<>|\n]"""), "_").take(80)
        val f = File(dir, "${UUID.randomUUID().toString().take(8)}__$safe")
        resolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        f.absolutePath
    }

    /** PDF, ze kterého fotka vznikla (nebo null). */
    fun pdfFor(imagePath: String): File? = File(imagePath.substringBeforeLast('.') + ".pdf").takeIf { it.isFile }

    /** Otočí obrázek o [degrees] (násobek 90). */
    fun rotate(bmp: Bitmap, degrees: Int): Bitmap =
        if (degrees % 360 == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

    /** Ořízne obrázek na [box] a uloží ho do [path] (přepíše). */
    suspend fun save(path: String, bmp: Bitmap, box: Box?): Bitmap = withContext(Dispatchers.IO) {
        val b = box?.let {
            val l = it.l.coerceIn(0, bmp.width - 1); val t = it.t.coerceIn(0, bmp.height - 1)
            val r = it.r.coerceIn(l + 1, bmp.width); val bt = it.b.coerceIn(t + 1, bmp.height)
            if (l == 0 && t == 0 && r == bmp.width && bt == bmp.height) bmp else Bitmap.createBitmap(bmp, l, t, r - l, bt - t)
        } ?: bmp
        File(path).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        b
    }

    /**
     * Návrh ořezu: oblast s textem (a kódem) + okraj. Účtenka je bílý pruh s textem,
     * stůl kolem textu nemá, takže tohle ji obvykle vystihne celou.
     */
    fun suggestCrop(bmp: Bitmap, lines: List<OcrLine>, codeBox: Box?): Box? {
        val boxes = lines.filter { it.text.isNotBlank() }.map { it.box } + listOfNotNull(codeBox)
        if (boxes.size < 3) return null
        val u = boxes.reduce(Box::union)
        val m = (maxOf(u.r - u.l, u.b - u.t) * 0.03f).toInt().coerceAtLeast(16)
        return Box((u.l - m).coerceAtLeast(0), (u.t - m).coerceAtLeast(0), (u.r + m).coerceAtMost(bmp.width), (u.b + m).coerceAtMost(bmp.height))
    }

    /** Najde čárový nebo QR kód (první, největší). */
    suspend fun detectCode(bmp: Bitmap): Pair<ReceiptCode, Box>? =
        allCodes(bmp).maxByOrNull { (_, b) -> (b.r - b.l) * (b.b - b.t) }

    /** Všechny kódy na obrázku (dlouhý obrázek po pruzích), bez opakování. */
    private suspend fun allCodes(bmp: Bitmap): List<Pair<ReceiptCode, Box>> =
        strips(bmp, overlap = 0.3f).flatMap { (top, part) ->
            codesIn(part).map { (c, b) -> c to Box(b.l, b.t + top, b.r, b.b + top) }
        }.distinctBy { it.first.value }

    private suspend fun codesIn(bmp: Bitmap): List<Pair<ReceiptCode, Box>> = suspendCancellableCoroutine { cont ->
        val client = com.google.mlkit.vision.barcode.BarcodeScanning.getClient()
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { codes ->
                client.close()
                cont.resume(codes.filter { it.boundingBox != null && !it.rawValue.isNullOrBlank() }.map {
                    val r = it.boundingBox!!
                    ReceiptCode(it.rawValue!!, formatName(it.format)) to Box(r.left, r.top, r.right, r.bottom)
                })
            }
            .addOnFailureListener { client.close(); cont.resume(emptyList()) }
    }

    /** Hodnoty kódů z fotky / obrázku (hledání účtenky podle kódu). Fotka se nikam neukládá. */
    suspend fun readCodes(uri: Uri): List<String> {
        val bmp = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (minOf(o.outWidth, o.outHeight) / sample > 2400 ||
                o.outWidth.toLong() * o.outHeight / (sample.toLong() * sample) > MAX_PIXELS) sample *= 2
            resolver.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: error("Obrázek nejde načíst")
        }
        return allCodes(bmp).map { it.first.value }
    }

    /**
     * Uložené účtenky, jejichž kód odpovídá [code] (bez mezer; shoda celá, nebo u delších kódů
     * jeden obsahuje druhý – čtečka občas vynechá číslici na kraji). Nejnovější první.
     */
    suspend fun findByCode(code: String): List<Pair<String, ReceiptMeta>> = withContext(Dispatchers.IO) {
        if (code.isBlank()) return@withContext emptyList()
        all().filter { (_, m) -> m.code?.value?.let { GlobalSearch.receiptCodeMatches(it, code) } == true }
    }

    /** Všechny přečtené účtenky (cesta k fotce a co se z ní přečetlo), nejnovější první. */
    suspend fun all(): List<Pair<String, ReceiptMeta>> = withContext(Dispatchers.IO) {
        dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }.orEmpty()
            .map { it to it.lastModified() }.sortedByDescending { it.second }
            .mapNotNull { (f, _) -> ReceiptMetaFile.read(f.absolutePath)?.let { f.absolutePath to it } }
    }

    /** Uloží výřez kódu vedle fotky; vrací název souboru. */
    suspend fun saveCodeImage(imagePath: String, bmp: Bitmap, box: Box): String? = withContext(Dispatchers.IO) {
        runCatching {
            val m = (box.h * 0.25f).toInt().coerceAtLeast(12)
            val l = (box.l - m).coerceAtLeast(0); val t = (box.t - m).coerceAtLeast(0)
            val r = (box.r + m).coerceAtMost(bmp.width); val b = (box.b + m).coerceAtMost(bmp.height)
            val crop = Bitmap.createBitmap(bmp, l, t, r - l, b - t)
            val f = ReceiptMetaFile.codeImageFor(imagePath)
            f.outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
            f.name
        }.getOrNull()
    }

    private fun formatName(f: Int) = when (f) {
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE -> "QR"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_13 -> "EAN-13"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_8 -> "EAN-8"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_128 -> "Code 128"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_39 -> "Code 39"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_ITF -> "ITF"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_PDF417 -> "PDF417"
        com.google.mlkit.vision.barcode.common.Barcode.FORMAT_AZTEC -> "Aztec"
        else -> "kód"
    }

    /** Naposledy nahrané účtenky (nejnovější první). */
    fun recent(limit: Int = 10): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }.orEmpty()
            .sortedByDescending { it.lastModified() }.take(limit)

    /** Malý náhled (max. [maxSide] px). */
    fun thumbnail(path: String, maxSide: Int = 320): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun load(path: String): Bitmap? = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()

    /**
     * Dlouhý obrázek rozdělí na pruhy (výška ≈ 1,5× šířka) s překryvem; ML Kit by ho jinak
     * vnitřně zmenšil a drobné písmo nepřečetl. Vrací (horní okraj pruhu, pruh).
     */
    private fun strips(bmp: Bitmap, overlap: Float = 0.15f): List<Pair<Int, Bitmap>> {
        val h = (bmp.width * 1.5f).toInt().coerceAtLeast(1200)
        if (bmp.height <= h * 1.2f) return listOf(0 to bmp)
        val step = (h * (1 - overlap)).toInt()
        val out = mutableListOf<Pair<Int, Bitmap>>()
        var top = 0
        while (true) {
            val bottom = minOf(bmp.height, top + h)
            out += top to Bitmap.createBitmap(bmp, 0, top, bmp.width, bottom - top)
            if (bottom >= bmp.height) break
            top += step
        }
        return out
    }

    /** Rozpozná text a vrátí řádky s polohou (dlouhou účtenku po pruzích). */
    suspend fun recognize(bmp: Bitmap): List<OcrLine> {
        val parts = strips(bmp)
        if (parts.size == 1) return recognizeIn(bmp)
        return parts.flatMapIndexed { i, (top, part) ->
            // Řádek v překryvu patří tomu pruhu, kde leží blíž středu (hranice = půlka překryvu)
            val from = if (i == 0) Int.MIN_VALUE else top + (parts[i - 1].first + parts[i - 1].second.height - top) / 2
            val to = if (i == parts.lastIndex) Int.MAX_VALUE else {
                val next = parts[i + 1].first
                next + (top + part.height - next) / 2
            }
            recognizeIn(part).map { OcrLine(it.text, Box(it.box.l, it.box.t + top, it.box.r, it.box.b + top)) }
                .filter { (it.box.t + it.box.b) / 2 in from until to }
        }
    }

    private suspend fun recognizeIn(bmp: Bitmap): List<OcrLine> = suspendCancellableCoroutine { cont ->
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { text ->
                val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                    val r = l.boundingBox ?: return@mapNotNull null
                    OcrLine(l.text, Box(r.left, r.top, r.right, r.bottom))
                }
                client.close()
                cont.resume(lines)
            }
            .addOnFailureListener { e -> client.close(); cont.resumeWithException(e) }
    }
}
