package cz.natsu.accountant.bank

import cz.natsu.accountant.data.DebtCsvImport
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BankCsvTest {
    private val csv = """
        "Datum provedení";"Směr úhrady";"Typ úhrady";"Částka v měně účtu";"Poplatek v měně účtu";"Název protistrany";"Číslo účtu protistrany";"Poznámka pro mne";"Referenční číslo";"Datum zaúčtování"
        "02.11.2026";"Odchozí";"Platba kartou";"-1 133,01";"0,00";"KAUFLAND CZ";"";"";"100000000002";"03.11.2026"
        "03.11.2026";"Příchozí";"Příchozí úhrada";"2 000,00";"0,00";"Jan Novák";"1234567891/3030";"kapesné";"100000000003";"03.11.2026"
        "03.11.2026";"Odchozí";"Platba kartou";"-49,00";"0,00";"KAVARNA";"";"";"";"03.11.2026"
        "03.11.2026";"Odchozí";"Platba kartou";"-49,00";"0,00";"KAVARNA";"";"";"";"03.11.2026"
        "xx";"Odchozí";"Platba kartou";"abc";"0,00";"CHYBA";"";"";"";""
        "30.11.2026";"Odchozí";"Poplatek";"0,00";"-100,00";"Air Bank";"";"";"100000000009";"30.11.2026"
    """.trimIndent()

    @Test fun guessAndEvaluate() {
        val table = DebtCsvImport.parse(csv, DebtCsvImport.detectDelimiter(csv))
        val m = BankCsv.guess(table, BankCsvMapping(skipRows = if (DebtCsvImport.looksLikeHeader(table)) 1 else 0))
        assertEquals(1, m.skipRows)
        assertEquals(0, m.dateCol); assertEquals(3, m.amountCol); assertEquals(5, m.titleCol)
        assertEquals(6, m.counterAccountCol); assertEquals(8, m.codeCol); assertEquals(4, m.feeCol); assertEquals(9, m.bookedCol)
        val rows = BankCsv.evaluate(table, m, "CZK")
        assertEquals(listOf(BankCsv.Status.OK, BankCsv.Status.OK, BankCsv.Status.OK, BankCsv.Status.OK, BankCsv.Status.ERROR, BankCsv.Status.OK),
            rows.map { it.status })
        val first = rows[0].bank!!
        assertEquals(-113_301L, first.amount)
        assertEquals(LocalDate.of(2026, 11, 2), first.executed)
        assertEquals(LocalDate.of(2026, 11, 3), first.booked)
        assertEquals("csv", first.source)
        assertEquals(listOf("kapesné"), rows[1].bank!!.details)
        assertEquals(-10_000L, rows[5].bank!!.amount)
        val st = BankCsv.statement(rows, "test.csv", "CZK", null)
        assertEquals(5, st.rows.size)
        // Dva stejné nákupy bez ID dostanou různé kódy
        assertEquals(2, st.rows.filter { it.name == "KAVARNA" }.map { it.code }.distinct().size)
    }
}
