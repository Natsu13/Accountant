package cz.natsu.accountant.data

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Jedna koupě položky z účtenky. [lineAmount] = částka řádku účtenky, [price] = cena za jednotku
 * (za kus, kg nebo l; bez uvedeného množství = za řádek). Gramy a mililitry se přepočtou na kg a l.
 */
data class PricePoint(
    val item: TransactionItem,
    val tx: Transaction,
    val date: LocalDate,
    val shop: String,
    val lineAmount: Long,
    val currency: String,
) {
    private val qty: Double? = item.quantity?.takeIf { it > 0 }?.let {
        when (item.unit) { "g", "ml" -> it / 1000.0; else -> it }
    }
    /** Jednotka ceny: „kg“, „l“, „ks“ (kusy s uvedeným množstvím), null = za řádek. */
    val unit: String? = when (item.unit) { "g", "kg" -> "kg"; "ml", "l" -> "l"; else -> if (qty != null) "ks" else null }
    val price: Long = qty?.let { Math.round(lineAmount / it) } ?: lineAmount
}

/** Souhrn jednoho výrobku (stejný normalizovaný název). */
data class ProductSummary(val key: String, val name: String, val points: List<PricePoint>) {
    val count get() = points.size
    val last get() = points.maxBy { it.date }
    val min get() = points.minOf { it.price }
    val max get() = points.maxOf { it.price }
    val shops get() = points.distinctBy { it.shop.lowercase() }.map { it.shop }
}

/** Srovnání jednoho obchodu u výrobku. */
data class ShopPrice(val shop: String, val last: PricePoint, val min: Long, val avg: Long, val count: Int)

object Prices {
    private fun day(ts: Long) = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Bez diakritiky, malými písmeny, jen písmena a číslice oddělené mezerou. */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
            .replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Obchod = první slovo názvu pohybu („LIDL Praha 5“ → „LIDL“), aby se pobočky jednoho řetězce sešly. */
    fun shopOf(tx: Transaction): String =
        tx.title.trim().split(Regex("\\s+")).first().trim(',', '.', '-').ifBlank { "?" }

    /** Všechny koupě (položky výdajů s kladnou částkou), nejnovější první. */
    fun points(items: List<TransactionItem>, fin: FinanceState): List<PricePoint> {
        val txById = fin.transactions.associateBy { it.id }
        return items.mapNotNull { i ->
            val tx = txById[i.transactionId] ?: return@mapNotNull null
            if (tx.kind != TxKind.EXPENSE || i.amount <= 0 || i.name.isBlank()) return@mapNotNull null
            PricePoint(i, tx, day(tx.timestamp), shopOf(tx), i.amount, fin.currencyOf(tx))
        }.sortedByDescending { it.date }
    }

    /** Všechna slova dotazu musí být v názvu položky (na pořadí nezáleží, stačí začátek slova). */
    fun matches(query: String, name: String): Boolean {
        val words = normalize(name).split(' ')
        return normalize(query).split(' ').filter { it.isNotBlank() }.all { q -> words.any { it.startsWith(q) } }
    }

    fun search(points: List<PricePoint>, query: String): List<PricePoint> =
        if (query.isBlank()) points else points.filter { matches(query, it.item.name) }

    /** Seskupí koupě podle normalizovaného názvu; nejčastěji kupované první. */
    fun products(points: List<PricePoint>): List<ProductSummary> =
        points.groupBy { normalize(it.item.name) }
            .map { (k, l) ->
                // nejčastější zápis názvu (při shodě ten, který není celý velkými písmeny)
                val name = l.groupingBy { it.item.name.trim() }.eachCount().entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { if (it.key == it.key.uppercase()) 1 else 0 })
                    .first().key
                ProductSummary(k, name, l)
            }
            .sortedWith(compareByDescending<ProductSummary> { it.count }.thenByDescending { it.last.date })

    /** Srovnání obchodů: nejlevnější poslední cena první. */
    fun byShop(points: List<PricePoint>): List<ShopPrice> =
        points.groupBy { it.shop.lowercase() }.map { (_, l) ->
            ShopPrice(l.maxBy { it.date }.shop, l.maxBy { it.date }, l.minOf { it.price }, l.sumOf { it.price } / l.size, l.size)
        }.sortedBy { it.last.price }
}
