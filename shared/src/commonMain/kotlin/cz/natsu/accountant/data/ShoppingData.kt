package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.nowMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Zboží, které už v nákupu bylo: podle kódu nebo názvu doplní název a poslední cenu (za kus nebo podle [unit]). */
@Serializable
data class KnownProduct(
    val code: String = "", val name: String = "", val price: Long, val currency: String, val withVat: Boolean = true, val rate: Int = 0,
    val unit: CartUnit = CartUnit.KS, val day: Long = 0,
)

/** Řádek nákupního seznamu. [quantity] v kusech, g nebo ml podle [unit], [at] = kdy přibyl (pořadí). [id] je náhodné, seznam vzniká na víc zařízeních. */
@Serializable
data class ListEntry(val id: Int, val name: String, val quantity: Int = 1, val unit: CartUnit = CartUnit.KS, val done: Boolean = false, val at: Long = 0)

enum class LimitKind(val label: String) { NONE("Bez limitu"), AMOUNT("Pevná částka"), PERCENT("Procenta z účtu"), DAILY("Kolik můžu dnes utratit") }

/** Limit na nákup: [value] = částka v [currency] nebo setiny procenta zůstatku, [warn] = od kolika procent limitu upozornit. */
@Serializable
data class ShopLimit(val kind: LimitKind = LimitKind.NONE, val value: Long = 0, val currency: String = "CZK", val warn: Int = 80) {
    /** Limit v měně nákupu; [daily] = zbytek dnešního limitu v [dailyCurrency]. Null = žádný nebo chybí kurz. */
    fun amount(cartCurrency: String, balance: Long, accountCurrency: String, daily: Long?, dailyCurrency: String, rates: RateProvider): Long? = when (kind) {
        LimitKind.NONE -> null
        LimitKind.AMOUNT -> Trips.toCur(value, currency, cartCurrency, rates)
        LimitKind.PERCENT -> Trips.toCur(balance.coerceAtLeast(0), accountCurrency, cartCurrency, rates)?.let { it * value / 10_000 }
        LimitKind.DAILY -> daily?.let { Trips.toCur(it.coerceAtLeast(0), dailyCurrency, cartCurrency, rates) }
    }

    fun state(limit: Long?, total: Long): LimitState = when {
        limit == null || total <= 0 -> LimitState.OK
        total > limit -> LimitState.OVER
        total * 100 >= limit * warn -> LimitState.NEAR
        else -> LimitState.OK
    }
}

enum class LimitState { OK, NEAR, OVER }

/** Co si nákupní kalkulačka pamatuje mezi nákupy. */
@Serializable
data class ShoppingData(val products: List<KnownProduct> = emptyList(), val list: List<ListEntry> = emptyList(), val limit: ShopLimit = ShopLimit(),) {
    fun byCode(code: String): KnownProduct? = code.trim().takeIf { it.isNotEmpty() }?.let { c -> products.lastOrNull { it.code == c } }
    fun byName(name: String): KnownProduct? = Prices.normalize(name).takeIf { it.length > 1 }?.let { n -> products.lastOrNull { Prices.normalize(it.name) == n } }

    /** Zapamatuje cenu položky; bez názvu i kódu není podle čeho ji příště poznat. */
    fun remember(i: CartItem, day: Long): ShoppingData {
        if (i.price <= 0 || (i.code.isBlank() && Prices.normalize(i.name).length < 2)) return this
        val old = byCode(i.code) ?: if (i.code.isBlank()) byName(i.name) else null
        val p = KnownProduct(i.code.ifBlank { old?.code.orEmpty() }, i.name.ifBlank { old?.name.orEmpty() }, i.price, i.currency, i.withVat, i.rate, i.unit, day)
        return copy(products = (products.filterNot { it === old } + p).takeLast(MAX))
    }

    /** Přidá řádky textu („mléko 2“, „3x rohlík“, „jablka 500 g“); čárky a nové řádky oddělují položky. */
    fun addToList(text: String): ShoppingData = text.split('\n', ';').flatMap { l -> l.split(Regex(""",(?!\d)""")) }.map { it.trim() }.filter { it.isNotEmpty() }
        .fold(this) { d, l -> d.copy(list = d.list + parseEntry(l).copy(id = d.newId(), at = maxOf(nowMillis(), (d.list.maxOfOrNull { it.at } ?: 0) + 1))) }

    private fun newId(): Int = generateSequence { kotlin.random.Random.nextInt(1, Int.MAX_VALUE) }.first { n -> list.none { it.id == n } }

    /** Přepíše název a množství podle textu („mléko 3“). */
    fun edit(id: Int, text: String) = if (text.isBlank()) this else copy(list = list.map { if (it.id == id) parseEntry(text.trim()).copy(id = it.id, done = it.done, at = it.at) else it })
    fun removed(id: Int) = copy(list = list.filterNot { it.id == id })

    /** Seznam pro synchronizaci: každá věc je samostatné pole, aby se změny z telefonu a webu sloučily. */
    fun listFields(): Map<String, String> = list.associate { it.id.toString() to json.encodeToString(ListEntry.serializer(), it) }
    fun withListFields(f: Map<String, String>) = copy(list = f.values.mapNotNull { runCatching { json.decodeFromString(ListEntry.serializer(), it) }.getOrNull() }.sortedWith(compareBy({ it.at }, { it.id })))

    fun check(id: Int, done: Boolean) = copy(list = list.map { if (it.id == id) it.copy(done = done) else it })

    /** Odškrtne to, co se právě přidalo do nákupu (podle vazby, jinak podle názvu). */
    fun bought(i: CartItem): ShoppingData {
        val n = Prices.normalize(i.name)
        val e = list.firstOrNull { it.id == i.listId } ?: list.firstOrNull { !it.done && n.isNotEmpty() && Prices.normalize(it.name) == n } ?: return this
        return check(e.id, true)
    }

    /** Smazaná položka nákupu se na seznam zase vrátí. */
    fun unbought(i: CartItem): ShoppingData {
        val n = Prices.normalize(i.name)
        val e = list.firstOrNull { it.done && (it.id == i.listId || (i.listId == 0 && n.isNotEmpty() && Prices.normalize(it.name) == n)) } ?: return this
        return check(e.id, false)
    }

    /** Doplní do rozepsané položky název (když chybí) a poslední cenu; [price] = přepsat i už napsanou cenu. */
    fun fill(d: CartItem, p: KnownProduct, dc: Boolean, price: Boolean = false): CartItem {
        val named = if (d.name.isBlank()) d.copy(name = p.name) else d
        if (d.expression.isNotBlank() && !price) return named
        val sameKind = (d.unit == CartUnit.KS) == (p.unit == CartUnit.KS)
        return named.copy(expression = Money.toInput(p.price, p.currency, dc), currency = p.currency, withVat = p.withVat, rate = p.rate, unit = p.unit,
            quantity = if (sameKind) d.quantity else if (p.unit == CartUnit.KS) 1 else p.unit.per)
    }

    /** Věc ze seznamu do rozepsané položky i s poslední cenou. */
    fun start(e: ListEntry, empty: CartItem, dc: Boolean): CartItem {
        val d = empty.copy(name = e.name, quantity = e.quantity, unit = e.unit, listId = e.id)
        val p = byName(e.name) ?: return d
        // „jablka 2 kg“ nejde ocenit cenou za kus
        return if (e.unit != CartUnit.KS && p.unit == CartUnit.KS) d else fill(d, p, dc)
    }

    fun withoutDone() = copy(list = list.filterNot { it.done })

    /** Odhad ceny neodškrtnutých věcí podle posledních cen: součet a kolik jich cenu nemá. */
    fun estimate(currency: String, rates: RateProvider): Pair<Long, Int> {
        val l = list.filterNot { it.done }.map { price(it, currency, rates) }
        return l.sumOf { it ?: 0L } to l.count { it == null }
    }

    fun price(e: ListEntry, currency: String, rates: RateProvider): Long? = byName(e.name)?.let { p ->
        // cena za kg jde použít jen na váhu, cena za kus jen na kusy
        if ((p.unit == CartUnit.KS) != (e.unit == CartUnit.KS)) null
        else Shopping.line(CartItem(price = p.price, currency = p.currency, withVat = p.withVat, rate = p.rate, quantity = e.quantity, unit = p.unit), currency, rates).gross
    }

    companion object {
        private const val MAX = 1000
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        fun parse(s: String?): ShoppingData = s?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: ShoppingData()
        fun encode(d: ShoppingData): String = json.encodeToString(serializer(), d)

        private val BEFORE = Regex("""^(\d{1,3})\s*(?:x|×|ks)?\s+(\D.*)$""", RegexOption.IGNORE_CASE)
        private val AFTER = Regex("""^(.*\D)\s+(\d+(?:[.,]\d+)?)\s*(x|×|ks|kg|g|l|ml)?$""", RegexOption.IGNORE_CASE)

        internal fun parseEntry(line: String): ListEntry {
            BEFORE.find(line)?.let { m -> m.groupValues[1].toInt().takeIf { it > 0 }?.let { return ListEntry(0, m.groupValues[2].trim(), it) } }
            val m = AFTER.find(line) ?: return ListEntry(0, line)
            val n = m.groupValues[2].replace(',', '.').toDouble()
            val name = m.groupValues[1].trim()
            fun e(q: Double, u: CartUnit) = kotlin.math.round(q).toInt().takeIf { it > 0 }?.let { ListEntry(0, name, it, u) } ?: ListEntry(0, line)
            return when (m.groupValues[3].lowercase()) {
                "kg" -> e(n * 1000, CartUnit.KG); "g" -> e(n, CartUnit.KG); "l" -> e(n * 1000, CartUnit.L); "ml" -> e(n, CartUnit.L)
                else -> if (n % 1.0 == 0.0 && n < 1000) e(n, CartUnit.KS) else ListEntry(0, line)
            }
        }
    }
}
