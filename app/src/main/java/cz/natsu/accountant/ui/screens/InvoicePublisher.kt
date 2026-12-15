package cz.natsu.accountant.ui.screens

import android.content.Context
import cz.natsu.accountant.data.AppDatabase
import cz.natsu.accountant.data.Invoice
import cz.natsu.accountant.data.InvoiceDocument
import cz.natsu.accountant.data.InvoiceFlow
import cz.natsu.accountant.data.InvoiceMath
import cz.natsu.accountant.data.InvoiceState
import cz.natsu.accountant.data.InvoiceStatus
import cz.natsu.accountant.data.InvoiceTemplates
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.sync.SyncAccount
import cz.natsu.accountant.sync.SyncEngine
import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

/**
 * Veřejné odkazy na faktury („fakturový sejf“): faktura se vykreslí stejnou šablonou jako PDF,
 * zašifruje vlastním klíčem a nahraje na server. Klíč je jen v odkazu za # (server ho nevidí)
 * a v šifrovaných datech uživatele (pole faktury), takže odkaz jde zobrazit i na jiném zařízení.
 */
class InvoicePublisher(
    context: Context,
    private val db: AppDatabase,
    private val account: SyncAccount,
    private val sync: SyncEngine,
    private val decimalComma: () -> Boolean,
) {
    /** Obsah zašifrovaného dokumentu; čte ho web (webapp/src/screens/PublicInvoice.svelte). */
    @Serializable
    data class Payload(
        val v: Int = 1,
        val title: String,
        val number: String,
        val supplier: String,
        val client: String,
        /** InvoiceState: UNPAID, OVERDUE, PAID, CANCELLED. Web po splatnosti dopočítá OVERDUE sám. */
        val state: String,
        val total: String,
        val dueDate: Long,
        val paidDate: Long? = null,
        val html: String,
        val updated: Long = 0,
    )

    private val prefs = context.getSharedPreferences("invoice_public", Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true }
    private val lock = Mutex()

    val canPublish: Boolean get() = account.isLoggedIn

    fun link(inv: Invoice): String? {
        if (inv.publicId.isBlank() || inv.publicKey.isBlank()) return null
        val server = account.state()?.server?.trimEnd('/') ?: return null
        return "$server/f/${inv.publicId}#${inv.publicKey}"
    }

    private fun b64url(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
    private fun unb64url(s: String) = android.util.Base64.decode(s, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING)

    /** Vytvoří odkaz (nové id a klíč), uloží ho k faktuře a nahraje. */
    suspend fun create(inv: Invoice): Invoice {
        CryptoV1.init()
        val withLink = inv.copy(publicId = b64url(CryptoV1.randomBytes(16)), publicKey = b64url(CryptoV1.randomBytes(32)))
        db.invoices().updateInvoice(withLink)
        upload(withLink, force = true)
        return withLink
    }

    suspend fun setExpiry(inv: Invoice, lastDay: Long?) {
        val v = inv.copy(publicExpires = lastDay)
        db.invoices().updateInvoice(v)
        upload(v, force = true)
    }

    /** Zruší odkaz: smaže dokument na serveru a zapomene klíč. */
    suspend fun revoke(inv: Invoice) {
        if (inv.publicId.isNotBlank()) {
            val vault = account.state()?.vault
            if (vault != null) sync.serverCall { it.deletePublic(vault, inv.publicId) }
        }
        prefs.edit().remove(inv.publicId).apply()
        db.invoices().updateInvoice(inv.copy(publicId = "", publicKey = "", publicExpires = null))
    }

    /** Po synchronizaci nebo změně: nahraje sdílené faktury, jejichž obsah se změnil. Vrací počet nahraných. */
    suspend fun refreshAll(): Int {
        if (!account.isLoggedIn) return 0
        val shared = db.invoices().observeInvoices().first().filter { it.publicId.isNotBlank() && it.publicKey.isNotBlank() }
        var n = 0
        for (inv in shared) if (runCatching { upload(inv, force = false) }.getOrDefault(false)) n++
        return n
    }

    /** Nahraje dokument faktury, když se od posledně změnil (nebo [force]). */
    suspend fun upload(inv: Invoice, force: Boolean): Boolean = lock.withLock {
        val vault = account.state()?.vault ?: return false
        val payload = payload(inv) ?: return false
        val expires = inv.publicExpires?.let { LocalDate.ofEpochDay(it + 1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond() }
        val text = json.encodeToString(Payload.serializer(), payload)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest((text + ":" + expires).toByteArray()).joinToString("") { "%02x".format(it) }
        if (!force && prefs.getString(inv.publicId, null) == hash) return false
        CryptoV1.init()
        val env = CryptoV1.sealPublic(unb64url(inv.publicKey), inv.publicId,
            json.encodeToString(Payload.serializer(), payload.copy(updated = System.currentTimeMillis())).encodeToByteArray())
        sync.serverCall { it.putPublic(vault, inv.publicId, env, expires) }
        prefs.edit().putString(inv.publicId, hash).apply()
        true
    }

    private suspend fun payload(inv: Invoice): Payload? {
        if (inv.status == InvoiceStatus.DRAFT) return null
        val dao = db.invoices()
        val data = InvoiceData(dao.observeSuppliers().first(), dao.observeSeries().first(), dao.observeClients().first(),
            dao.observeInvoices().first(), dao.observeAllItems().first())
        val accounts = db.accounts().observeAll().first().associateBy { it.id }
        val types = db.accountTypes().observeAll().first()
        val today = LocalDate.now().toEpochDay()
        val input = data.documentInput(inv, accounts, types, decimalComma(), today)
        val html = InvoiceDocument.html(InvoiceTemplates.forSupplier(data.supplier(inv)), input)
        val state = InvoiceFlow.state(inv, today).let { if (it == InvoiceState.OVERDUE) InvoiceState.UNPAID else it }
        val total = InvoiceMath.totals(input.items, inv.vatMode).total
        return Payload(
            title = InvoiceDocument.title(inv, input.supplier?.vatPayer == true) + " " + inv.number, number = inv.number,
            supplier = input.supplier?.name.orEmpty(), client = input.client?.name.orEmpty(), state = state.name,
            total = Money.format(total, inv.currency, decimalComma()), dueDate = inv.dueDate, paidDate = inv.paidDate, html = html,
        )
    }
}
