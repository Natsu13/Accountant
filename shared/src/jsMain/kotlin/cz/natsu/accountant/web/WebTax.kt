@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.data.*
import cz.natsu.accountant.time.*
import kotlinx.serialization.json.*

/** Editor daňových roků na webu ([TaxYear]): co jde měnit, náhled a kontrola. */
@JsExport
object TaxTools {
    private var last: Pair<String, TaxYears>? = null
    internal fun years(json: String): TaxYears = last?.takeIf { it.first == json }?.second ?: TaxYears(json).also { last = json to it }
    internal fun year(year: Int, data: String): TaxYear = TaxYear.of(year, Json.parseToJsonElement(data).jsonObject)

    /** {year, defs: [{name, label, group, formula, kind}], inputs: [{name, label, list, vat}], functions: [[zápis, popis]], files: [[id, název]], templates: {id: text}}. */
    fun info(): String = buildJsonObject {
        put("year", TaxRules.YEAR)
        put("defs", JsonArray(listOf("AMOUNT" to TaxRules.AMOUNTS, "STEP" to TaxRules.STEPS, "VAT" to TaxRules.VAT_STEPS).flatMap { (kind, l) -> l.map { d ->
            buildJsonObject { put("name", d.name); put("label", d.label); put("group", d.group); put("formula", d.formula); put("kind", kind) }
        } }))
        put("inputs", JsonArray(listOf(false to TaxRules.INPUTS, true to TaxRules.VAT_INPUTS).flatMap { (vat, l) -> l.map { i ->
            buildJsonObject { put("name", i.name); put("label", i.label); put("list", i.list); put("vat", vat) }
        } }))
        put("functions", JsonArray(TaxFormula.FUNCTIONS.map { (f, l) -> JsonArray(listOf(JsonPrimitive(f), JsonPrimitive(l))) }))
        put("files", JsonArray(TaxRules.FILES.map { (f, l) -> JsonArray(listOf(JsonPrimitive(f), JsonPrimitive(l))) }))
        put("templates", JsonObject(TaxRules.TEMPLATES.mapValues { JsonPrimitive(it.value) }))
    }.toString()

    /** Náhled pravidel na vymyšlené osobě; [side] = vedlejší činnost. */
    fun preview(year: Int, data: String, side: Boolean): String = json(TaxPreview.example(year(year, data), side))

    /** {values: {název: {text, error}}, files: [{id, label, text, error}], errors}. */
    internal fun json(p: TaxPreview): String = buildJsonObject {
        put("values", JsonObject(p.values.mapValues { (_, v) -> buildJsonObject { put("text", v.getOrNull()?.text ?: ""); put("error", v.exceptionOrNull()?.message) } }))
        put("files", JsonArray(p.files.map { f -> buildJsonObject { put("id", f.id); put("label", f.label); put("text", f.text); put("error", f.error) } }))
        put("errors", JsonArray(p.errors.map(::JsonPrimitive)))
    }.toString()

    /** Běžné termíny podání za [year]: [[id, název, datum RRRR-MM-DD]]. */
    fun deadlines(year: Int): String = JsonArray(TaxDeadlines.defaults(year).map { (id, label, day) ->
        JsonArray(listOf(id, label, dateOfEpochDay(day).toString()).map(::JsonPrimitive))
    }).toString()

    /** Prvky šablony a jejich kolonky {prvek: [kolonka]}; prázdné = šablona má chybu. */
    fun columns(template: String): String = try {
        JsonObject(TaxTemplate.columns(template).mapValues { (_, v) -> JsonArray(v.map(::JsonPrimitive)) }).toString()
    } catch (e: TaxFormulaError) { "" }
}
