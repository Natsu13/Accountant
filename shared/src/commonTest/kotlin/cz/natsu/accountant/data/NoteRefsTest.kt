package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import cz.natsu.accountant.num.*

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.test.Test

class NoteRefsTest {
    private val rates = object : RateProvider {
        override fun czkPerUnit(code: String): Decimal? = when (code) { "CZK" -> DECIMAL_ONE; "EUR" -> decimal("25"); "USD" -> decimal("20"); else -> null }
    }
    private val today = todayDate()
    private fun ms(d: LocalDate) = (startOfDayMillis(d) + 12 * 3_600_000L)
    private val fin = FinanceState(
        loaded = true,
        types = listOf(AccountType(id = 1, name = "Spoření"), AccountType(id = 2, name = "Běžný")),
        accounts = listOf(
            Account(id = 1, alias = "hotovost", name = "Hotovost", typeId = 2, currency = "CZK", color = 0, initialBalance = 100_00),
            Account(id = 2, alias = "eura", name = "Eura", typeId = 2, currency = "EUR", color = 0, initialBalance = 10_00),
            Account(id = 3, alias = "air", name = "Air", typeId = 1, currency = "CZK", color = 0, initialBalance = 1000_00, inOverview = false,
                groupName = "Rezerva"),
            Account(id = 4, alias = "stary", name = "Starý", typeId = 2, currency = "CZK", color = 0, initialBalance = 5_00, archived = true),
        ),
        transactions = listOf(
            Transaction(id = 1, alias = "t1", kind = TxKind.EXPENSE, accountId = 1, amount = 30_00, timestamp = ms(today), title = "Káva"),
            Transaction(id = 2, alias = "t2", kind = TxKind.INCOME, accountId = 1, amount = 50_00, timestamp = ms(today), title = "Vrácení"),
        ),
        balances = mapOf(1L to 120_00, 2L to 10_00, 3L to 1000_00, 4L to 5_00),
    )
    private val ctx = CalcContext(rates, true, "CZK", refHint = { fin.refHint(it) }) { fin.resolveRef(it, rates, "CZK") }
    private fun calc(s: String) = Calc.evaluateExpression(s, ctx)!!

    @Test fun groups() {
        assertEquals("370", calc("$").amount.dStripZeros().dPlain()) // 120 + 10 EUR × 25
        assertEquals(0, decimal("1370").dCmp(calc("\$vse").amount)) // bez archivovaného
        assertEquals("EUR", calc("\$eur").currency)
        assertEquals(0, decimal("1000").dCmp(calc("\$rezerva").amount))
        assertEquals(0, decimal("1000").dCmp(calc("\$sporeni").amount)) // typ „Spoření“ bez diakritiky
        assertEquals(0, decimal("30").dCmp(calc("\$vydaje").amount))
        assertEquals(0, decimal("50").dCmp(calc("\$prijmy").amount))
        assertEquals(0, decimal("270").dCmp(calc("\$ - 100").amount))
    }

    @Test fun dollarStillCurrency() {
        assertEquals("USD", calc("\$100").currency)
        assertEquals("USD", calc("100 $").currency)
        assertEquals("USD", calc("\$ 5").currency)
    }

    @Test fun aliasCaseInsensitiveAndHint() {
        assertEquals(0, decimal("120").dCmp(calc("@Hotovost").amount))
        try { calc("@hotov"); fail() } catch (e: CalcException) { assertTrue(e.message!!.contains("@hotovost"), e.message) }
        try { calc("\$nic"); fail() } catch (e: CalcException) { assertTrue(e.message!!.contains("Neznámý součet"), e.message) }
    }
}
