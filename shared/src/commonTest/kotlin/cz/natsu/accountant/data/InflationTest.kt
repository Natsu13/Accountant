package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InflationTest {
    private val today = localDate(2026, 12, 24)
    private var id = 0L
    private fun p(name: String, amount: Long, d: LocalDate, qty: Double? = null, unit: String? = null, cur: String = "CZK"): PricePoint {
        id++
        return PricePoint(TransactionItem(id = id, transactionId = id, name = name, amount = amount, quantity = qty, unit = unit),
            Transaction(id = id, alias = "t$id", kind = TxKind.EXPENSE, accountId = 1, amount = amount, timestamp = startOfDayMillis(d), title = "Lidl"),
            d, "Lidl", amount, cur)
    }
    private val now = localDate(2026, 6, 1)
    private val old = localDate(2025, 6, 1)

    @Test fun weightedBySpending() {
        val r = Inflation.compute(listOf(
            p("Mléko 1l", 2000, old), p("MLEKO 1L", 2200, now), p("Mléko 1l", 2200, now),   // +10 %, útrata 44
            p("Máslo", 5000, old), p("Máslo", 4000, now),                                   // −20 %, útrata 40
            p("Rohlík", 300, now), p("Pivo", 1000, old), p("Mléko 1l", 9900, now, cur = "EUR"),
        ), "CZK", today = today)
        assertEquals(8400, r.spent); assertEquals(4000 + 5000, r.atOld); assertEquals(8700, r.allSpent)
        assertEquals(listOf("mleko 1l", "maslo"), r.items.map { it.key })
        assertEquals(-6.67, r.pct!!, 0.01); assertEquals(97, r.coverage)
        assertTrue(Inflation.notes(r).any { "málo" in it })
    }

    @Test fun unitsAndOutliers() {
        val r = Inflation.compute(listOf(
            p("Sýr", 5000, old, 200.0, "g"), p("Sýr", 11000, now, 0.4, "kg"),   // 250 → 275 za kg
            p("Rohlík", 300, old, 1.0), p("Rohlík", 3500, now, 10.0),           // 3 → 3,50 za kus
            p("Pivo", 1000, old), p("Pivo", 12000, now),                        // přepravka místo lahve
        ), "CZK", today = today)
        assertEquals(listOf(10.0, 16.67), r.items.map { (it.pct * 100).toLong() / 100.0 }.sorted().map { if (it > 16) 16.67 else it })
        assertEquals(1, r.skipped); assertEquals(14500, r.spent); assertEquals(13000, r.atOld)
    }

    @Test fun periodBorders() {
        val pts = listOf(p("A1", 100, localDate(2024, 12, 24)), p("A1", 100, localDate(2025, 12, 24)), p("A1", 110, localDate(2025, 12, 25)))
        val r = Inflation.compute(pts, "CZK", today = today)
        assertEquals(10.0, r.pct!!, 0.01)
        assertEquals(listOf(Inflation.ROLLING, 2025), Inflation.periods(pts, "CZK", today))
        assertNull(Inflation.compute(emptyList(), "CZK", today = today).pct)
    }

    private val head = "\"Ukazatel\",\"Klasifikace COICOP 2018-Oddíl\",\"Klasifikace COICOP 2018-Skupina a třída\",\"Roky\",\"Hodnota\",\"POZNAMKA\"\n"
    @Test fun officialNumbers() {
        val yearly = head + "\"I\",\"Úhrn\",\"\",\"2024\",\"97.6\",\"\"\n\"I\",\"Úhrn\",\"\",\"2025\",\"100.0\",\"\"\n" +
            "\"I\",\"Potraviny a nealkoholické nápoje\",\"\",\"2024\",\"95.9\",\"\"\n\"I\",\"Potraviny a nealkoholické nápoje\",\"\",\"2025\",\"100.0\",\"\"\n"
        val rolling = head + "\"I\",\"Úhrn\",\"\",\"leden 2026\",\"102.4\",\"\"\n\"I\",\"Úhrn\",\"\",\"listopad 2026\",\"102.0\",\"\"\n" +
            "\"I\",\"Úhrn\",\"\",\"prosinec 2025\",\"102.5\",\"\"\n\"I\",\"Potraviny a nealkoholické nápoje\",\"\",\"listopad 2026\",\"98.1\",\"\"\n"
        assertEquals(Inflation.Official(2.5, 4.3, null), Inflation.official(yearly, rolling, 2025))
        assertEquals(Inflation.Official(2.0, -1.9, "listopad 2026"), Inflation.official(yearly, rolling, Inflation.ROLLING))
        assertNull(Inflation.official(yearly, rolling, 2026)); assertNull(Inflation.official("", "<html>", Inflation.ROLLING))
        assertTrue(Inflation.valid(yearly)); assertTrue(!Inflation.valid("<html>"))
        assertEquals("−1,9 %", Inflation.percent(-1.9, true)); assertEquals("0,0 %", Inflation.percent(0.02, true))
    }
}
