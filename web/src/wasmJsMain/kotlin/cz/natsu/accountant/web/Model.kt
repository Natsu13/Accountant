package cz.natsu.accountant.web

import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Čtení záznamů trezoru jako objektů aplikace (sloupce viz app/.../data/Entities.kt).

fun Map<String, JsonElement>.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { this[k] !is JsonNull }?.content
fun Map<String, JsonElement>.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
    ?: (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()
fun Map<String, JsonElement>.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.let { p ->
    p.booleanOrNull ?: p.longOrNull?.let { it != 0L }
}

enum class TxKind(val label: String) { EXPENSE("Výdaj"), INCOME("Příjem"), TRANSFER("Převod"), ADJUSTMENT("Oprava zůstatku") }

class Account(val uid: String, val name: String, val currency: String, val color: Int, val initialBalance: Long,
              val inOverview: Boolean, val archived: Boolean, val sortOrder: Int, val group: String)

class Category(val uid: String, val name: String, val parentUid: String?, val color: Int, val income: Boolean, val sortOrder: Int)

class Tx(val uid: String, val kind: TxKind, val accountUid: String?, val toAccountUid: String?, val amount: Long, val toAmount: Long?,
         val categoryUid: String?, val timestamp: Long, val title: String, val note: String, val fields: Map<String, JsonElement>)

class Finance(
    val accounts: List<Account>,
    val categories: List<Category>,
    val txs: List<Tx>,
) {
    val accountByUid = accounts.associateBy { it.uid }
    val categoryByUid = categories.associateBy { it.uid }

    val balances: Map<String, Long> by lazy {
        val m = HashMap<String, Long>()
        for (a in accounts) m[a.uid] = a.initialBalance
        fun add(id: String?, d: Long) { if (id != null && id in m) m[id] = m.getValue(id) + d }
        for (t in txs) when (t.kind) {
            TxKind.EXPENSE -> add(t.accountUid, -t.amount)
            TxKind.INCOME, TxKind.ADJUSTMENT -> add(t.accountUid, t.amount)
            TxKind.TRANSFER -> { add(t.accountUid, -t.amount); add(t.toAccountUid, t.toAmount ?: t.amount) }
        }
        m
    }

    fun categoryPath(uid: String?): String {
        val c = categoryByUid[uid] ?: return ""
        val p = c.parentUid?.let { categoryByUid[it] }
        return if (p != null) "${p.name} › ${c.name}" else c.name
    }

    /** Kategorie daného druhu ve stromu: rodič, pak jeho děti. */
    fun categoryTree(income: Boolean): List<Category> {
        val list = categories.filter { it.income == income }
        val roots = list.filter { it.parentUid == null || it.parentUid !in categoryByUid }.sortedWith(compareBy({ it.sortOrder }, { it.name }))
        return roots.flatMap { r -> listOf(r) + list.filter { it.parentUid == r.uid }.sortedWith(compareBy({ it.sortOrder }, { it.name })) }
    }

    companion object {
        fun from(store: VaultStore): Finance = Finance(
            store.all("accounts").map { r ->
                val f = r.fields
                Account(r.uid, f.str("name") ?: "?", f.str("currency") ?: "CZK", (f.long("color") ?: 0xFF607D8B).toInt(),
                    f.long("initialBalance") ?: 0, f.bool("inOverview") ?: true, f.bool("archived") ?: false,
                    (f.long("sortOrder") ?: 0).toInt(), f.str("groupName") ?: "")
            }.sortedWith(compareBy({ it.sortOrder }, { it.name })),
            store.all("categories").map { r ->
                val f = r.fields
                Category(r.uid, f.str("name") ?: "?", f.str("parentId"), (f.long("color") ?: 0xFF9E9E9E).toInt(),
                    f.str("kind") == "INCOME", (f.long("sortOrder") ?: 0).toInt())
            },
            store.all("transactions").map { r ->
                val f = r.fields
                Tx(r.uid, runCatching { TxKind.valueOf(f.str("kind") ?: "EXPENSE") }.getOrDefault(TxKind.EXPENSE),
                    f.str("accountId"), f.str("toAccountId"), f.long("amount") ?: 0, f.long("toAmount"), f.str("categoryId"),
                    f.long("timestamp") ?: 0, f.str("title") ?: "", f.str("note") ?: "", f)
            }.sortedByDescending { it.timestamp },
        )
    }
}

// ---------- peníze ----------

object Money {
    private val ZERO = setOf("JPY", "KRW", "ISK", "CLP", "VND", "UGX", "PYG", "XAF", "XOF")
    private val THREE = setOf("BHD", "KWD", "OMR", "JOD", "TND", "LYD", "IQD")

    fun digits(currency: String) = when (currency) { in ZERO -> 0; in THREE -> 3; else -> 2 }

    fun symbol(c: String) = when (c) {
        "CZK" -> "Kč"; "EUR" -> "€"; "USD" -> "$"; "GBP" -> "£"; "JPY" -> "¥"; "PLN" -> "zł"; else -> c
    }

    /** 123456 CZK → „1 234,56 Kč“. */
    fun format(minor: Long, currency: String): String {
        val d = digits(currency)
        val neg = minor < 0
        val abs = if (neg) -minor else minor
        var p = 1L; repeat(d) { p *= 10 }
        val int = (abs / p).toString().reversed().chunked(3).joinToString(" ").reversed()
        val frac = if (d > 0) "," + (abs % p).toString().padStart(d, '0') else ""
        return (if (neg) "-" else "") + int + frac + " " + symbol(currency)
    }

    /** Hodnota do pole: bez seskupení, s čárkou, bez zbytečných nul. */
    fun toInput(minor: Long, currency: String): String {
        val d = digits(currency)
        var p = 1L; repeat(d) { p *= 10 }
        val neg = minor < 0
        val abs = if (neg) -minor else minor
        val frac = (abs % p).toString().padStart(d, '0').trimEnd('0')
        return (if (neg) "-" else "") + (abs / p) + (if (frac.isNotEmpty()) ",$frac" else "")
    }

    /** „1 234,5“ → 123450 (v nejmenší jednotce); null = neplatné. */
    fun parse(text: String, currency: String): Long? {
        val t = text.replace(" ", "").replace(" ", "").replace(',', '.')
        if (t.isEmpty()) return null
        val neg = t.startsWith("-")
        val body = t.removePrefix("-").removePrefix("+")
        val parts = body.split('.')
        if (parts.size > 2 || parts.any { p -> p.any { !it.isDigit() } } || parts[0].isEmpty() && parts.getOrNull(1).isNullOrEmpty()) return null
        val d = digits(currency)
        val frac = parts.getOrNull(1).orEmpty()
        if (frac.length > d) return null
        var p = 1L; repeat(d) { p *= 10 }
        val v = (parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null) * p + (frac.padEnd(d, '0').ifEmpty { "0" }.toLong())
        return if (neg) -v else v
    }
}

// ---------- nové záznamy ----------

/** Náhodné UUID v4 (stejný tvar jako v aplikaci). */
fun newUid(): String {
    val b = CryptoV1.randomBytes(16)
    b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
    b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
    val h = b.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
}

private val DIACRITICS = mapOf(
    'á' to 'a', 'č' to 'c', 'ď' to 'd', 'é' to 'e', 'ě' to 'e', 'í' to 'i', 'ň' to 'n', 'ó' to 'o', 'ř' to 'r',
    'š' to 's', 'ť' to 't', 'ú' to 'u', 'ů' to 'u', 'ý' to 'y', 'ž' to 'z', 'ä' to 'a', 'ö' to 'o', 'ü' to 'u', 'ľ' to 'l', 'ĺ' to 'l',
)

/**
 * ID pohybu pro kalkulačku (jako Aliases.slug v aplikaci). Musí být unikátní napříč účty, pohyby, osobami a plány;
 * náhodná přípona z webu brání srážce s aliasem, který mezitím vznikl v telefonu.
 */
fun newAlias(title: String, store: VaultStore): String {
    val ascii = title.lowercase().map { DIACRITICS[it] ?: it }.joinToString("")
    val base = ascii.replace(Regex("[^a-z0-9]+"), "_").trim('_').take(18).trimEnd('_').ifEmpty { "pohyb" }
    val taken = listOf("accounts", "transactions", "persons", "planned").flatMap { c -> store.all(c).mapNotNull { it.fields.str("alias") } }.toSet()
    while (true) {
        val a = base + "_" + CryptoV1.randomBytes(2).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        if (a !in taken) return a
    }
}
