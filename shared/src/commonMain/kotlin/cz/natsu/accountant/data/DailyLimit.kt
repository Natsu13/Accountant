package cz.natsu.accountant.data

import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/**
 * „Kolik můžu dnes utratit“: peníze na účtech bez plánovaných výdajů do další výplaty a bez rezervy, rozdělené do
 * zbývajících dní. Příjmy do té doby se nepočítají (jsou navíc), peníze na účtech spořicích cílů také ne.
 */
object DailyLimit {
    /** Jak daleko se hledá další výplata. */
    const val HORIZON_DAYS = 62L

    /**
     * Částky v nejmenší jednotce [currency]. [left] = kolik jde ještě dnes utratit (záporné = dnes přečerpáno, nebo když
     * [free] < 0, kolik do výplaty chybí). [until] = den výplaty (už se nepočítá), [income] = její název, null = konec měsíce.
     */
    data class Result(
        val currency: String, val money: Long, val planned: Long, val reserve: Long, val spentToday: Long, val perDay: Long, val days: Int,
        val until: LocalDate, val income: String?, val waitingIncome: String?, val upcoming: List<Pair<LocalDate, Occurrence>>,
    ) {
        val free get() = money - planned - reserve
        val left get() = if (free < 0) free else perDay - spentToday
        /** Denní částka od zítřka, když se dnes už nic neutratí. */
        val tomorrow get() = if (days > 1) maxOf(0, free) / (days - 1) else null
    }

    /** Bez účtů napojených na aktivní spořicí cíle (peníze na cíl nejsou na útratu). */
    fun withoutGoals(accounts: List<Account>, goals: List<Goal>): List<Account> {
        val ids = goals.filter { !it.archived }.mapNotNull { it.accountId }.toSet()
        return accounts.filter { it.id !in ids }
    }

    /** [occ] = výskyty plánů od roku zpět do [HORIZON_DAYS] dopředu. */
    fun compute(fin: FinanceState, accounts: List<Account>, occ: List<Occurrence>, today: LocalDate, currency: String, rates: RateProvider, reserve: Long): Result {
        val ids = accounts.map { it.id }.toSet()
        fun cur(minor: Long, from: String): Long = if (from == currency) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, currency, rates), currency)
        } catch (e: CalcException) { 0L }
        fun amount(o: Occurrence) = cur(o.amount ?: 0, fin.accountById[o.planned.accountId]?.currency ?: currency)

        val open = occ.filter { it.confirmedTx == null && !it.skipped && it.amount != null && it.touches(ids) }
        // výplata = první příjem, který není proti největšímu drobný (podíl na předplatném, úrok…)
        val incomes = open.filter { it.planned.kind == TxKind.INCOME && it.date > today.minusDays(14) && it.date <= today.plusDays(HORIZON_DAYS) }
            .sortedBy { it.date.toEpochDay() }
        val biggest = incomes.maxOfOrNull(::amount) ?: 0
        val main = incomes.filter { amount(it) * 2 >= biggest && amount(it) > 0 }
        val pay = main.firstOrNull { it.date > today }
        val until = pay?.date ?: today.withDayOfMonth(1).plusMonths(1)

        val upcoming = open.filter { it.signIn(ids) < 0 }
            .mapNotNull { o -> Projection.effectiveDay(o, today, false)?.takeIf { it < until }?.let { it to o } }.sortedBy { it.first.toEpochDay() }
        val spent = fin.transactions.filter { it.kind == TxKind.EXPENSE && it.plannedId == null && it.accountId in ids && dateOfMillis(it.timestamp) == today }
            .sumOf { cur(it.amount, fin.currencyOf(it)) }
        val money = accounts.sumOf { cur(fin.balance(it.id), it.currency) }
        val planned = upcoming.sumOf { amount(it.second) }
        val days = (until.toEpochDay() - today.toEpochDay()).toInt().coerceAtLeast(1)
        return Result(currency, money, planned, reserve, spent, maxOf(0, money - planned - reserve + spent) / days, days, until,
            pay?.planned?.title, main.firstOrNull { it.date <= today }?.planned?.title, upcoming)
    }

    // ---------- texty ----------

    private fun day(d: LocalDate) = "${d.dayOfMonth}. ${d.monthValue}."
    fun title(r: Result) = when { r.free < 0 -> if (r.income == null) "Do konce měsíce chybí" else "Do výplaty chybí"; r.left < 0 -> "Dnešní limit překročen o"; else -> "Dnes můžeš utratit" }
    fun main(r: Result, comma: Boolean) = Money.format(kotlin.math.abs(r.left), r.currency, comma)
    fun until(r: Result) = (if (r.income != null) "Do ${day(r.until)} (${r.income})" else "Do konce měsíce") +
        " zbývá ${r.days} ${when (r.days) { 1 -> "den"; in 2..4 -> "dny"; else -> "dní" }}"
    /** Doplnění pod hlavní číslo. */
    fun hint(r: Result, comma: Boolean): String = when {
        r.free < 0 -> "Plánované platby a rezerva jsou vyšší než peníze na účtech."
        r.left < 0 -> r.tomorrow?.let { "Od zítřka vychází ${Money.format(it, r.currency, comma)} na den." }
            ?: if (r.income == null) "Zítra začíná nový měsíc." else "Zítra přijde výplata."
        r.spentToday > 0 -> "Dnes už padlo ${Money.format(r.spentToday, r.currency, comma)} z ${Money.format(r.perDay, r.currency, comma)}."
        else -> "Každý den stejně až do ${if (r.income == null) "konce měsíce" else "výplaty"}."
    }

    /** Z čeho částka vyšla: [popis, hodnota]. */
    fun rows(r: Result, comma: Boolean): List<Pair<String, String>> {
        fun m(v: Long) = Money.format(v, r.currency, comma)
        return listOfNotNull(
            "Peníze na účtech" to m(r.money), "Plánované platby (${r.upcoming.size})" to m(-r.planned),
            if (r.reserve != 0L) "Rezerva" to m(-r.reserve) else null, "Zbývá na útratu" to m(r.free),
        )
    }
    fun notes(r: Result): List<String> = listOfNotNull(
        r.waitingIncome?.let { "„$it“ čeká na potvrzení. Až ho zapíšeš, částka se přepočítá." },
        "Příjmy do té doby a peníze na účtech spořicích cílů se nepočítají.",
    )
}
