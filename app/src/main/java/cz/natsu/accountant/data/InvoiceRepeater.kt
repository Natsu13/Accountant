package cz.natsu.accountant.data

import androidx.room.withTransaction
import cz.natsu.accountant.time.dateOfEpochDay
import cz.natsu.accountant.time.plusDays
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Vytváří faktury z opakování ([InvoiceRepeat]) a z plánovaných příjmů ([InvoicePlanned]). Se synchronizací běží až po ní
 * (ať dvě zařízení nevystaví totéž), bez ní při startu aplikace a jednou denně z [cz.natsu.accountant.notify.ReminderWorker].
 * [autoPay] hlídá úhrady faktur z plánů podle potvrzených výskytů.
 */
class InvoiceRepeater(
    private val db: AppDatabase,
    private val finance: () -> FinanceState,
    /** Kurz ČNB (Kč za 1 jednotku) k danému dni; null = není k dispozici. */
    private val rate: suspend (currency: String, day: Long) -> Double? = { _, _ -> null },
) {
    private val lock = Mutex()

    /** Vrací nově vytvořené faktury (koncepty nebo rovnou vystavené). */
    suspend fun run(today: Long = java.time.LocalDate.now().toEpochDay()): List<Invoice> = lock.withLock {
        val fin = finance()
        val created = db.withTransaction {
            val dao = db.invoices()
            val all = dao.allInvoices()
            val due = all.filter { InvoiceRepeat.due(it, today) }
            val fromPlan = all.filter { it.repeatPlannedId != null && it.status == InvoiceStatus.ISSUED }
            if (due.isEmpty() && fromPlan.isEmpty()) return@withTransaction emptyList()
            val items = dao.allItems().groupBy { it.invoiceId }
            val series = dao.allSeries()
            val suppliers = dao.allSuppliers()
            val clients = dao.allClients()
            val numbers = all.filter { it.status != InvoiceStatus.DRAFT }.map { it.seriesId to it.number }.toMutableList()
            val created = ArrayList<Invoice>()
            suspend fun save(src: Invoice, draft: Invoice, its: List<InvoiceItem>) {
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
            for (src in due) {
                val (made, advanced) = InvoiceRepeat.generate(src, items[src.id].orEmpty(), today)
                made.forEach { (inv, its) -> save(src, inv, its) }
                dao.updateInvoice(advanced)
            }
            if (fromPlan.isNotEmpty() && fin.loaded) {
                val existing = all.mapNotNull { i -> i.plannedId?.let { p -> i.occurrenceDate?.let { p to it } } }.toSet()
                val from = dateOfEpochDay(fromPlan.minOf { it.repeatNext ?: today })
                val to = dateOfEpochDay(today).plusDays(fromPlan.maxOf { it.repeatDaysBefore }.toLong() + 1)
                val plans = fin.planned.filter { p -> fromPlan.any { it.repeatPlannedId == p.id } }
                val occ = Occurrences.build(plans, fin.plannedExceptions, fin.transactions, from, to, fin.priceChanges, fin.planned) { p, _ -> p.amount to null }
                for (src in fromPlan) {
                    val (made, advanced) = InvoicePlanned.generate(src, items[src.id].orEmpty(), occ, existing, today)
                    made.forEach { (inv, its) -> save(src, inv, its) }
                    if (advanced != src) dao.updateInvoice(advanced)
                }
            }
            created
        }
        // Kurz ČNB k DUZP u cizí měny (mimo transakci, může se stahovat)
        val result = created.map { inv ->
            if (inv.currency == "CZK" || inv.exchangeRate != null) inv
            else runCatching { rate(inv.currency, inv.taxDate) }.getOrNull()
                ?.let { r -> inv.copy(exchangeRate = r).also { db.invoices().updateInvoice(it) } } ?: inv
        }
        autoPayLocked(fin)
        result
    }

    /** Faktury z plánů: uhradit / zrušit úhradu podle potvrzených výskytů. */
    suspend fun autoPay() = lock.withLock { autoPayLocked(finance()) }

    private suspend fun autoPayLocked(fin: FinanceState) {
        if (!fin.loaded) return
        val dao = db.invoices()
        InvoicePlanned.sync(dao.allInvoices(), fin.transactions).forEach { dao.updateInvoice(it) }
    }
}
