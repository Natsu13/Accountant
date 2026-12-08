package cz.natsu.accountant.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class PaymentQrTest {
    @Test fun czechSpd() {
        val q = PaymentQr.parse("SPD*1.0*ACC:CZ5855000000001265098001+RZBCCZPP*AM:480.50*CC:CZK*MSG:Najem prosinec%2A*X-VS:1234567890*X-KS:0308*RN:Jan Novak*DT:20261215")!!
        assertEquals(0, BigDecimal("480.50").compareTo(q.amount))
        assertEquals("CZK", q.currency)
        assertEquals("RZBCCZPP", q.bic)
        assertEquals("1265098001/5500", q.czAccount)
        assertEquals("Najem prosinec*", q.message)
        assertEquals("1234567890", q.vs)
        assertEquals("0308", q.ks)
        assertEquals("Jan Novak", q.recipient)
        assertEquals(LocalDate.of(2026, 12, 15), q.dueDate)
    }

    @Test fun prefixAccount() {
        val q = PaymentQr.parse("SPD*1.0*ACC:CZ6508000000192000145399*AM:100")!!
        assertEquals("19-2000145399/0800", q.czAccount)
    }

    @Test fun epc() {
        val q = PaymentQr.parse("BCD\n002\n1\nSCT\nBPOTBEB1\nRed Cross\nBE72000000001616\nEUR12.30\n\n\nUrgency fund\n")!!
        assertEquals("EUR", q.currency)
        assertEquals(0, BigDecimal("12.30").compareTo(q.amount))
        assertEquals("Red Cross", q.recipient)
        assertEquals("Urgency fund", q.message)
    }

    @Test fun notPayment() {
        assertNull(PaymentQr.parse("https://example.com"))
    }
}
