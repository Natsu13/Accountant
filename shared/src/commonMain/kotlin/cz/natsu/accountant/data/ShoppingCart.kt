package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.num.Rounding
import cz.natsu.accountant.num.dDiv64
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.num.dTimes64
import cz.natsu.accountant.num.dMovePointRight
import cz.natsu.accountant.num.dSetScale
import cz.natsu.accountant.num.dStripZeros
import cz.natsu.accountant.num.dToInt
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.money.Money
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** Kdo se dělí o nákup. [personId] = osoba z aplikace, null = jen jméno. Já mám vždy klíč [ShoppingCart.ME]. */
@Serializable
data class CartPerson(val key: Int, val name: String, val personId: Long? = null)

/** Na co se zadává cena. Množství je v kusech, gramech nebo mililitrech; [per] = kolik jich je za [CartItem.price]. */
enum class CartUnit(val per: Int, val small: String, val priceLabel: String, val label: String) {
    KS(1, "ks", "za kus", "Kusy"), KG(1000, "g", "za kg", "Cena za kg"), G100(100, "g", "za 100 g", "Cena za 100 g"), L(1000, "ml", "za litr", "Cena za litr");
    /** Větší jednotka pro zápis pohybu a zobrazení. */
    val big: String get() = when (this) { KS -> "ks"; L -> "l"; else -> "kg" }
}

enum class DiscountKind { PERCENT, AMOUNT, PIECES }

/** Sleva: [value] = setiny procenta, částka v nejmenší jednotce [currency], nebo počet kusů zdarma. */
@Serializable
data class Discount(val kind: DiscountKind, val value: Long, val currency: String = "") {
    fun text(dc: Boolean): String = when (kind) {
        DiscountKind.PERCENT -> "−" + Shopping.rateText(value.toInt(), dc)
        DiscountKind.AMOUNT -> "−" + Money.format(value, currency, dc)
        DiscountKind.PIECES -> "$value ks zdarma"
    }
}

/** Pevný podíl člověka na položce: [percent] v setinách procenta, nebo přesná [amount] v [currency]. */
@Serializable
data class FixedShare(val percent: Int? = null, val amount: Long? = null, val currency: String = "") {
    fun text(dc: Boolean): String = percent?.let { Shopping.rateText(it, dc) } ?: Money.format(amount ?: 0, currency, dc)
}

/** Položka nákupu. [price] = cena za kus (nebo podle [unit]) v [currency] tak, jak byla zadaná ([withVat] = už s DPH). */
@Serializable
data class CartItem(
    val id: Int = 0,
    val name: String = "",
    val expression: String = "",
    val price: Long = 0,
    val currency: String = "CZK",
    val withVat: Boolean = true,
    /** Sazba DPH v setinách procenta. */
    val rate: Int = 2100,
    val quantity: Int = 1,
    val code: String = "",
    /** Klíč osoby → počet dílů; prázdné = platím celé já. */
    val shares: Map<Int, Int> = emptyMap(),
    /** Klíč osoby → přesná částka nebo procenta; zbytek se dělí podle [shares]. */
    val fixed: Map<Int, FixedShare> = emptyMap(),
    val unit: CartUnit = CartUnit.KS,
    /** Po kolika g / ml přidává tlačítko +. */
    val step: Int = 10,
    val discount: Discount? = null,
    /** Položka nákupního seznamu, ze které vznikla. */
    val listId: Int = 0,
) {
    val split: Boolean get() = shares.isNotEmpty() || fixed.isNotEmpty()
}

/** Rozdělaný nákup i s rozepsanou položkou [draft] ([CartItem.id] > 0 = upravuje se stávající). */
@Serializable
data class ShoppingCart(
    val accountId: Long = 0,
    val currency: String = "CZK",
    val country: String = "CZ",
    val people: List<CartPerson> = emptyList(),
    val items: List<CartItem> = emptyList(),
    val draft: CartItem = CartItem(),
    /** Ukazovat i částky ve výchozí měně. */
    val showDefault: Boolean = false,
    /** Měna → naposledy zvolená země. */
    val countries: Map<String, String> = emptyMap(),
    /** Sleva na celý nákup. */
    val discount: Discount? = null,
    /** Poukazy, kterými se platí (id v pořadí použití). */
    val vouchers: List<Long> = emptyList(),
) {
    fun personName(key: Int): String = if (key == ME) "Já" else people.firstOrNull { it.key == key }?.name ?: "?"

    /** Prázdná položka se stejnou měnou, sazbou a způsobem zadání (další zboží bývá podobné). */
    fun nextDraft(from: CartItem = draft) = CartItem(currency = currency, withVat = from.withVat, rate = from.rate, step = from.step)

    fun withCurrency(cur: String, vat: VatBook): ShoppingCart {
        val c = vat.forCurrency(cur, countries[cur])
        val d = if (draft.id > 0) draft else draft.copy(currency = cur, rate = c?.rates?.first() ?: 0, withVat = c?.net != true)
        return copy(currency = cur, country = c?.code ?: "", draft = d)
    }

    /** Změna země: nová sazba pro další položky; [recalc] = přepsat i už zadané, které měly základní sazbu původní země. */
    fun withCountry(c: VatCountry, recalc: Boolean, vat: VatBook): ShoppingCart {
        val old = vat.of(country)?.rates?.first()
        return copy(country = c.code, countries = countries + (currency to c.code),
            draft = if (draft.id > 0) draft else draft.copy(rate = c.rates.first()),
            items = if (!recalc) items else items.map { if (it.rate == old) it.copy(rate = c.rates.first()) else it })
    }

    /** Uloží rozepsanou položku (novou na konec, upravovanou na její místo). */
    fun commitDraft(price: Long, priceCurrency: String, vat: VatBook): ShoppingCart {
        val d = draft.copy(price = price, currency = priceCurrency, name = draft.name.trim())
        return if (d.id > 0) copy(items = items.map { if (it.id == d.id) d else it }, draft = afterEdit(vat))
        else copy(items = items + d.copy(id = (items.maxOfOrNull { it.id } ?: 0) + 1), draft = nextDraft(d))
    }

    /** Po úpravě se vrátí výchozí sazba země, ne sazba právě upravené položky. */
    private fun afterEdit(vat: VatBook): CartItem {
        val c = vat.of(country)
        return CartItem(currency = currency, withVat = c?.net != true, rate = c?.rates?.first() ?: 0, step = draft.step)
    }

    fun edit(id: Int) = items.firstOrNull { it.id == id }?.let { copy(draft = it) } ?: this
    fun cancelEdit(vat: VatBook) = copy(draft = afterEdit(vat))
    fun remove(id: Int, vat: VatBook) = copy(items = items.filterNot { it.id == id }, draft = if (draft.id == id) afterEdit(vat) else draft)

    /** Osoba podle jména nebo z aplikace; stejná se nezaloží dvakrát. */
    fun addPerson(name: String, personId: Long?): Pair<ShoppingCart, Int> {
        people.firstOrNull { if (personId != null) it.personId == personId else it.name.equals(name.trim(), ignoreCase = true) }?.let { return this to it.key }
        val key = (people.maxOfOrNull { it.key } ?: ME) + 1
        return copy(people = people + CartPerson(key, name.trim(), personId)) to key
    }

    /** Účet, položky a rozepsaná částka pryč; měna, země a zobrazení zůstanou pro příště. */
    fun cleared(vat: VatBook) = copy(people = emptyList(), items = emptyList(), draft = afterEdit(vat), discount = null, vouchers = emptyList())

    companion object {
        const val ME = 0
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun parse(s: String?): ShoppingCart? = s?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
        fun encode(c: ShoppingCart): String = json.encodeToString(serializer(), c)
    }
}

/**
 * Spočítaný řádek v měně nákupu. [gross] = po slevě na položku, [discount] = kolik ta sleva ubrala, [final] = i po slevě na celý nákup
 * (z ní se počítá DPH a podíly). [gross] = null, když chybí kurz.
 */
data class CartLine(val item: CartItem, val gross: Long?, val discount: Long, val final: Long?, val net: Long?, val shares: Map<Int, Long>, val over: Boolean = false) {
    val vat: Long? get() = if (final == null || net == null) null else final - net
}

data class CartVat(val rate: Int, val net: Long, val vat: Long)

/** [total] = po všech slevách, [subtotal] = před slevou na celý nákup. */
data class CartTotals(val lines: List<CartLine>, val subtotal: Long, val total: Long, val net: Long, val vat: List<CartVat>, val people: Map<Int, Long>, val missing: List<String>) {
    val discount: Long get() = subtotal - total
}

/** Kolik se z poukazu použije: [amount] v měně nákupu, [own] v měně poukazu. */
data class VoucherUse(val voucher: Voucher, val amount: Long, val own: Long)

/** Cena za kus z rozepsaného výrazu; [error] se ukáže, jen když výraz opravdu nejde spočítat (ne u nedopsaného „50 +“). */
data class DraftPrice(val minor: Long?, val currency: String, val error: String?)

object Shopping {
    private val FULL = 10_000L

    private fun factor(rate: Int) = decimal(FULL + rate).dDiv64(decimal(FULL))

    /** Cena s DPH a bez DPH z částky [amount] v nejmenších jednotkách. */
    fun split(amount: Long, withVat: Boolean, rate: Int): Pair<Long, Long> {
        val a = decimal(amount)
        val other = (if (withVat) a.dDiv64(factor(rate)) else a.dTimes64(factor(rate))).dSetScale(0, Rounding.HALF_UP).dPlain().toLong()
        return if (withVat) amount to other else other to amount
    }

    /**
     * Sazba z ceny s DPH a bez DPH v setinách procenta; null = nejde (bez DPH je nula nebo víc než s DPH).
     * Haléřové zaokrouhlení cen se srovná na některou z [known] sazeb.
     */
    fun rateOf(gross: Long, net: Long, known: List<Int> = emptyList()): Int? {
        if (net <= 0 || gross < net) return null
        known.firstOrNull { abs(split(net, false, it).first - gross) <= 1 || split(gross, true, it).second == net }?.let { return it }
        return decimal(gross - net).dTimes64(decimal(FULL)).dDiv64(decimal(net)).dSetScale(0, Rounding.HALF_UP).dToInt()
    }

    /** a × b ÷ [div] a zbytek; po bitech, aby součin nepřetekl. Celé násobky [div] v [b] se počítají zvlášť. */
    private fun mulDiv(a: Long, b: Long, div: Long): Pair<Long, Long> {
        if (b >= div) return mulDiv(a, b % div, div).let { (q, r) -> a * (b / div) + q to r }
        var q = 0L; var r = 0L
        for (bit in 62 downTo 0) {
            q *= 2; r *= 2
            if (r >= div) { q++; r -= div }
            if ((a shr bit) and 1L == 1L) { r += b; if (r >= div) { q++; r -= div } }
        }
        return q to r
    }

    /** Rozdělí [total] podle [weights] na celé jednotky tak, aby součet přesně seděl (největší zbytky). */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        val sum = weights.sum()
        if (sum <= 0) return weights.map { 0L }
        val parts = weights.map { mulDiv(abs(total), it, sum) }
        val sign = if (total < 0) -1 else 1
        val base = parts.map { it.first * sign }
        var left = total - base.sum()
        val order = weights.indices.filter { weights[it] > 0 }.sortedByDescending { parts[it].second }
        val out = base.toMutableList()
        for (i in order) { if (left == 0L) break; out[i] += sign.toLong(); left -= sign }
        return out
    }

    /** a × b ÷ div zaokrouhleně. */
    private fun part(a: Long, b: Long, div: Long): Long = mulDiv(a, b, div).let { (q, r) -> if (r * 2 >= div) q + 1 else q }

    /** Podíly na [amount]: nejdřív přesné částky a procenta, zbytek podle dílů (bez dílů já). Druhá hodnota = pevné podíly se nevešly. */
    private fun shares(amount: Long, i: CartItem, currency: String, rates: RateProvider): Pair<Map<Int, Long>, Boolean> {
        val out = LinkedHashMap<Int, Long>()
        var left = amount
        var over = false
        for ((k, f) in i.fixed.entries.sortedBy { it.key }) {
            val want = f.percent?.let { part(amount, it.toLong(), FULL) } ?: Trips.toCur(f.amount ?: 0, f.currency.ifBlank { i.currency }, currency, rates) ?: 0
            // 33,33 % třikrát apod. smí přetéct o haléř kvůli zaokrouhlení
            if (want > left + 1) over = true
            val v = want.coerceIn(0, left)
            out[k] = v; left -= v
        }
        val w = i.shares.filter { it.value > 0 && it.key !in i.fixed }.ifEmpty { if (left > 0 || out.isEmpty()) mapOf(ShoppingCart.ME to 1) else emptyMap() }.entries.sortedBy { it.key }
        w.map { it.key }.zip(allocate(left, w.map { it.value.toLong() })).forEach { (k, v) -> out[k] = (out[k] ?: 0) + v }
        return out.entries.sortedBy { it.key }.associate { it.key to it.value } to over
    }

    /** Cena před slevou a sleva na položku v měně položky; null = chybí kurz pro slevu. */
    private fun priced(i: CartItem, rates: RateProvider): Pair<Long, Long>? {
        val base = part(i.price, i.quantity.toLong(), i.unit.per.toLong())
        val d = when (i.discount?.kind) {
            null -> 0L
            DiscountKind.PERCENT -> part(base, i.discount.value, FULL)
            DiscountKind.AMOUNT -> Trips.toCur(i.discount.value, i.discount.currency.ifBlank { i.currency }, i.currency, rates) ?: return null
            DiscountKind.PIECES -> if (i.unit == CartUnit.KS) i.price * minOf(i.discount.value, i.quantity.toLong()) else 0L
        }
        return base to d.coerceIn(0, base)
    }

    fun line(i: CartItem, currency: String, rates: RateProvider): CartLine {
        val (base, off) = priced(i, rates) ?: return CartLine(i, null, 0, null, null, emptyMap())
        val (g, n) = split(base - off, i.withVat, i.rate)
        val gross = Trips.toCur(g, i.currency, currency, rates) ?: return CartLine(i, null, 0, null, null, emptyMap())
        val full = Trips.toCur(split(base, i.withVat, i.rate).first, i.currency, currency, rates) ?: gross
        val (sh, over) = shares(gross, i, currency, rates)
        return CartLine(i, gross, full - gross, gross, if (i.currency == currency) n else split(gross, true, i.rate).second, sh, over)
    }

    fun totals(c: ShoppingCart, rates: RateProvider): CartTotals {
        var lines = c.items.map { line(it, c.currency, rates) }
        val missing = lines.filter { it.gross == null }.map { it.item.currency }.distinct().toMutableList()
        val subtotal = lines.sumOf { it.gross ?: 0L }
        val off = when (c.discount?.kind) {
            DiscountKind.PERCENT -> part(subtotal, c.discount.value, FULL)
            DiscountKind.AMOUNT -> Trips.toCur(c.discount.value, c.discount.currency.ifBlank { c.currency }, c.currency, rates) ?: 0L.also { missing += c.discount.currency }
            else -> 0L
        }.coerceIn(0, subtotal)
        if (off > 0) {
            val f = allocate(subtotal - off, lines.map { it.gross ?: 0L })
            lines = lines.mapIndexed { i, l ->
                if (l.gross == null) l else shares(f[i], l.item, c.currency, rates).let { (sh, over) -> l.copy(final = f[i], net = split(f[i], true, l.item.rate).second, shares = sh, over = over) }
            }
        }
        val ok = lines.filter { it.final != null }
        val vat = ok.groupBy { it.item.rate }.map { (r, l) -> CartVat(r, l.sumOf { it.net!! }, l.sumOf { it.vat!! }) }.sortedByDescending { it.rate }
        val people = LinkedHashMap<Int, Long>()
        for (l in ok) for ((k, v) in l.shares) people[k] = (people[k] ?: 0) + v
        return CartTotals(lines, subtotal, subtotal - off, ok.sumOf { it.net!! }, vat, people, missing.distinct())
    }

    /** Postupně utratí vybrané poukazy, dokud není nákup zaplacený. Poukaz bez kurzu nebo bez hodnoty se přeskočí. */
    fun useVouchers(total: Long, currency: String, picked: List<Voucher>, rates: RateProvider): List<VoucherUse> {
        var left = total
        return picked.mapNotNull { v ->
            val own = v.remaining ?: return@mapNotNull null
            val have = Trips.toCur(own, v.currency, currency, rates) ?: return@mapNotNull null
            val use = minOf(have, left)
            if (use <= 0) return@mapNotNull null
            left -= use
            VoucherUse(v, use, if (use == have) own else (Trips.toCur(use, currency, v.currency, rates) ?: own).coerceIn(0, own))
        }
    }

    /**
     * Řádky pohybu v měně účtu; dohromady dají přesně [accountTotal] − [voucherTotal]. Položka pro víc dlužníků se rozdělí
     * na víc řádků i s poměrným množstvím, aby jednotková cena seděla. Slevy jsou už v cenách, poukazy jsou záporné řádky.
     * [debtors] = klíč osoby → id osoby, které se zapíše dluh.
     */
    fun transactionItems(t: CartTotals, accountTotal: Long, debtors: Map<Int, Long>, vouchers: List<VoucherUse> = emptyList(), voucherTotal: Long = 0): List<TransactionItem> {
        val amounts = allocate(accountTotal, t.lines.map { it.final ?: 0L })
        val out = mutableListOf<TransactionItem>()
        t.lines.forEachIndexed { i, l ->
            val total = amounts[i]
            val name = l.item.name.ifBlank { "Položka ${i + 1}" }
            val qty = if (l.item.unit == CartUnit.KS) l.item.quantity.toDouble() else l.item.quantity / 1000.0
            val keys = l.shares.keys.toList()
            val parts = keys.zip(allocate(total, keys.map { l.shares.getValue(it) }))
            // víc jmen v košíku může patřit stejné osobě
            val owed = parts.filter { it.first in debtors && it.second > 0 }.groupBy({ debtors.getValue(it.first) }, { it.second }).mapValues { it.value.sum() }
            fun row(amount: Long, person: Long?, part: Long?) {
                val q = if (amount == total) qty.takeIf { l.item.unit != CartUnit.KS || it > 1 } else kotlin.math.round(qty * 1000 * amount / total) / 1000
                out += TransactionItem(transactionId = 0, name = name, amount = amount, quantity = q, unit = if (q != null) l.item.unit.big else null,
                    personId = person, personAmount = part, sortOrder = out.size)
            }
            if (owed.size <= 1) {
                val o = owed.entries.firstOrNull()
                row(total, o?.key, o?.value?.takeIf { it != total })
            } else {
                val mine = total - owed.values.sum()
                if (mine > 0) row(mine, null, null)
                owed.forEach { (p, v) -> row(v, p, null) }
            }
        }
        allocate(voucherTotal, vouchers.map { it.amount }).forEachIndexed { i, v ->
            if (v > 0) out += TransactionItem(transactionId = 0, name = "Poukaz ${vouchers[i].voucher.name}", amount = -v, sortOrder = out.size)
        }
        return out
    }

    /** „3“, „250 g“, „1,25 kg“. */
    fun quantityText(i: CartItem, dc: Boolean): String = when {
        i.unit == CartUnit.KS -> i.quantity.toString()
        i.quantity < 1000 -> "${i.quantity} ${i.unit.small}"
        else -> ItemNames.formatQty(i.quantity / 1000.0, i.unit.big, dc)
    }

    /** „250“, „250 g“, „1,2 kg“ → množství v kusech, g nebo ml; null = nejde. */
    fun parseQuantity(s: String, unit: CartUnit): Int? {
        val (q, u) = ItemNames.parseQty(s) ?: return null
        if (q == null) return null
        val v = when (u) { null -> q; "kg" -> if (unit.big == "kg") q * 1000 else return null; "l" -> if (unit == CartUnit.L) q * 1000 else return null; unit.small -> q; else -> return null }
        return kotlin.math.round(v).toInt().takeIf { it in 1..1_000_000 && (unit != CartUnit.KS || it.toDouble() == v) }
    }

    /** „21 %“, „5,5 %“. */
    fun rateText(rate: Int, dc: Boolean): String =
        decimal(rate.toLong(), 2).dStripZeros().dPlain().let { if (dc) it.replace('.', ',') else it } + " %"

    /** „12,5“ → 1250; null = není to sazba 0–100 %. */
    fun parseRate(s: String): Int? {
        val t = s.trim().removeSuffix("%").trim().replace(',', '.')
        if (!Regex("""\d{1,3}(\.\d{1,2})?""").matches(t)) return null
        return decimal(t).dMovePointRight(2).dToInt().takeIf { it in 0..10_000 }
    }

    /** „2+1“ – díly v pořadí lidí; pevné podíly jako „30 %“ nebo „50,00 Kč“. */
    fun ratio(i: CartItem, dc: Boolean): String =
        (i.shares.filterValues { it > 0 }.mapValues { it.value.toString() } + i.fixed.mapValues { it.value.text(dc) }).entries.sortedBy { it.key }.joinToString(if (i.fixed.isEmpty()) "+" else " + ") { it.value }

    /** Kolik procent ze zůstatku nákup vezme; null = na účtu nic není. */
    fun percent(total: Long, balance: Long): Double? = if (balance <= 0) null else total * 100.0 / balance

    /** Cena z rozepsaného výrazu v poli; [base] = kontext kalkulačky (kurzy, @id). */
    fun draftPrice(expr: String, currency: String, base: CalcContext): DraftPrice {
        val e = expr.trim().trimEnd('+', '−', '-', '×', '*', '÷', '/', '(', ' ')
        if (e.isBlank()) return DraftPrice(null, currency, null)
        // „(50 + 20“ během psaní: závorky se dopočítají
        val closed = e + ")".repeat((e.count { it == '(' } - e.count { it == ')' }).coerceAtLeast(0))
        return try {
            val v = Calc.evaluateExpression(closed, base.copy(defaultCurrency = currency, relativePercent = true)) ?: return DraftPrice(null, currency, null)
            val cur = v.currency ?: currency
            DraftPrice(Money.toMinor(v.amount, cur), cur, null)
        } catch (x: CalcException) {
            DraftPrice(null, currency, x.message)
        } catch (x: ArithmeticException) {
            DraftPrice(null, currency, "Číslo je příliš velké")
        }
    }

    fun percentText(p: Double, dc: Boolean): String =
        if (p > 0 && p < 0.1) "méně než 0${if (dc) "," else "."}1 %" else kotlin.math.round(p * 10).toLong().let { "${it / 10}${if (dc) "," else "."}${it % 10} %" }
}
