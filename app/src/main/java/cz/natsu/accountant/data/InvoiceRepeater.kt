package cz.natsu.accountant.data

import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Vytváří faktury z opakování ([InvoiceRepeat]). Se synchronizací běží až po ní (ať dvě zařízení nevystaví totéž),
 * bez ní při startu aplikace a jednou denně z [cz.natsu.accountant.notify.ReminderWorker].
 */
class InvoiceRepeater(private val db: AppDatabase) {
    private val lock = Mutex()

    /** Vrací nově vytvořené faktury (koncepty nebo rovnou vystavené). */
    suspend fun run(today: Long = java.time.LocalDate.now().toEpochDay()): List<Invoice> = lock.withLock {
        db.withTransaction {
            val dao = db.invoices()
            val all = dao.allInvoices()
            val due = all.filter { InvoiceRepeat.due(it, today) }
            if (due.isEmpty()) return@withTransaction emptyList()
            val items = dao.allItems().groupBy { it.invoiceId }
            val series = dao.allSeries()
            val suppliers = dao.allSuppliers()
            val clients = dao.allClients()
            val numbers = all.filter { it.status != InvoiceStatus.DRAFT }.map { it.seriesId to it.number }.toMutableList()
            val created = ArrayList<Invoice>()
            for (src in due) {
                val (made, advanced) = InvoiceRepeat.generate(src, items[src.id].orEmpty(), today)
                for ((draft, its) in made) {
                    var inv = draft
                    if (src.repeatIssue) {
                        val sup = suppliers.firstOrNull { it.id == inv.supplierId }
                        val cl = clients.firstOrNull { it.id == inv.clientId }
                        val se = series.firstOrNull { it.id == inv.seriesId }
                        if (sup != null && cl != null && se != null && InvoiceFlow.problems(inv, its, cl, se).isEmpty()) {
                            inv = InvoiceFlow.issue(inv, sup, cl, se, numbers.filter { it.first == se.id }.map { it.second })
                            numbers += se.id to inv.number
                        }
                    }
                    created += inv.copy(id = dao.saveInvoice(inv, its))
                }
                dao.updateInvoice(advanced)
            }
            created
        }
    }
}
