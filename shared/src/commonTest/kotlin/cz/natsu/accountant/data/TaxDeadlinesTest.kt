package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaxDeadlinesTest {
    private fun day(y: Int, m: Int, d: Int) = localDate(y, m, d).toEpochDay()

    @Test fun dates() {
        fun texts(y: Int) = TaxDeadlines("", y, TaxYear(y), day(y + 1, 1, 1)).items.map { it.dateText }
        assertEquals(listOf("3. 5. 2027", "1. 6. 2027", "3. 6. 2027"), texts(2026))
        // Skutečné termíny minulých let
        assertEquals(listOf("4. 5. 2026", "1. 6. 2026", "4. 6. 2026"), texts(2025))
        assertEquals(listOf("2. 5. 2025", "2. 6. 2025", "2. 6. 2025"), texts(2024))
    }

    @Test fun countdown() {
        fun first(d: Long) = TaxDeadlines("", 2026, TaxYear(2026), d).items[0]
        assertEquals("zbývá 122 dní", first(day(2027, 1, 1)).leftText); assertEquals(0f, first(day(2027, 1, 1)).progress)
        assertEquals("zbývají 3 dny", first(day(2027, 4, 30)).leftText); assertEquals("zbývá 1 den", first(day(2027, 5, 2)).leftText)
        assertEquals("dnes", first(day(2027, 5, 3)).leftText); assertEquals(1f, first(day(2027, 5, 3)).progress); assertEquals("2 dny po termínu", first(day(2027, 5, 5)).leftText)
    }

    @Test fun visibility() {
        val y = TaxYears(); val jan = day(2027, 1, 1)
        assertNull(TaxDeadlines.current("", y, day(2026, 12, 31))); assertNotNull(TaxDeadlines.current("", y, jan)); assertEquals(2027, TaxDeadlines.current("", y, day(2028, 1, 1))!!.year)
        var data = TaxReturn.set("", 2026, TaxDeadlines.doneKey("dpf"), "1")
        assertEquals(listOf(true, false, false), TaxDeadlines.current(data, y, jan)!!.items.map { it.done })
        assertNull(TaxDeadlines.current(TaxReturn.set(data, 2026, TaxDeadlines.HIDDEN, "1"), y, jan)); assertNotNull(TaxDeadlines.current(TaxReturn.set(data, 2026, TaxDeadlines.HIDDEN, "1"), y, day(2028, 1, 1)))
        for (id in listOf("cssz", "zp")) data = TaxReturn.set(data, 2026, TaxDeadlines.doneKey(id), "1")
        assertNull(TaxDeadlines.current(data, y, jan))
    }

    @Test fun ownDates() {
        val r = TaxYear.of(2026, Json.parseToJsonElement("""{"deadlines":{"dpf":"2027-05-10","cssz":"nesmysl","zp":"2027-02-31"}}""").jsonObject)
        assertEquals(listOf("10. 5. 2027", "1. 6. 2027", "3. 6. 2027"), TaxDeadlines("", 2026, r, 0).items.map { it.dateText })
        assertEquals("2. 5. 2028", TaxDeadlines("", 2027, r, 0).items[0].dateText) // data jiného roku se nepoužijí
    }

    @Test fun board() {
        fun w(t: WidgetType, b: String?) = DashboardWidget(type = t, width = 1, height = 1, config = b?.let { mapOf("board" to it) } ?: emptyMap())
        val plain = listOf(w(WidgetType.TOTAL, null), w(WidgetType.RECENT, "Druhý"))
        assertTrue(TaxDeadlines.onBoard(plain, "Přehled")); assertFalse(TaxDeadlines.onBoard(plain, "Druhý"))
        val inv = plain + w(WidgetType.INV_RECENT, null) + w(WidgetType.INV_OPEN, "Fakturace") + w(WidgetType.INV_DUE, "Fakturace")
        assertTrue(TaxDeadlines.onBoard(inv, "Fakturace")); assertFalse(TaxDeadlines.onBoard(inv, "Přehled")); assertTrue(TaxDeadlines.onBoard(emptyList(), "Přehled"))
    }
}
