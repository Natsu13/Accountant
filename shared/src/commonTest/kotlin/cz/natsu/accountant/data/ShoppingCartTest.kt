package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.num.dStripZeros
import cz.natsu.accountant.num.decimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShoppingCartTest {
    private val rates = RateProvider { when (it) { "CZK" -> decimal(1L); "EUR" -> decimal(25L); else -> null } }
    private val vat = VatCountries.DEFAULT
    private fun calc(s: String, rel: Boolean = true) = Calc.evaluateExpression(s, CalcContext(NoRates, relativePercent = rel))!!.amount.dStripZeros().dPlain()
    private fun item(price: Long, qty: Int = 1, cur: String = "CZK", vat: Boolean = true, rate: Int = 2100, shares: Map<Int, Int> = emptyMap(), id: Int = 1) =
        CartItem(id, "Věc $id", "", price, cur, vat, rate, qty, "", shares)

    @Test fun percentLikeCalculator() {
        assertEquals("40", calc("50 - 20%"))
        assertEquals("120", calc("100 + 50 - 20%"))
        assertEquals("60", calc("50 + 20 %"))
        assertEquals("10", calc("50 * 20%"))
        assertEquals("49.8", calc("50 - 20%", rel = false)) // poznámky a ostatní pole beze změny
    }

    @Test fun vatBothWays() {
        assertEquals(12100L to 10000L, Shopping.split(12100, true, 2100))
        assertEquals(12100L to 10000L, Shopping.split(10000, false, 2100))
        assertEquals(1055L to 1000L, Shopping.split(1000, false, 550))
        assertEquals(2100, Shopping.rateOf(12100, 10000))
        assertEquals(2100, Shopping.rateOf(1290, 1066, listOf(2100, 1200))) // 21,01 % je jen zaokrouhlení
        assertEquals(1500, Shopping.rateOf(11500, 10000, listOf(2100, 1200)))
        assertNull(Shopping.rateOf(100, 200))
        assertNull(Shopping.rateOf(100, 0))
        assertEquals(550, Shopping.parseRate("5,5 %"))
        assertEquals("5,5 %", Shopping.rateText(550, true))
        assertEquals("20 %", Shopping.rateText(2000, true))
        assertNull(Shopping.parseRate("150"))
    }

    @Test fun allocateSumsExactly() {
        assertEquals(listOf(6667L, 3333L), Shopping.allocate(10000, listOf(2, 1)))
        assertEquals(listOf(34L, 33L, 33L), Shopping.allocate(100, listOf(1, 1, 1)))
        for (t in 0L..200L) assertEquals(t, Shopping.allocate(t, listOf(3, 0, 7, 1)).sum())
        assertEquals(900_000_000_001L, Shopping.allocate(900_000_000_001L, listOf(700_000_000_000L, 123_456_789L)).sum())
    }

    @Test fun totalsWithCurrencyVatAndShares() {
        val c = ShoppingCart(items = listOf(item(10000, 3, shares = mapOf(0 to 2, 1 to 1)), item(200, cur = "EUR", id = 2), item(10000, vat = false, rate = 1200, id = 3), item(5, cur = "USD", id = 4)))
        val t = Shopping.totals(c, rates)
        assertEquals(30000L + 5000 + 11200, t.total)
        assertEquals(10000L, t.people[1])
        assertEquals(t.total, t.people.values.sum())
        assertEquals(t.total, t.net + t.vat.sumOf { it.vat })
        assertEquals(listOf(2100, 1200), t.vat.map { it.rate })
        assertEquals(listOf("USD"), t.missing)
    }

    @Test fun transactionRowsMatchAccountTotal() {
        val c = ShoppingCart(currency = "EUR", items = listOf(item(1000, 2, "EUR", shares = mapOf(0 to 1, 1 to 1, 2 to 1)), item(333, 1, "EUR", id = 2, shares = mapOf(0 to 1, 1 to 1)), item(99, 1, "EUR", id = 3)))
        val t = Shopping.totals(c, rates)
        val rows = Shopping.transactionItems(t, 60801, mapOf(1 to 7L, 2 to 8L))
        assertEquals(60801L, rows.sumOf { it.amount })
        assertEquals(setOf(7L, 8L), Repayments.itemShares(rows).keys)
        assertEquals(2.0, rows.filter { it.name == "Věc 1" }.sumOf { it.quantity!! }, 0.01)
        // komu se dluh nezapisuje, ten v řádcích není
        assertEquals(setOf(8L), Repayments.itemShares(Shopping.transactionItems(t, 60801, mapOf(2 to 8L))).keys)
    }

    @Test fun editKeepsPlaceAndCurrencySwitchPicksCountry() {
        var c = ShoppingCart().copy(draft = CartItem(expression = "10")).commitDraft(1000, "CZK", vat)
        c = c.copy(draft = c.draft.copy(expression = "20")).commitDraft(2000, "CZK", vat)
        c = c.edit(1).let { it.copy(draft = it.draft.copy(quantity = 5)) }.commitDraft(1500, "CZK", vat)
        assertEquals(listOf(1500L, 2000L), c.items.map { it.price })
        assertEquals(0, c.draft.id)
        c = c.withCurrency("EUR", vat)
        assertEquals("SK", c.country); assertEquals(2300, c.draft.rate)
        c = c.withCountry(vat.of("DE")!!, recalc = false, vat).withCurrency("CZK", vat).withCurrency("EUR", vat)
        assertEquals("DE", c.country)
        assertEquals(c, ShoppingCart.parse(ShoppingCart.encode(c)))
        assertEquals("🇨🇿", vat.of("CZ")!!.flag)
    }

    @Test fun countryRecalc() {
        val c = ShoppingCart(items = listOf(item(1, id = 1), item(1, rate = 1200, id = 2))).withCountry(vat.of("SK")!!, recalc = true, vat)
        assertEquals(listOf(2300, 1200), c.items.map { it.rate })
    }

    @Test fun discountsOnItemAndCart() {
        val pct = item(10000, 2).copy(discount = Discount(DiscountKind.PERCENT, 2500))
        assertEquals(15000L, Shopping.line(pct, "CZK", rates).gross)
        assertEquals(5000L, Shopping.line(pct, "CZK", rates).discount)
        assertEquals(20000L, Shopping.line(item(10000, 3).copy(discount = Discount(DiscountKind.PIECES, 1)), "CZK", rates).gross) // 2+1 zdarma
        assertEquals(7500L, Shopping.line(item(10000).copy(discount = Discount(DiscountKind.AMOUNT, 100, "EUR")), "CZK", rates).gross)
        assertEquals(0L, Shopping.line(item(100).copy(discount = Discount(DiscountKind.AMOUNT, 500, "CZK")), "CZK", rates).gross)
        val c = ShoppingCart(items = listOf(item(10000, shares = mapOf(0 to 1, 1 to 1)), item(3333, rate = 1200, id = 2)), discount = Discount(DiscountKind.PERCENT, 1000))
        val t = Shopping.totals(c, rates)
        assertEquals(13333L, t.subtotal); assertEquals(1333L, t.discount); assertEquals(12000L, t.total)
        assertEquals(t.total, t.lines.sumOf { it.final!! }); assertEquals(t.total, t.people.values.sum())
        assertEquals(t.total, t.net + t.vat.sumOf { it.vat })
        assertEquals(t.total, Shopping.transactionItems(t, t.total, mapOf(1 to 7L)).sumOf { it.amount })
    }

    @Test fun weight() {
        val i = item(4990).copy(unit = CartUnit.KG, quantity = 250)
        assertEquals(1248L, Shopping.line(i, "CZK", rates).gross) // 49,90 / kg × 0,25 = 12,475
        assertEquals(12475L, Shopping.line(i.copy(unit = CartUnit.G100), "CZK", rates).gross)
        val row = Shopping.transactionItems(Shopping.totals(ShoppingCart(items = listOf(i)), rates), 1248, emptyMap()).single()
        assertEquals(0.25, row.quantity); assertEquals("kg", row.unit)
        assertEquals("250 g", Shopping.quantityText(i, true)); assertEquals("1,25 kg", Shopping.quantityText(i.copy(quantity = 1250), true))
        assertEquals(1250, Shopping.parseQuantity("1,25 kg", CartUnit.KG)); assertEquals(330, Shopping.parseQuantity("330", CartUnit.KG))
        assertEquals(500, Shopping.parseQuantity("0,5 l", CartUnit.L)); assertNull(Shopping.parseQuantity("2 kg", CartUnit.KS)); assertNull(Shopping.parseQuantity("1,5", CartUnit.KS))
    }

    @Test fun exactAndPercentShares() {
        val i = item(10000)
        fun sh(shares: Map<Int, Int>, vararg f: Pair<Int, FixedShare>) = Shopping.line(i.copy(shares = shares, fixed = f.toMap()), "CZK", rates)
        assertEquals(mapOf(0 to 7000L, 1 to 3000L), sh(emptyMap(), 1 to FixedShare(amount = 3000, currency = "CZK")).shares)
        assertEquals(mapOf(0 to 7500L, 1 to 2500L), sh(emptyMap(), 1 to FixedShare(amount = 100, currency = "EUR")).shares)
        assertEquals(mapOf(0 to 3500L, 1 to 3000L, 2 to 3500L), sh(mapOf(0 to 1, 2 to 1), 1 to FixedShare(percent = 3000)).shares)
        assertEquals(mapOf(1 to 5000L, 2 to 5000L), sh(emptyMap(), 1 to FixedShare(percent = 5000), 2 to FixedShare(percent = 5000)).shares)
        val over = sh(emptyMap(), 1 to FixedShare(percent = 8000), 2 to FixedShare(amount = 9000, currency = "CZK"))
        assertEquals(true, over.over); assertEquals(10000L, over.shares.values.sum())
        assertEquals("1 + 30 % + 1", Shopping.ratio(i.copy(shares = mapOf(0 to 1, 2 to 1), fixed = mapOf(1 to FixedShare(percent = 3000))), true))
    }

    @Test fun vouchersPayFirst() {
        val a = Voucher(id = 1, name = "Dárek", currency = "EUR", remaining = 200, color = 0); val b = Voucher(id = 2, name = "Lidl", currency = "CZK", remaining = 50000, color = 0)
        val u = Shopping.useVouchers(20000, "CZK", listOf(a, b, Voucher(id = 3, name = "Věrnostní", currency = "CZK", color = 0)), rates)
        assertEquals(listOf(5000L to 200L, 15000L to 15000L), u.map { it.amount to it.own })
        val t = Shopping.totals(ShoppingCart(items = listOf(item(20000))), rates)
        val rows = Shopping.transactionItems(t, 20000, emptyMap(), u, 20000)
        assertEquals(0L, rows.sumOf { it.amount }); assertEquals(listOf(-5000L, -15000L), rows.filter { it.amount < 0 }.map { it.amount })
    }

    @Test fun rememberedProductsAndList() {
        var d = ShoppingData().remember(item(2590).copy(name = "Mléko", code = "859"), 10).remember(item(100).copy(name = "", code = ""), 10)
        assertEquals(1, d.products.size)
        d = d.remember(item(2790).copy(name = "mleko"), 11)
        assertEquals(2790L, d.byCode("859")!!.price); assertEquals(1, d.products.size)
        d = d.addToList("mléko 2, 3x rohlík\njablka 0,5 kg; káva 250 g\nCola 1,5 l\n7 up")
        assertEquals(listOf("mléko" to 2, "rohlík" to 3, "jablka" to 500, "káva" to 250, "Cola" to 1500, "up" to 7), d.list.map { it.name to it.quantity })
        assertEquals(5580L to 5, d.estimate("CZK", rates))
        d = d.bought(item(1).copy(name = "Mléko"))
        assertEquals(true, d.list.first().done); assertEquals(5, d.withoutDone().list.size)
        assertEquals(false, d.unbought(item(1).copy(listId = d.list.first().id)).list.first().done)
        assertEquals(6, d.list.map { it.id }.toSet().size)
        assertEquals(d.list, ShoppingData().withListFields(d.listFields().entries.reversed().associate { it.key to it.value }).list)
        assertEquals(ListEntry(d.list[1].id, "rohlík", 5, at = d.list[1].at), d.edit(d.list[1].id, "rohlík 5").list[1])
        val f = d.start(d.list.first(), CartItem(), true)
        assertEquals("27,9" to 2, f.expression to f.quantity); assertEquals(d.list.first().id, f.listId)
        assertEquals("5", d.fill(CartItem(expression = "5"), d.byCode("859")!!, true).expression)
        assertEquals(d, ShoppingData.parse(ShoppingData.encode(d)))
    }

    @Test fun limits() {
        val l = ShopLimit(LimitKind.PERCENT, 1000, warn = 80)
        val max = l.amount("CZK", 100000, "CZK", null, "CZK", rates)
        assertEquals(10000L, max)
        assertEquals(listOf(LimitState.OK, LimitState.NEAR, LimitState.NEAR, LimitState.OVER), listOf(7999L, 8000L, 10000L, 10001L).map { l.state(max, it) })
        assertEquals(400L, ShopLimit(LimitKind.DAILY).amount("EUR", 0, "CZK", 10000, "CZK", rates))
        assertNull(ShopLimit().amount("CZK", 1, "CZK", 1, "CZK", rates))
    }

    @Test fun vatEditsAndDownload() {
        val items = VatCountries.ALL.filter { it.currency == "EUR" }.joinToString(",") { c -> """"${c.code}":[{"effective_from":"0000-01-01","rates":{"standard":${c.rates[0] / 100.0}}}]""" }
        val text = """{"items":{"CZ":[{"effective_from":"2024-01-01","rates":{"reduced":12,"standard":21}},{"effective_from":"2099-01-01","rates":{"standard":30}}],
            "RO":[{"effective_from":"0000-01-01","rates":{"standard":22,"parking":14,"reduced":11.5}}],$items}}"""
        val got = VatSource.parse(text, cz.natsu.accountant.time.dateOfEpochDay(20800))
        assertEquals(listOf(2100, 1200), got["CZ"]); assertEquals(listOf(2200, 1150), got["RO"])
        assertEquals(listOf("RO"), VatSource.changes(vat, got).map { it.first.code })
        var e = VatEdits().with(vat.of("CZ")!!.copy(rates = listOf(2200, 1000)))
        e = e.with(VatCountry(e.newCode(), "Doma", "CZK", listOf(500)))
        assertEquals(e, VatEdits.parse(e.encode()))
        assertEquals(listOf(2200, 1000), e.book().of("CZ")!!.rates); assertEquals("Doma", e.book().of("X1")!!.name)
        assertEquals("", e.without("X1").with(vat.of("CZ")!!).encode())
    }
}
