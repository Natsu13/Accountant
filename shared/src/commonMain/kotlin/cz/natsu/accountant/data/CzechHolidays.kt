package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/** České státní svátky a pracovní dny. */
object CzechHolidays {
    private val fixed = setOf(
        1 to 1, 5 to 1, 5 to 8, 7 to 5, 7 to 6, 9 to 28, 10 to 28, 11 to 17, 12 to 24, 12 to 25, 12 to 26,
    )

    /** Velikonoční neděle (anonymní gregoriánský algoritmus). */
    fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return localDate(year, month, day)
    }

    private val names = mapOf(
        (1 to 1) to "Den obnovy samostatného českého státu, Nový rok",
        (5 to 1) to "Svátek práce",
        (5 to 8) to "Den vítězství",
        (7 to 5) to "Den slovanských věrozvěstů Cyrila a Metoděje",
        (7 to 6) to "Den upálení mistra Jana Husa",
        (9 to 28) to "Den české státnosti",
        (10 to 28) to "Den vzniku samostatného československého státu",
        (11 to 17) to "Den boje za svobodu a demokracii",
        (12 to 24) to "Štědrý den",
        (12 to 25) to "1. svátek vánoční",
        (12 to 26) to "2. svátek vánoční",
    )

    /** Název státního svátku, nebo null. */
    fun name(d: LocalDate): String? {
        names[d.monthNum to d.dayNum]?.let { return it }
        val easter = easterSunday(d.yearNum)
        if (d == easter.addDays(1)) return "Velikonoční pondělí"
        if (d.yearNum >= 2016 && d == easter.addDays(-2)) return "Velký pátek"
        return null
    }

    fun isHoliday(d: LocalDate): Boolean = name(d) != null

    fun isWorkingDay(d: LocalDate) =
        d.isoDow < 6 && !isHoliday(d)

    fun workingDays(year: Int, month: Int): Int = (1..monthLengthOf(year, month)).count { isWorkingDay(localDate(year, month, it)) }

    /** Posun na pracovní den: sobota → pátek, neděle → pondělí; pak dál ve stejném směru přes svátky. */
    fun adjustToWorkday(d: LocalDate): LocalDate {
        if (isWorkingDay(d)) return d
        val step = if (d.isoDow == 6) -1L else 1L
        var x = d.addDays(step)
        while (!isWorkingDay(x)) x = x.addDays(step)
        return x
    }
}
