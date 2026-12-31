package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/** Velké číslo dlaždice, totéž v měně cílové země a řádky pod ním. */
data class TripFigure(val title: String, val main: String, val local: String?, val lines: List<String>, val bad: Boolean = false)

/** Texty dlaždic a detailu výletu – stejné v telefonu i na webu. */
class TripTiles(private val p: TripProgress, private val rates: RateProvider, private val decimalComma: Boolean, private val today: LocalDate = todayDate(),
                private val debts: TripDebts? = null) {
    private val t = p.trip

    fun main(minor: Long): String = Money.format(minor, t.currency, decimalComma)

    /** „≈ 118 000 ¥“, null = výlet nemá druhou měnu nebo chybí kurz. */
    fun local(minor: Long): String? = Trips.toLocal(t, minor, rates)?.let { "≈ " + Money.format(it, t.local!!, decimalComma) }

    fun both(minor: Long): String = listOfNotNull(main(minor), local(minor)).joinToString(" ")

    /** Zbývá z rozpočtu, bez rozpočtu utraceno. */
    fun left(): TripFigure {
        val r = p.remaining ?: return TripFigure("Utraceno", main(p.spent), local(p.spent), listOfNotNull(ownLine()))
        val over = r < 0
        return TripFigure(if (over) "Přečerpáno o" else "Zbývá", main(if (over) -r else r), local(if (over) -r else r), buildList {
            add("Utraceno ${main(p.spent)} z ${main(p.budget!!)}")
            if (p.purses.isNotEmpty()) add("Po měnách: " + p.purses.joinToString(" + ") { Money.format(it.remaining, it.currency, decimalComma) })
            p.perDay?.takeIf { it > 0 }?.let { add("Na den vychází ${both(it)}") }
            ownLine()?.let(::add)
        }, over)
    }

    /** Zbytek po měnách do detailu: „Hotovost: zbývá 37 500 ¥ z 50 000 ¥“; druhá hodnota = přečerpáno. */
    fun purses(): List<Pair<String, Boolean>> = p.purses.map { x ->
        val over = x.remaining < 0
        "${x.label.ifBlank { x.currency }}: ${if (over) "přečerpáno o" else "zbývá"} ${Money.format(kotlin.math.abs(x.remaining), x.currency, decimalComma)} z ${Money.format(x.budget, x.currency, decimalComma)}" to over
    } + (if (p.otherSpent != 0L) listOf("Utraceno v jiných měnách: ${main(p.otherSpent)}" to false) else emptyList())

    /** „Z toho ti vrátí 1 500 Kč, tvoje útrata 1 500 Kč“ – rozpočet počítá celou útratu, tohle je jen informace. */
    private fun ownLine(): String? {
        val d = debts?.takeIf { it.owedToMe > 0 } ?: return null
        val own = p.spent + d.repaidIncome - d.owedToMe
        return "Z toho ti vrátí ${main(d.owedToMe)}" + if (own >= 0) ", tvoje útrata ${main(own)}" else ""
    }

    /** Dluh jedné osoby: kolik zbývá a z čeho. */
    fun debt(g: TripDebtGroup): TripFigure = TripFigure(
        when { g.remaining == 0L -> "Vyrovnáno"; g.remaining < 0 -> "Přeplaceno o"; else -> "Zbývá" },
        main(kotlin.math.abs(g.remaining)), local(kotlin.math.abs(g.remaining)),
        listOf((if (g.direction == DebtDirection.OWED_TO_ME) "Dluží " else "Dlužíš ") + main(g.owed) + if (g.returned != 0L) ", vráceno ${main(g.returned)}" else ""),
        g.direction == DebtDirection.I_OWE && g.remaining > 0,
    )

    /** Souhrn dlaždice „Dluhy z výletu“. */
    fun debts(): TripFigure {
        val d = debts?.takeIf { it.groups.isNotEmpty() } ?: return TripFigure("Dluhy z výletu", "Nikdo nic nedluží", null, emptyList())
        val r = d.remainingToMe
        return if (d.owedToMe > 0 && r == 0L) TripFigure("Dluhy z výletu", "Všechno vráceno", null, emptyList())
        else TripFigure("Zbývá ti vrátit", main(r), local(r), emptyList())
    }

    fun todayLeft(): TripFigure = when (p.state) {
        TripState.ACTIVE -> {
            val limit = p.todayLimit
            if (limit == null) TripFigure("Dnes utraceno", main(p.today), local(p.today), emptyList())
            else {
                val r = limit - p.today
                TripFigure(if (r < 0) "Dnes přes limit o" else "Dnes můžeš utratit", main(if (r < 0) -r else r), local(if (r < 0) -r else r),
                    listOf("Dnes utraceno ${main(p.today)} z ${main(limit)}"), r < 0)
            }
        }
        TripState.BEFORE -> p.perDay?.let { TripFigure("Na den vyjde", main(it), local(it), listOf("Výlet ještě nezačal")) }
            ?: TripFigure("Dnes můžeš utratit", "–", null, listOf("Výlet nemá rozpočet"))
        TripState.DONE -> TripFigure("Dnes můžeš utratit", "–", null, listOf("Výlet skončil"))
        TripState.NO_DATES -> TripFigure("Dnes můžeš utratit", "–", null, listOf("Výlet nemá termín"))
    }

    /** Odpočet, během cesty pořadí dne, po návratu souhrn. */
    fun countdown(): TripFigure {
        val s = t.startDay
        val e = t.endDay
        if (s == null || e == null) return TripFigure("Celkem", main(p.spent), local(p.spent), listOf("Bez termínu"))
        val total = e - s + 1
        val now = today.toEpochDay()
        return when (p.state) {
            TripState.BEFORE -> TripFigure("Začíná", (s - now).let { if (it == 1L) "zítra" else "za ${days(it)}" }, null, listOf("${date(s)}, na ${days(total)}"))
            TripState.ACTIVE -> TripFigure("Právě teď", "den ${now - s + 1} z $total", null,
                listOf(if (e == now) "Poslední den" else "Do konce ${days(e - now)}"))
            else -> TripFigure("Celkem", main(p.spent), local(p.spent), buildList {
                add("Průměr na den ${main(p.days.sumOf { it.second } / total)}")
                p.days.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.let { add("Nejdražší den ${date(it.first)}: ${main(it.second)}") }
            })
        }
    }

    /** Cena v měně cílové země převedená do měny výletu a kolik je to z dnešní částky. null = chybí kurz. */
    fun quick(localMinor: Long): Pair<String, String?>? {
        val v = Trips.toTrip(t, localMinor, t.local ?: t.currency, rates) ?: return null
        val day = p.todayLimit ?: p.perDay
        return main(v) to day?.takeIf { it > 0 }?.let { (v * 100.0 / it).let { x -> if (x > 0 && x < 1) "méně než 1" else x.toLong().toString() } +
            " % " + if (p.state == TripState.ACTIVE) "dnešní částky" else "denní částky" }
    }

    /** Druhá částka pohybu: v měně cílové země, u pohybu v ní v měně výletu. */
    fun txOther(x: Transaction, fin: FinanceState): String? {
        val cur = fin.currencyOf(x)
        val v = Trips.toTrip(t, x.amount, cur, rates) ?: return null
        return if (cur == t.local || t.local == null && cur != t.currency) "≈ " + main(v) else local(v)
    }

    private fun days(n: Long) = "$n " + when (n) { 1L -> "den"; in 2L..4L -> "dny"; else -> "dní" }
    private fun date(day: Long) = dateOfEpochDay(day).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }

    companion object {
        /** Dlaždice nového přehledu [board] pro výlet: šířky na sebe navazují, aby mřížka neměla díry. */
        fun board(t: Trip, board: String, accounts: List<Account>): List<DashboardWidget> {
            val local = t.local
            val rate = local ?: t.currency
            return buildList {
                fun add(type: WidgetType, w: Int = type.defaultWidth, h: Int = type.defaultHeight, config: Map<String, String> = mapOf("tripId" to t.id.toString())) =
                    add(DashboardWidget(type = type, width = w, height = h, config = config + ("board" to board)))
                add(WidgetType.TRIP_LEFT)
                add(WidgetType.TRIP_TODAY)
                add(WidgetType.TRIP_COUNTDOWN)
                if (local != null) add(WidgetType.TRIP_CONVERT)
                if (rate != "CZK") add(WidgetType.TRIP_RATE, config = mapOf("currency" to rate))
                accounts.filter { !it.archived && it.currency == rate && rate != "CZK" }.forEach {
                    add(WidgetType.ACCOUNT, 4, 1, mapOf("accountId" to it.id.toString()))
                }
                add(WidgetType.TRIP_SPENDING)
                add(WidgetType.TRIP_DEBTS)
                add(WidgetType.TRIP_CATEGORIES)
                if (t.startDay != null) add(WidgetType.TRIP_DAYS)
            }
        }
    }
}
