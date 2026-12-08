package cz.natsu.accountant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Hledání položek z účtenek a srovnání cen. */
class PricesTest {
    private fun ts(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val acc = Account(id = 1, alias = "b", name = "Běžný", typeId = 1, currency = "CZK", color = 0)
    private fun tx(id: Long, title: String, d: LocalDate, kind: TxKind = TxKind.EXPENSE) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = 1, amount = 1, timestamp = ts(d), title = title)
    private fun item(tx: Long, name: String, amount: Long) = TransactionItem(transactionId = tx, name = name, amount = amount)

    private val fin = FinanceState(loaded = true, accounts = listOf(acc), transactions = listOf(
        tx(1, "LIDL Praha 5", LocalDate.of(2026, 10, 1)),
        tx(2, "Kaufland Brno", LocalDate.of(2026, 11, 1)),
        tx(3, "Lidl Praha 9", LocalDate.of(2026, 12, 1)),
        tx(4, "Vratka", LocalDate.of(2026, 12, 2), TxKind.INCOME),
    ))
    private val items = listOf(
        item(1, "Mléko polotučné 1l", 2490), item(1, "Rohlík", 290),
        item(2, "MLEKO POLOTUCNE 1L", 2290), item(2, "Máslo 250g", 5990),
        item(3, "Mléko polotučné 1l", 2690), item(3, "Rohlík", 350),
        item(4, "Mléko polotučné 1l", 100),
    )

    @Test fun normalizeAndMatch() {
        assertEquals("mleko polotucne 1l", Prices.normalize("Mléko  Polotučné-1l"))
        assertTrue(Prices.matches("mlek pol", "MLÉKO POLOTUČNÉ 1L"))
        assertTrue(Prices.matches("polo mle", "Mléko polotučné"))
        assertFalse(Prices.matches("maslo", "Mléko polotučné"))
    }

    @Test fun productsAndShops() {
        val pts = Prices.points(items, fin)
        assertEquals(6, pts.size) // příjem se nepočítá
        val milk = Prices.search(pts, "mleko")
        assertEquals(3, milk.size)
        val p = Prices.products(milk).single()
        assertEquals("Mléko polotučné 1l", p.name)
        assertEquals(2290L, p.min); assertEquals(2690L, p.max)
        assertEquals(LocalDate.of(2026, 12, 1), p.last.date)
        val shops = Prices.byShop(milk)
        assertEquals(listOf("Kaufland", "Lidl"), shops.map { it.shop })
        assertEquals(2, shops[1].count)
        assertEquals(2590L, shops[1].avg)
        assertEquals(2690L, shops[1].last.price)
    }
}

class ItemNamesTest {
    private val m = ItemNameMatcher(
        listOf("Mléko polotučné 1l", "Mléko polotučné 1l", "MLÉKO POLOTUČNÉ 1L", "Máslo 250g", "Rohlík"),
        mapOf(Prices.normalize("MLEKO POL.1L") to "Mléko polotučné 1l"),
    )

    @Test fun exactAndCase() {
        assertEquals("Mléko polotučné 1l", m.match("MLEKO POLOTUCNE 1L"))
        assertEquals("Rohlík", m.match("ROHLIK"))
    }

    @Test fun aliasAndFuzzy() {
        assertEquals("Mléko polotučné 1l", m.match("Mleko pol. 1L"))   // naučené přejmenování
        assertEquals("Máslo 250g", m.match("MASL0 250g"))
        assertEquals("Mléko polotučné 1l", m.match("MLEKO POLOTUCNF 1L")) // chyba OCR
        assertEquals(null, m.match("Máslo 500g"))                     // jiné číslo
        assertEquals(null, m.match("Chléb"))
    }

    @Test fun qty() {
        assertEquals(Pair(2.0, null), ItemNames.parseQty("2"))
        assertEquals(Pair(0.931, "kg"), ItemNames.parseQty("0,931 kg"))
        assertEquals(Pair<Double?, String?>(null, null), ItemNames.parseQty(""))
        assertEquals(null, ItemNames.parseQty("abc"))
        assertEquals("0,931 kg", ItemNames.formatQty(0.931, "kg"))
        assertEquals("2", ItemNames.formatQty(2.0, null))
    }

    @Test fun unitPrice() {
        val tx = Transaction(id = 1, alias = "t", kind = TxKind.EXPENSE, accountId = 1, amount = 1, timestamp = 0, title = "Lidl")
        val p = PricePoint(TransactionItem(transactionId = 1, name = "Banány", amount = 2790, quantity = 930.0, unit = "g"),
            tx, LocalDate.of(2026, 1, 1), "Lidl", 2790, "CZK")
        assertEquals("kg", p.unit); assertEquals(3000L, p.price)
        val q = PricePoint(TransactionItem(transactionId = 1, name = "Rohlík", amount = 870, quantity = 3.0), tx, LocalDate.of(2026, 1, 1), "Lidl", 870, "CZK")
        assertEquals("ks", q.unit); assertEquals(290L, q.price)
    }
}
