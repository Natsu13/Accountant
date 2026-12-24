package cz.natsu.accountant

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import cz.natsu.accountant.data.Barcodes
import org.junit.Assert.assertEquals
import org.junit.Test

/** Každý nakreslený kód musí čtečka přečíst zpátky přesně. */
class BarcodesTest {
    private fun read(bars: String): Pair<BarcodeFormat, String> {
        val q = 12; val k = 3; val w = (bars.length + 2 * q) * k; val h = 80
        val px = IntArray(w * h) { i -> if (bars.getOrNull((i % w) / k - q) == '1') 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, px)))).let { it.barcodeFormat to it.text }
    }
    @Test fun decodesBack() {
        val codes = (0..200).map { n -> "CODE_128" to buildString { repeat(4 + n % 17) { append((32 + (n * 31 + it * 47) % 95).toChar()) } } }.filter { it.second.trim() == it.second } +
            (0..60).map { "CODE_128" to (123456789L * (it + 1)).toString().padStart(12, '0') } +
            (0..60).map { n -> "EAN_13" to (859400102203L + n * 13_777_777_777L % 100_000_000_000L).toString().let { b -> b + check(b) } } +
            (0..40).map { n -> "EAN_8" to (1234567L + n * 197_531L).toString().take(7).let { b -> b + check(b) } }
        for ((f, c) in codes) assertEquals("$f $c", BarcodeFormat.valueOf(f) to c, read(Barcodes.bars(f, c)!!))
        assertEquals("EAN_13", Barcodes.guess("859400102203" + check("859400102203")))
        assertEquals("EAN_8", Barcodes.guess("1234567" + check("1234567")))
    }
    private fun check(d: String) = (10 - d.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum() % 10) % 10
}
