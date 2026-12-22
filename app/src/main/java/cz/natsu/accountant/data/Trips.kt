package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY id") fun observeAll(): Flow<List<Trip>>
    @Query("SELECT * FROM trips") suspend fun all(): List<Trip>
    @Insert suspend fun insert(t: Trip): Long
    @Insert suspend fun insertAll(v: List<Trip>)
    @Update suspend fun update(t: Trip)
    @Delete suspend fun delete(t: Trip)
    @Query("DELETE FROM trips") suspend fun clear()
}
