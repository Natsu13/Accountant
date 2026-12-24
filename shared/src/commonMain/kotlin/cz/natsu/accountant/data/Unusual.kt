package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*
import kotlin.math.roundToInt

enum class UnusualKind { PRICE, DUPLICATE, CATEGORY }

/** Jedno upozornění. [key] je stejný na všech zařízeních (aliasy, ne lokální id) – podle něj se skrývá. */
data class UnusualAlert(
    val key: String,
    val kind: UnusualKind,
    val date: LocalDate,
    val title: String,
    val text: String,
    /** Pohyby, kterých se týká (u kategorie největší výdaje). */
    val txIds: List<Long>,
    val plannedId: Long? = null,
    val categoryId: Long? = null,
)

/** Neobvyklé výdaje: zdražení pravidelné platby, stejná platba dvakrát, útrata v kategorii výrazně nad průměrem. */
object Unusual {
    /** Jak staré platby ještě ukazovat. */
    const val DAYS = 60L
    /** Oznámení jen o čerstvých věcech, ať jich po instalaci nebo importu nepřijde hromada. */
    const val NOTIFY_DAYS = 7L
    private const val MONTHS = 6
    private const val MAX_DISMISSED = 200

    fun dismissed(saved: String): Set<String> = saved.split(',').filter { it.isNotBlank() }.toSet()

    /** Skrýt / vrátit upozornění; drží se jen posledních [MAX_DISMISSED] klíčů. */
    fun setDismissed(saved: String, key: String, on: Boolean): String {
        val rest = dismissed(saved) - key
        return (if (on) rest + key else rest).toList().takeLast(MAX_DISMISSED).joinToString(",")
    }

    fun detect(
        fin: FinanceState, startDay: Int, rates: RateProvider, currency: String, decimalComma: Boolean, today: LocalDate = todayDate(),
    ): List<UnusualAlert> {
        val end = startOfDayMillis(today.plusDays(1))
        val from = startOfDayMillis(today.minusDays(DAYS))
        val expenses = fin.transactions.filter { it.kind == TxKind.EXPENSE && it.amount > 0 && it.timestamp < end }.sortedBy { it.timestamp }
        return (prices(fin, expenses, from, decimalComma) + duplicates(fin, expenses, from, decimalComma) +
            categories(fin, expenses, startDay, rates, currency, decimalComma, today))
            .sortedWith(compareByDescending<UnusualAlert> { it.date.toEpochDay() }.thenBy { it.key })
    }

    private fun day(t: Transaction) = dateOfMillis(t.timestamp)
    private fun money(t: Transaction, amount: Long, fin: FinanceState, dc: Boolean) = Money.format(amount, fin.currencyOf(t), dc)

    // ---------- zdražení ----------

    /** Poslední zdražení v řadě plateb: (index platby, dřívější cena). Kolísavá platba musí předchozí maximum překonat o 20 %. */
    private fun rise(txs: List<Transaction>, from: Long, minRatio: Double): Pair<Int, Long>? {
        for (i in txs.indices.reversed()) {
            if (i == 0 || txs[i].timestamp < from) return null
            val before = txs.subList(maxOf(0, i - 6), i)
            val top = before.maxOf { it.amount }
            val ratio = if (before.all { it.amount == top }) minRatio else maxOf(minRatio, 1.2)
            // mezitím zase zlevněno → už není co hlásit
            if (txs[i].amount > top * ratio && txs.last().amount > top) return i to top
        }
        return null
    }

    private fun prices(fin: FinanceState, expenses: List<Transaction>, from: Long, dc: Boolean): List<UnusualAlert> {
        val out = mutableListOf<UnusualAlert>()
        fun add(ref: String, title: String, txs: List<Transaction>, rise: Pair<Int, Long>, plan: PlannedPayment?) {
            val (i, old) = rise
            val t = txs[i]
            val pct = ((t.amount - old) * 100.0 / old).roundToInt()
            out += UnusualAlert("price:$ref:${t.amount}", UnusualKind.PRICE, day(t), "Zdražení: $title",
                "${money(t, old, fin, dc)} → ${money(t, t.amount, fin, dc)}" + if (pct > 0) " (+$pct %)" else "",
                listOf(t.id, txs[i - 1].id), plannedId = plan?.id)
        }
        val changes = fin.priceChanges.groupBy { it.plannedId }
        for ((id, txs) in expenses.filter { it.plannedId != null }.groupBy { it.plannedId }) {
            val p = fin.plannedById[id] ?: continue
            // vzorec má pokaždé jinou částku schválně; cizí měna kolísá s kurzem
            if (p.recurrence == Recurrence.NONE || p.useFormula) continue
            val same = txs.filter { it.accountId == p.accountId }
            val r = rise(same, from, if (p.followsRate) 1.1 else 1.01) ?: continue
            val t = same[r.first]
            // novou cenu už má plán zapsanou – uživatel o ní ví
            if (!p.followsRate && PriceHistory.amountOn(p, changes[p.id].orEmpty(), t.occurrenceDate ?: day(t).toEpochDay()) >= t.amount) continue
            add(p.alias, p.title, same, r, p)
        }
        // Bez plánu: třikrát stejná měsíční platba a pak vyšší
        for ((k, all) in expenses.filter { it.plannedId == null }.groupBy { it.accountId to Ledger.key(it.title) }) {
            if (k.second.isBlank() || all.size < 4 || all.last().timestamp < from) continue
            val txs = all.takeLast(4)
            val monthly = txs.zipWithNext { a, b -> day(b).toEpochDay() - day(a).toEpochDay() }.all { it in 26..35 }
            if (!monthly || txs.take(3).any { it.amount != txs[0].amount }) continue
            val r = rise(txs, from, 1.01) ?: continue
            add("${fin.accountById[k.first]?.alias}:${k.second.replace(' ', '_')}", txs.last().title, txs, r, null)
        }
        return out
    }

    // ---------- stejná platba dvakrát ----------

    private fun duplicates(fin: FinanceState, expenses: List<Transaction>, from: Long, dc: Boolean): List<UnusualAlert> {
        val out = mutableListOf<UnusualAlert>()
        for ((k, txs) in expenses.groupBy { Triple(it.accountId, it.amount, Ledger.key(it.title)) }) {
            if (k.third.isBlank() || txs.size < 2 || txs.last().timestamp < from) continue
            val pairs = txs.zipWithNext().filter { (a, b) ->
                val gap = day(b).toEpochDay() - day(a).toEpochDay()
                // dva různé termíny plánu nejsou omyl; druhý den jen u platby, která se jinak neopakuje (ne oběd za stejnou cenu)
                !(a.plannedId != null && b.plannedId != null) && (gap == 0L || (gap == 1L && txs.size == 2))
            }
            pairs.forEachIndexed { i, (a, b) ->
                // potřetí už je to zvyk (jízdenky, káva)
                if (i >= 2 || b.timestamp < from) return@forEachIndexed
                out += UnusualAlert("dup:" + listOf(a.alias, b.alias).sorted().joinToString(":"), UnusualKind.DUPLICATE, day(b),
                    "Stejná platba dvakrát: ${b.title}",
                    "2× ${money(b, b.amount, fin, dc)} " + if (day(a) == day(b)) "ve stejný den" else "dva dny po sobě", listOf(b.id, a.id))
            }
        }
        // Stejný termín plánu zaplacený víckrát s jinou částkou nebo z jiného účtu (úplně stejné sloučí synchronizace sama)
        for ((k, txs) in expenses.filter { it.plannedId != null && it.occurrenceDate != null }.groupBy { it.plannedId!! to it.occurrenceDate!! }) {
            if (txs.size < 2 || txs.last().timestamp < from) continue
            val p = fin.plannedById[k.first] ?: continue
            out += UnusualAlert("occ:" + txs.map { it.alias }.sorted().joinToString(":"), UnusualKind.DUPLICATE, day(txs.last()),
                "Termín zaplacený ${txs.size}×: ${p.title}",
                "Termín ${dateOfEpochDay(k.second).let { "${it.dayOfMonth}. ${it.monthValue}." }}: " +
                    txs.joinToString(" a ") { money(it, it.amount, fin, dc) }, txs.reversed().map { it.id }, plannedId = p.id)
        }
        return out
    }

    // ---------- útrata v kategorii ----------

    private fun categories(
        fin: FinanceState, expenses: List<Transaction>, startDay: Int, rates: RateProvider, currency: String, dc: Boolean, today: LocalDate,
    ): List<UnusualAlert> {
        val first = expenses.firstOrNull()?.let(::day) ?: return emptyList()
        val current = Budgets.monthOf(today, startDay)
        // [0] = běžící období, [1] = minulé… Kontrolují se první dvě, každé proti šesti před ním.
        val periods = (0..MONTHS + 1).map { Budgets.period(current.minusMonths(it.toLong()), startDay) }
        val starts = periods.map { startOfDayMillis(it.start) }
        val accounts = MonthlyReport.accountIds(fin)
        val byPeriod = List(periods.size) { HashMap<Long, MutableList<Pair<Transaction, Long>>>() }
        for (t in expenses) {
            if (t.timestamp < starts.last() || t.accountId !in accounts) continue
            val cat = MonthlyReport.root(t.categoryId, fin) ?: continue
            byPeriod[starts.indexOfFirst { t.timestamp >= it }].getOrPut(cat) { mutableListOf() } +=
                t to MonthlyReport.toCur(t.amount, fin.currencyOf(t), currency, rates)
        }
        val sums = byPeriod.map { m -> m.mapValues { (_, l) -> l.sumOf { it.second } } }
        val out = mutableListOf<UnusualAlert>()
        for (i in 0..1) {
            // jen celá období od začátku záznamů
            val prev = (i + 1..i + MONTHS).filter { periods[it].start >= first }
            if (prev.size < 3) continue
            val usualTotal = prev.sumOf { sums[it].values.sum() } / prev.size
            for ((cat, spent) in sums[i]) {
                val before = prev.map { sums[it][cat] ?: 0L }
                if (before.count { it > 0 } < 3) continue
                val avg = before.sum() / before.size
                // výrazně nad průměrem, víc než kdykoli předtím a ne drobné
                if (spent < avg * 1.5 || spent <= before.max() || (spent - avg) * 50 < usualTotal) continue
                val name = fin.categoryById[cat]?.name ?: continue
                val month = current.minusMonths(i.toLong())
                out += UnusualAlert("cat:$month:${Aliases.slug(name)}", UnusualKind.CATEGORY, minOf(today, periods[i].endInclusive),
                    "Vysoká útrata: $name",
                    "${MonthlyReport.monthName(month)}: ${Money.format(spent, currency, dc)}, obvykle ${Money.format(avg, currency, dc)} " +
                        "(+${((spent - avg) * 100.0 / avg).roundToInt()} %)",
                    byPeriod[i].getValue(cat).sortedByDescending { it.second }.take(3).map { it.first.id }, categoryId = cat)
            }
        }
        return out
    }
}
