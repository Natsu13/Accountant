package cz.natsu.accountant.bank

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoticeSourceTest {
    @Test fun marks() {
        assertEquals("notice:Air Bank", NoticeSource.of("Air Bank"))
        assertEquals("notice:auto:banka", NoticeSource.of("", auto = true))
        assertEquals("Fio", NoticeSource.bank(NoticeSource.of("Fio", auto = true)))
        assertEquals("Fio", NoticeSource.bank("notice:Fio"))
        assertTrue(NoticeSource.isAuto("notice:auto:Fio"))
        assertFalse(NoticeSource.isAuto("notice:Fio"))
        assertFalse(NoticeSource.isAuto(null))
        assertNull(NoticeSource.bank("tx:auto"))
    }
}
