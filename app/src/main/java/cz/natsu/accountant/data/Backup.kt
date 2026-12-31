package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.OutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Celá data aplikace v jednom souboru (export / import / záloha). */
@Serializable
data class Backup(
    val version: Int = 1,
    val exportedAt: Long,
    val settings: Map<String, String> = emptyMap(),
    val accountTypes: List<AccountType> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val transactionItems: List<TransactionItem> = emptyList(),
    val persons: List<Person> = emptyList(),
    val debtItems: List<DebtItem> = emptyList(),
    val debtSubItems: List<DebtSubItem> = emptyList(),
    val debtHistory: List<DebtHistory> = emptyList(),
    val debtImports: List<DebtImport> = emptyList(),
    val planned: List<PlannedPayment> = emptyList(),
    val plannedSubItems: List<PlannedSubItem> = emptyList(),
    val plannedExceptions: List<PlannedException> = emptyList(),
    val priceChanges: List<PlannedPriceChange> = emptyList(),
    val notes: List<Note> = emptyList(),
    val dashboard: List<DashboardWidget> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val invoiceSuppliers: List<InvoiceSupplier> = emptyList(),
    val invoiceSeries: List<InvoiceSeries> = emptyList(),
    val invoiceClients: List<InvoiceClient> = emptyList(),
    val invoices: List<Invoice> = emptyList(),
    val invoiceItems: List<InvoiceItem> = emptyList(),
    val receivedDocs: List<ReceivedDoc> = emptyList(),
    val loans: List<Loan> = emptyList(),
    val loanEvents: List<LoanEvent> = emptyList(),
    val meters: List<Meter> = emptyList(),
    val meterReadings: List<MeterReading> = emptyList(),
    val vouchers: List<Voucher> = emptyList(),
    val priceItems: List<PriceItem> = emptyList(),
    /** Jen starší exporty v1/v2: fotky účtenek v Base64 (nové jsou v ZIPu zvlášť). */
    val receipts: Map<String, String> = emptyMap(),
) {
    val summary: String
        get() = "účtů ${accounts.size}, pohybů ${transactions.size}, lidí ${persons.size}, " +
            "položek dluhů ${debtItems.size}, plánovaných ${planned.size}, poznámek ${notes.size}" +
            if (invoices.isEmpty()) "" else ", faktur ${invoices.size}"
}

@Dao
interface BackupDao {
    @Query("SELECT * FROM account_types") suspend fun types(): List<AccountType>
    @Query("SELECT * FROM accounts") suspend fun accounts(): List<Account>
    @Query("SELECT * FROM categories") suspend fun categories(): List<Category>
    @Query("SELECT * FROM transactions") suspend fun transactions(): List<Transaction>
    @Query("SELECT * FROM transaction_items") suspend fun transactionItems(): List<TransactionItem>
    @Query("SELECT * FROM persons") suspend fun persons(): List<Person>
    @Query("SELECT * FROM debt_items") suspend fun debtItems(): List<DebtItem>
    @Query("SELECT * FROM debt_sub_items") suspend fun debtSubItems(): List<DebtSubItem>
    @Query("SELECT * FROM debt_history") suspend fun debtHistory(): List<DebtHistory>
    @Query("SELECT * FROM debt_imports") suspend fun debtImports(): List<DebtImport>
    @Insert suspend fun insertDebtImports(v: List<DebtImport>)
    @Query("DELETE FROM debt_imports") suspend fun clearDebtImports()
    @Query("SELECT * FROM planned") suspend fun planned(): List<PlannedPayment>
    @Query("SELECT * FROM planned_sub_items") suspend fun plannedSubItems(): List<PlannedSubItem>
    @Query("SELECT * FROM planned_exceptions") suspend fun plannedExceptions(): List<PlannedException>
    @Query("SELECT * FROM planned_price_changes") suspend fun priceChanges(): List<PlannedPriceChange>
    @Insert suspend fun insertPriceChanges(v: List<PlannedPriceChange>)
    @Query("DELETE FROM planned_price_changes") suspend fun clearPriceChanges()

    @Insert suspend fun insertTypes(v: List<AccountType>)
    @Insert suspend fun insertAccounts(v: List<Account>)
    @Insert suspend fun insertCategories(v: List<Category>)
    @Insert suspend fun insertTransactions(v: List<Transaction>)
    @Insert suspend fun insertTransactionItems(v: List<TransactionItem>)
    @Insert suspend fun insertPersons(v: List<Person>)
    @Insert suspend fun insertDebtItems(v: List<DebtItem>)
    @Insert suspend fun insertDebtSubItems(v: List<DebtSubItem>)
    @Insert suspend fun insertDebtHistory(v: List<DebtHistory>)
    @Insert suspend fun insertPlanned(v: List<PlannedPayment>)
    @Insert suspend fun insertPlannedSubItems(v: List<PlannedSubItem>)
    @Insert suspend fun insertPlannedExceptions(v: List<PlannedException>)

    // Mazání od podřízených tabulek k nadřazeným.
    @Query("DELETE FROM planned_exceptions") suspend fun clearPlannedExceptions()
    @Query("DELETE FROM planned_sub_items") suspend fun clearPlannedSubItems()
    @Query("DELETE FROM planned") suspend fun clearPlanned()
    @Query("DELETE FROM debt_history") suspend fun clearDebtHistory()
    @Query("DELETE FROM debt_sub_items") suspend fun clearDebtSubItems()
    @Query("DELETE FROM debt_items") suspend fun clearDebtItems()
    @Query("DELETE FROM persons") suspend fun clearPersons()
    @Query("DELETE FROM transaction_items") suspend fun clearTransactionItems()
    @Query("DELETE FROM transactions") suspend fun clearTransactions()
    @Query("DELETE FROM categories") suspend fun clearCategories()
    @Query("DELETE FROM accounts") suspend fun clearAccounts()
    @Query("DELETE FROM account_types") suspend fun clearTypes()
}

/** Načtená záloha: data + fotky účtenek (název souboru → JPEG). */
class BackupFile(val data: Backup, val images: Map<String, ByteArray>) {
    val summary get() = data.summary + ", účtenek ${images.size}"
}

class BackupManager(private val db: AppDatabase, private val receiptsDir: java.io.File) {
    private val dao = db.backup()
    private val inv = db.invoices()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    companion object {
        const val DATA = "data.json"
        const val RECEIPTS = "receipts/"
    }

    private suspend fun snapshot(settings: Map<String, String>): Backup = db.withTransaction {
        Backup(
            version = 3, exportedAt = System.currentTimeMillis(), settings = settings,
            accountTypes = dao.types(), accounts = dao.accounts(), categories = dao.categories(),
            transactions = dao.transactions(), transactionItems = dao.transactionItems(),
            persons = dao.persons(), debtItems = dao.debtItems(), debtSubItems = dao.debtSubItems(),
            debtHistory = dao.debtHistory(), debtImports = dao.debtImports(), planned = dao.planned(), plannedSubItems = dao.plannedSubItems(),
            plannedExceptions = dao.plannedExceptions(), priceChanges = dao.priceChanges(), notes = db.notes().all(), dashboard = db.dashboard().all(), goals = db.goals().all(), trips = db.trips().all(),
            invoiceSuppliers = inv.allSuppliers(), invoiceSeries = inv.allSeries(),
            invoiceClients = inv.allClients(), invoices = inv.allInvoices(), invoiceItems = inv.allItems(), receivedDocs = inv.allReceived(),
            loans = db.evidence().allLoans(), loanEvents = db.evidence().allLoanEvents(), meters = db.evidence().allMeters(),
            meterReadings = db.evidence().allReadings(), vouchers = db.evidence().allVouchers(), priceItems = db.evidence().allPriceItems(),
        )
    }

    /**
     * Export do ZIPu: `data.json` s daty a složka `receipts/` s fotkami účtenek.
     * Jen fotky, na které něco odkazuje (staré naskenované verze ne).
     */
    suspend fun exportZip(settings: Map<String, String>, out: OutputStream) {
        val b = snapshot(settings)
        withContext(Dispatchers.IO) {
            val images = b.transactions.mapNotNull { it.receiptImage } + b.debtItems.mapNotNull { it.receiptImage }
            val importFiles = b.debtImports.mapNotNull { it.storedPath }.map { File(it) }
            // K fotce patří i přečtené řádky a výřez kódu; přílohy leží ve stejné složce
            val photos = (images.map { File(it) } + images.flatMap { cz.natsu.accountant.receipt.ReceiptMetaFile.companions(it) } +
                b.transactions.flatMap { it.attachmentList }.map { File(it) } + importFiles)
                .filter { it.isFile }.distinctBy { it.name }
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(DATA))
                zip.write(json.encodeToString(b).toByteArray())
                zip.closeEntry()
                photos.forEach { f ->
                    zip.putNextEntry(ZipEntry(RECEIPTS + f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Načte ZIP z [exportZip], nebo starší JSON (fotky v něm jsou v Base64). */
    fun read(bytes: ByteArray): BackupFile {
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!isZip) {
            val b: Backup = json.decodeFromString(bytes.toString(Charsets.UTF_8))
            return BackupFile(b.copy(receipts = emptyMap()), b.receipts.mapValues { Base64.getDecoder().decode(it.value) })
        }
        var data: Backup? = null
        val images = mutableMapOf<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == DATA -> data = json.decodeFromString(zip.readBytes().toString(Charsets.UTF_8))
                    e.name.startsWith(RECEIPTS) && !e.isDirectory -> images[File(e.name).name] = zip.readBytes()
                }
            }
        }
        return BackupFile(data ?: error("V ZIPu chybí $DATA"), images)
    }

    /** Nahradí všechna data obsahem zálohy (vše, nebo nic). */
    suspend fun restore(file: BackupFile) {
        withContext(Dispatchers.IO) {
            receiptsDir.mkdirs()
            file.images.forEach { (name, data) ->
                val f = File(receiptsDir, File(name).name)
                if (!f.exists()) f.writeBytes(data)
            }
        }
        // Cesty k fotkám přepsat na tenhle telefon
        fun local(path: String?) = path?.let { File(receiptsDir, File(it).name).absolutePath }
        val b = file.data
        restoreData(b.copy(
            transactions = b.transactions.map { t ->
                t.copy(receiptImage = local(t.receiptImage), attachments = t.attachmentList.mapNotNull { local(it) }.joinToString("\n"))
            },
            debtItems = b.debtItems.map { it.copy(receiptImage = local(it.receiptImage)) },
            debtImports = b.debtImports.map { it.copy(storedPath = local(it.storedPath)) },
        ))
    }

    private suspend fun restoreData(b: Backup) = db.withTransaction {
        db.notes().clear()
        db.goals().clear()
        db.trips().clear()
        db.evidence().clearAll()
        inv.clearAll()
        db.dashboard().clear()
        dao.clearPriceChanges(); dao.clearPlannedExceptions(); dao.clearPlannedSubItems(); dao.clearPlanned()
        dao.clearDebtImports(); dao.clearDebtHistory(); dao.clearDebtSubItems(); dao.clearDebtItems(); dao.clearPersons()
        dao.clearTransactionItems(); dao.clearTransactions(); dao.clearCategories()
        dao.clearAccounts(); dao.clearTypes()

        dao.insertTypes(b.accountTypes); dao.insertAccounts(b.accounts)
        dao.insertCategories(b.categories)
        dao.insertTransactions(b.transactions); dao.insertTransactionItems(b.transactionItems)
        dao.insertPersons(b.persons); dao.insertDebtItems(b.debtItems)
        dao.insertDebtSubItems(b.debtSubItems); dao.insertDebtHistory(b.debtHistory)
        dao.insertDebtImports(b.debtImports)
        dao.insertPlanned(b.planned); dao.insertPlannedSubItems(b.plannedSubItems)
        dao.insertPlannedExceptions(b.plannedExceptions)
        dao.insertPriceChanges(b.priceChanges)
        db.notes().insertAll(b.notes)
        db.goals().insertAll(b.goals)
        db.trips().insertAll(b.trips)
        db.evidence().run { insertLoans(b.loans); insertLoanEvents(b.loanEvents); insertMeters(b.meters); insertReadings(b.meterReadings); insertVouchers(b.vouchers); insertPriceItems(b.priceItems) }
        inv.insertSuppliers(b.invoiceSuppliers); inv.insertSeriesAll(b.invoiceSeries)
        inv.insertClients(b.invoiceClients); inv.insertInvoices(b.invoices); inv.insertItems(b.invoiceItems); inv.insertReceived(b.receivedDocs)
        if (b.dashboard.isEmpty()) db.dashboard().seedIfEmpty() else db.dashboard().insertAll(b.dashboard)
    }
}
