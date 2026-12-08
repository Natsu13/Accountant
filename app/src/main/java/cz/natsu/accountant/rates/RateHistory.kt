package cz.natsu.accountant.rates

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Kurz měny v daný den (Kč za 1 jednotku). [date] = epoch day. */
@Entity(tableName = "rate_history", primaryKeys = ["date", "code"])
data class RatePoint(val date: Long, val code: String, val rate: Double)

@Dao
interface RateHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(points: List<RatePoint>)

    @Query("SELECT * FROM rate_history WHERE code = :code AND date >= :from ORDER BY date")
    suspend fun since(code: String, from: Long): List<RatePoint>

    /** Lístek platný v daný den (poslední vyhlášený nejpozději ten den). */
    @Query("SELECT * FROM rate_history WHERE date = (SELECT MAX(date) FROM rate_history WHERE date <= :day)")
    suspend fun onOrBefore(day: Long): List<RatePoint>

    @Query("SELECT MIN(date) FROM rate_history WHERE code = :code")
    suspend fun firstDate(code: String): Long?
}

object CnbYear {
    fun url(year: Int) =
        "https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/rok.txt?rok=$year"

    private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    /**
     * Roční soubor ČNB:
     * ```
     * Datum|1 AUD|...|100 JPY|...
     * 02.01.2026|13,797|...|13,141|...
     * ```
     * Hlavička se může během roku zopakovat (změna měn), proto se čte průběžně.
     */
    fun parse(text: String): List<RatePoint> {
        val out = mutableListOf<RatePoint>()
        var cols: List<Pair<String, Double>> = emptyList()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val parts = line.split('|')
            if (parts[0] == "Datum") {
                cols = parts.drop(1).map { h ->
                    val (amount, code) = h.trim().split(' ').let { (it.getOrNull(0)?.toDoubleOrNull() ?: 1.0) to (it.getOrNull(1) ?: "") }
                    code to amount
                }
                continue
            }
            val date = runCatching { LocalDate.parse(parts[0], DATE) }.getOrNull() ?: continue
            parts.drop(1).forEachIndexed { i, v ->
                val (code, amount) = cols.getOrNull(i) ?: return@forEachIndexed
                val rate = v.trim().replace(',', '.').toDoubleOrNull() ?: return@forEachIndexed
                if (code.isNotEmpty() && amount > 0) out += RatePoint(date.toEpochDay(), code, rate / amount)
            }
        }
        return out
    }
}
