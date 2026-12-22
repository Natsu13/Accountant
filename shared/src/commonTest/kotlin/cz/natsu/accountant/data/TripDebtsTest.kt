package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TripDebtsTest {
    private val today = localDate(2027, 7, 5)
    private val rates = RateProvider { when (it) { "CZK" -> decimal("1"); "EUR" -> decimal("25"); else -> null } }
    private fun ts(d: Int) = startOfDayMillis(localDate(2027, 7, d)) + 12 * 3_600_000L
    private fun debt(id: Long, amount: Long, d: Int, tags: String = "Japonsko", person: Long = 1, cur: String = "CZK", rel: Long? = null, paid: Boolean = false,
                     dir: DebtDirection = DebtDirection.OWED_TO_ME, source: String? = null, title: String = "Večeře", note: String = "") =
        DebtItem(id = id, personId = person, direction = dir, title = title, amount = amount, currency = cur, timestamp = ts(d), tags = tags, relatedItemId = rel, paid = paid, source = source, note = note)
    private fun tx(id: Long, amount: Long, tags: String, kind: TxKind = TxKind.EXPENSE, person: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = 1, amount = amount, timestamp = ts(3), title = "x", tags = tags, personId = person)
    private val trip = Trip(id = 1, name = "Japonsko", tag = "japonsko", budget = 1_000_000, currency = "CZK", color = 0, localCurrency = "EUR",
        startDay = localDate(2027, 7, 1).toEpochDay(), endDay = localDate(2027, 7, 10).toEpochDay())
    private val account = Account(id = 1, alias = "b", name = "B", typeId = 1, currency = "CZK", color = 0)
    private fun fin(vararg d: DebtItem, txs: List<Transaction> = emptyList()) = FinanceState(loaded = true, accounts = listOf(account),
        persons = listOf(Person(id = 1, alias = "petr", name = "Petr Žák", color = 0), Person(id = 2, alias = "eva", name = "Eva", color = 0)),
        debtItems = d.toList(), transactions = txs)
    private fun s(v: Any?) = v.toString().replace('\u00a0', ' ')

    @Test fun membersAndCandidates() {
        val f = fin(debt(1, 100, 2), debt(2, -50, 20, tags = "", rel = 1), debt(3, 100, 2, tags = "", source = "items:t1"), debt(4, 100, 2, tags = ""),
            debt(5, 100, 20, tags = ""), debt(6, -10, 3), debt(7, -10, 3, tags = "Japonsko", rel = 4), debt(8, 100, 2, tags = "", source = "plan:netflix:1"),
            debt(9, 100, 2, tags = "", source = "items:t2"), txs = listOf(tx(1, 500, "Japonsko"), tx(2, 500, "")))
        assertEquals(setOf(1L, 2, 3, 6), TripDebts.members(trip, f).map { it.id }.toSet())
        // účtenka bez štítku se nabízí jako pohyb, její dluh už ne
        assertEquals(listOf(4L), TripDebts.build(trip, f, rates).candidates.map { it.id })
    }

    @Test fun remainingPerPerson() {
        val f = fin(
            debt(1, 150_000, 2), debt(2, -50_000, 4, tags = "", rel = 1),
            debt(3, 4_000, 3, cur = "EUR"), debt(4, -100_000, 5, tags = "", rel = 3), // 40 € vrácené v korunách
            debt(5, 30_000, 3, paid = true), debt(6, 100, 3, cur = "HRK"),
            debt(7, 20_000, 3, dir = DebtDirection.I_OWE), debt(8, 80_000, 3, person = 2), debt(9, -90_000, 4, person = 2))
        val d = TripDebts.build(trip, f, rates)
        assertEquals(listOf(Triple(1L, 280_000L, 100_000L), Triple(2L, 80_000L, -10_000L), Triple(1L, 20_000L, 20_000L)), d.groups.map { Triple(it.person.id, it.owed, it.remaining) })
        assertEquals(1, d.missingRates)
        assertEquals(360_000L, d.owedToMe)
        assertEquals(100_000L, d.remainingToMe)
    }

    @Test fun texts() {
        val f = fin(debt(1, 150_000, 2), debt(2, -50_000, 4, tags = "", rel = 1), txs = listOf(tx(1, 300_000, "Japonsko"), tx(2, 50_000, "Japonsko", TxKind.INCOME, 1)))
        val d = TripDebts.build(trip, f, rates)
        val x = TripTiles(Trips.progress(trip, f, rates, today), rates, true, today, d)
        // splátka přišla jako příjem se štítkem: útrata je 2 500, ale můj podíl zůstává 1 500
        assertEquals("Z toho ti vrátí 1 500,00 Kč, tvoje útrata 1 500,00 Kč", s(x.left().lines.last()))
        assertEquals("TripFigure(title=Zbývá, main=1 000,00 Kč, local=≈ 40,00 €, lines=[Dluží 1 500,00 Kč, vráceno 500,00 Kč], bad=false)", s(x.debt(d.groups[0])))
        assertEquals("1 000,00 Kč", s(x.debts().main))
    }

    @Test fun choosingTrip() {
        val other = trip.copy(id = 2, tag = "Itálie")
        val all = listOf(trip, other)
        assertEquals("jídlo,Itálie", TripDebts.withTrip(all, "jídlo,Japonsko", other))
        assertEquals("jídlo", TripDebts.withTrip(all, "jídlo,Japonsko", null))
        assertEquals(1L, TripDebts.tripOf(all, "Japonsko")?.id)
        assertEquals(null, TripDebts.tripOf(all, "jídlo"))
    }

    @Test fun settlement() {
        val f = fin(debt(1, 150_000, 2, title = "Večeře <1>", note = "tajné"), debt(2, -50_000, 4, tags = "", rel = 1, title = "Splátka"), debt(3, 4_000, 3, cur = "EUR", title = "Vlak"),
            debt(4, 77_700, 3, tags = "", title = "Jiný dluh"), debt(5, 88_800, 3, person = 2, title = "Evin dluh"), txs = listOf(tx(1, 999_900, "Japonsko")))
        val d = TripDebts.build(trip, f, rates)
        val p = f.persons[0]
        val sub = mapOf(1L to listOf(DebtSubItem(debtItemId = 1, name = "Ramen", amount = 150_000)))
        val info = PaymentAccounts.Info("19-2000145399/0800", "CZ6508000000192000145399", "")
        val h = s(TripSettlement.html(trip, d, p, sub, rates, TripSettlement.Options(account = info.text, qrImage = "data:image/png;base64,AA"), today))
        for (x in listOf("Vyúčtování – Japonsko", "Petr Žák", "2 000,00 Kč", "≈ 80,00 €", "Večeře &lt;1&gt;", "Ramen", "≈ 1 000,00 Kč", "1 EUR = 25,00 Kč (ČNB)", "data:image/png", "CZ65 0800"))
            assertTrue(x in h, x)
        // nic cizího: rozpočet, útrata, jiné dluhy, druhá osoba ani poznámka
        for (x in listOf("10 000,00", "9 999,00", "Jiný dluh", "777", "Eva", "Evin", "tajné", "888")) assertFalse(x in h, x)
        assertEquals("SPD*1.0*ACC:CZ6508000000192000145399*AM:2000.00*CC:CZK*MSG:Japonsko - Petr Zak", TripSettlement.qrText(trip, d, p, account, info, rates))
        assertEquals(null, TripSettlement.qrText(trip, TripDebts.build(trip, fin(debt(1, 100, 2, paid = true)), rates), p, account, info, rates))
        assertEquals("vyuctovani-japonsko-petr-zak-2027-07-05.pdf", TripSettlement.fileName(trip, p, "pdf", today))
    }

    @Test fun exportOnlyTrip() {
        val f = fin(debt(1, 100, 2), debt(4, 100, 2, tags = "", title = "Jiný"))
        val o = DebtExport.Options(trip = trip.name to TripDebts.members(trip, f).map { it.id }.toSet())
        val e = DebtExport.prepare(f.persons, f.debtItems, emptyMap(), o, today)
        assertEquals(1, e.count)
        assertEquals("dluhy-japonsko-vsichni-2027-07-05.csv", DebtExport.suggestedName(e, DebtExport.Format.CSV))
    }
}
