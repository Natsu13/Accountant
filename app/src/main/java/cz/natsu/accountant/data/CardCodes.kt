package cz.natsu.accountant.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** Kódy na poukazech a kartách. Každý se po nakreslení přečte zpět; když nesedí, radši se neukáže. */
object CardCodes {
    /** Matice bodů (řádky; čárový kód má jeden řádek) s bílým okrajem, null = z [code] tenhle druh udělat nejde. */
    fun matrix(format: String, code: String): Array<BooleanArray>? = runCatching {
        val f = BarcodeFormat.valueOf(format)
        val m = Barcodes.bars(format, code)?.let { b -> arrayOf(BooleanArray(b.length) { b[it] == '1' }) } ?: run {
            val hints = buildMap<EncodeHintType, Any> { put(EncodeHintType.MARGIN, 0); if (code.any { it.code > 127 }) put(EncodeHintType.CHARACTER_SET, "UTF-8") }
            val bits = MultiFormatWriter().encode(code, f, 0, 0, hints)
            val linear = f in LINEAR
            Array(if (linear) 1 else bits.height) { y -> BooleanArray(bits.width) { x -> bits[x, y] } }
        }
        val quiet = if (m.size == 1) 11 else 4
        val h = if (m.size == 1) 1 else m.size + 2 * quiet
        val out = Array(h) { y -> BooleanArray(m[0].size + 2 * quiet) { x -> m.getOrNull(if (h == 1) 0 else y - quiet)?.getOrNull(x - quiet) ?: false } }
        out.takeIf { read(it, f) == code }
    }.getOrNull()

    private val LINEAR = setOf(BarcodeFormat.CODE_39, BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.CODE_128, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8)

    private fun read(m: Array<BooleanArray>, f: BarcodeFormat): String? {
        val k = 4; val w = m[0].size * k; val h = if (m.size == 1) 80 else m.size * k
        val px = IntArray(w * h) { i -> if (m[if (m.size == 1) 0 else i / w / k][i % w / k]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, px))),
            mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(f), DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8", DecodeHintType.RETURN_CODABAR_START_END to true)).text
    }

    /** Obrázek 1 bod = 1 pixel; zvětšuje se až při kreslení (bez vyhlazení). */
    fun bitmap(format: String, code: String): android.graphics.Bitmap? = matrix(format, code)?.let { m ->
        val w = m[0].size
        android.graphics.Bitmap.createBitmap(IntArray(w * m.size) { if (m[it / w][it % w]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, w, m.size, android.graphics.Bitmap.Config.ARGB_8888)
    }
}
