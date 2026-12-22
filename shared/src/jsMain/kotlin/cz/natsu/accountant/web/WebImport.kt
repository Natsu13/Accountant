package cz.natsu.accountant.web

import cz.natsu.accountant.bank.BankCsv
import cz.natsu.accountant.bank.BankCsvMapping
import cz.natsu.accountant.bank.BankRow
import cz.natsu.accountant.bank.ImportRow
import cz.natsu.accountant.data.DebtCsvImport
import cz.natsu.accountant.data.DebtCsvMapping
import cz.natsu.accountant.time.toEpochDay
import kotlinx.serialization.json.*

// Převody nastavení a výsledků importu (CSV banky / dluhů) na JSON pro web.

internal fun table(json: String): List<List<String>> =
    Json.parseToJsonElement(json).jsonArray.map { r -> r.jsonArray.map { it.jsonPrimitive.content } }

private fun JsonObject.int(k: String, d: Int) = this[k]?.jsonPrimitive?.intOrNull ?: d
private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull

internal fun bankMapping(json: String): BankCsvMapping {
    val o = Json.parseToJsonElement(json).jsonObject
    val d = BankCsvMapping()
    return BankCsvMapping(
        dateCol = o.int("dateCol", d.dateCol), amountCol = o.int("amountCol", d.amountCol), titleCol = o.int("titleCol", d.titleCol),
        counterAccountCol = o.int("counterAccountCol", -1), noteCol = o.int("noteCol", -1), codeCol = o.int("codeCol", -1),
        typeCol = o.int("typeCol", -1), feeCol = o.int("feeCol", -1), bookedCol = o.int("bookedCol", -1), skipRows = o.int("skipRows", 0),
        dateFormat = o.str("dateFormat")?.let { runCatching { DebtCsvImport.DateFormat.valueOf(it) }.getOrNull() } ?: DebtCsvImport.DateFormat.AUTO,
        invertSign = o["invertSign"]?.jsonPrimitive?.booleanOrNull ?: false,
    )
}

internal fun BankCsvMapping.json() = buildJsonObject {
    put("dateCol", dateCol); put("amountCol", amountCol); put("titleCol", titleCol); put("counterAccountCol", counterAccountCol)
    put("noteCol", noteCol); put("codeCol", codeCol); put("typeCol", typeCol); put("feeCol", feeCol); put("bookedCol", bookedCol)
    put("skipRows", skipRows); put("dateFormat", dateFormat.name); put("invertSign", invertSign)
}.toString()

internal fun debtMapping(json: String): DebtCsvMapping {
    val o = Json.parseToJsonElement(json).jsonObject
    val d = DebtCsvMapping()
    return DebtCsvMapping(
        dateCol = o.int("dateCol", d.dateCol), amountCol = o.int("amountCol", d.amountCol), titleCol = o.int("titleCol", d.titleCol),
        noteCol = o.int("noteCol", -1), currencyCol = o.int("currencyCol", -1), paidCol = o.int("paidCol", -1), skipRows = o.int("skipRows", 0),
        dateFormat = o.str("dateFormat")?.let { runCatching { DebtCsvImport.DateFormat.valueOf(it) }.getOrNull() } ?: DebtCsvImport.DateFormat.AUTO,
        signMode = o.str("signMode")?.let { runCatching { DebtCsvImport.SignMode.valueOf(it) }.getOrNull() } ?: DebtCsvImport.SignMode.PLUS_DEBT,
        defaultCurrency = o.str("defaultCurrency") ?: "CZK", extraNote = o.str("extraNote") ?: "",
    )
}

internal fun DebtCsvMapping.json() = buildJsonObject {
    put("dateCol", dateCol); put("amountCol", amountCol); put("titleCol", titleCol); put("noteCol", noteCol); put("currencyCol", currencyCol)
    put("paidCol", paidCol); put("skipRows", skipRows); put("dateFormat", dateFormat.name); put("signMode", signMode.name)
    put("defaultCurrency", defaultCurrency); put("extraNote", extraNote)
}.toString()

internal fun BankRow.json() = buildJsonObject {
    put("booked", booked.toEpochDay().toInt()); put("executed", executed.toEpochDay().toInt()); put("type", type); put("code", code)
    put("name", name); put("counterAccount", counterAccount); putJsonArray("details") { details.forEach { add(it) } }
    put("amount", amount.toDouble()); put("fee", fee.toDouble()); put("foreign", foreign); put("source", source); put("isCard", isCard)
}

internal fun bankCsvRows(rows: List<BankCsv.Row>) = buildJsonArray {
    rows.forEach { r ->
        addJsonObject {
            put("line", r.line); put("status", r.status.name); putJsonArray("errors") { r.errors.forEach { add(it) } }
            putJsonArray("cells") { r.cells.forEach { add(it) } }
            r.bank?.let { put("bank", it.json()) }
        }
    }
}.toString()

internal fun importRows(rows: List<ImportRow>, uid: (Long?) -> String?) = buildJsonArray {
    rows.forEach { r ->
        addJsonObject {
            put("bank", r.bank.json()); put("status", r.status.name); put("include", r.include); put("kind", r.kind.name)
            put("title", r.title); put("categoryUid", uid(r.categoryId)); put("otherAccountUid", uid(r.otherAccountId))
            put("externalId", r.externalId)
            r.matchedTx?.let { t -> put("matchedTxUid", uid(t.id)); put("matchedTitle", t.title); put("matchedTs", t.timestamp.toDouble()) }
            r.correction?.let { put("correction", it.toDouble()) }
            r.foreign?.let { put("foreignAmount", it.amount.toDouble()); put("foreignCurrency", it.currency) }
            r.occurrence?.let { o ->
                put("planUid", uid(o.planned.id)); put("occOriginal", o.original.toEpochDay().toInt()); put("occDate", o.date.toEpochDay().toInt())
            }
        }
    }
}.toString()

internal fun debtCsvRows(rows: List<DebtCsvImport.Row>) = buildJsonArray {
    rows.forEach { r ->
        addJsonObject {
            put("line", r.line); put("status", r.status.name); putJsonArray("errors") { r.errors.forEach { add(it) } }
            putJsonArray("cells") { r.cells.forEach { add(it) } }
            put("date", r.date?.toEpochDay()?.toInt()); put("amount", r.amount?.toDouble()); put("currency", r.currency)
            put("title", r.title); put("note", r.note); put("paid", r.paid)
        }
    }
}.toString()
