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
 * Měřič energie nebo vody. [price] = cena za účtovanou jednotku včetně DPH (v celých [currency], např. 6,45), [factor] = kolik
 * účtovaných jednotek je v jedné odečtené (plyn: kWh na m³), [fixed] a [advance] = stálé platby a záloha za měsíc,
 * [periodStart] = začátek zúčtovacího období (epoch day), dál se opakuje po roce.
 */
@Serializable
@Entity(tableName = "meters")
data class Meter(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** [Meters.KINDS] */
    val kind: String,
    val unit: String,
    val currency: String,
    val price: Double,
    val factor: Double = 1.0,
    val fixed: Long = 0,
    val advance: Long = 0,
    val periodStart: Long,
    val note: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
)

@Serializable
@Entity(
    tableName = "meter_readings",
    foreignKeys = [ForeignKey(entity = Meter::class, parentColumns = ["id"], childColumns = ["meterId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("meterId")],
)
data class MeterReading(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val meterId: Long,
    val day: Long,
    val value: Double,
)

object Meters {
    /** (kód, název, jednotka odečtu, výchozí přepočet) */
    data class Kind(val code: String, val label: String, val unit: String, val factor: Double, val billed: String)
    val KINDS = listOf(
        Kind("ELECTRICITY", "Elektřina", "kWh", 1.0, "kWh"), Kind("GAS", "Plyn", "m³", 10.6, "kWh"),
        Kind("WATER", "Voda", "m³", 1.0, "m³"), Kind("HEAT", "Teplo", "GJ", 1.0, "GJ"),
    )
    fun kind(code: String) = KINDS.firstOrNull { it.code == code } ?: KINDS[0]
    /** Kratší doba mezi odečty na odhad nestačí. */
    const val MIN_DAYS = 7

    /**
     * Odhad běžícího období. Spotřeby v jednotkách odečtu, peníze v nejmenší jednotce měny. [difference] > 0 = přeplatek.
     * [seasonal] = zbytek období podle loňska, jinak rovnoměrně podle dosavadní spotřeby.
     */
    data class Estimate(val from: Long, val to: Long, val used: Double, val expected: Double, val cost: Long, val advances: Long, val seasonal: Boolean) {
        val difference get() = advances - cost
        val fairAdvance get() = (cost + 11) / 12
    }

    /** Odečty jako rostoucí součet; pokles = vyměněný měřič, který začal od nuly. */
    private fun cumulative(readings: List<MeterReading>): List<Pair<Long, Double>> {
        var sum = 0.0
        var last: Double? = null
        return readings.sortedWith(compareBy({ it.day }, { it.id })).map { r ->
            last?.let { sum += if (r.value >= it) r.value - it else r.value }
            last = r.value
            r.day to sum
        }
    }

    /** Stav ke dni [day] mezi odečty (přímkou); null = mimo odečty. */
    private fun at(c: List<Pair<Long, Double>>, day: Long): Double? {
        val b = c.firstOrNull { it.first >= day } ?: return null
        if (b.first == day) return b.second
        val a = c.lastOrNull { it.first < day } ?: return null
        return a.second + (b.second - a.second) * (day - a.first) / (b.first - a.first)
    }

    /** Začátek běžícího zúčtovacího období. */
    fun periodFrom(m: Meter, today: LocalDate): LocalDate {
        val s = dateOfEpochDay(m.periodStart)
        var y = today.year - s.year
        while (s.plusYears(y.toLong()) > today) y--
        return s.plusYears(y.toLong())
    }

    fun estimate(m: Meter, readings: List<MeterReading>, today: LocalDate = todayDate()): Estimate? {
        val c = cumulative(readings.filter { it.meterId == m.id })
        val from = periodFrom(m, today)
        val start = from.toEpochDay()
        val end = from.plusYears(1).toEpochDay()
        val last = c.lastOrNull { it.first <= end } ?: return null
        // odkud se v období měří: začátek období, nebo první odečet po něm
        val base = at(c, start)?.let { start to it } ?: c.firstOrNull { it.first >= start } ?: return null
        val measured = last.first - base.first
        if (measured < MIN_DAYS) return null
        val used = last.second - base.second
        // stejné úseky loni: (naměřeno, zbytek)
        val prevUsed = at(c, base.first - 365)?.let { a -> at(c, last.first - 365)?.let { it - a } }
        val prevRest = at(c, last.first - 365)?.let { a -> at(c, end - 365)?.let { it - a } }
        val prevHead = if (base.first == start) 0.0 else at(c, start - 365)?.let { a -> at(c, base.first - 365)?.let { it - a } }
        val seasonal = prevUsed != null && prevRest != null && prevHead != null && prevUsed > 0
        val expected = if (seasonal) used + (prevRest!! + prevHead!!) * (used / prevUsed!!).coerceIn(0.5, 2.0)
            else used / measured * (end - start)
        val cost = (expected * m.factor * m.price * Money.toMinor(cz.natsu.accountant.num.decimal("1"), m.currency)).roundToLong() + m.fixed * 12
        return Estimate(start, end, used, expected, cost, m.advance * 12, seasonal)
    }

    // ---------- texty ----------

    fun headline(m: Meter, e: Estimate, comma: Boolean): Pair<String, String> =
        (if (m.advance == 0L) "Odhad za rok" else if (e.difference >= 0) "Čeká tě přeplatek" else "Čeká tě nedoplatek") to
            "≈ " + Money.format(if (m.advance == 0L) e.cost else kotlin.math.abs(e.difference), m.currency, comma)

    private fun amount(v: Double, comma: Boolean) = Loans.number((v * 10).roundToLong() / 10.0, comma)
    fun rows(m: Meter, e: Estimate, comma: Boolean): List<Pair<String, String>> = listOfNotNull(
        "Zúčtovací období" to "${Loans.date(e.from)} – ${Loans.date(e.to - 1)}",
        "Naměřeno" to "${amount(e.used, comma)} ${m.unit}",
        "Odhad za celé období" to "${amount(e.expected, comma)} ${m.unit}",
        "Odhad ceny" to Money.format(e.cost, m.currency, comma),
        if (m.advance > 0) "Zálohy za rok" to Money.format(e.advances, m.currency, comma) else null,
        if (m.advance > 0) "Záloha, aby to vyšlo" to Money.format(e.fairAdvance, m.currency, comma) + " měsíčně" else null,
    )
    fun note(m: Meter, e: Estimate): String = when {
        e.seasonal -> "Zbytek období se počítá podle loňské spotřeby."
        m.kind == "GAS" || m.kind == "HEAT" -> "Počítá se rovnoměrně. Topení se přes rok hodně liší, přesnější to bude, až budeš mít odečty za celý rok."
        else -> "Počítá se rovnoměrně podle dosavadní spotřeby."
    }
    const val NO_ESTIMATE = "Na odhad jsou potřeba dva odečty v tomhle období, aspoň týden od sebe."

    data class Usage(val reading: MeterReading, val used: Double?, val perDay: Double?)
    /** Odečty od nejnovějšího se spotřebou od předchozího. */
    fun history(m: Meter, readings: List<MeterReading>): List<Usage> {
        val l = readings.filter { it.meterId == m.id }.sortedWith(compareBy({ it.day }, { it.id }))
        return l.mapIndexed { i, r ->
            val p = l.getOrNull(i - 1)
            val used = p?.let { if (r.value >= it.value) r.value - it.value else r.value }
            Usage(r, used, used?.let { u -> (r.day - p.day).takeIf { it > 0 }?.let { u / it } })
        }.reversed()
    }
    fun usageText(m: Meter, u: Usage, comma: Boolean): String? = u.used?.let { "+${amount(it, comma)} ${m.unit}" + (u.perDay?.let { d -> " · ${amount(d, comma)} ${m.unit} za den" } ?: "") }
}
