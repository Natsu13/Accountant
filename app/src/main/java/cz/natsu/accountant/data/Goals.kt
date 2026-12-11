package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import cz.natsu.accountant.bank.BankImport
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import kotlinx.coroutines.flow.Flow

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY archived, sortOrder, id") fun observeAll(): Flow<List<Goal>>
    @Query("SELECT * FROM goals") suspend fun all(): List<Goal>
    @Insert suspend fun insert(g: Goal): Long
    @Insert suspend fun insertAll(v: List<Goal>)
    @Update suspend fun update(g: Goal)
    @Delete suspend fun delete(g: Goal)
    @Query("DELETE FROM goals") suspend fun clear()
}
