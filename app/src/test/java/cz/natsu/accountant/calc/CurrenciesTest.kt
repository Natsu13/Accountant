package cz.natsu.accountant.calc

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrenciesTest {
    @Test fun mentionsForeign() {
        assertTrue(Currencies.mentionsForeign("vydaj = 125 EUR"))
        assertTrue(Currencies.mentionsForeign("50€"))
        assertTrue(Currencies.mentionsForeign("x = 3 eura + 100JPY"))
        assertFalse(Currencies.mentionsForeign("nájem 15000 Kč, jen tak"))
        assertFalse(Currencies.mentionsForeign("\$vse - @bezny"))
        assertFalse(Currencies.mentionsForeign(""))
    }
}
