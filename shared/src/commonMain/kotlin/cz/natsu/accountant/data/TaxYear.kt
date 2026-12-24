package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Pravidla pro daně za jeden rok: částky, vzorce, šablony souborů a pole navíc. Zabudované hodnoty ([TaxRules]) platí, dokud je rok ze serveru nepřepíše;
 * správce je mění na webu, takže na nový rok nebo změnu zákona nemusí vyjít nová verze aplikace.
 */
class TaxYear(
    val year: Int,
    /** Přepsané částky a vzorce podle názvu. */
    val formulas: Map<String, String> = emptyMap(),
    val extras: List<Extra> = emptyList(),
    val fields: List<ExtraField> = emptyList(),
    val checks: List<Check> = emptyList(),
    /** Přepsané šablony podle [TaxRules.FILES]. */
    val templates: Map<String, String> = emptyMap(),
    val files: List<ExtraFile> = emptyList(),
    /** Soubory, které pro tenhle rok ještě nejsou hotové. */
    val closed: Set<String> = emptySet(),
    val note: String = "",
    /** Jiné termíny podání (dpf, cssz, zp) jako epoch day; jinak platí [TaxDeadlines.defaults]. */
    val deadlines: Map<String, Long> = emptyMap(),
) {
    /** Vlastní vzorec; [show] = výpočet, ve kterém se ukáže jako řádek (dpf, cssz, zp, dph), prázdné = nikde. */
    class Extra(val name: String, val label: String, val formula: String, val show: String, val vat: Boolean)
    /** Vlastní pole formuláře; [vat] = vyplňuje se u DPH za každé období zvlášť. */
    class ExtraField(val name: String, val label: String, val type: TaxReturn.Type, val hint: String, val options: List<Pair<String, String>>, val vat: Boolean) {
        fun field(key: String = name) = TaxReturn.Field(key, label, type, hint, options)
    }
    /** Kontrola: když platí [formula], ukáže se [text] a soubor [file] nejde vytvořit. */
    class Check(val file: String, val formula: String, val text: String)
    /** Další soubor v Přiznání a pojištění. */
    class ExtraFile(val id: String, val label: String, val fileName: String, val template: String)

    fun template(id: String): String = templates[id] ?: TaxRules.TEMPLATES.getValue(id)
    internal fun formulas(vat: Boolean): Map<String, String> =
        extras.filter { it.vat == vat }.associate { it.name to it.formula } + TaxRules.values(vat).associate { it.name to (formulas[it.name] ?: it.formula) }

    companion object {
        private fun day(s: String): Long? = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(s.trim())?.destructured?.let { (y, m, d) ->
            if (m.toInt() in 1..12 && d.toInt() in 1..monthLengthOf(y.toInt(), m.toInt())) localDate(y.toInt(), m.toInt(), d.toInt()).toEpochDay() else null
        }

        /** Rok z JSONu editoru; co chybí nebo nedává smysl, se vynechá. */
        fun of(year: Int, o: JsonObject): TaxYear {
            fun JsonElement?.str() = ((this as? JsonPrimitive)?.contentOrNull ?: "").trim()
            fun map(k: String) = (o[k] as? JsonObject).orEmpty().mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: "" }.filterValues { it.isNotBlank() }
            fun list(k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            return TaxYear(year, map("formulas"),
                list("extras").map { Extra(it["name"].str(), it["label"].str().ifEmpty { it["name"].str() }, it["formula"].str(), it["show"].str(), it["vat"].str() == "true") }.filter { it.name.isNotEmpty() },
                list("fields").map { f ->
                    ExtraField(f["name"].str(), f["label"].str().ifEmpty { f["name"].str() }, TaxReturn.Type.entries.firstOrNull { it.name == f["type"].str() } ?: TaxReturn.Type.TEXT, f["hint"].str(),
                        // „1=První“ na řádek
                        f["options"].str().lines().filter { it.isNotBlank() }.map { l -> l.substringBefore('=').trim() to l.substringAfter('=').trim() }, f["vat"].str() == "true")
                }.filter { it.name.isNotEmpty() && (it.type != TaxReturn.Type.CHOICE || it.options.isNotEmpty()) },
                list("checks").map { Check(it["file"].str(), it["formula"].str(), it["text"].str()) }.filter { it.formula.isNotEmpty() },
                map("templates").filterKeys { it in TaxRules.TEMPLATES },
                list("files").map { ExtraFile(it["id"].str(), it["label"].str().ifEmpty { it["id"].str() }, it["fileName"].str(), (it["template"] as? JsonPrimitive)?.contentOrNull ?: "") }.filter { it.id.isNotEmpty() },
                (o["closed"] as? JsonArray).orEmpty().map { it.str() }.toSet(), o["note"].str(),
                map("deadlines").mapNotNull { (k, v) -> day(v)?.let { k to it } }.toMap())
        }
    }
}

/** Roky zabudované v aplikaci a stažené ze serveru ([json] z /v1/tax-years: {"years":[{"year":2027,"data":{…}}]}). */
class TaxYears(json: String = "") {
    private val loaded: Map<Int, TaxYear> = try {
        if (json.isBlank()) emptyMap() else ((Json.parseToJsonElement(json) as? JsonObject)?.get("years") as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val year = (o["year"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            (o["data"] as? JsonObject)?.let { year to TaxYear.of(year, it) }
        }.toMap()
    } catch (e: Exception) { emptyMap() }

    /** Roky, pro které jde vyplnit přiznání a přehledy, od nejnovějšího. */
    val years: List<Int> = (loaded.keys + TaxRules.YEAR).filter { it >= TaxRules.YEAR }.sortedDescending()
    /** Rok k předvyplnění: nejnovější, který už skončil, jinak nejstarší. */
    fun current(today: Int): Int = years.firstOrNull { it < today } ?: years.last()
    /** Pravidla roku; když chybí, platí nejbližší starší (DPH se nemění každý rok). */
    fun of(year: Int): TaxYear = loaded[year] ?: loaded.filterKeys { it in TaxRules.YEAR..year }.maxByOrNull { it.key }?.value ?: TaxYear(TaxRules.YEAR)
}
