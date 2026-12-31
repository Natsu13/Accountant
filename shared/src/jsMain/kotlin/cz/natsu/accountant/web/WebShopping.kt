@file:OptIn(ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.bank.BankNotices
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.nowMillis
import cz.natsu.accountant.time.toEpochDay
import cz.natsu.accountant.time.todayDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.math.abs

/**
 * Rozdělaný nákup na webu. Účet, osoby a poukazy jsou tu podle uid (čísla řádků si web při každém načtení přiděluje znovu),
 * proto [ShoppingCart.accountId], [CartPerson.personId] a [ShoppingCart.vouchers] zůstávají prázdné.
 */
@Serializable
internal data class WebShop(
    val cart: ShoppingCart = ShoppingCart(),
    val account: String = "",
    val persons: Map<Int, String> = emptyMap(),
    val vouchers: List<String> = emptyList(),
    /** Naposledy zaplacené ceny a limit; seznam je ve sdíleném záznamu. */
    val data: ShoppingData = ShoppingData(),
)

/**
 * Nákupní kalkulačka pro web nad stejnými výpočty jako ShoppingScreen v aplikaci. Stav si drží web jako JSON ([WebShop]);
 * jednoduchá pole mění přímo, všechno ostatní přes [act]. [list] = pole sdíleného záznamu nákupního seznamu.
 */
@JsExport
class ShoppingCalc(private val model: WebModel, private val vatEdits: String, private val ctx: JsCalcContext, private val home: String) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val vat = VatEdits.parse(vatEdits).book()
    private val calc = ctx.toCtx()
    private val rates = calc.rates
    private val dc = ctx.decimalComma
    private val fin get() = model.m.state

    private fun parse(s: String) = json.decodeFromString(WebShop.serializer(), s)
    private fun encode(s: WebShop) = json.encodeToString(WebShop.serializer(), s)
    private fun account(uid: String) = model.m.idOrNull("accounts", uid)?.let { fin.accountById[it] }
    private fun money(v: Long, cur: String) = Money.format(v, cur, dc)
    private fun conv(v: Long, from: String, to: String) = Trips.toCur(v, from, to, rates)
    private fun vouchers() = model.m.all<Voucher>("vouchers").filter { Vouchers.active(it, todayDate()) && it.remaining != null }
    private fun uses(s: WebShop, total: Long): List<VoucherUse> {
        val all = vouchers()
        return Shopping.useVouchers(total, s.cart.currency, s.vouchers.mapNotNull { u -> all.firstOrNull { model.m.uidOf(it.id) == u } }, rates)
    }
    private fun draftItem(d: CartItem) = Shopping.draftPrice(d.expression, d.currency, calc)

    /** Uložený stav (null = poprvé); účet, který už není, nahradí první. Null = žádný účet. */
    fun load(saved: String?): String? {
        val open = fin.accounts.filter { !it.archived }
        val old = saved?.let { runCatching { parse(it) }.getOrNull() }
        val a = open.firstOrNull { model.m.uidOf(it.id) == old?.account } ?: open.firstOrNull { it.inOverview } ?: open.firstOrNull() ?: return null
        val uid = model.m.uidOf(a.id) ?: return null
        return encode(old?.copy(account = uid) ?: WebShop(ShoppingCart().withCurrency(a.currency, vat), uid))
    }

    /** Změna stavu: [state, pole seznamu nebo null]. */
    fun act(state: String, list: String, type: String, arg: String): Array<String?> {
        val s = parse(state); val c = s.cart
        val l = ShoppingWeb.list(list)
        fun out(n: ShoppingCart, x: WebShop = s, nl: ShoppingData? = null) = arrayOf(encode(x.copy(cart = n)), nl?.let { with(ShoppingWeb) { it.out() } })
        return when (type) {
            "account" -> account(arg).let { a -> out(if (a == null) c else c.withCurrency(a.currency, vat), s.copy(account = arg)) }
            "currency" -> out(c.withCurrency(arg, vat))
            "country", "countryAll" -> out(vat.of(arg)?.let { c.withCountry(it, type == "countryAll", vat) } ?: c)
            "commit" -> {
                val p = draftItem(c.draft); val m = p.minor ?: return out(c)
                val item = c.draft.copy(price = m, currency = p.currency, name = c.draft.name.trim())
                out(c.commitDraft(m, p.currency, vat), s.copy(data = s.data.remember(item, todayDate().toEpochDay())), l.bought(item))
            }
            "edit" -> out(if (c.draft.id == arg.toInt()) c.cancelEdit(vat) else c.edit(arg.toInt()))
            "cancel" -> out(c.cancelEdit(vat))
            "remove" -> c.items.firstOrNull { it.id == arg.toInt() }.let { i -> out(c.remove(arg.toInt(), vat), nl = i?.let(l::unbought)) }
            // po zápisu na účet zůstanou věci na seznamu odškrtnuté, vymazání je vrátí
            "saved" -> out(c.cleared(vat), s.copy(persons = emptyMap(), vouchers = emptyList()))
            "clear" -> out(c.cleared(vat), s.copy(persons = emptyMap(), vouchers = emptyList()), c.items.fold(l) { d, i -> d.unbought(i) })
            "known" -> out((s.data.byCode(c.draft.code) ?: s.data.byName(c.draft.name))?.let { c.copy(draft = s.data.fill(c.draft, it, dc, price = true)) } ?: c)
            "code" -> c.draft.copy(code = arg.trim()).let { d -> out(c.copy(draft = s.data.byCode(d.code)?.let { s.data.fill(d, it, dc) } ?: d)) }
            "start" -> out(l.list.firstOrNull { it.id == arg.toInt() }?.let { e -> c.copy(draft = s.data.start(e, if (c.draft.id > 0) c.cancelEdit(vat).draft else c.nextDraft(), dc)) } ?: c)
            "person" -> addPerson(s, null, arg)
            "personUid" -> addPerson(s, arg, (model.m.row("persons", arg) as? Person)?.name ?: return out(c))
            else -> out(c)
        }
    }

    /** Přidá člověka k rozdělení; jméno známé osoby se spojí s ní. */
    private fun addPerson(s: WebShop, uid: String?, name: String): Array<String?> {
        val known = uid ?: fin.persons.firstOrNull { !it.archived && it.name.equals(name.trim(), true) }?.let { model.m.uidOf(it.id) }
        val old = s.persons.entries.firstOrNull { it.value == known && known != null }?.key
        val (c, key) = if (old != null) s.cart to old else s.cart.addPerson(name, null)
        val shares = c.draft.shares.ifEmpty { if (ShoppingCart.ME in c.draft.fixed) emptyMap() else mapOf(ShoppingCart.ME to 1) }
        return arrayOf(encode(s.copy(cart = c.copy(draft = c.draft.copy(shares = shares + (key to 1))), persons = if (known != null) s.persons + (key to known) else s.persons)), null)
    }

    private fun limit(s: WebShop, dailyUids: Array<String>, skipGoals: Boolean, reserve: Double): Long? {
        val a = account(s.account)
        val daily = if (s.data.limit.kind == LimitKind.DAILY) model.daily(dailyUids, skipGoals, ctx, home, reserve).left else null
        return s.data.limit.amount(s.cart.currency, a?.let { fin.balance(it.id) } ?: 0, a?.currency ?: home, daily, home, rates)
    }

    /** Všechno, co obrazovka ukazuje. [dailyUids], [skipGoals], [reserve] = nastavení „Dnes utratit“ pro limit podle dne. */
    fun view(state: String, list: String, dailyUids: Array<String>, skipGoals: Boolean, reserve: Double): String {
        val s = parse(state); val c = s.cart; val d = c.draft
        val a = account(s.account)
        val cur = c.currency; val acc = a?.currency ?: cur
        val t = Shopping.totals(c, rates)
        val uses = uses(s, t.total)
        val pay = t.total - uses.sumOf { it.amount }
        val p = draftItem(d)
        val line = p.minor?.let { Shopping.line(d.copy(price = it, currency = p.currency), cur, rates) }
        val valid = (p.minor ?: 0) > 0 && line?.gross != null && !line.over
        val balance = a?.let { fin.balance(it.id) } ?: 0
        val cost = conv(pay, cur, acc)
        val left = cost?.let { balance - it }
        val percent = cost?.let { Shopping.percent(it, balance) }
        val next = if (d.id > 0) null else line?.gross?.let { conv(it, cur, acc) }?.let { Shopping.percent(it, balance) }
        fun alt(v: Long, from: String) = if (!c.showDefault || from == home) null else conv(v, from, home)?.let { "≈ " + money(it, home) }
        val shop = ShoppingWeb.list(list)
        return buildJsonObject {
            put("foreign", cur != home || acc != home)
            put("payLabel", if (pay != t.total) "Zaplatíš po poukazu" else "Nákup stojí"); put("pay", money(pay, cur)); put("payAlt", alt(pay, cur))
            put("over", left != null && left < 0); put("left", left?.let { money(abs(it), acc) } ?: "chybí kurz"); put("leftAlt", left?.let { alt(abs(it), acc) })
            put("balance", money(balance, acc)); put("percent", percent?.let { Shopping.percentText(it, dc) + " z účtu" } ?: if (balance <= 0) "na účtu nic není" else "")
            put("part", (percent ?: if ((cost ?: 0) > 0) 100.0 else 0.0).coerceIn(0.0, 100.0)); put("next", (next ?: 0.0).coerceIn(0.0, 100.0))
            limit(s, dailyUids, skipGoals, reserve)?.let { max ->
                val now = s.data.limit.state(max, pay); val then = s.data.limit.state(max, if (d.id > 0) pay else pay + (line?.gross ?: 0))
                put("limitState", maxOf(now, then).name)
                put("limit", when {
                    now == LimitState.OVER -> "Limit ${money(max, cur)} překročen o ${money(pay - max, cur)}"
                    then == LimitState.OVER -> "S touhle položkou překročíš limit ${money(max, cur)}"
                    now == LimitState.NEAR -> "Blížíš se limitu, zbývá ${money(max - pay, cur)}"
                    else -> "Do limitu ${money(max, cur)} zbývá ${money(max - pay, cur)}"
                })
            }
            put("missing", t.missing.joinToString())
            val country = vat.of(c.country)
            put("flag", country?.flag ?: ""); put("rates", JsonArray(country?.rates.orEmpty().map { r -> JsonArray(listOf(JsonPrimitive(r), JsonPrimitive(Shopping.rateText(r, dc)))) }))
            put("rateText", Shopping.rateText(d.rate, dc))
            // rozepsaná položka
            put("bad", p.error != null || (p.minor ?: 1) <= 0 || line?.over == true)
            put("info", when {
                p.error != null -> p.error
                p.minor == null -> "Cena ${d.unit.priceLabel}, jde i 50 − 20 %"
                line?.over == true -> "Podíly lidí jsou vyšší než cena"
                p.minor <= 0 -> "Cena musí být větší než nula"
                line?.gross == null -> "Chybí kurz pro ${p.currency}"
                else -> {
                    val (g, n) = Shopping.split(p.minor, d.withVat, d.rate)
                    "= ${money(p.minor, p.currency)}${if (d.unit == CartUnit.KS) "" else " " + d.unit.priceLabel} · " + if (d.withVat) "bez DPH ${money(n, p.currency)}" else "s DPH ${money(g, p.currency)}"
                }
            })
            put("valid", valid); put("draftText", line?.gross?.let { money(it, cur) }); put("priceMinor", p.minor?.toDouble()); put("priceCurrency", p.currency)
            put("unsaved", valid && c.items.none { it == d })
            put("quantity", Shopping.quantityText(d, dc)); put("units", JsonArray(CartUnit.entries.map { u -> JsonArray(listOf(u.name, u.label, u.small).map(::JsonPrimitive)) }))
            put("discount", d.discount?.text(dc)?.removePrefix("−")); put("cartDiscount", c.discount?.text(dc)?.removePrefix("−"))
            put("ratio", if (d.split) Shopping.ratio(d, dc) else null)
            (s.data.byCode(d.code) ?: s.data.byName(d.name))?.let { k ->
                val per = when (k.unit) { CartUnit.KS -> ""; CartUnit.G100 -> "/100 g"; else -> "/" + k.unit.big }
                put("known", "Naposledy ${money(k.price, k.currency)}$per · ${Loans.date(k.day)}")
            }
            val shares = d.shares.ifEmpty { if (ShoppingCart.ME in d.fixed) emptyMap() else mapOf(ShoppingCart.ME to 1) }
            put("people", JsonArray((listOf(CartPerson(ShoppingCart.ME, "Já")) + c.people).map { x ->
                buildJsonObject {
                    val f = d.fixed[x.key]; val part = line?.shares?.get(x.key) ?: 0
                    put("key", x.key); put("name", x.name); put("uid", s.persons[x.key]); put("color", (s.persons[x.key]?.let { model.m.row("persons", it) } as? Person)?.color)
                    put("share", shares[x.key] ?: 0); put("fixed", f?.text(dc)); put("part", if (line?.gross == null) "" else money(part, cur))
                    put("total", (t.people[x.key] ?: 0L).toDouble()); put("totalText", money(t.people[x.key] ?: 0, cur))
                }
            }))
            // účtenka
            put("lines", JsonArray(t.lines.mapIndexed { i, l ->
                val it = l.item
                buildJsonObject {
                    put("id", it.id); put("name", it.name.ifBlank { "Položka ${i + 1}" }); put("amount", l.gross?.let { g -> money(g, cur) } ?: "chybí kurz"); put("alt", l.gross?.let { g -> alt(g, cur) })
                    val many = it.quantity > 1 || it.unit != CartUnit.KS
                    val per = when (it.unit) { CartUnit.KS -> ""; CartUnit.G100 -> "/100 g"; else -> "/" + it.unit.big }
                    val each = (if (many) "${Shopping.quantityText(it, dc)} × " else "") +
                        if (many || it.discount != null || it.currency != cur || !it.withVat) money(it.price, it.currency) + per + (if (it.withVat) "" else " bez DPH") + " · " else ""
                    put("detail", each + "DPH ${Shopping.rateText(it.rate, dc)}")
                    put("discount", it.discount?.let { x -> "Sleva ${x.text(dc).removePrefix("−")}" + if (l.discount > 0) " · ušetříš ${money(l.discount, cur)}" else "" })
                    put("over", l.over); put("split", if (it.split) Shopping.ratio(it, dc) + " → " + l.shares.entries.joinToString(" · ") { (k, v) -> "${c.personName(k)} ${money(v, cur)}" } else null)
                    put("code", it.code)
                }
            }))
            put("rows", JsonArray(buildList {
                fun row(a: String, b: String, kind: String = "") = add(JsonArray(listOf(a, b, kind).map(::JsonPrimitive)))
                c.discount?.let { x -> row("Mezisoučet", money(t.subtotal, cur)); row("Sleva na nákup" + if (x.kind == DiscountKind.PERCENT) " ${x.text(dc).removePrefix("−")}" else "", money(-t.discount, cur)) }
                row("Bez DPH", money(t.net, cur))
                t.vat.filter { it.rate > 0 }.forEach { row("DPH ${Shopping.rateText(it.rate, dc)}", money(it.vat, cur)) }
                row("CELKEM", money(t.total, cur), "b")
                alt(t.total, cur)?.let { row("", it) }
                if (uses.isNotEmpty()) { uses.forEach { u -> row("Poukaz ${u.voucher.name}", money(-u.amount, cur)) }; row("K ÚHRADĚ", money(pay, cur), "b") }
                if (t.people.keys.any { it != ShoppingCart.ME }) t.people.entries.sortedBy { it.key }.forEachIndexed { i, (k, v) -> row(c.personName(k), money(v, cur), if (i == 0) "line" else "") }
            }))
            val used = uses.associateBy { model.m.uidOf(it.voucher.id) }
            put("vouchers", JsonArray(vouchers().map { v ->
                val uid = model.m.uidOf(v.id)
                buildJsonObject { put("uid", uid); put("name", v.name); put("value", Vouchers.value(v, dc)); put("on", uid in s.vouchers); put("ok", conv(100, v.currency, cur) != null); put("use", used[uid]?.let { "použije se ${money(it.amount, cur)}" }) }
            }))
            val saved = t.discount + t.lines.sumOf { it.discount }
            put("saved", if (saved > 0) money(saved, cur) else null)
            put("problem", when { t.missing.isNotEmpty() -> "Chybí kurz pro ${t.missing.joinToString()}."; cost == null -> "Chybí kurz mezi $cur a $acc."; a == null -> "Vyber účet"; else -> null })
            put("canSave", cost != null && (cost > 0 || uses.isNotEmpty()) && t.missing.isEmpty() && c.items.isNotEmpty() && a != null)
            put("costText", if (cost != null && cur != acc) "≈ ${money(cost, acc)} z účtu" else null)
            put("list", JsonArray(shop.list.sortedBy { it.done }.map { e ->
                buildJsonObject {
                    put("id", e.id); put("name", e.name); put("done", e.done)
                    put("quantity", Shopping.quantityText(CartItem(quantity = e.quantity, unit = e.unit), dc).let { if (e.unit == CartUnit.KS) "$it ks" else it } + (s.data.price(e, cur, rates)?.let { " · naposledy ${money(it, cur)}" } ?: ""))
                }
            }))
            val (sum, unknown) = s.data.copy(list = shop.list).estimate(cur, rates)
            put("estimate", if (sum > 0) "Odhad zbytku ${money(sum, cur)}" + if (unknown > 0) ", bez ceny: $unknown" else "" else null)
        }.toString()
    }

    /** Částka limitu pro náhled v okně nastavení; [limit] = JSON [ShopLimit]. */
    fun limitPreview(state: String, limit: String, dailyUids: Array<String>, skipGoals: Boolean, reserve: Double): String? = parse(state).let { s ->
        limit(s.copy(data = s.data.copy(limit = json.decodeFromString(ShopLimit.serializer(), limit))), dailyUids, skipGoals, reserve)?.let { money(it, s.cart.currency) }
    }

    fun countries(query: String): String = JsonArray(vat.search(query).map { c -> JsonArray(listOf(c.code, "${c.flag} ${c.name}".trim(), c.rates.joinToString(" · ") { Shopping.rateText(it, dc) }).map(::JsonPrimitive)) }).toString()
    fun parseQuantity(text: String, unit: String): Int? = Shopping.parseQuantity(text, CartUnit.valueOf(unit))
    fun quantityText(quantity: Int, unit: String): String = Shopping.quantityText(CartItem(quantity = quantity, unit = CartUnit.valueOf(unit)), dc)
    /** Částka v poli okna, i nedopsaná: „50 − 20 %“ = 40. */
    fun price(text: String, currency: String): Double? = Shopping.draftPrice(text, currency, calc).let { p -> p.minor?.let { conv(it, p.currency, currency) }?.toDouble() }
    /** Sazba DPH z ceny s DPH a bez DPH. */
    fun rateOf(state: String, gross: Double, net: Double): Int? = Shopping.rateOf(gross.toLong(), net.toLong(), vat.of(parse(state).cart.country)?.rates.orEmpty())?.takeIf { it <= 10_000 }

    /** Platba, kterou už telefon zapsal z oznámení banky a ještě nemá položky: {uid, text}. */
    fun bankPayment(state: String): String? {
        val s = parse(state); val a = account(s.account) ?: return null
        val t = Shopping.totals(s.cart, rates); val pay = t.total - uses(s, t.total).sumOf { it.amount }
        val cost = conv(pay, s.cart.currency, a.currency)?.takeIf { it > 0 } ?: return null
        val filled = model.m.all<TransactionItem>("transaction_items").map { it.transactionId }.toSet()
        val x = BankNotices.matchRecorded(cost, if (s.cart.currency != a.currency) ForeignAmount(pay, s.cart.currency) else null, a.id, nowMillis(), fin.transactions).firstOrNull { it.id !in filled } ?: return null
        return buildJsonObject { put("uid", model.m.uidOf(x.id)); put("text", "${x.title} · ${money(x.amount, a.currency)}") }.toString()
    }

    /**
     * Co zapsat na účet: {amount, expression, foreignAmount, foreignCurrency, foreignEstimate, note, items, vouchers: [[uid, zbývá]]}.
     * [debtors] = JSON {klíč osoby: uid}; [bankUid] = platba z banky, její částka platí (cena z obchodu zůstane v cizí měně).
     */
    fun record(state: String, debtors: String, bankUid: String?): String? {
        val s = parse(state); val c = s.cart; val a = account(s.account) ?: return null
        val t = Shopping.totals(c, rates).also { if (it.missing.isNotEmpty()) return null }
        val uses = uses(s, t.total)
        val pay = t.total - uses.sumOf { it.amount }
        val full = conv(t.total, c.currency, a.currency) ?: return null
        val cost = conv(pay, c.currency, a.currency) ?: return null
        val bank = bankUid?.let { model.m.row("transactions", it) as? Transaction }
        val owed = Json.parseToJsonElement(debtors).jsonObject.map { (k, v) -> k.toInt() to v.jsonPrimitive.content }.toMap()
        val ids = owed.values.distinct()
        val amount = bank?.amount ?: cost
        val total = if (amount == cost) full else kotlin.math.round(full.toDouble() * amount / cost).toLong()
        val items = Shopping.transactionItems(t, total, owed.mapValues { ids.indexOf(it.value).toLong() }, uses, total - amount)
        val foreign = c.currency != a.currency
        return buildJsonObject {
            put("amount", amount.toDouble()); put("expression", Money.toInput(amount, a.currency, dc))
            put("foreignAmount", if (foreign) pay.toDouble() else null); put("foreignCurrency", if (foreign) c.currency else null)
            put("foreignEstimate", if (foreign && (bank == null || bank.foreignEstimate)) 1 else 0)
            put("note", buildList {
                val others = c.people.filter { it.key !in owed && (t.people[it.key] ?: 0) > 0 }
                if (others.isNotEmpty()) add("Rozdělení bez dluhu: " + others.joinToString { "${it.name} ${money(t.people[it.key]!!, c.currency)}" })
                c.items.forEachIndexed { i, x -> if (x.code.isNotBlank()) add("${x.name.ifBlank { "Položka ${i + 1}" }}: ${x.code}") }
            }.joinToString("\n"))
            put("items", JsonArray(items.map { i ->
                buildJsonObject {
                    put("name", i.name); put("amount", i.amount.toDouble()); put("quantity", i.quantity); put("unit", i.unit); put("sortOrder", i.sortOrder)
                    put("personId", i.personId?.let { ids[it.toInt()] }); put("personAmount", i.personAmount?.toDouble())
                }
            }))
            put("vouchers", JsonArray(uses.map { u -> JsonArray(listOf(JsonPrimitive(model.m.uidOf(u.voucher.id)), JsonPrimitive((u.voucher.remaining!! - u.own).toDouble()))) }))
        }.toString()
    }

    /** QR platba na podíl člověka: {text, amount, account}; null = žádný účet nemá číslo účtu nebo chybí kurz. */
    fun shareQr(state: String, key: Int, title: String): String? {
        val s = parse(state)
        val options = fin.accounts.filter { !it.archived }.mapNotNull { a -> PaymentAccounts.of(a, fin.typeById[a.typeId])?.takeIf { it.iban.isNotBlank() }?.let { a to it } }
        val own = account(s.account)
        val (a, info) = options.firstOrNull { it.first.id == own?.id } ?: options.firstOrNull { it.first.currency == s.cart.currency } ?: options.firstOrNull() ?: return null
        val v = conv(Shopping.totals(s.cart, rates).people[key] ?: return null, s.cart.currency, a.currency) ?: return null
        return buildJsonObject {
            put("text", Spayd.build(info.iban, info.swift, v, a.currency, message = "$title - ${s.cart.personName(key)}")); put("amount", money(v, a.currency)); put("account", a.name)
        }.toString()
    }
}
