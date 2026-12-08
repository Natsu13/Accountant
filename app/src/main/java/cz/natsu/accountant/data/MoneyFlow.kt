package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import java.time.LocalDate

/** Uzel grafu toku peněz. [column] = sloupec zleva, [value] = kolik jím proteče (v měně přehledu). */
data class FlowNode(val id: String, val label: String, val color: Int, val column: Int, val value: Long)

data class FlowLink(val from: String, val to: String, val value: Long, val color: Int)

data class FlowGraph(val nodes: List<FlowNode>, val links: List<FlowLink>, val columns: Int, val income: Long, val expense: Long) {
    val net get() = income - expense
    fun node(id: String) = nodes.first { it.id == id }
}

enum class FlowMode(val label: String) { CATEGORIES("Kategorie"), ACCOUNTS("Přes účty") }

/**
 * Tok peněz za období (účty v přehledu, měna přehledu).
 * - [FlowMode.CATEGORIES]: příjmy podle kategorií → „Příjmy“ → výdaje podle kategorií + „Uspořeno“ (nebo vlevo „Z úspor“).
 * - [FlowMode.ACCOUNTS]: příjmy → účet, kam přišly → (převody) → účet, ze kterého se platilo → výdaje.
 *   Co účet utratil nebo převedl navíc oproti příjmům, přitéká „Z úspor“; co na něm zbylo, odtéká do „Zůstalo“.
 */
object MoneyFlow {
    private const val GRAY = 0xFF9E9E9E.toInt()
    private const val GREEN = 0xFF43A047.toInt()
    private const val ORANGE = 0xFFFB8C00.toInt()
    const val OUTSIDE_IN = -2L
    const val OUTSIDE_OUT = -3L

    /** Součty za období: příjmy a výdaje (účet, hlavní kategorie) a převody mezi účty přehledu. */
    class Sums {
        val income = LinkedHashMap<Pair<Long, Long?>, Long>()
        val expense = LinkedHashMap<Pair<Long, Long?>, Long>()
        val transfers = LinkedHashMap<Pair<Long, Long>, Long>()
    }

    fun sums(fin: FinanceState, range: ClosedRange<LocalDate>, rates: RateProvider, currency: String): Sums {
        val ids = MonthlyReport.accountIds(fin)
        val s = Sums()
        fun add(m: MutableMap<Pair<Long, Long?>, Long>, k: Pair<Long, Long?>, v: Long) { if (v > 0) m[k] = (m[k] ?: 0L) + v }
        for (t in fin.transactions) {
            if (MonthlyReport.day(t.timestamp) !in range) continue
            val v = MonthlyReport.toCur(t.amount, fin.currencyOf(t), currency, rates)
            val inFrom = t.accountId in ids
            when (t.kind) {
                TxKind.INCOME -> if (inFrom) add(s.income, t.accountId to MonthlyReport.root(t.categoryId, fin), v)
                TxKind.EXPENSE -> if (inFrom) add(s.expense, t.accountId to MonthlyReport.root(t.categoryId, fin), v)
                TxKind.TRANSFER -> {
                    val to = t.toAccountId ?: continue
                    val inTo = to in ids
                    when {
                        inFrom && inTo && to != t.accountId -> if (v > 0) s.transfers[t.accountId to to] = (s.transfers[t.accountId to to] ?: 0L) + v
                        inFrom && !inTo -> add(s.expense, t.accountId to OUTSIDE_OUT, v)
                        !inFrom && inTo -> {
                            val toCur = fin.accountById[to]?.currency ?: currency
                            add(s.income, to to OUTSIDE_IN, MonthlyReport.toCur(t.toAmount ?: t.amount, toCur, currency, rates))
                        }
                    }
                }
                TxKind.ADJUSTMENT -> {}
            }
        }
        return s
    }

    fun build(fin: FinanceState, range: ClosedRange<LocalDate>, rates: RateProvider, currency: String, mode: FlowMode): FlowGraph =
        build(fin, sums(fin, range, rates, currency), mode)

    fun build(fin: FinanceState, s: Sums, mode: FlowMode): FlowGraph {
        fun catLabel(id: Long?, income: Boolean) = when (id) {
            OUTSIDE_IN -> "Převod zvenku"
            OUTSIDE_OUT -> "Převod mimo přehled"
            null -> if (income) "Ostatní příjmy" else "Bez kategorie"
            else -> fin.categoryById[id]?.name ?: "?"
        }
        fun catColor(id: Long?) = id?.let { fin.categoryById[it]?.color } ?: GRAY
        fun catKey(id: Long?) = id?.toString() ?: "none"
        val totalIn = s.income.values.sum()
        val totalOut = s.expense.values.sum()
        val links = mutableListOf<FlowLink>()
        val labels = HashMap<String, Triple<String, Int, Int>>() // id → (popis, barva, sloupec)
        fun node(id: String, label: String, color: Int, col: Int) { labels.getOrPut(id) { Triple(label, color, col) } }
        fun link(from: String, to: String, v: Long, color: Int) { if (v > 0) links += FlowLink(from, to, v, color) }

        val columns: Int
        when (mode) {
            FlowMode.CATEGORIES -> {
                columns = 3
                node("mid", "Příjmy", 0xFF3F51B5.toInt(), 1)
                s.income.entries.groupBy({ it.key.second }, { it.value }).forEach { (cat, l) ->
                    node("ic:${catKey(cat)}", catLabel(cat, true), catColor(cat), 0)
                    link("ic:${catKey(cat)}", "mid", l.sum(), catColor(cat))
                }
                s.expense.entries.groupBy({ it.key.second }, { it.value }).forEach { (cat, l) ->
                    node("ec:${catKey(cat)}", catLabel(cat, false), catColor(cat), 2)
                    link("mid", "ec:${catKey(cat)}", l.sum(), catColor(cat))
                }
                if (totalOut > totalIn) { node("save", "Z úspor", ORANGE, 0); link("save", "mid", totalOut - totalIn, ORANGE) }
                if (totalIn > totalOut) { node("rest", "Uspořeno", GREEN, 2); link("mid", "rest", totalIn - totalOut, GREEN) }
            }
            FlowMode.ACCOUNTS -> {
                columns = 4
                val accs = (s.income.keys.map { it.first } + s.expense.keys.map { it.first } +
                    s.transfers.keys.flatMap { listOf(it.first, it.second) }).distinct()
                for (a in accs) {
                    val acc = fin.accountById[a]
                    val name = acc?.name ?: "?"
                    val color = acc?.color ?: GRAY
                    val income = s.income.filterKeys { it.first == a }.values.sum()
                    val tout = s.transfers.filterKeys { it.first == a }.values.sum()
                    val tin = s.transfers.filterKeys { it.second == a }.values.sum()
                    val expense = s.expense.filterKeys { it.first == a }.values.sum()
                    // co z příjmů účtu zůstane na něm (a z čeho se platí); nikdy záporné toky
                    val keep = maxOf(income - tout, expense - tin, 0L)
                    node("a1:$a", name, color, 1); node("a2:$a", name, color, 2)
                    s.income.filterKeys { it.first == a }.forEach { (k, v) ->
                        node("ic:${catKey(k.second)}", catLabel(k.second, true), catColor(k.second), 0)
                        link("ic:${catKey(k.second)}", "a1:$a", v, catColor(k.second))
                    }
                    val fromSavings = tout + keep - income
                    if (fromSavings > 0) { node("save", "Z úspor", ORANGE, 0); link("save", "a1:$a", fromSavings, ORANGE) }
                    link("a1:$a", "a2:$a", keep, color)
                    s.transfers.filterKeys { it.first == a }.forEach { (k, v) -> link("a1:$a", "a2:${k.second}", v, color) }
                    s.expense.filterKeys { it.first == a }.forEach { (k, v) ->
                        node("ec:${catKey(k.second)}", catLabel(k.second, false), catColor(k.second), 3)
                        link("a2:$a", "ec:${catKey(k.second)}", v, catColor(k.second))
                    }
                    val remain = keep + tin - expense
                    if (remain > 0) { node("rest", "Zůstalo", GREEN, 3); link("a2:$a", "rest", remain, GREEN) }
                }
            }
        }
        val inSum = links.groupBy { it.to }.mapValues { (_, l) -> l.sumOf { it.value } }
        val outSum = links.groupBy { it.from }.mapValues { (_, l) -> l.sumOf { it.value } }
        val nodes = labels.mapNotNull { (id, t) ->
            val v = maxOf(inSum[id] ?: 0L, outSum[id] ?: 0L)
            if (v <= 0) null else FlowNode(id, t.first, t.second, t.third, v)
        }.sortedWith(compareBy<FlowNode>({ it.column }, { if (it.id == "save" || it.id == "rest") 1 else 0 }, { -it.value }))
        return FlowGraph(nodes, links, columns, totalIn, totalOut)
    }

    /** Obdélník uzlu a pruh toku (horní hrany na obou koncích + tloušťka) v pixelech. */
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
        val right get() = x + w
        val cy get() = y + h / 2
    }
    data class Band(val link: FlowLink, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val w: Float)
    data class Layout(val boxes: Map<String, Box>, val bands: List<Band>, val labelW: Float)

    /**
     * Rozložení grafu do plochy [width] × [height]: sloupce rovnoměrně, vpravo od každého uzlu místo na popisek.
     * Pruhy odcházejí seřazené podle cíle a přicházejí podle zdroje, ať se zbytečně nekříží.
     */
    fun layout(g: FlowGraph, width: Float, height: Float, nodeW: Float, gap: Float, minH: Float = 2f): Layout {
        val labelW = (width - nodeW) / g.columns - nodeW
        val step = if (g.columns > 1) (width - nodeW - labelW) / (g.columns - 1) else 0f
        val cols = g.nodes.groupBy { it.column }
        val scale = cols.values.minOf { l -> (height - gap * (l.size - 1)) / l.sumOf { it.value }.toFloat() }
        val boxes = HashMap<String, Box>()
        for ((c, l) in cols) {
            var y = 0f
            for (n in l) {
                val h = (n.value * scale).coerceAtLeast(minH)
                boxes[n.id] = Box(c * step, y, nodeW, h)
                y += h + gap
            }
        }
        val inStart = HashMap<FlowLink, Float>()
        val inOff = HashMap<String, Float>()
        for (l in g.links.sortedWith(compareBy({ boxes[it.to]!!.y }, { boxes[it.from]!!.y }))) {
            val o = inOff[l.to] ?: 0f; inStart[l] = o; inOff[l.to] = o + l.value * scale
        }
        val outOff = HashMap<String, Float>()
        val bands = g.links.sortedWith(compareBy({ boxes[it.from]!!.y }, { boxes[it.to]!!.y })).map { l ->
            val a = boxes[l.from]!!; val b = boxes[l.to]!!
            val w = l.value * scale
            val y0 = a.y + (outOff[l.from] ?: 0f); outOff[l.from] = (outOff[l.from] ?: 0f) + w
            Band(l, a.right, y0, b.x, b.y + inStart[l]!!, w)
        }
        return Layout(boxes, bands, labelW)
    }
}
