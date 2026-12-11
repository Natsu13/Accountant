package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PlannedDao {
    @Query("SELECT * FROM planned_price_changes ORDER BY effectiveFrom, changedAt")
    fun observePriceChanges(): Flow<List<PlannedPriceChange>>

    @Insert suspend fun insertPriceChange(c: PlannedPriceChange)

    @Query("SELECT * FROM planned ORDER BY active DESC, title")
    fun observeAll(): Flow<List<PlannedPayment>>

    @Query("SELECT * FROM planned_exceptions")
    fun observeExceptions(): Flow<List<PlannedException>>

    @Query("SELECT * FROM planned_sub_items WHERE plannedId = :id ORDER BY sortOrder, id")
    suspend fun subItems(id: Long): List<PlannedSubItem>

    @Query("SELECT * FROM planned_sub_items WHERE plannedId = :id ORDER BY sortOrder, id")
    fun observeSubItems(id: Long): Flow<List<PlannedSubItem>>

    @Insert suspend fun insert(p: PlannedPayment): Long
    @Update suspend fun update(p: PlannedPayment)

    @Query("DELETE FROM planned WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE transactions SET plannedId = NULL, occurrenceDate = NULL WHERE plannedId = :id")
    suspend fun unlinkTransactions(id: Long)

    @Insert suspend fun insertSubItems(items: List<PlannedSubItem>)

    @Query("DELETE FROM planned_sub_items WHERE plannedId = :id")
    suspend fun deleteSubItems(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertException(e: PlannedException)

    @Query("DELETE FROM planned_exceptions WHERE plannedId = :plannedId AND occurrenceDate = :date")
    suspend fun deleteException(plannedId: Long, date: Long)
}
