package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Roční přehled: dvanáct rozpočtových měsíců dohromady. Výpočet ([build]) a samostatná HTML stránka ([render])
 * ve stejném vzhledu jako [MonthlyReport]. Počítají se účty v přehledu, majetek ze všech účtů a dluhů lidí.
 */
object YearlyReport {
    class Input(
        val fin: FinanceState,
        val year: Int,
        val startDay: Int,
        val rates: RateProvider,
        val currency: String,
        val decimalComma: Boolean,
        val today: LocalDate = todayDate(),
    )

    data class MonthSum(val month: YearMonth, val income: Long, val expense: Long) {
        val net get() = income - expense
    }

    /** Kde se utrácelo: platby se stejným prvním slovem názvu (pobočky jednoho obchodu). */
    data class Place(val name: String, val count: Int, val sum: Long)

    class Data(
        val range: DateRange,
        /** Poslední den, který se počítá (u běžícího roku dnešek). */
        val end: LocalDate,
        val running: Boolean,
        /** Jen měsíce, které už začaly. */
        val months: List<MonthSum>,
        val totals: MonthlyReport.Totals,
        /** Stejně dlouhá část minulého roku; null = záznamy tak daleko nesahají. */
        val previous: MonthlyReport.Totals?,
        /** Výdaje od největšího, s částkou v měně přehledu. */
        val expenses: List<Pair<Transaction, Long>>,
        val places: List<Place>,
        val worth: List<NetWorth.Point>,
        val daysWithoutExpense: Int,
        val topDay: Pair<LocalDate, Long>?,
    ) {
        val isEmpty get() = totals.income == 0L && totals.expense == 0L
        /** Průměr výdajů z dokončených měsíců, ve kterých se něco dělo. */
        val averageExpense: Long? get() = months.filterIndexed { i, m -> (!running || i < months.lastIndex) && (m.income != 0L || m.expense != 0L) }
            .takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { it.expense } / l.size }
    }

    fun range(year: Int, startDay: Int) =
        DateRange(Budgets.period(yearMonth(year, 1), startDay).start, Budgets.period(yearMonth(year, 12), startDay).endInclusive)

    /** Rok, do kterého patří [day] (podle začátku rozpočtového měsíce). */
    fun yearOf(day: LocalDate, startDay: Int): Int = Budgets.monthOf(day, startDay).year

    fun build(inp: Input): Data {
        val fin = inp.fin
        val cur = inp.currency
        val range = range(inp.year, inp.startDay)
        val running = inp.today in range
        val end = minOf(range.endInclusive, maxOf(inp.today, range.start))
        val used = DateRange(range.start, end)
        val ids = MonthlyReport.accountIds(fin)

        // Jeden průchod pohyby: částky po měsících a výdaje s přepočtenou částkou
        val income = HashMap<YearMonth, Long>()
        val expense = HashMap<YearMonth, Long>()
        val perDay = HashMap<LocalDate, Long>()
        val expenses = ArrayList<Pair<Transaction, Long>>()
        for (t in fin.transactions) {
            if (t.accountId !in ids || (t.kind != TxKind.INCOME && t.kind != TxKind.EXPENSE)) continue
            val day = MonthlyReport.day(t.timestamp)
            if (day !in used) continue
            val v = MonthlyReport.toCur(t.amount, fin.currencyOf(t), cur, inp.rates)
            val month = Budgets.monthOf(day, inp.startDay)
            if (t.kind == TxKind.INCOME) income[month] = (income[month] ?: 0) + v
            else {
                expense[month] = (expense[month] ?: 0) + v
                perDay[day] = (perDay[day] ?: 0) + v
                expenses += t to v
            }
        }
        val months = (1..12).map { yearMonth(inp.year, it) }.filter { Budgets.period(it, inp.startDay).start <= end }
            .map { MonthSum(it, income[it] ?: 0, expense[it] ?: 0) }

        // Minulý rok jen když záznamy sahají aspoň k jeho začátku, jinak by srovnání lhalo
        val prevRange = range(inp.year - 1, inp.startDay)
        val first = NetWorth.firstDay(fin)
        val previous = if (first == null || first > prevRange.start.toEpochDay() + 31) null
        else MonthlyReport.totals(fin, DateRange(prevRange.start, if (running) minOf(end.plusYears(-1), prevRange.endInclusive) else prevRange.endInclusive),
            inp.rates, cur)

        // Stav před prvním dnem, aby se do změny počítal i on
        val worthFrom = maxOf(range.start.toEpochDay(), first ?: 0) - 1
        return Data(
            range, end, running, months, MonthlyReport.totals(fin, used, inp.rates, cur), previous,
            expenses.sortedByDescending { it.second }, places(expenses),
            if (first == null) emptyList() else NetWorth.series(fin, worthFrom, end.toEpochDay(), cur, inp.rates),
            // Dny před prvním záznamem nejsou „bez utrácení“, jen se nezapisovaly
            ((end.toEpochDay() - maxOf(range.start.toEpochDay(), first ?: Long.MAX_VALUE) + 1).coerceAtLeast(0) - perDay.size).toInt().coerceAtLeast(0),
            perDay.maxByOrNull { it.value }?.let { it.key to it.value },
        )
    }

    private val SPACES = Regex("\\s+")

    /** Nejčastější první; jednorázové platby sem nepatří. */
    internal fun places(expenses: List<Pair<Transaction, Long>>): List<Place> =
        expenses.filter { it.first.title.isNotBlank() }.groupBy { (t, _) ->
            // „U Lva“ a „U Dubu“ nejsou totéž – krátké první slovo nestačí
            val key = Prices.normalize(Prices.shopOf(t))
            if (key.length >= 3) key else t.title.trim().lowercase()
        }.values.filter { it.size > 1 }.map { l ->
            // Společný začátek názvů: „Albert Praha 5“ + „Albert Brno“ → „Albert“
            val words = l.map { it.first.title.trim().split(SPACES) }
            val same = words.first().indices.takeWhile { i -> words.all { w -> w.getOrNull(i).equals(words.first()[i], ignoreCase = true) } }.size
            Place(words.first().take(maxOf(1, same)).joinToString(" ").trim(',', '.', '-', ' '), l.size, l.sumOf { it.second })
        }.sortedWith(compareByDescending<Place> { it.count }.thenByDescending { it.sum })

    private fun short(m: YearMonth) = MonthlyReport.MONTHS[m.monthValue - 1].let { if (it.startsWith("červen")) (if (it == "červen") "čvn" else "čvc") else it.take(3) }

    private fun times(n: Int) = "$n×"

    fun render(inp: Input): String = render(inp, build(inp))

    fun render(inp: Input, data: Data): String {
        val fin = inp.fin
        val cur = inp.currency
        val t = data.totals
        val p = data.previous
        fun esc(s: String) = MonthlyReport.esc(s)
        fun hex(c: Int) = MonthlyReport.hex(c)
        fun m(v: Long, c: String = cur) = esc(Money.format(v, c, inp.decimalComma))
        fun signed(v: Long) = (if (v > 0) "+" else "") + m(v)
        fun cls(v: Long) = if (v >= 0) "pos" else "neg"
        fun name(ym: YearMonth) = MonthlyReport.MONTHS[ym.monthValue - 1]

        val sb = StringBuilder()
        sb.append("""<!DOCTYPE html><html lang="cs"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Roční přehled ${inp.year}</title><style>
${MonthlyReport.STYLE}
svg .ml{font-size:16px}@media (max-width:560px){svg .ml{font-size:27px}}</style></head><body><main>""")
        sb.append("<h1>Rok ${inp.year}</h1><div class=\"sub\">${MonthlyReport.dy(data.range.start)} – ${MonthlyReport.dy(data.range.endInclusive)}" +
            (if (data.running) " · běží, data do ${MonthlyReport.dy(data.end)}" else "") + " · účty v přehledu, částky v $cur</div>")
        val footer = "<footer>Vygenerováno ${MonthlyReport.dy(inp.today)} aplikací Accountant</footer></main></body></html>"
        if (data.isEmpty) {
            sb.append("<div class=\"card\">Za rok ${inp.year} tu nejsou žádné příjmy ani výdaje.</div>").append(footer)
            return sb.toString()
        }

        // --- Souhrn ---
        val versus = if (data.running) "proti stejné části ${inp.year - 1}" else "proti ${inp.year - 1}"
        fun delta(now: Long, before: Long?, goodUp: Boolean): String {
            if (before == null || before == 0L) return ""
            val diff = now - before
            val pct = (diff * 100.0 / abs(before)).roundToInt()
            val color = if (pct == 0) "" else if ((diff > 0) == goodUp) "pos" else "neg"
            return "<div class=\"sub $color\">${if (pct > 0) "+" else ""}$pct % $versus</div>"
        }
        sb.append("<div class=\"kpis\">")
        sb.append("<div class=\"kpi\"><div class=\"sub\">Příjmy</div><div class=\"v pos\">${m(t.income)}</div>${delta(t.income, p?.income, true)}</div>")
        sb.append("<div class=\"kpi\"><div class=\"sub\">Výdaje</div><div class=\"v\">${m(t.expense)}</div>${delta(t.expense, p?.expense, false)}</div>")
        sb.append("<div class=\"kpi\"><div class=\"sub\">${if (t.net >= 0) "Ušetřeno" else "Utraceno navíc"}</div><div class=\"v ${cls(t.net)}\">${m(abs(t.net))}</div>" +
            (if (t.income > 0 && t.net >= 0) "<div class=\"sub\">${(t.net * 100.0 / t.income).roundToInt()} % příjmů</div>" else "") + "</div>")
        data.averageExpense?.let {
            sb.append("<div class=\"kpi\"><div class=\"sub\">Průměr výdajů za měsíc</div><div class=\"v\">${m(it)}</div>" +
                (if (data.running) "<div class=\"sub\">z dokončených měsíců</div>" else "") + "</div>")
        }
        sb.append("</div>")

        // --- Měsíce ---
        val w = 800; val h = 170
        val maxM = data.months.maxOf { maxOf(it.income, it.expense) }.coerceAtLeast(1)
        sb.append("<div class=\"card\"><h2>Měsíc po měsíci</h2><div class=\"sub\"><span class=\"dot\" style=\"background:var(--pos)\"></span>příjmy &nbsp; " +
            "<span class=\"dot\" style=\"background:var(--acc)\"></span>výdaje</div>" +
            "<svg viewBox=\"0 0 $w ${h + 32}\" width=\"100%\" style=\"margin-top:8px\" role=\"img\" aria-label=\"Příjmy a výdaje po měsících\">")
        val slot = w / 12.0
        data.months.forEachIndexed { i, x ->
            fun bar(v: Long, dx: Double, color: String, label: String) {
                if (v <= 0) return
                val bh = v.toDouble() / maxM * h
                sb.append("<rect x=\"${fmt1(i * slot + dx)}\" y=\"${fmt1(h - bh)}\" width=\"25\" height=\"${fmt1(bh)}\" rx=\"3\" fill=\"$color\">" +
                    "<title>${name(x.month)}, $label: ${m(v)}</title></rect>")
            }
            bar(x.income, 7.0, "var(--pos)", "příjmy")
            bar(x.expense, 34.0, "var(--acc)", "výdaje")
            sb.append("<text x=\"${fmt1(i * slot + slot / 2)}\" y=\"${h + 25}\" text-anchor=\"middle\" class=\"ml\">${short(x.month)}</text>")
        }
        sb.append("</svg><table style=\"margin-top:8px\"><tr><th>Měsíc</th><th class=\"n\">Příjmy</th><th class=\"n\">Výdaje</th><th class=\"n\">Bilance</th></tr>")
        for (x in data.months) {
            if (x.income == 0L && x.expense == 0L) continue
            sb.append("<tr><td>${name(x.month)}</td><td class=\"n\">${m(x.income)}</td><td class=\"n\">${m(x.expense)}</td><td class=\"n ${cls(x.net)}\">${signed(x.net)}</td></tr>")
        }
        sb.append("</table></div>")

        // --- Majetek ---
        if (data.worth.size > 1) {
            val a = data.worth.first(); val b = data.worth.last()
            val lo = data.worth.minOf { it.total }; val hi = data.worth.maxOf { it.total }
            val span = (hi - lo).coerceAtLeast(1).toDouble()
            val days = (b.day - a.day).coerceAtLeast(1).toDouble()
            val line = data.worth.joinToString(" ") { q -> "${fmt1((q.day - a.day) / days * w)},${fmt1(8 + (hi - q.total) / span * 144)}" }
            sb.append("<div class=\"card\"><h2>Vývoj majetku</h2><svg viewBox=\"0 0 $w 160\" width=\"100%\" role=\"img\" aria-label=\"Vývoj majetku\">" +
                "<polygon points=\"0,160 $line $w,160\" fill=\"var(--acc)\" fill-opacity=\"0.15\"/>" +
                "<polyline points=\"$line\" fill=\"none\" stroke=\"var(--acc)\" stroke-width=\"3\" stroke-linejoin=\"round\"/></svg><table>")
            fun row(l: String, v: String) = sb.append("<tr><td>$l</td><td class=\"n\">$v</td></tr>")
            row(MonthlyReport.dy(dateOfEpochDay(a.day)), m(a.total))
            row(MonthlyReport.dy(dateOfEpochDay(b.day)), m(b.total))
            row("<b>Změna</b>", "<b class=\"${cls(b.total - a.total)}\">${signed(b.total - a.total)}</b>")
            sb.append("</table><div class=\"sub\" style=\"margin-top:8px\">Všechny účty a dluhy lidí, cizí měny dnešním kurzem.</div></div>")
        }

        // --- Kategorie ---
        fun categoryTable(title: String, now: Map<Long?, Long>, before: Map<Long?, Long>?, total: Long, goodUp: Boolean) {
            if (now.isEmpty()) return
            val max = now.values.max().coerceAtLeast(1)
            sb.append("<div class=\"card\"><h2>$title</h2><table><tr><th>Kategorie</th><th class=\"bc\"></th><th class=\"n\">Částka</th><th class=\"n\">Podíl</th>" +
                (if (before != null) "<th class=\"n\">Proti ${inp.year - 1}</th>" else "") + "</tr>")
            for ((id, v) in now.entries.sortedByDescending { it.value }) {
                val c = id?.let { fin.categoryById[it] }
                val color = c?.let { hex(it.color) } ?: "#9e9e9e"
                sb.append("<tr><td style=\"white-space:normal\"><span class=\"dot\" style=\"background:$color\"></span>${esc(c?.name ?: "Bez kategorie")}</td>" +
                    "<td class=\"bc\" style=\"width:30%\"><div class=\"bar\"><i style=\"width:${(v * 100 / max).coerceAtLeast(0)}%;background:$color\"></i></div></td>" +
                    "<td class=\"n\">${m(v)}</td><td class=\"n\">${if (total > 0) v * 100 / total else 0} %</td>")
                if (before != null) {
                    val prev = before[id] ?: 0L
                    val diff = v - prev
                    val color2 = if (prev == 0L || diff == 0L) "" else if ((diff > 0) == goodUp) "pos" else "neg"
                    sb.append("<td class=\"n $color2\">${if (prev == 0L) "nově" else signed(diff)}</td>")
                }
                sb.append("</tr>")
            }
            sb.append("</table></div>")
        }
        categoryTable("Výdaje podle kategorií", t.byCategory, p?.byCategory, t.expense, false)
        categoryTable("Příjmy podle kategorií", t.byIncomeCategory, p?.byIncomeCategory, t.income, true)

        // --- Největší výdaje ---
        if (data.expenses.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Největší výdaje</h2><table>")
            for ((x, _) in data.expenses.take(10)) {
                val c = x.categoryId?.let { fin.categoryById[it] }
                sb.append("<tr><td class=\"sub\" style=\"width:60px\">${MonthlyReport.d(MonthlyReport.day(x.timestamp))}</td><td>${esc(x.title)}" +
                    (c?.let { "<div class=\"sub\"><span class=\"dot\" style=\"background:${hex(it.color)}\"></span>${esc(it.name)}</div>" } ?: "") +
                    "</td><td class=\"n\">${m(x.amount, fin.currencyOf(x))}</td></tr>")
            }
            sb.append("</table></div>")
        }

        // --- Nejčastější obchody ---
        if (data.places.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Kde platíš nejčastěji</h2><table><tr><th>Obchod nebo platba</th><th class=\"n\">Počet</th><th class=\"n\">Průměr</th><th class=\"n\">Celkem</th></tr>")
            for (x in data.places.take(10)) {
                sb.append("<tr><td style=\"white-space:normal\">${esc(x.name)}</td><td class=\"n\">${times(x.count)}</td><td class=\"n\">${m(x.sum / x.count)}</td><td class=\"n\">${m(x.sum)}</td></tr>")
            }
            sb.append("</table><div class=\"sub\" style=\"margin-top:8px\">Platby se sčítají podle prvního slova názvu, aby se sešly pobočky jednoho obchodu.</div></div>")
        }

        // --- Zajímavosti ---
        if (data.expenses.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Rok v číslech</h2><table>")
            fun row(l: String, v: String) = sb.append("<tr><td style=\"white-space:normal\">$l</td><td class=\"n\">$v</td></tr>")
            row("Počet výdajů", "${data.expenses.size}")
            data.topDay?.let { (day, v) -> row("Nejdražší den", "${MonthlyReport.d(day)} · ${m(v)}") }
            data.months.maxByOrNull { it.expense }?.let { row("Nejdražší měsíc", "${name(it.month)} · ${m(it.expense)}") }
            data.months.filterIndexed { i, _ -> !data.running || i < data.months.lastIndex }.maxByOrNull { it.net }?.takeIf { it.net > 0 }
                ?.let { row("Nejvíc ušetřeno", "${name(it.month)} · ${m(it.net)}") }
            row("Dny bez výdaje", "${data.daysWithoutExpense}")
            sb.append("</table></div>")
        }

        // --- Tok peněz ---
        val flow = MoneyFlow.build(fin, DateRange(data.range.start, data.end), inp.rates, cur, FlowMode.ACCOUNTS)
        if (flow.links.isNotEmpty()) sb.append(MonthlyReport.flowCard(flow, "z roku") { m(it) })

        return sb.append(footer).toString()
    }
}
