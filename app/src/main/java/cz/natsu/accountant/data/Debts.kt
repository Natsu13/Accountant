package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.Flow

@Serializable
@Entity(tableName = "persons", indices = [Index(value = ["alias"], unique = true)])
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val name: String,
    val color: Int,
    val note: String = "",
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Dva oddělené směry – nikdy se nesčítají dohromady. */
enum class DebtDirection(val label: String) { OWED_TO_ME("Dluží mně"), I_OWE("Dlužím já") }

/**
 * Položka dluhu. Kladná částka = dluh, záporná = splátka (vždy nová položka).
 * [paid] je jen informační značka, na zůstatek nemá vliv.
 */
@Serializable
@Entity(
    tableName = "debt_items",
    foreignKeys = [ForeignKey(
        entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("personId"), Index("relatedItemId")],
)
data class DebtItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val direction: DebtDirection,
    val title: String,
    val amount: Long,
    val currency: String,
    val timestamp: Long,
    val note: String = "",
    val expression: String = "",
    val paid: Boolean = false,
    /** U splátky: položka dluhu, ke které patří (nepovinné). */
    val relatedItemId: Long? = null,
    /** Fotka účtenky (cesta v telefonu). */
    val receiptImage: String? = null,
    /** Očekávaná splátka (splatnost) – den (epochDay); jen u dluhu, ne u splátky. */
    val dueDate: Long? = null,
    /** Štítky oddělené čárkou („jídlo,dovolená“). */
    @androidx.room.ColumnInfo(defaultValue = "") val tags: String = "",
    /** Import (CSV), ze kterého položka vznikla – viz [DebtImport]. */
    val importId: Long? = null,
) {
    val isRepayment get() = amount < 0
}

/**
 * Záznam o importu dluhů ze souboru: kopie souboru, kolik položek přidal a zda byl vrácen.
 * Položky na něj odkazují přes [DebtItem.importId].
 */
@Serializable
@Entity(
    tableName = "debt_imports",
    foreignKeys = [ForeignKey(
        entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("personId")],
)
data class DebtImport(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val direction: DebtDirection,
    /** Původní název souboru. */
    val fileName: String,
    /** Kopie souboru v telefonu (složka účtenek); null = kopie se neuložila. */
    val storedPath: String? = null,
    val itemCount: Int,
    val timestamp: Long = System.currentTimeMillis(),
    /** Kdy byl import vrácen (jeho položky smazány); null = platí. */
    val undoneAt: Long? = null,
    /** Kolik položek se při vrácení smazalo (zbytek už předtím smazal uživatel). */
    val undoneCount: Int = 0,
)

/** Rozpis položky dluhu – za co a kolik. */
@Serializable
@Entity(
    tableName = "debt_sub_items",
    foreignKeys = [ForeignKey(
        entity = DebtItem::class, parentColumns = ["id"], childColumns = ["debtItemId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("debtItemId")],
)
data class DebtSubItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val debtItemId: Long,
    val name: String,
    val amount: Long,
    val expression: String = "",
    val sortOrder: Int = 0,
    /** Poloha položky na fotce účtenky „l,t,r,b“. */
    val receiptBox: String? = null,
)

enum class HistoryAction(val label: String) {
    CREATED("Přidáno"), UPDATED("Změněno"), DELETED("Smazáno"), PAID("Označeno jako zaplacené"),
    UNPAID("Zrušena značka zaplaceno"),
}

/** Záznam historie dluhů. Text se ukládá hotový, aby historie vydržela i smazání položky. */
@Serializable
@Entity(
    tableName = "debt_history",
    foreignKeys = [ForeignKey(
        entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("personId"), Index("itemId"), Index("timestamp")],
)
data class DebtHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    /** Položka, které se záznam týká (zůstává i po jejím smazání). */
    val itemId: Long?,
    val direction: DebtDirection,
    val action: HistoryAction,
    val itemTitle: String,
    val details: String,
    val timestamp: Long = System.currentTimeMillis(),
)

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
