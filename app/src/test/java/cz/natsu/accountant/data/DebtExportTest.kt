package cz.natsu.accountant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DebtExportTest {
    private val today = LocalDate.of(2026, 12, 5)
    private fun ms(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val petr = Person(id = 1, alias = "petr", name = "Petr <P>", color = 0xFF3366)
    private val eva = Person(id = 2, alias = "eva", name = "Eva", color = 0x00AA00)
    private val dOver = DebtItem(10, 1, DebtDirection.OWED_TO_ME, "Pizza; večer", 30000, "CZK", ms(today.minusDays(10)),
        note = "řekl \"zítra\"", dueDate = today.minusDays(3).toEpochDay())
    private val dToday = DebtItem(11, 1, DebtDirection.OWED_TO_ME, "Kino", 20000, "CZK", ms(today.minusDays(2)), dueDate = today.toEpochDay())
    private val rep = DebtItem(12, 1, DebtDirection.OWED_TO_ME, "Vrátil", -10000, "CZK", ms(today.minusDays(1)), relatedItemId = 10)
    private val paid = DebtItem(13, 1, DebtDirection.OWED_TO_ME, "Oběd", 15000, "CZK", ms(today.minusDays(20)), paid = true,
        dueDate = today.minusDays(15).toEpochDay())
    private val eve = DebtItem(14, 2, DebtDirection.I_OWE, "Lístky", 5000, "EUR", ms(today.minusDays(5)))
    private val all = listOf(dOver, dToday, rep, paid, eve)
    private val sub = mapOf(10L to listOf(DebtSubItem(1, 10, "Margherita", 18000), DebtSubItem(2, 10, "Cola", 12000)))

    @Test fun dueStates() {
        val e = DebtDue.entries(all, all, today)
        assertEquals(listOf(10L, 11L), e.map { it.item.id }) // zaplacený a splátka ne
        assertEquals(DebtDue.State.OVERDUE, e[0].state)
        assertEquals(20000L, e[0].remaining) // 300 − 100 splátka
        assertEquals("po splatnosti 3 dny", DebtDue.label(e[0]))
        assertEquals("splatné dnes", DebtDue.label(e[1]))
    }

    @Test fun csvFilteredAndQuoted() {
        val d = DebtExport.prepare(listOf(petr, eva), all, sub, DebtExport.Options(personId = 1, includePaid = false), today)
        val csv = DebtExport.csv(d)
        val lines = csv.removePrefix("﻿").trimEnd().lines()
        assertEquals(4, lines.size) // záhlaví + 3 (bez zaplaceného)
        assertTrue(lines[1].contains("\"Pizza; večer\";300,00;CZK;ne;"))
        assertTrue(lines[1].contains("\"řekl \"\"zítra\"\"\""))
        assertTrue(lines[1].endsWith("Margherita 180,00 | Cola 120,00"))
        assertTrue(lines.any { it.contains("splátka;Vrátil;-100,00") })
        assertFalse(csv.contains("Eva"))
    }

    @Test fun csvCustomColumns() {
        val cols = listOf(DebtExport.CsvColumn("Kdy", "{datum_iso}"), DebtExport.CsvColumn("Co", "{nazev} ({castka_abs} {mena})"),
            DebtExport.CsvColumn("X", "{neznamy}"))
        val d = DebtExport.prepare(listOf(petr, eva), all, sub, DebtExport.Options(personId = 1, csvColumns = cols), today)
        val lines = DebtExport.csv(d).removePrefix("﻿").trimEnd().lines()
        assertEquals("Kdy;Co;X", lines[0])
        assertTrue(lines.any { it.contains("Vrátil (100,00 CZK);{neznamy}") })
        assertTrue(lines.drop(1).all { Regex("""\d{4}-\d{2}-\d{2};.*""").matches(it) || it.startsWith("\"") })
    }

    @Test fun jsonAndHtml() {
        val d = DebtExport.prepare(listOf(petr, eva), all, sub, DebtExport.Options(), today)
        val json = DebtExport.json(d)
        assertTrue(json.contains("\"dueDate\": \"2026-12-02\""))
        assertTrue(json, json.contains("\"remaining\": 200.00"))
        val html = DebtExport.html(d)
        assertTrue(html.contains("Petr &lt;P&gt;"))
        assertTrue(html.contains("class=\"overdue\""))
        assertTrue(html.contains("class=\"today\""))
        assertTrue(html.contains("Po splatnosti: <b>1</b>"))
        assertTrue(html.contains("Dlužím já celkem"))
        assertTrue(html.contains("data-s=\"overdue\"") && html.contains("id=\"q\"") && html.contains("<script>"))
    }

    @Test fun dateRange() {
        val d = DebtExport.prepare(listOf(petr, eva), all, sub,
            DebtExport.Options(from = today.minusDays(5), to = today.minusDays(1)), today)
        assertEquals(setOf(11L, 12L, 14L), d.items.values.flatten().map { it.id }.toSet())
    }
}
