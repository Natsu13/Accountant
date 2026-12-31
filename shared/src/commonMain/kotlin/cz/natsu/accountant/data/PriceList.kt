package cz.natsu.accountant.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.time.nowMillis
import kotlinx.serialization.Serializable

/** Zboží nebo služba v ceníku. [price] za [unit], [withVat] = už s DPH, [vatRate] v procentech jako u [InvoiceItem], [category] = skupina. */
@Serializable
@Entity(tableName = "price_items")
data class PriceItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val code: String = "",
    val unit: String = "",
    val price: Long,
    val currency: String,
    val withVat: Boolean = true,
    val vatRate: Int = 0,
    val category: String = "",
    val color: Int,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
)

object PriceList {
    /** Řádky faktury a měny, ke kterým chybí kurz (jejich položky v řádcích nejsou). */
    data class Rows(val vatMode: VatMode, val items: List<InvoiceItem>, val missing: List<String>)

    /**
     * Položky faktury z vybraného zboží a množství. [mode] null = zvolí se: neplátce bez DPH, plátce tak, jak jsou ceny v ceníku
     * (aby se nezaokrouhlovaly), u smíšených s DPH.
     */
    fun rows(picks: List<Pair<PriceItem, Double>>, payer: Boolean, mode: VatMode?, currency: String, rates: RateProvider): Rows {
        val m = mode ?: when {
            !payer -> VatMode.NONE
            picks.isNotEmpty() && picks.none { it.first.withVat } -> VatMode.WITHOUT_VAT
            else -> VatMode.WITH_VAT
        }
        val missing = mutableListOf<String>()
        val items = picks.mapNotNull { (p, q) ->
            val price = Trips.toCur(price(p, m), p.currency, currency, rates) ?: run { missing += p.currency; return@mapNotNull null }
            InvoiceItem(invoiceId = 0, name = p.name, quantity = q, unit = p.unit, unitPrice = price, vatRate = if (m == VatMode.NONE) 0 else p.vatRate)
        }.mapIndexed { i, x -> x.copy(sortOrder = i) }
        return Rows(m, items, missing.distinct())
    }

    /** Cena za jednotku podle způsobu zadání cen na faktuře; neplátce fakturuje cenu z ceníku beze změny. */
    private fun price(p: PriceItem, m: VatMode): Long {
        if (m == VatMode.NONE) return p.price
        val (gross, net) = Shopping.split(p.price, p.withVat, p.vatRate * 100)
        return if (m == VatMode.WITH_VAT) gross else net
    }
}
