package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals

class TripsTest {
    private val today = localDate(2027, 7, 5)
    private val rates = RateProvider { when (it) { "CZK" -> decimal("1"); "EUR" -> decimal("25"); else -> null } }
    private fun ts(d: LocalDate) = startOfDayMillis(d) + 12 * 3_600_000L
    private fun tx(id: Long, amount: Long, d: Int, tags: String = "Chorvatsko 2027", acc: Long = 1, kind: TxKind = TxKind.EXPENSE, cat: Long? = null, plan: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = kind, accountId = acc, amount = amount, timestamp = ts(localDate(2027, 7, d)), title = "x", tags = tags,
            categoryId = cat, plannedId = plan)
    private val fin = FinanceState(loaded = true,
        accounts = listOf(Account(id = 1, alias = "b", name = "B", typeId = 1, currency = "CZK", color = 0), Account(id = 2, alias = "e", name = "E", typeId = 1, currency = "EUR", color = 0),
            Account(id = 3, alias = "k", name = "K", typeId = 1, currency = "HRK", color = 0)),
        categories = listOf(Category(id = 1, name = "Jídlo", color = 0), Category(id = 2, name = "Restaurace", parentId = 1, color = 0)),
        transactions = listOf(
            tx(1, 25_000, 2, cat = 2), tx(2, 4_000, 3, tags = "jídlo,chorvatsko 2027", acc = 2, cat = 1), tx(3, 5_000, 4, kind = TxKind.INCOME), tx(4, 100, 4, acc = 3),
            tx(5, 9_900, 3, tags = ""), tx(6, 9_900, 3, tags = "", plan = 7), tx(7, 9_900, 20, tags = ""), tx(8, 70_000, 4, kind = TxKind.TRANSFER), tx(9, 5_000, 4)))
    private val trip = Trip(id = 1, name = "Chorvatsko", tag = "Chorvatsko 2027", budget = 10_000, currency = "EUR", color = 0,
        startDay = localDate(2027, 7, 1).toEpochDay(), endDay = localDate(2027, 7, 10).toEpochDay())

    @Test fun spentInTripCurrency() {
        val p = Trips.progress(trip, fin, rates, today)
        // 250 Kč = 10 €, 40 €, vratka 50 Kč = 2 €, 50 Kč = 2 €
        assertEquals(1_000L + 4_000 - 200 + 200, p.spent)
        assertEquals(5_000L, p.remaining)
        assertEquals(0.5, p.ratio)
        assertEquals(listOf(TripCategory(1, 5_000), TripCategory(null, 200)), p.categories)
        assertEquals(1, p.missingRates)
        assertEquals(listOf(5L), p.candidates.map { it.id })
    }

    @Test fun daysAndPerDay() {
        fun p(d: LocalDate, t: Trip = trip) = Trips.progress(t, fin, rates, d).let { Triple(it.state, it.daysLeft, it.perDay) }
        assertEquals(Triple(TripState.ACTIVE, 6, 833L), p(today))
        assertEquals(Triple(TripState.ACTIVE, 1, 5_000L), p(localDate(2027, 7, 10)))
        assertEquals(Triple(TripState.BEFORE, 10, 500L), p(localDate(2027, 6, 1)))
        assertEquals(Triple(TripState.DONE, null, null), p(localDate(2027, 7, 11)))
        assertEquals(Triple(TripState.ACTIVE, 6, 0L), p(today, trip.copy(budget = 100)))
        assertEquals(Triple(TripState.NO_DATES, null, null), p(today, trip.copy(startDay = null)))
    }

    @Test fun datesText() {
        fun t(d: LocalDate) = Trips.dates(Trips.progress(trip, fin, rates, d), d).substringAfter(" · ")
        assertEquals("1. 7. 2027 – 10. 7. 2027 · zbývá 6 dní", Trips.dates(Trips.progress(trip, fin, rates, today), today))
        assertEquals(listOf("začíná za 2 dny", "začíná zítra", "zbývají 2 dny", "poslední den", "skončilo"),
            listOf(t(localDate(2027, 6, 29)), t(localDate(2027, 6, 30)), t(localDate(2027, 7, 9)), t(localDate(2027, 7, 10)), t(localDate(2027, 7, 11))))
    }

    @Test fun autoTagsOnlyDuringTrip() {
        val auto = trip.copy(autoTag = true)
        assertEquals("jídlo,Chorvatsko 2027", Trips.autoTags(listOf(auto), ts(localDate(2027, 7, 10)), "jídlo"))
        assertEquals("chorvatsko 2027", Trips.autoTags(listOf(auto), ts(today), "chorvatsko 2027"))
        assertEquals("", Trips.autoTags(listOf(auto), ts(localDate(2027, 7, 11))))
        assertEquals("", Trips.autoTags(listOf(trip, auto.copy(archived = true)), ts(today)))
    }

    /** Formát peněz používá pevné mezery. */
    private fun s(v: Any?) = v.toString().replace('\u00a0', ' ')
    private val japan = trip.copy(currency = "CZK", budget = 100_000, localCurrency = "EUR")

    @Test fun localCurrency() {
        assertEquals(4_000L, Trips.toLocal(japan, 100_000, rates))
        assertEquals(null, Trips.toLocal(japan.copy(localCurrency = "CZK"), 100_000, rates))
        assertEquals(null, Trips.toLocal(japan.copy(localCurrency = "HRK"), 100_000, rates))
        // vlastní kurz platí pro obě strany převodu, ostatní měny jdou dál podle ČNB
        val own = japan.copy(localRate = "20")
        assertEquals(5_000L, Trips.toLocal(own, 100_000, rates))
        assertEquals(80_000L, Trips.toTrip(own, 4_000, "EUR", rates))
        assertEquals(100_000L, Trips.toTrip(japan, 4_000, "EUR", rates))
        assertEquals("0.1625", Trips.parseRate(" 16,25 ", "JPY"))
        assertEquals("16,25", Trips.rateInput("0.1625", "JPY", true))
        assertEquals("25", Trips.parseRate("25", "EUR"))
        assertEquals(listOf(null, null, null), listOf("", "0", "abc").map { Trips.parseRate(it, "JPY") })
    }

    @Test fun todayAndDays() {
        val f = fin.copy(transactions = fin.transactions + tx(20, 5_000, 5))
        val p = Trips.progress(japan.copy(budget = 200_000), f, rates, today)
        // 250 + 1000 − 50 + 50 + dnes 50 Kč; na začátku dneška zbývalo 750 Kč na 6 dní
        assertEquals(130_000L, p.spent)
        assertEquals(5_000L, p.today)
        assertEquals(12_500L, p.todayLimit)
        assertEquals(20_000L, p.dayLimit)
        assertEquals(listOf(0L, 25_000L, 100_000L, 5_000L, 5_000L), p.days.map { it.second })
        val x = TripTiles(p, rates, true, today)
        assertEquals(TripFigure("Dnes můžeš utratit", "75,00 Kč", "≈ 3,00 €", listOf("Dnes utraceno 50,00 Kč z 125,00 Kč")).toString(), s(x.todayLeft()))
        assertEquals("den 5 z 10", x.countdown().main)
        assertEquals("(250,00 Kč, 200 % dnešní částky)", s(x.quick(1_000)))
        assertEquals("≈ 1 000,00 Kč", s(x.txOther(fin.transactions[1], f)))
        assertEquals("≈ 10,00 €", s(x.txOther(fin.transactions[0], f)))
        assertEquals("700,00 Kč", s(x.left().main))
        fun at(d: LocalDate) = TripTiles(Trips.progress(japan, fin, rates, d), rates, true, d).countdown()
        assertEquals("za 2 dny", at(localDate(2027, 6, 29)).main)
        assertEquals("[Průměr na den 130,00 Kč, Nejdražší den 3. 7. 2027: 1 000,00 Kč]", s(at(localDate(2027, 7, 11)).lines))
        assertEquals(true, TripTiles(Trips.progress(japan, fin, rates, today), rates, true, today).left().bad)
    }

    @Test fun boardTiles() {
        val b = TripTiles.board(japan, "Japonsko", fin.accounts)
        assertEquals(listOf(WidgetType.TRIP_LEFT, WidgetType.TRIP_TODAY, WidgetType.TRIP_COUNTDOWN, WidgetType.TRIP_CONVERT, WidgetType.TRIP_RATE,
            WidgetType.ACCOUNT, WidgetType.TRIP_SPENDING, WidgetType.TRIP_DEBTS, WidgetType.TRIP_CATEGORIES, WidgetType.TRIP_DAYS), b.map { it.type })
        assertEquals(mapOf("accountId" to "2", "board" to "Japonsko"), b[5].config)
        assertEquals(1L, b[0].tripId)
        assertEquals(6, TripTiles.board(japan.copy(localCurrency = null, currency = "CZK"), "X", fin.accounts).count { it.type.trip && it.type != WidgetType.TRIP_DAYS })
    }

    @Test fun sortAndTag() {
        fun p(name: String, s: Int?, e: Int?, archived: Boolean = false) = Trips.progress(trip.copy(name = name, archived = archived,
            startDay = s?.let { localDate(2027, 7, it).toEpochDay() }, endDay = e?.let { localDate(2027, 7, it).toEpochDay() }), fin, rates, today)
        assertEquals(listOf("teď", "potom", "projekt", "minulý", "starý", "archiv"),
            Trips.sort(listOf(p("archiv", 1, 9, true), p("starý", 1, 2), p("projekt", null, null), p("minulý", 1, 3), p("potom", 8, 9), p("teď", 1, 9))).map { it.trip.name })
        assertEquals("Chorvatsko 2027", Trips.cleanTag(" #Chorvatsko, 2027 "))
        assertEquals("", Trips.cleanTag(" , "))
    }

    @Test fun budgetFromMoreCurrencies() {
        val extra = listOf(TripMoney(500_000, "CZK", "Hotovost"))
        val t = trip.copy(budgetExtra = TripMoney.text(extra))
        assertEquals(extra, TripMoney.parse(t.budgetExtra))
        val p = Trips.progress(t, fin, rates, today)
        // 100 € + 5 000 Kč = 300 €, utraceno 50 €
        assertEquals(30_000L, p.budget)
        assertEquals(25_000L, p.remaining)
        assertEquals(25_000L / 6, p.perDay)
        // z eur 40 €, z korun 250 − 50 + 50 Kč
        assertEquals(listOf(TripPurse("EUR", "", 10_000, 4_000), TripPurse("CZK", "Hotovost", 500_000, 25_000)), p.purses)
        val x = TripTiles(p, rates, true, today)
        assertEquals("Hotovost: zbývá 4 750,00 Kč z 5 000,00 Kč", s(x.purses()[1].first))
        assertEquals("Po měnách: 60,00 € + 4 750,00 Kč", s(x.left().lines[1]))
    }

    @Test fun exchangeMovesMoneyBetweenPurses() {
        val swap = Transaction(id = 20, alias = "s", kind = TxKind.TRANSFER, accountId = 1, toAccountId = 2, amount = 250_000, toAmount = 9_800,
            timestamp = ts(today), title = "Směna", tags = "Chorvatsko 2027")
        val t = trip.copy(budgetExtra = TripMoney.text(listOf(TripMoney(500_000, "CZK"))))
        val p = Trips.progress(t, fin.copy(transactions = fin.transactions + swap), rates, today)
        assertEquals(listOf(19_800L to 4_000L, 250_000L to 25_000L), p.purses.map { it.budget to it.spent })
        assertEquals(30_000L, p.budget)
    }

    @Test fun budgetEdgeCases() {
        // bez kurzu se část nezapočítá a ohlásí
        val p = Trips.progress(trip.copy(budgetExtra = TripMoney.text(listOf(TripMoney(1_000, "HRK")))), fin, rates, today)
        assertEquals(10_000L to listOf("HRK"), p.budget to p.missingBudget)
        // jen další peníze, bez hlavní částky
        assertEquals(20_000L, Trips.progress(trip.copy(budget = null, budgetExtra = TripMoney.text(listOf(TripMoney(500_000, "CZK")))), fin, rates, today).budget)
        assertEquals(null, Trips.progress(trip.copy(budget = null, budgetExtra = "nesmysl"), fin, rates, today).budget)
        assertEquals(emptyList(), Trips.progress(trip, fin, rates, today).purses)
        assertEquals(null, TripMoney.text(emptyList()))
    }
}
