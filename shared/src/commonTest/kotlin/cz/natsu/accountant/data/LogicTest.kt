package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import cz.natsu.accountant.num.*

import kotlin.test.assertEquals
import kotlin.test.Test

class LogicTest {
    @Test fun slug() {
        assertEquals("fio_bezny_ucet", Aliases.slug("Fio – běžný účet"))
        assertEquals("x", Aliases.slug("!!!"))
        assertEquals("najem_2", Aliases.unique("najem", setOf("najem")))
        assertEquals("najem_3", Aliases.unique("najem", setOf("najem", "najem_2")))
    }

    @Test fun balances() {
        val a = Account(id = 1, alias = "a", name = "A", typeId = 1, currency = "CZK", color = 0, initialBalance = 10_000)
        val b = Account(id = 2, alias = "b", name = "B", typeId = 1, currency = "EUR", color = 0)
        fun tx(kind: TxKind, amount: Long, to: Long? = null, toAmount: Long? = null) =
            Transaction(alias = "t$amount", kind = kind, accountId = 1, toAccountId = to, amount = amount,
                toAmount = toAmount, timestamp = 0, title = "")
        val txs = listOf(
            tx(TxKind.EXPENSE, 2_500),
            tx(TxKind.INCOME, 1_000),
            tx(TxKind.ADJUSTMENT, -500),
            tx(TxKind.TRANSFER, 2_500, to = 2, toAmount = 100),
        )
        val r = Balances.compute(listOf(a, b), txs)
        assertEquals(5_500L, r[1])
        assertEquals(100L, r[2])
    }
}
