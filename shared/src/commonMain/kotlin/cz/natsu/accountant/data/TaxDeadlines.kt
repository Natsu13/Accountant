package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/**
 * Do kdy podat přiznání a přehledy OSVČ za rok [year]. Podává se další rok elektronicky (podnikatel má datovou schránku), víkend a svátek posune termín na další pracovní den.
 * Jiné datum může správce nastavit v pravidlech roku ([TaxYear.deadlines]). Co je podané a jestli se má karta ukazovat, je v [InvoiceSupplier.taxData].
 */
class TaxDeadlines(data: String, val year: Int, rules: TaxYear, private val today: Long) {
    /** [left] = kolik dní zbývá (záporné = po termínu), [progress] = jaká část času od nového roku uběhla. */
    class Item(val id: String, val label: String, val day: Long, val left: Int, val progress: Float, val done: Boolean) {
        val dateText: String get() = InvoiceDocument.day(day)
        val leftText: String get() = when {
            done -> "podáno"
            left < 0 -> "${days(-left)} po termínu"
            left == 0 -> "dnes"
            left in 2..4 -> "zbývají ${days(left)}"
            else -> "zbývá ${days(left)}"
        }
        private fun days(n: Int) = if (n == 1) "1 den" else if (n in 2..4) "$n dny" else "$n dní"
    }

    /** Uživatel kartu pro tenhle rok na přehledu skryl. */
    val hidden: Boolean = TaxReturn.value(data, year, HIDDEN) == "1"
    val items: List<Item> = defaults(year).map { (id, label, default) ->
        val day = rules.deadlines[id]?.takeIf { rules.year == year } ?: default
        val start = localDate(year + 1, 1, 1).toEpochDay()
        Item(id, label, day, (day - today).toInt(), ((today - start).toFloat() / (day - start).coerceAtLeast(1)).coerceIn(0f, 1f), TaxReturn.value(data, year, doneKey(id)) == "1")
    }
    /** Ukázat na přehledu: od nového roku, dokud není všechno podané nebo skryté. */
    val visible: Boolean get() = !hidden && dateOfEpochDay(today).year == year + 1 && items.any { !it.done }

    companion object {
        const val HIDDEN = "terminySkryt"
        fun doneKey(id: String) = "podano.$id"

        /** Termíny pro přehled: loňský rok; null = není co ukázat. */
        fun current(data: String, years: TaxYears, today: Long): TaxDeadlines? {
            val year = dateOfEpochDay(today).year - 1
            return if (year < TaxRules.YEAR) null else TaxDeadlines(data, year, years.of(year), today).takeIf { it.visible }
        }

        /** Na kterém přehledu se karta ukáže: jen na jednom, kde je nejvíc dlaždic faktur, a když žádné nejsou, na prvním. */
        fun onBoard(widgets: List<DashboardWidget>, board: String): Boolean =
            board == DashboardWidget.boards(widgets).let { l -> l.maxBy { b -> widgets.count { it.type.invoice && it.board == b } } }

        /** Přiznání do 4 měsíců od konce roku; ČSSZ počítá měsíc od 1. května, pojišťovny až od posunutého termínu přiznání. */
        fun defaults(year: Int): List<Triple<String, String, Long>> {
            val tax = workday(localDate(year + 1, 5, 1))
            return listOf(Triple("dpf", "Přiznání k dani z příjmů", tax.toEpochDay()), Triple("cssz", "Přehled pro ČSSZ", workday(localDate(year + 1, 6, 1)).toEpochDay()),
                Triple("zp", "Přehled pro zdravotní pojišťovnu", workday(tax.addMonths(1)).toEpochDay()))
        }
        private fun workday(d: LocalDate): LocalDate { var x = d; while (!CzechHolidays.isWorkingDay(x)) x = x.addDays(1); return x }
    }
}
