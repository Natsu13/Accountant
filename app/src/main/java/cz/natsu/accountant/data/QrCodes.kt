package cz.natsu.accountant.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Generování QR kódů s povinnou kontrolou: každý vygenerovaný kód se hned přečte zpět
 * a musí dát přesně původní text. Jinak [encode] vyhodí výjimku a kód se nezobrazí.
 */
object QrCodes {
    fun encode(text: String, size: Int): BitMatrix {
        val hints = buildMap<EncodeHintType, Any> {
            put(EncodeHintType.MARGIN, 1)
            put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
            if (text.any { it.code > 127 }) put(EncodeHintType.CHARACTER_SET, "UTF-8")
        }
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val back = decode(m)
        check(back == text) { "QR kód se nepřečetl zpět správně" }
        return m
    }

    fun decode(m: BitMatrix): String? = runCatching {
        val w = m.width; val h = m.height
        val px = IntArray(w * h) { if (m[it % w, it / w]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        decodePixels(px, w, h)
    }.getOrNull()

    /** Přečte QR z obrázku (to, co je opravdu vidět na obrazovce). */
    fun decodeBitmap(b: android.graphics.Bitmap): String? {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return decodePixels(px, b.width, b.height)
    }

    /** Čte QR z pixelů (ARGB), např. ze snímku obrazovky. */
    fun decodePixels(px: IntArray, w: Int, h: Int): String? = runCatching {
        val bmp = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, px)))
        QRCodeReader().decode(bmp, mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")).text
    }.getOrNull()
}
