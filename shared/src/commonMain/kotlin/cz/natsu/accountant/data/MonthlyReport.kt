package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import cz.natsu.accountant.num.*

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import kotlin.math.abs
import kotlin.math.roundToInt

/** Měsíční přehled jako samostatná HTML stránka (bez skriptů a externích zdrojů). */
/** Jako String.format(Locale.ROOT, "%.1f", v): HALF_UP na nejkratším desetinném zápisu. */
internal fun fmt1(v: Double): String = decimal(v.toString()).dSetScale(1, Rounding.HALF_UP).dPlain()

object MonthlyReport {
    internal val MONTHS = listOf("leden", "únor", "březen", "duben", "květen", "červen", "červenec", "srpen", "září",
        "říjen", "listopad", "prosinec")

    fun monthName(m: YearMonth) = "${MONTHS[m.monthValue - 1]} ${m.year}"

    class Input(
        val fin: FinanceState,
        val month: YearMonth,
        val startDay: Int,
        val rates: RateProvider,
        val currency: String,
        val decimalComma: Boolean,
        val goals: List<Goal> = emptyList(),
        /** Plánované pohyby (pro „co přijde“), stačí výskyty kolem příštího období. */
        val occurrences: List<Occurrence> = emptyList(),
        val today: LocalDate = todayDate(),
    )

    /** Čísla za jedno období (v měně přehledu). */
    data class Totals(val income: Long, val expense: Long, val byCategory: Map<Long?, Long>, val byIncomeCategory: Map<Long?, Long>) {
        val net get() = income - expense
    }

    internal fun day(ts: Long) = dateOfMillis(ts)

    internal fun toCur(minor: Long, from: String, to: String, rates: RateProvider): Long =
        if (from == to) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to)
        } catch (e: CalcException) { 0L }

    /** Nejvyšší rodič kategorie (výdaje se v přehledu sčítají do hlavních kategorií). */
    internal fun root(id: Long?, fin: FinanceState): Long? {
        var c = id?.let { fin.categoryById[it] } ?: return null
        var guard = 0
        while (c.parentId != null && guard++ < 20) c = fin.categoryById[c.parentId!!] ?: break
        return c.id
    }

    internal fun accountIds(fin: FinanceState) = fin.accounts.filter { it.inOverview && !it.archived }.map { it.id }.toSet()

    fun totals(fin: FinanceState, range: DateRange, rates: RateProvider, currency: String): Totals {
        val ids = accountIds(fin)
        val txs = fin.transactions.filter { it.accountId in ids && day(it.timestamp) in range }
        fun sum(kind: TxKind) = txs.filter { it.kind == kind }
            .groupBy { root(it.categoryId, fin) }
            .mapValues { (_, l) -> l.sumOf { toCur(it.amount, fin.currencyOf(it), currency, rates) } }
        val exp = sum(TxKind.EXPENSE)
        val inc = sum(TxKind.INCOME)
        return Totals(inc.values.sum(), exp.values.sum(), exp, inc)
    }

    internal fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    internal fun hex(color: Int) = "#" + (color and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
    internal fun d(date: LocalDate) = "${date.dayOfMonth}. ${date.monthValue}."
    internal fun dy(date: LocalDate) = "${date.dayOfMonth}. ${date.monthValue}. ${date.year}"

    internal const val STYLE = """:root{color-scheme:light dark;--bg:#f7f7fb;--card:#fff;--fg:#1c1b1f;--mut:#6b6b76;--line:#e4e4ec;--pos:#2e7d32;--neg:#c62828;--acc:#3f51b5}
@media (prefers-color-scheme:dark){:root{--bg:#141418;--card:#1f1f25;--fg:#e8e8ee;--mut:#a0a0ab;--line:#33333c;--pos:#66bb6a;--neg:#ef5350;--acc:#9fa8da}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
main{max-width:860px;margin:0 auto;padding:20px 14px 40px}h1{font-size:26px;margin:0}h2{font-size:17px;margin:0 0 12px}
.sub{color:var(--mut);font-size:13px}.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:16px;margin-top:14px}
.kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:10px;margin-top:14px}
.kpi{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:12px 14px}.kpi .v{font-size:20px;font-weight:600}
.pos{color:var(--pos)}.neg{color:var(--neg)}table{width:100%;border-collapse:collapse}td,th{padding:6px 4px;border-bottom:1px solid var(--line);text-align:left;vertical-align:middle}
th{font-size:12px;color:var(--mut);font-weight:500}td.n,th.n{text-align:right;white-space:nowrap}tr:last-child td{border-bottom:0}
.bar{height:8px;border-radius:4px;background:var(--line);overflow:hidden;min-width:60px}.bar i{display:block;height:100%;border-radius:4px}
.dot{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:6px;vertical-align:-1px}
svg text{fill:var(--mut);font-size:10px}td:first-child{white-space:nowrap}td .sub{white-space:normal}@media (max-width:560px){.bc{display:none}td,th{padding:6px 3px;font-size:14px}.kpi .v{font-size:18px}}footer{color:var(--mut);font-size:12px;margin-top:20px;text-align:center}
@media (min-width:1000px){main{max-width:1600px;columns:2;column-gap:14px;padding:20px 20px 40px}h1,h1+.sub,.kpis,footer{column-span:all}
.kpis{margin-bottom:14px}.card{margin:0 0 14px;break-inside:avoid}}
"""

    /** Karta s tokem peněz (Sankey) jako SVG; [period] = „z měsíce“ / „z roku“. */
    internal fun flowCard(flow: FlowGraph, period: String, m: (Long) -> String): String {
        val sb = StringBuilder()
        fun f(v: Float) = fmt1(v.toDouble())
        val fw = 480f
        val fh = maxOf(220f, flow.nodes.groupBy { it.column }.values.maxOf { it.size } * 36f)
        val lay = MoneyFlow.layout(flow, fw, fh, 8f, 8f)
        sb.append("<div class=\"card\"><h2>Tok peněz</h2><div class=\"sub\">Příjmy → účet, kam přišly → převody → účet, ze kterého se platilo → výdaje. " +
            "„Z úspor“ = utraceno víc, než přišlo; „Zůstalo“ = co $period zbylo.</div>" +
            "<svg viewBox=\"0 0 ${f(fw)} ${f(fh)}\" width=\"100%\" style=\"max-width:640px;margin-top:8px\" role=\"img\" aria-label=\"Tok peněz\">")
        for (bd in lay.bands) {
            val mx = (bd.x0 + bd.x1) / 2
            sb.append("<path d=\"M${f(bd.x0)} ${f(bd.y0)}C${f(mx)} ${f(bd.y0)} ${f(mx)} ${f(bd.y1)} ${f(bd.x1)} ${f(bd.y1)}" +
                "L${f(bd.x1)} ${f(bd.y1 + bd.w)}C${f(mx)} ${f(bd.y1 + bd.w)} ${f(mx)} ${f(bd.y0 + bd.w)} ${f(bd.x0)} ${f(bd.y0 + bd.w)}Z\" " +
                "fill=\"${hex(bd.link.color)}\" fill-opacity=\"0.35\"><title>${esc(flow.node(bd.link.from).label)} → " +
                "${esc(flow.node(bd.link.to).label)}: ${m(bd.link.value)}</title></path>")
        }
        val labelBottom = HashMap<Int, Float>()
        for (n in flow.nodes) {
            val bx = lay.boxes[n.id]!!
            sb.append("<rect x=\"${f(bx.x)}\" y=\"${f(bx.y)}\" width=\"${f(bx.w)}\" height=\"${f(bx.h)}\" fill=\"${hex(n.color)}\">" +
                "<title>${esc(n.label)}: ${m(n.value)}</title></rect>")
            // dva řádky popisku (~26 px), nepřekrývat
            val ty = maxOf(bx.cy - 13f, labelBottom[n.column] ?: 0f, 0f)
            if (ty + 26f <= fh + 2f) {
                labelBottom[n.column] = ty + 28f
                val name = if (n.label.length > 16) n.label.take(15) + "…" else n.label
                sb.append("<text x=\"${f(bx.right + 3f)}\" y=\"${f(ty + 11f)}\" style=\"font-size:11px;fill:var(--fg)\">${esc(name)}" +
                    "<tspan x=\"${f(bx.right + 3f)}\" dy=\"13\" style=\"fill:var(--mut)\">${m(n.value)}</tspan></text>")
            }
        }
        sb.append("</svg></div>")
        return sb.toString()
    }

    fun render(inp: Input): String {
        val fin = inp.fin
        val cur = inp.currency
        fun m(v: Long, c: String = cur) = esc(Money.format(v, c, inp.decimalComma))
        val range = Budgets.period(inp.month, inp.startDay)
        val prevRange = Budgets.period(inp.month.minusMonths(1), inp.startDay)
        val end = minOf(range.endInclusive, maxOf(inp.today, range.start))
        val running = inp.today in range
        val t = totals(fin, range, inp.rates, cur)
        val p = totals(fin, prevRange, inp.rates, cur)
        // průměr 6 předchozích období
        val avg = (1..6).map { totals(fin, Budgets.period(inp.month.minusMonths(it.toLong()), inp.startDay), inp.rates, cur) }
            .filter { it.income != 0L || it.expense != 0L }

        val sb = StringBuilder()
        sb.append("""<!DOCTYPE html><html lang="cs"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Přehled – ${esc(monthName(inp.month))}</title><style>
$STYLE</style></head><body><main>""")
        sb.append("<h1>Přehled – ${esc(monthName(inp.month))}</h1>")
        sb.append("<div class=\"sub\">${dy(range.start)} – ${dy(range.endInclusive)}" +
            (if (running) " · běží, data do ${dy(inp.today)}" else "") + " · účty v přehledu, částky v $cur</div>")

        // --- Souhrn ---
        fun delta(now: Long, before: Long, goodUp: Boolean): String {
            if (before == 0L) return ""
            val diff = now - before
            val pct = (diff * 100.0 / abs(before)).roundToInt()
            val good = (diff >= 0) == goodUp
            return "<div class=\"sub ${if (diff == 0L) "" else if (good) "pos" else "neg"}\">${if (diff >= 0) "+" else ""}$pct % proti min. měsíci</div>"
        }
        val rate = if (t.income > 0) (t.net * 100.0 / t.income).roundToInt() else null
        sb.append("<div class=\"kpis\">")
        sb.append("<div class=\"kpi\"><div class=\"sub\">Příjmy</div><div class=\"v pos\">${m(t.income)}</div>${delta(t.income, p.income, true)}</div>")
        sb.append("<div class=\"kpi\"><div class=\"sub\">Výdaje</div><div class=\"v\">${m(t.expense)}</div>${delta(t.expense, p.expense, false)}</div>")
        sb.append("<div class=\"kpi\"><div class=\"sub\">Bilance</div><div class=\"v ${if (t.net >= 0) "pos" else "neg"}\">${if (t.net > 0) "+" else ""}${m(t.net)}</div>" +
            (rate?.let { "<div class=\"sub\">ušetřeno $it % příjmů</div>" } ?: "") + "</div>")
        if (avg.isNotEmpty()) {
            val avgExp = avg.sumOf { it.expense } / avg.size
            sb.append("<div class=\"kpi\"><div class=\"sub\">Průměr výdajů (${avg.size} měs.)</div><div class=\"v\">${m(avgExp)}</div>" +
                "<div class=\"sub ${if (t.expense <= avgExp) "pos" else "neg"}\">${if (t.expense <= avgExp) "letos pod průměrem" else "nad průměrem"}</div></div>")
        }
        sb.append("</div>")

        // --- Účty ---
        val accs = fin.accounts.filter { it.inOverview && !it.archived }
        if (accs.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Zůstatky účtů</h2><table><tr><th>Účet</th><th class=\"n\">${d(range.start.minusDays(1))}</th><th class=\"n\">${d(end)}</th><th class=\"n\">Změna</th></tr>")
            var sumA = 0L; var sumB = 0L
            for (a in accs) {
                val b0 = Ledger.appBalance(fin, a.id, range.start.minusDays(1))
                val b1 = Ledger.appBalance(fin, a.id, end)
                sumA += toCur(b0, a.currency, cur, inp.rates); sumB += toCur(b1, a.currency, cur, inp.rates)
                val ch = b1 - b0
                sb.append("<tr><td><span class=\"dot\" style=\"background:${hex(a.color)}\"></span>${esc(a.name)}</td><td class=\"n\">${m(b0, a.currency)}</td>" +
                    "<td class=\"n\">${m(b1, a.currency)}</td><td class=\"n ${if (ch >= 0) "pos" else "neg"}\">${if (ch > 0) "+" else ""}${m(ch, a.currency)}</td></tr>")
            }
            if (accs.size > 1) sb.append("<tr><td><b>Celkem</b></td><td class=\"n\"><b>${m(sumA)}</b></td><td class=\"n\"><b>${m(sumB)}</b></td>" +
                "<td class=\"n ${if (sumB >= sumA) "pos" else "neg"}\"><b>${if (sumB > sumA) "+" else ""}${m(sumB - sumA)}</b></td></tr>")
            sb.append("</table></div>")
        }

        // --- Tok peněz (Sankey) ---
        val flow = MoneyFlow.build(fin, range, inp.rates, cur, FlowMode.ACCOUNTS)
        if (flow.links.isNotEmpty()) sb.append(flowCard(flow, "z měsíce") { m(it) })

        // --- Kategorie ---
        fun categoryTable(title: String, now: Map<Long?, Long>, before: Map<Long?, Long>, total: Long, goodUp: Boolean) {
            if (now.isEmpty()) return
            val max = now.values.maxOrNull() ?: 1L
            sb.append("<div class=\"card\"><h2>$title</h2><table><tr><th>Kategorie</th><th class=\"bc\"></th><th class=\"n\">Částka</th><th class=\"n\">Podíl</th><th class=\"n\">Min. měsíc</th></tr>")
            for ((id, v) in now.entries.sortedByDescending { it.value }) {
                val c = id?.let { fin.categoryById[it] }
                val color = c?.let { hex(it.color) } ?: "#9e9e9e"
                val prev = before[id] ?: 0L
                val diff = v - prev
                val cls = if (prev == 0L || diff == 0L) "" else if ((diff > 0) == goodUp) "pos" else "neg"
                sb.append("<tr><td><span class=\"dot\" style=\"background:$color\"></span>${esc(c?.name ?: "Bez kategorie")}</td>" +
                    "<td class=\"bc\" style=\"width:30%\"><div class=\"bar\"><i style=\"width:${(v * 100 / max.coerceAtLeast(1))}%;background:$color\"></i></div></td>" +
                    "<td class=\"n\">${m(v)}</td><td class=\"n\">${if (total > 0) (v * 100 / total) else 0} %</td>" +
                    "<td class=\"n $cls\">${if (prev == 0L) "nově" else (if (diff > 0) "+" else "") + m(diff)}</td></tr>")
            }
            sb.append("</table></div>")
        }
        categoryTable("Výdaje podle kategorií", t.byCategory, p.byCategory, t.expense, false)
        categoryTable("Příjmy podle kategorií", t.byIncomeCategory, p.byIncomeCategory, t.income, true)

        // --- Útrata po dnech ---
        val ids = accountIds(fin)
        val expenses = fin.transactions.filter { it.kind == TxKind.EXPENSE && it.accountId in ids && day(it.timestamp) in range }
        val days = generateSequence(range.start) { it.plusDays(1) }.takeWhile { it <= range.endInclusive }.toList()
        if (expenses.isNotEmpty()) {
            val perDay = expenses.groupBy { day(it.timestamp) }.mapValues { (_, l) -> l.sumOf { toCur(it.amount, fin.currencyOf(it), cur, inp.rates) } }
            val maxD = perDay.values.maxOrNull()?.coerceAtLeast(1) ?: 1
            val w = 800; val h = 160; val bw = w.toDouble() / days.size
            sb.append("<div class=\"card\"><h2>Útrata po dnech</h2><svg viewBox=\"0 0 $w ${h + 18}\" width=\"100%\" role=\"img\" aria-label=\"Útrata po dnech\">")
            days.forEachIndexed { i, dd ->
                val v = perDay[dd] ?: 0L
                val bh = (v.toDouble() / maxD * h)
                val weekend = dd.isoDow >= 6
                if (v > 0) sb.append("<rect x=\"${fmt1((i * bw + 1).toDouble())}\" y=\"${fmt1((h - bh).toDouble())}\" " +
                    "width=\"${fmt1((bw - 2).toDouble())}\" height=\"${fmt1((bh).toDouble())}\" rx=\"2\" " +
                    "fill=\"var(--acc)\" opacity=\"${if (weekend) "0.65" else "1"}\"><title>${d(dd)}: ${m(v)}</title></rect>")
                if (dd.dayOfMonth == 1 || dd.dayOfMonth % 5 == 0) sb.append("<text x=\"${fmt1((i * bw + bw / 2).toDouble())}\" y=\"${h + 14}\" text-anchor=\"middle\">${dd.dayOfMonth}.</text>")
            }
            val top = perDay.maxByOrNull { it.value }!!
            sb.append("</svg><div class=\"sub\">Nejvíc ${d(top.key)}: ${m(top.value)} · průměr ${m(t.expense / ((end.toEpochDay() - range.start.toEpochDay() + 1).coerceAtLeast(1)))} denně</div></div>")
        }

        // --- Rozpočty ---
        val budgets = Budgets.compute(fin, inp.month, inp.rates, inp.startDay, inp.today)
        if (budgets.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Rozpočty</h2><table><tr><th>Kategorie</th><th class=\"bc\"></th><th class=\"n\">Utraceno</th><th class=\"n\">Limit</th></tr>")
            for (b in budgets) {
                val pct = (b.ratio * 100).roundToInt()
                val color = when { b.ratio >= 1 -> "var(--neg)"; b.ratio >= 0.8 -> "#f9a825"; else -> "var(--pos)" }
                sb.append("<tr><td><span class=\"dot\" style=\"background:${hex(b.category.color)}\"></span>${esc(b.category.name)}</td>" +
                    "<td class=\"bc\" style=\"width:30%\"><div class=\"bar\"><i style=\"width:${pct.coerceAtMost(100)}%;background:$color\"></i></div></td>" +
                    "<td class=\"n\">${m(b.spent, b.currency)} ($pct %)</td><td class=\"n\">${m(b.limit, b.currency)}</td></tr>")
            }
            sb.append("</table></div>")
        }

        // --- Největší výdaje ---
        if (expenses.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Největší výdaje</h2><table>")
            for (x in expenses.sortedByDescending { toCur(it.amount, fin.currencyOf(it), cur, inp.rates) }.take(10)) {
                val c = x.categoryId?.let { fin.categoryById[it] }
                sb.append("<tr><td class=\"sub\" style=\"width:60px\">${d(day(x.timestamp))}</td><td>${esc(x.title)}" +
                    (c?.let { "<div class=\"sub\"><span class=\"dot\" style=\"background:${hex(it.color)}\"></span>${esc(it.name)}</div>" } ?: "") +
                    "</td><td class=\"n\">${m(x.amount, fin.currencyOf(x))}</td></tr>")
            }
            sb.append("</table></div>")
        }

        // --- Spořicí cíle ---
        val goals = inp.goals.filter { !it.archived }
        if (goals.isNotEmpty()) {
            sb.append("<div class=\"card\"><h2>Spořicí cíle</h2><table>")
            for (g in goals) {
                val pr = Goals.progress(g, fin, inp.rates, inp.today)
                val pct = (pr.ratio * 100).roundToInt()
                sb.append("<tr><td><span class=\"dot\" style=\"background:${hex(g.color)}\"></span>${esc(g.name)}<div class=\"sub\">${esc(pr.state.label)}" +
                    (pr.perMonthNeeded?.let { " · potřeba ${m(it, g.currency)} měsíčně" } ?: "") + "</div></td>" +
                    "<td class=\"bc\" style=\"width:30%\"><div class=\"bar\"><i style=\"width:${pct.coerceIn(0, 100)}%;background:${hex(g.color)}\"></i></div></td>" +
                    "<td class=\"n\">${m(pr.current, g.currency)}<div class=\"sub\">z ${m(g.target, g.currency)} · $pct&nbsp;%</div></td></tr>")
            }
            sb.append("</table></div>")
        }

        // --- Co přijde ---
        val next = Budgets.period(inp.month.plusMonths(1), inp.startDay)
        val upcoming = inp.occurrences.filter { it.date in next && it.touches(ids) && it.signIn(ids) != 0 && it.confirmedTx == null && !it.skipped }
            .sortedBy { it.date.toEpochDay() }
        if (upcoming.isNotEmpty()) {
            var inc = 0L; var exp = 0L
            sb.append("<div class=\"card\"><h2>Plánováno na další měsíc (${d(next.start)} – ${d(next.endInclusive)})</h2><table>")
            for (o in upcoming) {
                val c = fin.accountById[o.planned.accountId]?.currency ?: cur
                val a = o.amount ?: 0L
                val inCur = toCur(a, c, cur, inp.rates)
                val sign = o.signIn(ids)
                if (sign > 0) inc += inCur else exp += inCur
                sb.append("<tr><td class=\"sub\" style=\"width:60px\">${d(o.date)}</td><td>${esc(o.planned.title)}</td>" +
                    "<td class=\"n ${if (sign > 0) "pos" else ""}\">${m(sign * a, c)}</td></tr>")
            }
            sb.append("</table><div class=\"sub\" style=\"margin-top:8px\">Příjmy ${m(inc)} · platby ${m(exp)} · zbude ${m(inc - exp)}</div></div>")
        }

        sb.append("<footer>Vygenerováno ${dy(inp.today)} aplikací Accountant</footer></main></body></html>")
        return sb.toString()
    }
}
