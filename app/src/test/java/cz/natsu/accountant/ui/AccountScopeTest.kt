package cz.natsu.accountant.ui

import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.FinanceState
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountScopeTest {
    private fun acc(id: Long, overview: Boolean, archived: Boolean = false) =
        Account(id = id, alias = "a$id", name = "A$id", typeId = 1, currency = "CZK", color = 0, inOverview = overview, archived = archived)

    private val fin = FinanceState(loaded = true, accounts = listOf(acc(1, true), acc(2, false), acc(3, true, archived = true)))

    @Test fun resolveAndEncode() {
        assertEquals(listOf(1L), AccountScope.OVERVIEW.resolve(fin).map { it.id })
        assertEquals(listOf(1L, 2L), AccountScope.ALL.resolve(fin).map { it.id })
        val sel = AccountScope.decode("ids:2")
        assertEquals(listOf(2L), sel.resolve(fin).map { it.id })
        assertEquals(2L, sel.single(fin)?.id)
        assertEquals("ids:2", sel.encode())
        assertEquals(AccountScope.ALL, AccountScope.decode(null, AccountScope.ALL))
    }
}
