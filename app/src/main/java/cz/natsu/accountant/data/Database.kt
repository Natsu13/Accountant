package cz.natsu.accountant.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter fun fieldsToJson(v: List<FieldDef>): String = json.encodeToString(v)
    @TypeConverter fun fieldsFromJson(s: String): List<FieldDef> = json.decodeFromString(s)
    @TypeConverter fun mapToJson(v: Map<String, String>): String = json.encodeToString(v)
    @TypeConverter fun mapFromJson(s: String): Map<String, String> = json.decodeFromString(s)
}

@Dao
interface AccountTypeDao {
    @Query("SELECT * FROM account_types ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<AccountType>>

    @Query("SELECT COUNT(*) FROM account_types")
    suspend fun count(): Int

    @Insert suspend fun insert(t: AccountType): Long
    @Insert suspend fun insertAll(t: List<AccountType>)
    @Update suspend fun update(t: AccountType)
    @Delete suspend fun delete(t: AccountType)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Account>>

    @Query("SELECT alias FROM accounts UNION ALL SELECT alias FROM transactions UNION ALL SELECT alias FROM persons UNION ALL SELECT alias FROM planned")
    suspend fun allAliases(): List<String>

    @Query("SELECT COUNT(*) FROM accounts WHERE typeId = :typeId")
    suspend fun countWithType(typeId: Long): Int

    @Insert suspend fun insert(a: Account): Long
    @Update suspend fun update(a: Account)
    @Update suspend fun updateAll(a: List<Account>)
    @Delete suspend fun delete(a: Account)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC, id DESC")
    fun observeAll(): Flow<List<Transaction>>

    @Query("SELECT * FROM transaction_items WHERE transactionId = :txId ORDER BY sortOrder, id")
    suspend fun items(txId: Long): List<TransactionItem>

    @Query("SELECT * FROM transaction_items")
    fun observeAllItems(): Flow<List<TransactionItem>>

    @Query("SELECT name FROM transaction_items")
    suspend fun allItemNames(): List<String>

    @Insert suspend fun insert(t: Transaction): Long
    @Update suspend fun update(t: Transaction)
    @Delete suspend fun delete(t: Transaction)

    @Insert suspend fun insertItems(items: List<TransactionItem>)

    @Query("DELETE FROM transaction_items WHERE transactionId = :txId")
    suspend fun deleteItems(txId: Long)

    @Query("DELETE FROM transactions WHERE accountId = :accountId OR toAccountId = :accountId")
    suspend fun deleteForAccount(accountId: Long)

    @Query("UPDATE transactions SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategory(categoryId: Long)

    @Query("UPDATE transaction_items SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearItemCategory(categoryId: Long)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert suspend fun insert(c: Category): Long
    @Update suspend fun update(c: Category)
    @Delete suspend fun delete(c: Category)

    @Query("UPDATE categories SET parentId = NULL WHERE parentId = :parentId")
    suspend fun detachChildren(parentId: Long)
}

/** Záruky zadané na webu nebo v novější aplikaci dřív, než se tahle aktualizovala. */
class WarrantyMigration : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = SyncMeta.fillFromBase(db, "transaction_items", "warrantyMonths")
}

/** Totéž pro druh nákupu a předmět plnění u přijatých dokladů. */
class VatCodeMigration : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = SyncMeta.fillFromBase(db, "received_docs", "vatCode")
}

@Database(
    entities = [
        AccountType::class, Account::class, Transaction::class, TransactionItem::class, Category::class,
        Person::class, DebtItem::class, DebtSubItem::class, DebtHistory::class, DebtImport::class,
        PlannedPayment::class, PlannedSubItem::class, PlannedException::class, PlannedPriceChange::class, cz.natsu.accountant.rates.RatePoint::class, Note::class, DashboardWidget::class, Goal::class, Trip::class,
        InvoiceSupplier::class, InvoiceSeries::class, InvoiceClient::class, Invoice::class, InvoiceItem::class, ReceivedDoc::class,
        Loan::class, LoanEvent::class, Meter::class, MeterReading::class, Voucher::class, PriceItem::class,
    ],
    version = 44,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15), // záznamy importů dluhů + DebtItem.importId
        AutoMigration(from = 15, to = 16), // rozpočty kategorií
        AutoMigration(from = 16, to = 17), // Transaction.externalId (import výpisů)
        AutoMigration(from = 17, to = 18), // spořicí cíle
        AutoMigration(from = 18, to = 19), // množství a jednotka u položek
        AutoMigration(from = 19, to = 20), // plánované převody, navázání na jiný plán
        AutoMigration(from = 21, to = 22), // fakturace
        AutoMigration(from = 22, to = 23), // vzhled faktur
        AutoMigration(from = 23, to = 24), // veřejné odkazy na faktury
        AutoMigration(from = 24, to = 25), // úhrada fakturou → pohyb, upomínky, opakované faktury
        AutoMigration(from = 25, to = 26), // šablona upomínky, faktury z plánovaných příjmů
        AutoMigration(from = 26, to = 27), // interní štítek faktury
        AutoMigration(from = 27, to = 28), // zamčení faktury
        AutoMigration(from = 28, to = 29), // Transaction.source (z oznámení banky)
        AutoMigration(from = 29, to = 30), // PlannedPayment.shares, DebtItem.source (podíly na předplatném)
        AutoMigration(from = 30, to = 31), // Transaction.personId, PlannedPayment.payer (příjem = splátka dluhu)
        AutoMigration(from = 31, to = 32), // TransactionItem.personId/personAmount (rozpočítání účtenky)
        AutoMigration(from = 32, to = 33), // TransactionItem.personExpression (část z ceny položky)
        AutoMigration(from = 33, to = 34, spec = WarrantyMigration::class), // TransactionItem.warrantyMonths (záruky)
        AutoMigration(from = 34, to = 35), // výlety a projekty
        AutoMigration(from = 35, to = 36), // Transaction.foreignAmount/foreignCurrency/foreignEstimate (skutečný kurz)
        AutoMigration(from = 36, to = 37), // InvoiceSupplier.taxExpenses/vatMonths/taxTag (podklad pro daně)
        AutoMigration(from = 37, to = 38), // InvoiceSupplier.taxData (přiznání a přehled pro ČSSZ)
        AutoMigration(from = 38, to = 39), // přijaté doklady
        AutoMigration(from = 39, to = 40, spec = VatCodeMigration::class), // ReceivedDoc.vatCode (soubory pro DPH)
        AutoMigration(from = 40, to = 41), // půjčky, měřiče energií, poukazy a karty
        AutoMigration(from = 41, to = 42), // Voucher.icon
        AutoMigration(from = 42, to = 43), // PriceItem
        AutoMigration(from = 43, to = 44), // Trip.budgetExtra
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun rateHistory(): cz.natsu.accountant.rates.RateHistoryDao
    abstract fun accountTypes(): AccountTypeDao
    abstract fun accounts(): AccountDao
    abstract fun transactions(): TransactionDao
    abstract fun categories(): CategoryDao
    abstract fun debts(): DebtDao
    abstract fun planned(): PlannedDao
    abstract fun backup(): BackupDao
    abstract fun notes(): NoteDao
    abstract fun dashboard(): DashboardDao
    abstract fun goals(): GoalDao
    abstract fun trips(): TripDao
    abstract fun evidence(): EvidenceDao
    abstract fun invoices(): InvoiceDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "accountant.db")
                .addMigrations(SyncMeta.MIGRATION_20_21) // 20→21: sync_meta + triggery (mimo entity Room)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) = SyncMeta.install(db)
                    // pojistka: kdyby tabulku nebo trigger něco smazalo (např. obnova ze souboru DB)
                    override fun onOpen(db: SupportSQLiteDatabase) = SyncMeta.install(db)
                })
                .build()
    }
}
