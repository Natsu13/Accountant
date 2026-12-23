package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/** Co scénář výhledu mění: přidaný výdaj / příjem, nebo vynechaný plán (výpadek příjmu, zrušené předplatné). */
enum class ScenarioKind(val label: String) { EXPENSE("Nový výdaj"), INCOME("Nový příjem"), DROP("Vynechat plán") }

/** Jedna změna „co když“. Nikam se neukládá; dny jsou epoch day, [amount] v nejmenší jednotce výchozí měny. */
data class ScenarioChange(
    val kind: ScenarioKind,
    val from: Long,
    val title: String = "",
    val amount: Long = 0,
    val recurrence: Recurrence = Recurrence.NONE,
    /** Poslední den platnosti včetně; null = bez konce. */
    val until: Long? = null,
    /** Vynechaný plán ([ScenarioKind.DROP]). */
    val planId: Long? = null,
) {
    /** „1. 2. 2027“, „měsíčně od 1. 2. 2027 do 30. 6. 2027“ */
    fun period(): String {
        val once = kind != ScenarioKind.DROP && recurrence == Recurrence.NONE
        if (once) return day(from)
        val repeat = if (kind == ScenarioKind.DROP) "" else recurrence.label.lowercase() + " "
        return "${repeat}od ${day(from)}" + (until?.let { " do ${day(it)}" } ?: "")
    }

    private fun day(e: Long) = dateOfEpochDay(e).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
}

/** Přidaný pohyb scénáře v horizontu výhledu; [amount] se znaménkem ve výchozí měně. */
data class ScenarioEvent(val date: LocalDate, val title: String, val amount: Long)

object Scenario {
    /** Výskyty bez termínů, které scénář vynechává. */
    fun drop(occ: List<Occurrence>, changes: List<ScenarioChange>): List<Occurrence> {
        val drops = changes.filter { it.kind == ScenarioKind.DROP }
        if (drops.isEmpty()) return occ
        return occ.filterNot { o ->
            val d = o.date.toEpochDay()
            drops.any { it.planId == o.planned.id && d >= it.from && (it.until == null || d <= it.until) }
        }
    }

    /** Přidané pohyby od [today] do [end]. */
    fun events(changes: List<ScenarioChange>, today: LocalDate, end: LocalDate): List<ScenarioEvent> =
        changes.filter { it.kind != ScenarioKind.DROP }.flatMap { c ->
            val plan = PlannedPayment(
                alias = "", title = c.title, kind = TxKind.EXPENSE, accountId = 0, startDate = c.from, recurrence = c.recurrence,
                endType = if (c.until != null) EndType.DATE else EndType.NEVER, endDate = c.until, createdAt = 0,
            )
            val signed = if (c.kind == ScenarioKind.INCOME) c.amount else -c.amount
            Schedule.dates(plan, today, end).map { ScenarioEvent(it, c.title, signed) }
        }.sortedBy { it.date.toEpochDay() }

    /** Přičte přidané pohyby k zůstatkům po dnech. */
    fun apply(series: List<Pair<LocalDate, Long>>, events: List<ScenarioEvent>): List<Pair<LocalDate, Long>> {
        if (events.isEmpty()) return series
        val byDay = events.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } }
        var sum = 0L
        return series.map { (d, v) -> sum += byDay[d] ?: 0L; d to v + sum }
    }

    /** Text pro uložení rozdělané obrazovky (otočení displeje), ne do dat. */
    fun encode(changes: List<ScenarioChange>): String = changes.joinToString("\n") { c ->
        listOf(c.kind.name, c.from, c.amount, c.recurrence.name, c.until ?: "", c.planId ?: "", c.title.replace(Regex("[\\t\\n\\r]"), " ")).joinToString("\t")
    }

    fun decode(text: String): List<ScenarioChange> = text.split("\n").mapNotNull { line ->
        val p = line.split("\t")
        if (p.size < 7) return@mapNotNull null
        ScenarioChange(
            ScenarioKind.entries.firstOrNull { it.name == p[0] } ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null,
            p[6], p[2].toLongOrNull() ?: 0, Recurrence.entries.firstOrNull { it.name == p[3] } ?: Recurrence.NONE, p[4].toLongOrNull(), p[5].toLongOrNull(),
        )
    }
}
