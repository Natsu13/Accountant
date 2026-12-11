package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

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
