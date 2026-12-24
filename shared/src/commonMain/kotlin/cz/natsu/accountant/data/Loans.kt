package cz.natsu.accountant.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/**
 * Půjčka nebo hypotéka se stejnou měsíční splátkou. [principal] = dluh ke dni [startDate] (epoch day), [rate] = úrok v % ročně,
 * [payDay] = den splátky v měsíci, [fixUntil] = konec fixace. Zbývající dluh se počítá, neukládá.
 */
@Serializable
@Entity(tableName = "loans")
data class Loan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val currency: String,
    val principal: Long,
    val startDate: Long,
    val rate: Double,
    val payment: Long,
    val payDay: Int = 15,
    val fixUntil: Long? = null,
    /** Započítat do vývoje majetku. */
    val inNetWorth: Boolean = true,
    val color: Int,
    val note: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
)

/** Změna během splácení: mimořádná splátka [amount], nebo nová sazba [rate] či splátka [payment] ode dne [day]. */
@Serializable
@Entity(
    tableName = "loan_events",
    foreignKeys = [ForeignKey(entity = Loan::class, parentColumns = ["id"], childColumns = ["loanId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("loanId")],
)
data class LoanEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val day: Long,
    val amount: Long = 0,
    val rate: Double? = null,
    val payment: Long? = null,
)

object Loans {
    private const val MAX_MONTHS = 1200

    /** Jedna měsíční splátka; [balance] = dluh po ní. */
    data class Row(val day: Long, val interest: Long, val principal: Long, val balance: Long)
    /** [end] null = takhle se nikdy nesplatí (splátka nepokryje úrok). [extra] = součet mimořádných splátek. */
    data class Plan(val rows: List<Row>, val extra: Long, val end: Long?) { val interest get() = rows.sumOf { it.interest } }

    private fun due(l: Loan, months: Int): Long {
        val first = dateOfEpochDay(l.startDate).withDayOfMonth(1).plusMonths(months.toLong())
        return first.withDayOfMonth(l.payDay.coerceIn(1, first.lengthOfMonth())).toEpochDay()
    }

    fun plan(l: Loan, events: List<LoanEvent>): Plan {
        val ev = events.filter { it.day >= l.startDate }.sortedBy { it.day }
        var balance = l.principal
        var rate = l.rate
        var payment = l.payment
        var i = 0
        var from = l.startDate
        var extra = 0L
        val rows = ArrayList<Row>()
        var month = if (due(l, 0) > l.startDate) 0 else 1
        while (balance > 0 && rows.size < MAX_MONTHS) {
            val day = due(l, month++)
            // úrok za měsíc; při změně uprostřed poměrně podle dní
            var interest = 0.0
            var at = from
            fun accrue(to: Long) { interest += balance * rate / 1200 * (to - at) / (day - from).coerceAtLeast(1); at = to }
            while (i < ev.size && ev[i].day <= day) {
                val e = ev[i++]
                accrue(e.day)
                minOf(e.amount, balance).let { balance -= it; extra += it }
                e.rate?.let { rate = it }
                e.payment?.let { payment = it }
            }
            accrue(day)
            val int = interest.roundToLong()
            if (balance == 0L && int == 0L) return Plan(rows, extra, at)
            if (payment <= int && i >= ev.size) return Plan(rows, extra, null)
            val paid = minOf(payment - int, balance)
            balance -= paid
            rows += Row(day, int, paid, balance)
            from = day
        }
        return Plan(rows, extra, if (balance > 0) null else rows.lastOrNull()?.day ?: l.startDate)
    }

    /** Dluh ke konci dne [day] (0 před čerpáním). */
    fun balance(l: Loan, events: List<LoanEvent>, plan: Plan, day: Long): Long {
        if (day < l.startDate) return 0
        val row = plan.rows.lastOrNull { it.day <= day }
        // mimořádné splátky po poslední běžné splátce
        val after = events.filter { it.day >= l.startDate && it.day <= day && (row == null || it.day > row.day) }.sumOf { it.amount }
        return ((row?.balance ?: l.principal) - after).coerceAtLeast(0)
    }

    data class Status(val loan: Loan, val plan: Plan, val balance: Long, val next: Row?, val paidInterest: Long, val restInterest: Long, val restMonths: Int) {
        val ratio: Double get() = if (loan.principal <= 0) 1.0 else ((loan.principal - balance).toDouble() / loan.principal).coerceIn(0.0, 1.0)
        val done get() = balance == 0L
    }

    fun status(l: Loan, events: List<LoanEvent>, today: LocalDate = todayDate()): Status {
        val own = events.filter { it.loanId == l.id }
        val p = plan(l, own)
        val t = today.toEpochDay()
        val (past, rest) = p.rows.partition { it.day <= t }
        val b = if (t < l.startDate) l.principal else balance(l, own, p, t)
        return Status(l, p, b, rest.firstOrNull(), past.sumOf { it.interest }, rest.sumOf { it.interest }, rest.size)
    }

    /** Co udělá mimořádná splátka [extra] dnes a o [more] vyšší měsíční splátka od dneška: (ušetřený úrok, o kolik měsíců dřív). null = nesplatí se. */
    fun whatIf(l: Loan, events: List<LoanEvent>, extra: Long, more: Long, today: LocalDate = todayDate()): Pair<Long, Int>? {
        val own = events.filter { it.loanId == l.id }
        val day = maxOf(today.toEpochDay(), l.startDate)
        val current = own.filter { it.day <= day && it.payment != null }.maxByOrNull { it.day }?.payment ?: l.payment
        val a = plan(l, own)
        val b = plan(l, own.map { e -> if (e.day > day && e.payment != null) e.copy(payment = e.payment + more) else e } +
            LoanEvent(loanId = l.id, day = day, amount = extra, payment = if (more != 0L) current + more else null))
        if (a.end == null || b.end == null) return null
        return a.interest - b.interest to a.rows.size - b.rows.size
    }

    /** Dluhy z půjček v každém z dnů; jen ty, které se počítají do majetku. */
    fun debtAt(loans: List<Loan>, events: List<LoanEvent>): (Long) -> List<Pair<String, Long>> {
        val ready = loans.filter { it.inNetWorth }.map { l -> val e = events.filter { it.loanId == l.id }; Triple(l, e, plan(l, e)) }
        return { day -> ready.map { (l, e, p) -> l.currency to balance(l, e, p, day) } }
    }

    // ---------- texty ----------

    fun date(day: Long) = dateOfEpochDay(day).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
    fun duration(months: Int): String {
        val y = months / 12; val m = months % 12
        fun w(n: Int, a: String, b: String, c: String) = "$n " + if (n == 1) a else if (n in 2..4) b else c
        return listOfNotNull(if (y > 0) w(y, "rok", "roky", "let") else null, if (m > 0 || y == 0) w(m, "měsíc", "měsíce", "měsíců") else null).joinToString(" a ")
    }
    fun rows(s: Status, comma: Boolean): List<Pair<String, String>> {
        fun m(v: Long) = Money.format(v, s.loan.currency, comma)
        return listOfNotNull(
            s.next?.let { "Splátka ${date(it.day)}" to m(it.interest + it.principal) },
            s.next?.let { "Z toho úrok" to m(it.interest) },
            if (s.done) null else "Splaceno bude" to (s.plan.end?.let { "${date(it)} (za ${duration(s.restMonths)})" } ?: "Nikdy – splátka nepokryje úrok"),
            if (s.plan.end != null && !s.done) "Ještě zaplatíš na úrocích" to m(s.restInterest) else null,
            if (s.paidInterest > 0) "Na úrocích už zaplaceno" to m(s.paidInterest) else null,
            s.loan.fixUntil?.let { "Konec fixace" to date(it) },
        )
    }
    fun whatIfText(l: Loan, r: Pair<Long, Int>?, comma: Boolean): String = when {
        r == null -> "Takhle se půjčka nesplatí, splátka nepokryje úrok."
        r.first <= 0 && r.second <= 0 -> "Nic se nezmění."
        else -> "Na úrocích ušetříš ${Money.format(r.first, l.currency, comma)}" + if (r.second > 0) " a splatíš o ${duration(r.second)} dřív." else "."
    }
    fun eventText(l: Loan, e: LoanEvent, comma: Boolean): String = listOfNotNull(
        if (e.amount != 0L) "Mimořádná splátka ${Money.format(e.amount, l.currency, comma)}" else null,
        e.rate?.let { "Nová sazba ${number(it, comma)} %" }, e.payment?.let { "Nová splátka ${Money.format(it, l.currency, comma)}" },
    ).joinToString(" · ")

    /** Desetinné číslo bez zbytečných nul, nejvýš 4 místa. */
    fun number(v: Double, comma: Boolean): String {
        val t = kotlin.math.abs(v * 10000).roundToLong()
        val frac = (t % 10000).toString().padStart(4, '0').trimEnd('0')
        return (if (v < 0 && t > 0) "−" else "") + t / 10000 + if (frac.isEmpty()) "" else (if (comma) "," else ".") + frac
    }
    /** Číslo z pole formuláře; null = nesmysl nebo záporné. */
    fun parse(s: String): Double? = s.replace(" ", "").replace("\u00A0", "").replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it < 1e12 }
}
