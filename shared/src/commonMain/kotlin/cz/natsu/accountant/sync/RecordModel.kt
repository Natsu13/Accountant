package cz.natsu.accountant.sync

import cz.natsu.accountant.data.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.*

/**
 * Data ze synchronizovaných záznamů (bez databáze) jako entity aplikace – pro web.
 * Pole záznamu jsou sloupce tabulky (viz RecordCodec): odkazy jako uid, Boolean jako 1/0,
 * seznamy a mapy jako JSON text (Room TypeConverters). Místo lokálních id dostane každé uid
 * stálé číslo v rámci modelu ([idOf] / [uidOf]).
 */
class RecordModel {
    private val ids = HashMap<String, Long>()
    private val uids = HashMap<Long, String>()
    private val rows = LinkedHashMap<String, LinkedHashMap<String, Any>>()

    private fun key(table: String, uid: String) = "$table/$uid"

    /** Číslo pro uid (stejné uid = stejné číslo po celou dobu modelu). */
    fun idOf(table: String, uid: String): Long = ids.getOrPut(key(table, uid)) {
        (ids.size + 1L).also { uids[it] = uid }
    }
    fun uidOf(id: Long): String? = uids[id]
    fun idOrNull(table: String, uid: String?): Long? = uid?.let { ids[key(table, it)] }

    /** Vloží nebo nahradí záznam; [fields] = objekt `f` ze záznamu. Neznámá tabulka se ignoruje. */
    fun put(table: String, uid: String, fields: JsonObject) {
        val entity = decode(table, uid, fields) ?: return
        rows.getOrPut(table) { LinkedHashMap() }[uid] = entity
        cache = null
    }

    /** Entita ze záznamu, bez uložení do modelu (např. původní stav při úpravě). */
    fun decode(table: String, uid: String, fields: JsonObject): Any? {
        val ser = SERIALIZERS[table] ?: return null
        return runCatching { JSON.decodeFromJsonElement(ser, toEntityJson(table, uid, fields, ser)) }.getOrNull()
    }

    /** Načte pole záznamů `[{"c": tabulka, "u": uid, "f": {…}}]`. */
    fun load(records: JsonArray) {
        for (r in records) {
            val o = r.jsonObject
            put(o["c"]!!.jsonPrimitive.content, o["u"]!!.jsonPrimitive.content, o["f"]?.jsonObject ?: continue)
        }
    }

    fun row(table: String, uid: String): Any? = rows[table]?.get(uid)

    fun remove(table: String, uid: String) {
        rows[table]?.remove(uid)
        cache = null
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> all(table: String): List<T> = rows[table]?.values?.toList() as List<T>? ?: emptyList()

    private var cache: FinanceState? = null

    /** Stejný tvar dat, jaký aplikace skládá z databáze (FinanceRepository). */
    val state: FinanceState
        get() = cache ?: run {
            val accounts = all<Account>("accounts").sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }))
            val txs = all<Transaction>("transactions").sortedByDescending { it.timestamp }
            FinanceState(
                loaded = true,
                types = all<AccountType>("account_types").sortedBy { it.sortOrder },
                accounts = accounts,
                transactions = txs,
                categories = all<Category>("categories").sortedBy { it.sortOrder },
                balances = Balances.compute(accounts, txs),
                persons = all("persons"),
                debtItems = all("debt_items"),
                planned = all("planned"),
                plannedExceptions = all("planned_exceptions"),
                priceChanges = all("planned_price_changes"),
                loans = all("loans"),
                loanEvents = all("loan_events"),
            ).also { cache = it }
        }

    /** Opak [decode]: entita → pole záznamu (odkazy jako uid, Boolean 1/0, seznamy a mapy jako JSON text, bez id). */
    @Suppress("UNCHECKED_CAST")
    fun encode(table: String, entity: Any): JsonObject {
        val ser = SERIALIZERS[table] as? KSerializer<Any> ?: return JsonObject(emptyMap())
        val d = ser.descriptor
        val refs = SyncSchema.REFS[table].orEmpty()
        val src = ENCODE.encodeToJsonElement(ser, entity).jsonObject
        val out = LinkedHashMap<String, JsonElement>()
        for ((col, v) in src) {
            if (col == "id") continue
            val i = d.getElementIndex(col)
            if (v is JsonNull) { out[col] = v; continue }
            val target = refs[col]
            if (target != null) {
                out[col] = v.jsonPrimitive.longOrNull?.let { uidOf(it) }?.let(::JsonPrimitive) ?: JsonNull
                continue
            }
            val kind = if (i >= 0) d.getElementDescriptor(i).kind else null
            out[col] = when {
                kind == PrimitiveKind.BOOLEAN -> JsonPrimitive(if (v.jsonPrimitive.boolean) 1 else 0)
                v is JsonObject || v is JsonArray -> JsonPrimitive(v.toString())
                else -> v
            }
        }
        return JsonObject(out)
    }

    private fun toEntityJson(table: String, uid: String, f: JsonObject, ser: KSerializer<*>): JsonObject {
        val d = ser.descriptor
        val refs = SyncSchema.REFS[table].orEmpty()
        val out = LinkedHashMap<String, JsonElement>()
        out["id"] = JsonPrimitive(idOf(table, uid))
        for ((col, v) in f) {
            val i = d.getElementIndex(col)
            if (i < 0 || col == "id") continue
            if (v is JsonNull) { out[col] = v; continue }
            val target = refs[col]
            if (target != null) {
                out[col] = JsonPrimitive(idOf(target, v.jsonPrimitive.content))
                continue
            }
            val kind: SerialKind = d.getElementDescriptor(i).kind
            out[col] = when {
                kind == PrimitiveKind.BOOLEAN -> JsonPrimitive(v.jsonPrimitive.let { p -> p.booleanOrNull ?: (p.longOrNull?.let { it != 0L } ?: (p.content == "1")) })
                (kind == StructureKind.LIST || kind == StructureKind.MAP || kind == StructureKind.CLASS) && v is JsonPrimitive && v.isString ->
                    runCatching { JSON.parseToJsonElement(v.content) }.getOrElse { continue }
                else -> v
            }
        }
        return JsonObject(out)
    }

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
        private val ENCODE = Json { encodeDefaults = true }

        val SERIALIZERS: Map<String, KSerializer<*>> = mapOf(
            "account_types" to AccountType.serializer(),
            "accounts" to Account.serializer(),
            "categories" to Category.serializer(),
            "persons" to Person.serializer(),
            "notes" to Note.serializer(),
            "planned" to PlannedPayment.serializer(),
            "transactions" to Transaction.serializer(),
            "transaction_items" to TransactionItem.serializer(),
            "debt_imports" to DebtImport.serializer(),
            "debt_items" to DebtItem.serializer(),
            "debt_sub_items" to DebtSubItem.serializer(),
            "debt_history" to DebtHistory.serializer(),
            "planned_sub_items" to PlannedSubItem.serializer(),
            "planned_exceptions" to PlannedException.serializer(),
            "planned_price_changes" to PlannedPriceChange.serializer(),
            "goals" to Goal.serializer(),
            "trips" to Trip.serializer(),
            "dashboard_widgets" to DashboardWidget.serializer(),
            "invoice_suppliers" to InvoiceSupplier.serializer(),
            "invoice_series" to InvoiceSeries.serializer(),
            "invoice_clients" to InvoiceClient.serializer(),
            "invoices" to Invoice.serializer(),
            "invoice_items" to InvoiceItem.serializer(),
            "received_docs" to ReceivedDoc.serializer(),
            "loans" to Loan.serializer(),
            "loan_events" to LoanEvent.serializer(),
            "meters" to Meter.serializer(),
            "meter_readings" to MeterReading.serializer(),
            "vouchers" to Voucher.serializer(),
            "price_items" to PriceItem.serializer(),
        )
    }
}
