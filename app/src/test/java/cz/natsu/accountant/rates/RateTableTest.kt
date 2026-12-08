package cz.natsu.accountant.rates

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class RateTableTest {
    @Test fun parsesCnbFormat() {
        val text = """
            03.12.2026 #233
            země|měna|množství|kód|kurz
            EMU|euro|1|EUR|24,350
            Japonsko|jen|100|JPY|15,872
            Rozbitý řádek
        """.trimIndent()
        val t = RateTable.parseCnb(text)
        assertEquals(LocalDate.of(2026, 12, 3), t.date)
        assertEquals(0, BigDecimal("24.35").compareTo(t.czkPerUnit("EUR")))
        assertEquals(0, BigDecimal("0.15872").compareTo(t.czkPerUnit("JPY")))
        assertEquals(BigDecimal.ONE, t.czkPerUnit("CZK"))
        assertEquals(2, t.rates.size)
    }

    @org.junit.Test fun expectedDate() {
        val fri = java.time.LocalDateTime.of(2026, 12, 4, 10, 0)  // pátek dopoledne → čtvrtek
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 3), RateTable.expectedDate(fri))
        val sun = java.time.LocalDateTime.of(2026, 12, 6, 18, 0)  // neděle → pátek
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 4), RateTable.expectedDate(sun))
        val xmas = java.time.LocalDateTime.of(2026, 12, 28, 9, 0)  // po svátcích (24.–26.) a víkendu → středa 23.
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 23), RateTable.expectedDate(xmas))
    }
}

class CnbYearTest {
    @org.junit.Test fun parseYear() {
        val text = "Datum|1 EUR|100 JPY\n02.01.2026|24,170|13,141\n05.01.2026|24,195|13,226\nDatum|1 EUR\n06.01.2026|24,200\n"
        val p = CnbYear.parse(text)
        org.junit.Assert.assertEquals(5, p.size)
        val jpy = p.first { it.code == "JPY" }
        org.junit.Assert.assertEquals(0.13141, jpy.rate, 1e-9)
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 1, 6).toEpochDay(), p.last().date)
    }
}
