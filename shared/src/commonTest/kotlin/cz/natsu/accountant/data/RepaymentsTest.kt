package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RepaymentsTest {
    private fun d(id: Long, amount: Long, ts: Long, person: Long = 1, paid: Boolean = false, source: String? = null, rel: Long? = null,
                  dir: DebtDirection = DebtDirection.OWED_TO_ME) =
        DebtItem(id = id, personId = person, direction = dir, title = "D$id", amount = amount, currency = "CZK",
            timestamp = ts, paid = paid, source = source, relatedItemId = rel)

    @Test fun matchesSameAmountOldestFirstIncludingPrepayment() {
        val items = listOf(
            d(1, 12500, 100, source = "plan:netflix:1"),
            d(2, 12500, 200, source = "plan:netflix:2"),
            d(3, -12500, 50, source = "tx:a"),      // poslal dřív, než dluh vznikl
            d(4, -12500, 210, source = "tx:b"),
            d(5, -12500, 220, source = "tx:c"),     // přeplatek – není k čemu
            d(6, -9900, 230, source = "tx:d"),      // jiná částka
            d(7, -12500, 240),                      // ruční splátka bez značky se nepáruje
            d(8, 12500, 10, person = 2),            // jiná osoba
            d(9, 12500, 5, paid = true),            // zaplacený
        )
        assertEquals(listOf(3L to 1L, 4L to 2L), Repayments.match(items).map { it.first.id to it.second.id })
    }

    @Test fun alreadyRepaidDebtIsSkipped() {
        val items = listOf(d(1, 12500, 100), d(2, -12500, 110, rel = 1), d(3, -12500, 120, source = "tx:x"))
        assertEquals(emptyList(), Repayments.match(items))
    }

    @Test fun guessPayerFromHistory() {
        fun tx(id: Long, title: String, person: Long?, acc: Long = 1, ts: Long = id) =
            Transaction(id = id, alias = "t$id", kind = TxKind.INCOME, accountId = acc, amount = 100, timestamp = ts, title = title, personId = person)
        val list = listOf(tx(1, "NOVAK JAN", 5, ts = 1), tx(2, "Novák Jan", 6, acc = 2, ts = 9), tx(3, "Jiný", 7))
        assertEquals(5, Repayments.guessPayer("NOVAK JAN", 1, list))
        assertNull(Repayments.guessPayer("Neznámý", 1, list))
    }

    @Test fun itemSharesWholeAndPart() {
        fun it(name: String, amount: Long, person: Long?, part: Long? = null) =
            TransactionItem(transactionId = 1, name = name, amount = amount, personId = person, personAmount = part)
        val m = Repayments.itemShares(listOf(it("Pivo", 4900, 1), it("Pizza", 20000, 1, 10000), it("Chléb", 3500, null),
            it("Víno", 15000, 2, 99999), it("Sleva", -500, 2)))
        assertEquals(mapOf(1L to listOf("Pivo" to 4900L, "Pizza" to 10000L), 2L to listOf("Víno" to 15000L)), m)
    }

    @Test fun partFromItemPrice() {
        assertEquals("(250) / 5", Repayments.partExpr("/ 5", "250"))
        assertEquals("(100+50) * 50 %", Repayments.partExpr("50 %", "100+50"))
        assertEquals("(80) / 2", Repayments.partExpr("cena / 2", "80"))
        assertEquals("60", Repayments.partExpr(" 60 ", "80"))
        assertEquals("", Repayments.partExpr("", "80"))
    }
}
