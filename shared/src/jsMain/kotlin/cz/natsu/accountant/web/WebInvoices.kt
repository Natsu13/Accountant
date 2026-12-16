@file:OptIn(ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.data.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Fakturace na webu bez dat: ARES, VIES, šablony, číslování, upomínky (výsledky jako JSON). */
@JsExport
object InvoiceTools {
    private fun client(c: InvoiceClient) = buildJsonObject {
        put("name", c.name); put("ico", c.ico); put("dic", c.dic); put("street", c.street); put("zip", c.zip); put("city", c.city); put("country", c.country)
    }

    fun icoValid(ico: String): Boolean = Ico.isValid(ico)
    fun aresUrl(ico: String): String = Ares.subjectUrl(ico)
    fun aresSearchUrl(): String = Ares.SEARCH_URL
    fun aresSearchBody(name: String): String = Ares.searchBody(name)
    /** Firma z odpovědi ARES, nebo null. */
    fun aresParse(json: String): String? = Ares.parseSubject(json)?.let { client(it).toString() }
    fun aresParseSearch(json: String): String = JsonArray(Ares.parseSearch(json).map(::client)).toString()

    /** DIČ → [kód státu, číslo] pro VIES; null = chybí kód státu. */
    fun viesSplit(dic: String): Array<String>? = Vies.split(dic)?.let { arrayOf(it.first, it.second) }
    fun viesParse(json: String): String? = Vies.parse(json)?.let { r ->
        buildJsonObject { put("valid", r.valid); put("name", r.name); put("street", r.street); put("zip", r.zip); put("city", r.city) }.toString()
    }

    fun numberExample(format: String, year: Int, month: Int): String = InvoiceNumbering.format(format, year, month, 1)
    fun templates(): String = JsonArray(InvoiceTemplates.BUILTIN.map { buildJsonObject { put("id", it.id); put("name", it.name) } }).toString()
    fun templateHtml(id: String): String = InvoiceTemplates.builtin(id).html
    fun templateDownload(html: String): String = InvoiceTemplates.download(html)
    /** Chyba ve vlastní šabloně, nebo null. */
    fun templateError(html: String): String? = Mustache.validate(html)
    fun colors(): Array<String> = InvoiceTemplates.COLORS.toTypedArray()
    fun isColor(s: String): Boolean = InvoiceTemplates.isColor(s)
    fun reminderSubject(): String = InvoiceReminder.DEFAULT_SUBJECT
    fun reminderText(): String = InvoiceReminder.DEFAULT_TEXT
    fun reminderVariables(): String = JsonArray(InvoiceReminder.VARIABLES.map { (k, d) -> JsonArray(listOf(JsonPrimitive(k), JsonPrimitive(d))) }).toString()
}
