package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DebtDao {
    @Query("SELECT * FROM persons ORDER BY archived, name")
    fun observePersons(): Flow<List<Person>>

    @Query("SELECT * FROM debt_items ORDER BY timestamp DESC, id DESC")
    fun observeItems(): Flow<List<DebtItem>>

    @Query("SELECT * FROM debt_sub_items WHERE debtItemId = :itemId ORDER BY sortOrder, id")
    fun observeSubItems(itemId: Long): Flow<List<DebtSubItem>>

    @Query("SELECT * FROM debt_sub_items WHERE debtItemId = :itemId ORDER BY sortOrder, id")
    suspend fun subItems(itemId: Long): List<DebtSubItem>

    @Query("SELECT * FROM debt_sub_items ORDER BY debtItemId, sortOrder, id")
    suspend fun allSubItems(): List<DebtSubItem>

    @Query(
        """SELECT * FROM debt_history
           WHERE (:personId IS NULL OR personId = :personId) AND (:itemId IS NULL OR itemId = :itemId)
           ORDER BY timestamp DESC, id DESC"""
    )
    fun observeHistory(personId: Long?, itemId: Long?): Flow<List<DebtHistory>>

    @Insert suspend fun insertPerson(p: Person): Long
    @Update suspend fun updatePerson(p: Person)
    @Delete suspend fun deletePerson(p: Person)

    @Insert suspend fun insertItem(i: DebtItem): Long
    @Query("SELECT * FROM debt_items WHERE source = :source")
    suspend fun itemsBySource(source: String): List<DebtItem>
    @Query("SELECT * FROM debt_items WHERE personId = :personId")
    suspend fun itemsOfPerson(personId: Long): List<DebtItem>
    @Query("SELECT COUNT(*) FROM debt_items WHERE personId = :personId AND source = :source")
    suspend fun countBySource(personId: Long, source: String): Int
    @Update suspend fun updateItem(i: DebtItem)
    @Delete suspend fun deleteItem(i: DebtItem)

    @Query("UPDATE debt_items SET relatedItemId = NULL WHERE relatedItemId = :itemId")
    suspend fun unlinkRepayments(itemId: Long)

    @Insert suspend fun insertSubItems(items: List<DebtSubItem>)

    @Query("DELETE FROM debt_sub_items WHERE debtItemId = :itemId")
    suspend fun deleteSubItems(itemId: Long)

    @Insert suspend fun insertHistory(h: DebtHistory)

    @Query("SELECT * FROM debt_imports ORDER BY timestamp DESC, id DESC")
    fun observeImports(): Flow<List<DebtImport>>

    @Insert suspend fun insertImport(i: DebtImport): Long
    @Update suspend fun updateImport(i: DebtImport)

    @Query("SELECT * FROM debt_items WHERE importId = :importId")
    suspend fun itemsOfImport(importId: Long): List<DebtItem>
}
