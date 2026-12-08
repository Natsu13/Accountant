package cz.natsu.accountant.data

import cz.natsu.accountant.data.DebtCsvImport.DateFormat
import cz.natsu.accountant.data.DebtCsvImport.SignMode
import cz.natsu.accountant.data.DebtCsvImport.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class DebtCsvImportTest {
    private val sample = """
        18.10.2022,"-4 000,00 Kč",nájem 15.11,,,,,,,,,,
        20.10.2022,"+200,00 Kč",Penny,,,,,,,,,,
        23.10.2022,"+205,00 Kč",Action ,,,,,,,,,,
        23.10.2022,"+256,00 Kč",Lidl,,,,,,,,,,
        24.10.2022,"-4 000,00 Kč",splátky uhrada,,,,,,,,,,
    """.trimIndent()

    private fun amount(s: String) = DebtCsvImport.parseAmount(s)?.let { it.first.stripTrailingZeros().toPlainString() to it.second }

    @Test fun userSample() {
        val d = DebtCsvImport.detectDelimiter(sample)
        assertEquals(',', d)
        val table = DebtCsvImport.parse(sample, d)
        assertEquals(5, table.size)
        assertFalse(DebtCsvImport.looksLikeHeader(table))
        val rows = DebtCsvImport.evaluate(table, DebtCsvMapping())
        assertTrue(rows.all { it.status == Status.OK })
        assertEquals(listOf(-400000L, 20000L, 20500L, 25600L, -400000L), rows.map { it.amount })
        assertEquals(LocalDate.of(2022, 10, 18), rows[0].date)
        assertEquals("Action", rows[2].title)
        assertEquals("CZK", rows[1].currency)
        assertEquals(1, rows[0].line)
    }

    @Test fun amounts() {
        assertEquals("-4000" to "CZK", amount("-4 000,00 Kč"))
        assertEquals("200" to "CZK", amount("+200,00 Kč"))
        assertEquals("1234.5" to "EUR", amount("1.234,50 €"))
        assertEquals("1234.5" to null, amount("1,234.50"))
        assertEquals("-12.5" to "EUR", amount("-12.5 EUR"))
        assertEquals("-300" to null, amount("(300)"))
        assertEquals("1500" to null, amount("1.500"))
        assertEquals("-5" to null, amount("−5"))
        assertEquals("4000" to null, amount("4 000"))
        assertNull(amount("Penny"))
        assertNull(amount(""))
        assertNull(amount("12abc"))
    }

    @Test fun dates() {
        assertEquals(LocalDate.of(2022, 10, 18), DebtCsvImport.parseDate("18.10.2022", DateFormat.AUTO))
        assertEquals(LocalDate.of(2022, 1, 5), DebtCsvImport.parseDate("5. 1. 2022", DateFormat.AUTO))
        assertEquals(LocalDate.of(2024, 12, 31), DebtCsvImport.parseDate("2024-12-31", DateFormat.AUTO))
        assertEquals(LocalDate.of(2022, 10, 18), DebtCsvImport.parseDate("18.10.2022 14:30", DateFormat.AUTO))
        assertEquals(LocalDate.of(2024, 12, 31), DebtCsvImport.parseDate("12/31/2024", DateFormat.MDY_SLASH))
        assertNull(DebtCsvImport.parseDate("31.2.2022", DateFormat.AUTO))
        assertNull(DebtCsvImport.parseDate("Penny", DateFormat.AUTO))
    }

    @Test fun errorsHeaderAndDuplicates() {
        val csv = "Datum;Částka;Za co;Pozn.;Zaplaceno\n" +
            "1.2.2023;150;Pizza;\"s Petrem; večer\";ano\n" +
            "xx;100;Kino;;\n" +
            "3.2.2023;abc;Kafe;;\n" +
            ";;;;\n" +
            "4.2.2023;-50;Vratil;;\n"
        val table = DebtCsvImport.parse(csv, DebtCsvImport.detectDelimiter(csv))
        assertTrue(DebtCsvImport.looksLikeHeader(table))
        val existing = setOf(DebtCsvImport.key(LocalDate.of(2023, 2, 4), -5000, "CZK", "vratil"))
        val rows = DebtCsvImport.evaluate(table, DebtCsvMapping(skipRows = 1, noteCol = 3, paidCol = 4), existing)
        assertEquals(listOf(Status.OK, Status.ERROR, Status.ERROR, Status.EMPTY, Status.DUPLICATE), rows.map { it.status })
        assertEquals(listOf(2, 3, 4, 5, 6), rows.map { it.line })
        assertEquals("s Petrem; večer", rows[0].note)
        assertTrue(rows[0].paid)
        assertTrue(rows[1].errors.single().startsWith("neplatné datum"))
        assertTrue(rows[2].errors.single().startsWith("neplatná částka"))
    }

    @Test fun signModes() {
        val t = DebtCsvImport.parse("1.1.2024,-100,A\n1.1.2024,100,B", ',')
        assertEquals(listOf(10000L, -10000L), DebtCsvImport.evaluate(t, DebtCsvMapping(signMode = SignMode.MINUS_DEBT)).map { it.amount })
        assertEquals(listOf(10000L, 10000L), DebtCsvImport.evaluate(t, DebtCsvMapping(signMode = SignMode.ALL_DEBT)).map { it.amount })
    }

    @Test fun guessColumns() {
        val t = DebtCsvImport.parse("Penny,18.10.2022,200\nLidl,19.10.2022,-50", ',')
        val m = DebtCsvImport.guessMapping(t, DebtCsvMapping())
        assertEquals(Triple(1, 2, 0), Triple(m.dateCol, m.amountCol, m.titleCol))
    }

    @Test fun cp1250() {
        val bytes = "Nájem;100".toByteArray(charset("windows-1250"))
        assertEquals("Nájem;100", DebtCsvImport.decode(bytes, DebtCsvImport.Encoding.AUTO))
        assertEquals(BigDecimal("100"), DebtCsvImport.parseAmount("100")!!.first)
    }
}
