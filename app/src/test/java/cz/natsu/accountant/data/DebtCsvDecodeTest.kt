package cz.natsu.accountant.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DebtCsvDecodeTest {
    @Test fun cp1250() {
        val bytes = "Nájem;100".toByteArray(charset("windows-1250"))
        assertEquals("Nájem;100", DebtCsvImport.decode(bytes, DebtCsvImport.Encoding.AUTO))
    }

    @Test fun utf8WithBom() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Nájem;100".toByteArray()
        assertEquals("Nájem;100", DebtCsvImport.decode(bytes, DebtCsvImport.Encoding.AUTO))
    }
}
