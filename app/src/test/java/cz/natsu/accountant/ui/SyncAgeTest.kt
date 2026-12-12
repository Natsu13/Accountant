package cz.natsu.accountant.ui

import cz.natsu.accountant.ui.screens.syncAgeShort
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SyncAgeTest {
    private fun ms(d: LocalDateTime) = d.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun shortAge() {
        val now = ms(LocalDateTime.of(2026, 12, 12, 17, 0))
        assertEquals("5s", syncAgeShort(now - 5_000, now))
        assertEquals("3m", syncAgeShort(now - 3 * 60_000, now))
        assertEquals("2h", syncAgeShort(now - 2 * 3_600_000, now))
        assertEquals("10. 12.", syncAgeShort(ms(LocalDateTime.of(2026, 12, 10, 9, 0)), now))
        assertEquals("0s", syncAgeShort(now + 5_000, now))
    }
}
