package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.LocalDate

enum class WidgetType(val label: String, val description: String, val defaultWidth: Int, val defaultHeight: Int) {
    TOTAL("Celkem peněz", "Součet účtů v přehledu", 4, 1),
    ACCOUNT("Účet", "Zůstatek jednoho účtu", 2, 1),
    ACCOUNTS("Seznam účtů", "Účty v přehledu se zůstatky", 4, 3),
    PIE_CATEGORIES("Výdaje podle kategorií", "Koláč nebo sloupce za období", 4, 3),
    PIE_INCOME_EXPENSE("Příjmy a výdaje", "Koláč nebo sloupce za období", 2, 3),
    PIE_ACCOUNTS("Rozložení peněz", "Koláč nebo sloupce zůstatků účtů", 4, 3),
    FORECAST("Výhled zůstatku", "Graf předpokládaného součtu na dny dopředu", 4, 2),
    PENDING("Čeká na potvrzení", "Plánované pohyby k potvrzení a nadcházející", 4, 2),
    NOTE("Poznámka", "Hodnoty z poznámky s výpočty", 4, 2),
    DEBTS("Dluhy", "Kdo mi dluží a komu dlužím", 2, 2),
    RECENT("Poslední pohyby", "Nejnovější pohyby", 4, 3),
    MONTHLY("Po měsících", "Sloupcový graf příjmů a výdajů po měsících", 4, 3),
    NOTE_TEXT("Poznámka s čísly", "Celá poznámka s dosazenými hodnotami místo proměnných", 4, 3),
    NEXT_PAYMENT("Nejbližší platba", "Nejbližší nadcházející plánovaná platba a pár dalších", 2, 2),
    NOTE_VALUE("Hodnota z poznámky", "Jedna vybraná hodnota z poznámky velkým písmem", 2, 1),
    BUDGETS("Rozpočty", "Čerpání měsíčních rozpočtů kategorií", 4, 2),
    GOALS("Spořicí cíle", "Pokrok spořicích cílů", 4, 2),
    DEBTS_DUE("Očekávané splátky", "Dluhy se splatností: po splatnosti, dnes a nejbližší (všichni nebo jeden člověk)", 2, 2),
}

enum class Period(val label: String) {
    THIS_MONTH("Tento měsíc"), LAST_MONTH("Minulý měsíc"), LAST_30("Posledních 30 dní"),
    THIS_YEAR("Tento rok"), ALL("Celé období");

    fun range(today: LocalDate): ClosedRange<LocalDate> = when (this) {
        THIS_MONTH -> today.withDayOfMonth(1)..today.withDayOfMonth(today.lengthOfMonth())
        LAST_MONTH -> today.minusMonths(1).let { it.withDayOfMonth(1)..it.withDayOfMonth(it.lengthOfMonth()) }
        LAST_30 -> today.minusDays(29)..today
        THIS_YEAR -> today.withDayOfYear(1)..today.withDayOfYear(today.lengthOfYear())
        ALL -> LocalDate.of(1900, 1, 1)..LocalDate.of(2999, 12, 31)
    }
}

/**
 * Dlaždice dashboardu. Mřížka má 4 sloupce: [width] 1–4 sloupců, [height] 1–4 řádků.
 * [config]: accountId, noteId, period, days…
 */
@Serializable
@Entity(tableName = "dashboard_widgets")
data class DashboardWidget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: WidgetType,
    val width: Int,
    val height: Int,
    val sortOrder: Int = 0,
    val config: Map<String, String> = emptyMap(),
) {
    val period: Period get() = config["period"]?.let { runCatching { Period.valueOf(it) }.getOrNull() } ?: Period.THIS_MONTH
    val accountId: Long? get() = config["accountId"]?.toLongOrNull()
    val noteId: Long? get() = config["noteId"]?.toLongOrNull()
    val days: Int get() = config["days"]?.toIntOrNull() ?: 30
    val title: String? get() = config["title"]?.takeIf { it.isNotBlank() }
    /** Zobrazení grafu: koláč nebo sloupce. */
    val bars: Boolean get() = config["style"] == "bars"
    val months: Int get() = config["months"]?.toIntOrNull() ?: 6
}

@Dao
interface DashboardDao {
    @Query("SELECT * FROM dashboard_widgets ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<DashboardWidget>>

    @Query("SELECT COUNT(*) FROM dashboard_widgets")
    suspend fun count(): Int

    @Insert suspend fun insert(w: DashboardWidget): Long
    @Insert suspend fun insertAll(v: List<DashboardWidget>)
    @Update suspend fun update(w: DashboardWidget)
    @Update suspend fun updateAll(v: List<DashboardWidget>)
    @Delete suspend fun delete(w: DashboardWidget)

    @Query("SELECT * FROM dashboard_widgets") suspend fun all(): List<DashboardWidget>
    @Query("DELETE FROM dashboard_widgets") suspend fun clear()

    /** Výchozí rozložení při prvním spuštění. */
    suspend fun seedIfEmpty() {
        if (count() > 0) return
        val defaults = listOf(
            WidgetType.TOTAL, WidgetType.PENDING, WidgetType.PIE_CATEGORIES, WidgetType.FORECAST,
            WidgetType.ACCOUNTS, WidgetType.RECENT,
        )
        insertAll(defaults.mapIndexed { i, t -> DashboardWidget(type = t, width = t.defaultWidth, height = t.defaultHeight, sortOrder = i) })
    }
}
