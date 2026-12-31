package cz.natsu.accountant.web

import cz.natsu.accountant.sync.RecordModel
import cz.natsu.accountant.sync.SyncSchema
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.*

/**
 * Data zálohy ve tvaru aplikace (data.json v BackupManager.exportZip): tabulky jako pole entit s čísly místo uid.
 * Odkaz na neexistující řádek → null (jinak by obnova v aplikaci narazila na cizí klíč). Výběr účtů v dlaždicích
 * a kalendáři se převádí z `uids:` na `ids:`.
 */
internal object WebBackup {
    /** Kolekce synchronizace → pole zálohy (Backup v aplikaci). */
    val KEYS = listOf(
        "account_types" to "accountTypes", "accounts" to "accounts", "categories" to "categories", "persons" to "persons",
        "notes" to "notes", "planned" to "planned", "transactions" to "transactions", "transaction_items" to "transactionItems",
        "debt_imports" to "debtImports", "debt_items" to "debtItems", "debt_sub_items" to "debtSubItems", "debt_history" to "debtHistory",
        "planned_sub_items" to "plannedSubItems", "planned_exceptions" to "plannedExceptions", "planned_price_changes" to "priceChanges",
        "goals" to "goals", "trips" to "trips", "dashboard_widgets" to "dashboard",
        "invoice_suppliers" to "invoiceSuppliers", "invoice_series" to "invoiceSeries",
        "invoice_clients" to "invoiceClients", "invoices" to "invoices", "invoice_items" to "invoiceItems", "received_docs" to "receivedDocs",
        "loans" to "loans", "loan_events" to "loanEvents", "meters" to "meters", "meter_readings" to "meterReadings", "vouchers" to "vouchers", "price_items" to "priceItems",
    )
    private val WIDGET_REFS = mapOf("accountId" to "accounts", "noteId" to "notes", "personId" to "persons", "tripId" to "trips")
    private val JSON = Json { encodeDefaults = true }

    @Suppress("UNCHECKED_CAST")
    fun build(m: RecordModel, settings: Map<String, String>, exportedAt: Long): String {
        val rows = KEYS.associate { (table, _) ->
            val ser = RecordModel.SERIALIZERS.getValue(table) as KSerializer<Any>
            table to m.all<Any>(table).map { JSON.encodeToJsonElement(ser, it).jsonObject }
        }
        val ids = rows.mapValues { (_, l) -> l.mapNotNull { it["id"]?.jsonPrimitive?.longOrNull }.toSet() }
        fun known(table: String, id: Long?) = id != null && id in ids[table].orEmpty()
        fun idOfUid(table: String, uid: String) = m.idOrNull(table, uid)?.takeIf { known(table, it) }

        fun fix(table: String, o: JsonObject): JsonObject {
            val refs = SyncSchema.REFS[table].orEmpty()
            val out = LinkedHashMap(o)
            for ((col, target) in refs) {
                val v = o[col]?.jsonPrimitive?.longOrNull ?: continue
                if (!known(target, v)) out[col] = JsonNull
            }
            if (table == "dashboard_widgets") {
                // config je v záloze objekt (Map<String, String>)
                val parsed = o["config"] as? JsonObject
                if (parsed != null) out["config"] = buildJsonObject {
                    for ((k, x) in parsed) {
                        val s = (x as? JsonPrimitive)?.contentOrNull
                        val t = WIDGET_REFS[k]
                        when {
                            k == "accounts" && s != null && s.startsWith("uids:") ->
                                put(k, "ids:" + s.removePrefix("uids:").split(',').mapNotNull { u -> idOfUid("accounts", u.trim()) }.joinToString(","))
                            t != null && s != null -> idOfUid(t, s)?.let { put(k, it.toString()) }
                            else -> put(k, x)
                        }
                    }
                }
            }
            return JsonObject(out)
        }

        return buildJsonObject {
            put("version", 3)
            put("exportedAt", exportedAt)
            putJsonObject("settings") {
                for ((k, v) in settings) {
                    if ((k == "calendarAccounts" || k == "dailyAccounts") && v.startsWith("uids:"))
                        put(k, "ids:" + v.removePrefix("uids:").split(',').mapNotNull { idOfUid("accounts", it.trim()) }.joinToString(","))
                    else put(k, v)
                }
            }
            for ((table, key) in KEYS) put(key, JsonArray(rows.getValue(table).map { fix(table, it) }))
        }.toString()
    }
}
