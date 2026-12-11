@file:OptIn(ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.DECIMAL_ONE
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.sync.RecordModel
import cz.natsu.accountant.time.toEpochDay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

@JsExport
class JsDebtSum(val sum: Double, val missing: Array<String>)

/** Splatnost položky dluhu: [state] UPCOMING / TODAY / OVERDUE, [days] do splatnosti (záporné = po). */
@JsExport
class JsDue(val itemUid: String, val remaining: Double, val dueEpochDay: Double, val state: String, val days: Double, val label: String)

internal fun jsRates(rates: (String) -> String?) = RateProvider { c -> if (c == "CZK") DECIMAL_ONE else rates(c)?.let(::decimal) }

/**
 * Data webu jako entity aplikace (RecordModel → FinanceState) a výpočty nad nimi.
 * Web předává uid, výsledky vrací s uid.
 */
@JsExport
class WebModel(recordsJson: String) {
    private val m = RecordModel().apply { load(Json.parseToJsonElement(recordsJson).jsonArray) }
    private val fin get() = m.state

    private fun id(table: String, uid: String?) = m.idOrNull(table, uid)
    private fun uid(id: Long?) = id?.let { m.uidOf(it) }

    fun balance(accountUid: String): Double = id("accounts", accountUid)?.let { fin.balance(it).toDouble() } ?: 0.0

    fun resolveRef(alias: String, rates: (String) -> String?, defaultCurrency: String): JsValue? =
        fin.resolveRef(alias, jsRates(rates), defaultCurrency)?.let { JsValue(it.amount.dPlain(), it.currency) }

    fun refHint(alias: String): String? = fin.refHint(alias)

    fun debtSum(itemUids: Array<String>, currency: String, rates: (String) -> String?): JsDebtSum {
        val items = itemUids.mapNotNull { m.row("debt_items", it) as? DebtItem }
        val (sum, missing) = DebtMath.sum(items, currency, jsRates(rates))
        return JsDebtSum(sum.toDouble(), missing.toTypedArray())
    }

    private fun due(e: DebtDue.Entry) = JsDue(uid(e.item.id) ?: "", e.remaining.toDouble(),
        e.due.toEpochDay().toDouble(), e.state.name, e.days.toDouble(), DebtDue.label(e))

    fun debtDue(itemUid: String): JsDue? {
        val item = m.row("debt_items", itemUid) as? DebtItem ?: return null
        return DebtDue.entry(item, fin.debtItems)?.let(::due)
    }

    /** Otevřené dluhy se splatností (osoby [personUid], nebo všech), nejbližší první. */
    fun dueEntries(personUid: String?): Array<JsDue> {
        val pid = personUid?.let { id("persons", it) }
        val items = fin.debtItems.filter { pid == null || it.personId == pid }
        return DebtDue.entries(items, fin.debtItems).map(::due).toTypedArray()
    }

    /** Zbývá splatit z dluhu (částka minus přiřazené splátky). */
    fun debtRemaining(itemUid: String): Double {
        val item = m.row("debt_items", itemUid) as? DebtItem ?: return 0.0
        return DebtDue.remaining(item, fin.debtItems).toDouble()
    }

    private fun subs(json: String): List<DebtSubItem> =
        Json.parseToJsonElement(json).jsonArray.mapIndexedNotNull { i, e ->
            m.decode("debt_sub_items", "web-sub-$i", e.jsonObject) as? DebtSubItem
        }

    private fun item(uid: String, json: String) = m.decode("debt_items", uid, Json.parseToJsonElement(json).jsonObject) as? DebtItem

    /** Text historie pro nově přidanou položku ([itemJson] = pole záznamu, [subJson] = pole polí rozpisu). */
    fun debtDescribe(uid: String, itemJson: String, subJson: String, decimalComma: Boolean): String =
        item(uid, itemJson)?.let { DebtLog(decimalComma).describe(it, subs(subJson)) } ?: ""

    /** Popis změn položky (prázdné = beze změny). */
    fun debtChanges(uid: String, oldJson: String, oldSubJson: String, newJson: String, newSubJson: String, decimalComma: Boolean): String {
        val old = item(uid, oldJson) ?: return ""
        val new = item(uid, newJson) ?: return ""
        return DebtLog(decimalComma).changes(old, subs(oldSubJson), new, subs(newSubJson))
    }

    fun debtPaidText(uid: String, itemJson: String, decimalComma: Boolean): String =
        item(uid, itemJson)?.let { DebtLog(decimalComma).paid(it) } ?: ""

    fun formatMinor(minor: Double, currency: String, decimalComma: Boolean) = Money.format(minor.toLong(), currency, decimalComma)
}
