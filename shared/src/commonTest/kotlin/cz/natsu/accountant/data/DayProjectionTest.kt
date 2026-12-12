package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals

class DayProjectionTest {
    @Test fun compactFormatsLikeTheApp() {
        assertEquals("950", DayProjection.compact(95_000, "CZK", true))
        assertEquals("1,2k", DayProjection.compact(123_400, "CZK", true))
        assertEquals("2.0k", DayProjection.compact(200_000, "CZK", false))
        assertEquals("169k", DayProjection.compact(16_882_450, "CZK", true))
        assertEquals("1,5M", DayProjection.compact(150_000_000, "CZK", true))
        assertEquals("-12k", DayProjection.compact(-1_200_000, "CZK", true))
    }

    @Test fun ratioBetweenThresholds() {
        assertEquals(0.5f, DayProjection.ratio(150, 100, 200))
        assertEquals(0f, DayProjection.ratio(50, 100, 200))
        assertEquals(null, DayProjection.ratio(50, null, 200))
    }
}
