package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/**
 * Součty faktur pro dlaždice přehledu (stejné v aplikaci i na webu). Částky jsou v haléřích cílové měny.
 * „Vyfakturováno“ = vystavené faktury a dobropisy (dobropis odečítá), bez zálohových a stornovaných, podle data vystavení.
 * Obrat pro limit se počítá podle DUZP v kalendářním roce.
 */
class InvoiceStats(
    rows: List<Row>,
    private val today: Long,
    private val currency: String,
    private val rates: RateProvider,
) {
    class Row(val invoice: Invoice, val total: Long, val client: String) {
        val id get() = invoice.id
    }

    val rows: List<Row> = rows.sortedWith(compareByDescending<Row> { it.invoice.issueDate }.thenByDescending { it.invoice.createdAt })

    /** Měny, které nešlo převést (chybí kurz). */
    val missing = LinkedHashSet<String>()

    fun state(r: Row) = InvoiceFlow.state(r.invoice, today)

    /** Částka faktury v cílové měně; u faktury v cizí měně s kurzem ke DUZP a cíli v Kč se použije ten kurz. */
    fun amount(r: Row): Long? {
        val i = r.invoice
        if (i.currency == currency) return r.total
        if (currency == "CZK" && InvoiceFx.applies(i)) return InvoiceFx.czk(r.total, i)
        return try {
            Money.toMinor(convert(Money.fromMinor(r.total, i.currency), i.currency, currency, rates), currency)
        } catch (e: CalcException) {
            missing += i.currency; null
        }
    }

    private fun billed(r: Row) = r.invoice.status == InvoiceStatus.ISSUED && r.invoice.kind != InvoiceKind.PROFORMA

    // ---------- neuhrazené ----------

    data class Open(val count: Int, val sum: Long, val overdueCount: Int, val overdueSum: Long, val avgPayDays: Int?)

    fun open(): Open {
        val open = rows.filter { InvoicePayments.open(it.invoice) }
        val overdue = open.filter { state(it) == InvoiceState.OVERDUE }
        val paidDays = rows.filter { billed(it) && it.invoice.kind == InvoiceKind.INVOICE }
            .mapNotNull { r -> r.invoice.paidDate?.let { it - r.invoice.issueDate } }
        return Open(open.size, open.sumOf { amount(it) ?: 0L }, overdue.size, overdue.sumOf { amount(it) ?: 0L },
            if (paidDays.isEmpty()) null else kotlin.math.round(paidDays.average()).toInt())
    }

    /** Neuhrazené faktury po splatnosti a se splatností do [days] dní, nejdřív ty nejstarší. */
    fun due(days: Int): List<Row> =
        rows.filter { InvoicePayments.open(it.invoice) && it.invoice.dueDate <= today + days }.sortedBy { it.invoice.dueDate }

    /** „po splatnosti 5 dní“, „splatná dnes“, „za 3 dny“. */
    fun dueLabel(r: Row): String {
        val d = r.invoice.dueDate - today
        fun n(x: Long) = if (x == 1L) "1 den" else if (x in 2..4) "$x dny" else "$x dní"
        return when {
            d < 0 -> "po splatnosti ${n(-d)}"
            d == 0L -> "splatná dnes"
            d == 1L -> "splatná zítra"
            else -> "splatná za ${n(d)}"
        }
    }

    // ---------- vyfakturováno ----------

    data class Billed(val sum: Long, val count: Int, val previous: Long)

    /** Vyfakturováno za období a za stejně dlouhé období před ním (u měsíce předchozí měsíc, u roku loňský rok). */
    fun billed(period: Period): Billed {
        val t = dateOfEpochDay(today)
        val range = period.range(t)
        val prev = when (period) {
            Period.THIS_MONTH, Period.LAST_MONTH -> range.start.minusMonths(1).let { DateRange(it, it.withDayOfMonth(it.lengthOfMonth())) }
            Period.THIS_YEAR -> range.start.plusYears(-1).let { DateRange(it, it.withDayOfYear(it.lengthOfYear())) }
            Period.LAST_30 -> DateRange(range.start.minusDays(30), range.start.minusDays(1))
            Period.ALL -> null
        }
        fun sum(r: DateRange?) = if (r == null) 0L else rows.filter { billed(it) && dateOfEpochDay(it.invoice.issueDate) in r }.sumOf { amount(it) ?: 0L }
        return Billed(sum(range), rows.count { billed(it) && dateOfEpochDay(it.invoice.issueDate) in range }, sum(prev))
    }

    data class Month(val year: Int, val month: Int, val billed: Long, val paid: Long)

    /** Po měsících: vyfakturováno (podle vystavení) a uhrazeno (podle data úhrady), [months] měsíců do dneška. */
    fun monthly(months: Int): List<Month> {
        val now = dateOfEpochDay(today)
        val first = yearMonth(now.year, now.monthValue).minusMonths((months - 1).toLong())
        val keys = (0 until months).map { first.plusMonths(it.toLong()) }
        val billed = HashMap<Pair<Int, Int>, Long>()
        val paid = HashMap<Pair<Int, Int>, Long>()
        fun key(d: Long) = dateOfEpochDay(d).let { it.year to it.monthValue }
        rows.filter(::billed).forEach { r ->
            val v = amount(r) ?: return@forEach
            billed[key(r.invoice.issueDate)] = (billed[key(r.invoice.issueDate)] ?: 0L) + v
            if (r.invoice.kind == InvoiceKind.INVOICE) r.invoice.paidDate?.let { paid[key(it)] = (paid[key(it)] ?: 0L) + v }
        }
        return keys.map { ym -> (ym.year to ym.monthValue).let { k -> Month(ym.year, ym.monthValue, (billed[k] ?: 0L).coerceAtLeast(0), paid[k] ?: 0L) } }
    }

    /** Vyfakturováno podle odběratelů za období, od největšího. */
    fun byClient(period: Period): List<Pair<String, Long>> {
        val range = period.range(dateOfEpochDay(today))
        val m = LinkedHashMap<String, Long>()
        rows.filter { billed(it) && dateOfEpochDay(it.invoice.issueDate) in range }.forEach { r ->
            val v = amount(r) ?: return@forEach
            m[r.client] = (m[r.client] ?: 0L) + v
        }
        return m.entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key to it.value }
    }

    // ---------- obrat a limit ----------

    data class Turnover(val year: Int, val sum: Long, val limit: Long) {
        val ratio: Double get() = if (limit > 0) sum.toDouble() / limit else 0.0
    }

    /** Obrat v kalendářním roce podle DUZP proti limitu [limitWhole] (celé jednotky cílové měny). */
    fun turnover(limitWhole: Long): Turnover {
        val y = dateOfEpochDay(today).year
        val sum = rows.filter { billed(it) && dateOfEpochDay(it.invoice.taxDate).year == y }.sumOf { amount(it) ?: 0L }
        return Turnover(y, sum, Money.toMinor(Money.fromMinor(limitWhole * 100, "CZK"), currency))
    }

    companion object {
        /** Výchozí limit obratu (registrace k DPH od roku 2025). */
        const val DEFAULT_LIMIT = 2_000_000L
        val LIMITS = listOf(1_000_000L, 1_500_000L, 2_000_000L, 2_536_500L)
        val CLIENT_COLORS = listOf(0xFF1E88E5, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF00ACC1, 0xFFE53935, 0xFF6D4C41, 0xFF3949AB)
            .map { it.toInt() }
    }
}
