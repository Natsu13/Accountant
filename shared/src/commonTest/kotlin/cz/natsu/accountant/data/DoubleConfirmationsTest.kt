package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals

class DoubleConfirmationsTest {
    private fun r(id: Long, uid: String, amount: Long = 500, occ: Long = 100, rich: Int = 0, account: Long = 1) =
        DoubleConfirmations.Row(id, uid, 7, occ, "EXPENSE", account, null, amount, null, rich)

    @Test fun exactDuplicateKeepsSmallerUid() {
        assertEquals(listOf(1L), DoubleConfirmations.toRemove(listOf(r(1, "b"), r(2, "a"))))
        // na druhém zařízení jsou lokální id obráceně, smaže se stejný záznam (uid b)
        assertEquals(listOf(2L), DoubleConfirmations.toRemove(listOf(r(1, "a"), r(2, "b"))))
    }

    @Test fun richerOneStays() {
        assertEquals(listOf(2L), DoubleConfirmations.toRemove(listOf(r(1, "b", rich = 2), r(2, "a"))))
    }

    @Test fun differentIsKept() {
        assertEquals(emptyList(), DoubleConfirmations.toRemove(listOf(r(1, "a"), r(2, "b", amount = 499))))
        assertEquals(emptyList(), DoubleConfirmations.toRemove(listOf(r(1, "a"), r(2, "b", occ = 101))))
        assertEquals(emptyList(), DoubleConfirmations.toRemove(listOf(r(1, "a"), r(2, "b", account = 2))))
    }

    @Test fun threeCopies() {
        assertEquals(setOf(2L, 3L), DoubleConfirmations.toRemove(listOf(r(1, "a"), r(2, "b"), r(3, "c"))).toSet())
    }
}
