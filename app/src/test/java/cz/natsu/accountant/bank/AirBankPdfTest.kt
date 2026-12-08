package cz.natsu.accountant.bank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Vymyšlený výpis ve struktuře textu z PDF Air Bank (žádná skutečná data). */
class AirBankPdfTest {
    private val sample = """
        Jan Novák
        Ulice 1
        Výpis z běžného účtu
        Číslo účtu: 1234567890 / 3030
        Období výpisu: 1. 11. 2026 - 30. 11. 2026
        Název účtu: Test
        Měna: CZK
        Počáteční zůstatek: 1 000,00 Připsáno na účet: 2 100,00
        Konečný zůstatek: 1 017,75 Odepsáno z účtu: 2 082,25
        Zaúčtování
        Provedení
        Typ
        Kód transakce
        Název
        Číslo účtu / debetní karty Detaily Částka CZK Poplatky
        01.11.2026
        01.11.2026
        Příchozí úhrada
        100000000001
        Jan Novák
        1234567891 / 3030
        2 000,00 0,00
        02.11.2026
        30.10.2026
        Platba kartou
        100000000002
        Jan Novák
        123456******7890
        KAUFLAND CZ 1010 Ulice 12/3,
        MESTO, 70200
        -1 133,01 0,00
        Pokračování na straně 2
        1048/25/01
        1/2
        Air Bank a.s. / Evropská 2690/17 / 160 00 Praha 6 / IČO 29045371 / BIC AIRACZPP
        Společnost zapsaná u rejstříkového soudu v Praze, spisová značka B 16013.
        Zaúčtování
        Provedení
        Typ
        Kód transakce
        Název
        Číslo účtu / debetní karty Detaily Částka CZK Poplatky
        03.11.2026 03.11.2026
        Odchozí úhrada
        100000000003
        Petr Svoboda
        2222222222 / 0100
        Japonsko -400,00 0,00
        04.11.2026
        02.11.2026
        Platba kartou
        100000000004
        Jan Novák
        123456******1812
        SHOP 2803 Street, CITY, 19703, DE
        20,00 USD kurz: 22,462 CZK/USD
        -449,24
        0,00
        30.11.2026
        30.11.2026
        Měsíční poplatek
        100000000005
        Air Bank Zahraniční karta 0,00 -100,00
        30.11.2026
        30.11.2026
        Odměna
        100000000006
        Air Bank Zahraniční karta 100,00 0,00
        Vklad na tomto účtu podléhá ochraně, kterou poskytuje systém pojištění pohledávek z vkladů.
        2/2
    """.trimIndent()

    @Test fun header() {
        val s = AirBankPdf.parse(sample)
        assertEquals("1234567890/3030", s.accountNumber)
        assertEquals("CZK", s.currency)
        assertEquals(LocalDate.of(2026, 11, 1), s.from)
        assertEquals(LocalDate.of(2026, 11, 30), s.to)
        assertEquals(100_000L, s.openingBalance)
        assertEquals(101_775L, s.closingBalance)
    }

    @Test fun rowsAndBalance() {
        val s = AirBankPdf.parse(sample)
        assertEquals(listOf("100000000001", "100000000002", "100000000003", "100000000004", "100000000005", "100000000006"),
            s.rows.map { it.code })
        // Počáteční + součet pohybů včetně poplatků = konečný
        assertEquals(s.closingBalance, s.openingBalance!! + s.rows.sumOf { it.amount })
        val card = s.rows[1]
        assertEquals(LocalDate.of(2026, 11, 2), card.booked)
        assertEquals(LocalDate.of(2026, 10, 30), card.executed)
        assertEquals("123456******7890", card.counterAccount)
        assertEquals("KAUFLAND CZ", AirBankPdf.title(card))
        val transfer = s.rows[2]
        assertEquals("Petr Svoboda", transfer.name)
        assertEquals("2222222222 / 0100", transfer.counterAccount)
        assertEquals(listOf("Japonsko"), transfer.details)
        assertEquals("Petr Svoboda – Japonsko", AirBankPdf.title(transfer))
        val foreign = s.rows[3]
        assertEquals(-44_924L, foreign.amount)
        assertEquals("20,00 USD kurz: 22,462 CZK/USD", foreign.foreign)
        assertEquals(-10_000L, s.rows[4].amount)
        assertEquals(-10_000L, s.rows[4].fee)
        assertNull(s.rows[0].foreign)
        assertEquals("Jan Novák", AirBankPdf.title(s.rows[0]))
        assertEquals("Příchozí úhrada", AirBankPdf.title(s.rows[0], owner = "Jan Novák"))
    }
}
