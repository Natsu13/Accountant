package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

class NoteRefsTest {
    private val rates = object : RateProvider {
        override fun czkPerUnit(code: String): BigDecimal? = when (code) { "CZK" -> BigDecimal.ONE; "EUR" -> BigDecimal("25"); "USD" -> BigDecimal("20"); else -> null }
    }
    private val today = LocalDate.now()
    private fun ms(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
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
        assertEquals(BigDecimal("370"), calc("$").amount.stripTrailingZeros().let { BigDecimal(it.toPlainString()) }) // 120 + 10 EUR × 25
        assertEquals(0, BigDecimal("1370").compareTo(calc("\$vse").amount)) // bez archivovaného
        assertEquals("EUR", calc("\$eur").currency)
        assertEquals(0, BigDecimal("1000").compareTo(calc("\$rezerva").amount))
        assertEquals(0, BigDecimal("1000").compareTo(calc("\$sporeni").amount)) // typ „Spoření“ bez diakritiky
        assertEquals(0, BigDecimal("30").compareTo(calc("\$vydaje").amount))
        assertEquals(0, BigDecimal("50").compareTo(calc("\$prijmy").amount))
        assertEquals(0, BigDecimal("270").compareTo(calc("\$ - 100").amount))
    }

    @Test fun dollarStillCurrency() {
        assertEquals("USD", calc("\$100").currency)
        assertEquals("USD", calc("100 $").currency)
        assertEquals("USD", calc("\$ 5").currency)
    }

    @Test fun aliasCaseInsensitiveAndHint() {
        assertEquals(0, BigDecimal("120").compareTo(calc("@Hotovost").amount))
        try { calc("@hotov"); fail() } catch (e: CalcException) { assertTrue(e.message, e.message!!.contains("@hotovost")) }
        try { calc("\$nic"); fail() } catch (e: CalcException) { assertTrue(e.message, e.message!!.contains("Neznámý součet")) }
    }
}
