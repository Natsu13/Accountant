package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction as RoomTransaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface InvoiceDao {
    @Query("SELECT * FROM invoice_suppliers ORDER BY isDefault DESC, sortOrder, id") fun observeSuppliers(): Flow<List<InvoiceSupplier>>
    @Query("SELECT * FROM invoice_series ORDER BY sortOrder, id") fun observeSeries(): Flow<List<InvoiceSeries>>
    @Query("SELECT * FROM invoice_clients ORDER BY archived, name COLLATE NOCASE") fun observeClients(): Flow<List<InvoiceClient>>
    @Query("SELECT * FROM invoices ORDER BY issueDate DESC, id DESC") fun observeInvoices(): Flow<List<Invoice>>
    @Query("SELECT * FROM invoice_items WHERE invoiceId = :invoiceId ORDER BY sortOrder, id") suspend fun items(invoiceId: Long): List<InvoiceItem>
    @Query("SELECT * FROM invoice_items ORDER BY sortOrder, id") fun observeAllItems(): Flow<List<InvoiceItem>>

    @Insert suspend fun insertSupplier(v: InvoiceSupplier): Long
    @Update suspend fun updateSupplier(v: InvoiceSupplier)
    @Query("UPDATE invoice_suppliers SET taxData = :data WHERE id = :id") suspend fun setTaxData(id: Long, data: String)
    @Delete suspend fun deleteSupplier(v: InvoiceSupplier)
    @Query("UPDATE invoice_suppliers SET defaultAccountId = :accountId WHERE id = :id") suspend fun setDefaultAccount(id: Long, accountId: Long)

    @Insert suspend fun insertSeries(v: InvoiceSeries): Long
    @Insert suspend fun insertSeriesAll(v: List<InvoiceSeries>)
    @Update suspend fun updateSeries(v: InvoiceSeries)
    @Delete suspend fun deleteSeries(v: InvoiceSeries)
    @Query("SELECT COUNT(*) FROM invoices WHERE seriesId = :seriesId") suspend fun countInSeries(seriesId: Long): Int

    @Insert suspend fun insertClient(v: InvoiceClient): Long
    @Update suspend fun updateClient(v: InvoiceClient)
    @Delete suspend fun deleteClient(v: InvoiceClient)
    @Query("SELECT COUNT(*) FROM invoices WHERE clientId = :clientId") suspend fun countForClient(clientId: Long): Int

    @Insert suspend fun insertInvoice(v: Invoice): Long
    @Update suspend fun updateInvoice(v: Invoice)
    @Delete suspend fun deleteInvoice(v: Invoice)
    @Insert suspend fun insertItems(v: List<InvoiceItem>)
    @Query("DELETE FROM invoice_items WHERE invoiceId = :invoiceId") suspend fun deleteItems(invoiceId: Long)

    /** Uloží fakturu i s položkami (položky se nahradí). */
    @RoomTransaction
    suspend fun saveInvoice(v: Invoice, items: List<InvoiceItem>): Long {
        val id = if (v.id == 0L) insertInvoice(v) else { updateInvoice(v); deleteItems(v.id); v.id }
        insertItems(items.mapIndexed { i, it -> it.copy(id = 0, invoiceId = id, sortOrder = i) })
        return id
    }

    /** Uloží faktury z importu najednou; dočasná záporná id nahradí skutečnými. */
    @RoomTransaction
    suspend fun importInvoices(b: InvoiceImport.Batch) {
        val clients = b.clients.associate { it.id to insertClient(it.copy(id = 0)) }
        val ids = HashMap<Long, Long>()
        for ((i, items) in b.invoices)
            ids[i.id] = saveInvoice(i.copy(id = 0, clientId = clients[i.clientId] ?: i.clientId, relatedInvoiceId = ids[i.relatedInvoiceId] ?: i.relatedInvoiceId), items)
    }

    @Query("UPDATE invoices SET locked = 1 WHERE id IN (:ids) AND status = 'ISSUED'") suspend fun lockInvoices(ids: List<Long>)

    /** Založí dodavatele i s výchozími číselnými řadami. */
    @RoomTransaction
    suspend fun createSupplier(v: InvoiceSupplier): Long {
        val id = insertSupplier(v)
        insertSeriesAll(listOf(
            InvoiceSeries(supplierId = id, name = "Faktury", kind = InvoiceKind.INVOICE, format = "{RRRR}{NNNN}", isDefault = true, sortOrder = 0),
            InvoiceSeries(supplierId = id, name = "Zálohové faktury", kind = InvoiceKind.PROFORMA, format = "Z{RRRR}{NNN}", isDefault = true, sortOrder = 1),
            InvoiceSeries(supplierId = id, name = "Dobropisy", kind = InvoiceKind.CREDIT_NOTE, format = "D{RRRR}{NNN}", isDefault = true, sortOrder = 2),
        ))
        return id
    }

    // záloha a obnova
    @Query("SELECT * FROM invoice_suppliers") suspend fun allSuppliers(): List<InvoiceSupplier>
    @Query("SELECT * FROM invoice_series") suspend fun allSeries(): List<InvoiceSeries>
    @Query("SELECT * FROM invoice_clients") suspend fun allClients(): List<InvoiceClient>
    @Query("SELECT * FROM invoices") suspend fun allInvoices(): List<Invoice>
    @Query("SELECT * FROM invoice_items") suspend fun allItems(): List<InvoiceItem>
    @Insert suspend fun insertSuppliers(v: List<InvoiceSupplier>)
    @Insert suspend fun insertClients(v: List<InvoiceClient>)
    @Insert suspend fun insertInvoices(v: List<Invoice>)
    @RoomTransaction
    suspend fun clearAll() { clearReceived(); clearItems(); clearInvoices(); clearSeries(); clearClients(); clearSuppliers() }
    @Query("DELETE FROM received_docs") suspend fun clearReceived()
    @Query("SELECT * FROM received_docs ORDER BY taxDate DESC, id DESC") fun observeReceived(): Flow<List<ReceivedDoc>>
    @Query("SELECT * FROM received_docs") suspend fun allReceived(): List<ReceivedDoc>
    @Insert suspend fun insertReceived(v: ReceivedDoc): Long
    @Insert suspend fun insertReceived(v: List<ReceivedDoc>)
    @Update suspend fun updateReceived(v: ReceivedDoc)
    @Delete suspend fun deleteReceived(v: ReceivedDoc)
    @Query("DELETE FROM invoice_items") suspend fun clearItems()
    @Query("DELETE FROM invoices") suspend fun clearInvoices()
    @Query("DELETE FROM invoice_series") suspend fun clearSeries()
    @Query("DELETE FROM invoice_clients") suspend fun clearClients()
    @Query("DELETE FROM invoice_suppliers") suspend fun clearSuppliers()
}
