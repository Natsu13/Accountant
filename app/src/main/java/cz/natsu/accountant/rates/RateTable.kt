package cz.natsu.accountant.rates

import cz.natsu.accountant.calc.CALC_MC
import cz.natsu.accountant.calc.RateProvider
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Kurzovní lístek: kolik CZK stojí 1 jednotka měny. */
data class RateTable(val date: LocalDate, val rates: Map<String, BigDecimal>) : RateProvider {

    override fun czkPerUnit(code: String): BigDecimal? = if (code == "CZK") BigDecimal.ONE else rates[code]

    companion object {
        /**
         * Datum lístku, který by už měl být venku: ČNB vyhlašuje v pracovní dny kolem 14:30.
         * Dnes po 14:45 → dnešek, jinak poslední předchozí pracovní den.
         */
        fun expectedDate(now: java.time.LocalDateTime): LocalDate {
            var d = now.toLocalDate()
            if (now.toLocalTime() < java.time.LocalTime.of(14, 45)) d = d.minusDays(1)
            while (d.dayOfWeek.value >= 6 || cz.natsu.accountant.data.CzechHolidays.isHoliday(d)) d = d.minusDays(1)
            return d
        }

        fun isStale(table: RateTable?, now: java.time.LocalDateTime): Boolean = table == null || table.date < expectedDate(now)

        const val CNB_URL =
            "https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/denni_kurz.txt"

        private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

        /**
         * Formát ČNB:
         * ```
         * 03.12.2026 #233
         * země|měna|množství|kód|kurz
         * Japonsko|jen|100|JPY|15,872
         * ```
         */
        fun parseCnb(text: String): RateTable {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            require(lines.size >= 3) { "Neplatný kurzovní lístek" }
            val date = LocalDate.parse(lines[0].substringBefore(' '), DATE)
            val rates = linkedMapOf<String, BigDecimal>()
            for (line in lines.drop(2)) {
                val parts = line.split('|')
                if (parts.size != 5) continue
                val amount = parts[2].trim().toBigDecimalOrNull() ?: continue
                val rate = parts[4].trim().replace(',', '.').toBigDecimalOrNull() ?: continue
                if (amount.signum() <= 0) continue
                rates[parts[3].trim()] = rate.divide(amount, CALC_MC)
            }
            require(rates.isNotEmpty()) { "Kurzovní lístek je prázdný" }
            return RateTable(date, rates)
        }
    }
}
