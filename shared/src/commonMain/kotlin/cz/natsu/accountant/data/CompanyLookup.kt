package cz.natsu.accountant.data

import kotlinx.serialization.json.*

/**
 * Registr ARES (ares.gov.cz, REST API v3): údaje firmy podle IČ a hledání podle názvu. Jen zpracování odpovědí;
 * HTTP dělá platforma. Výsledek je [InvoiceClient] bez id (k doplnění do formuláře).
 */
object Ares {
    const val BASE = "https://ares.gov.cz/ekonomicke-subjekty-v-be/rest/ekonomicke-subjekty"
    fun subjectUrl(ico: String) = "$BASE/${ico.trim().padStart(8, '0')}"
    const val SEARCH_URL = "$BASE/vyhledat"

    private val JSON = Json { ignoreUnknownKeys = true }

    fun searchBody(name: String, count: Int = 15): String = buildJsonObject {
        put("obchodniJmeno", name.trim()); put("pocet", count); put("start", 0)
    }.toString()

    /** Odpověď na `GET /{ico}`; null = nenalezeno nebo neznámý tvar. */
    fun parseSubject(json: String): InvoiceClient? =
        runCatching { subject(JSON.parseToJsonElement(json).jsonObject) }.getOrNull()

    /** Odpověď na `POST /vyhledat`. */
    fun parseSearch(json: String): List<InvoiceClient> = runCatching {
        JSON.parseToJsonElement(json).jsonObject["ekonomickeSubjekty"]?.jsonArray.orEmpty().mapNotNull { subject(it.jsonObject) }
    }.getOrDefault(emptyList())

    private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim().orEmpty()

    private fun subject(o: JsonObject): InvoiceClient? {
        val ico = o.str("ico").ifEmpty { return null }
        val name = o.str("obchodniJmeno").ifEmpty { return null }
        val s = o["sidlo"] as? JsonObject
        val (street, zip, city, country) = if (s == null) listOf("", "", "", "CZ") else address(s)
        return InvoiceClient(name = name, ico = ico, dic = o.str("dic"), street = street, zip = zip, city = city, country = country)
    }

    /** Ulice s číslem, PSČ („170 00“), obec (u Prahy a měst s obvody „Praha 7“), kód státu. */
    private fun address(s: JsonObject): List<String> {
        val country = s.str("kodStatu").ifEmpty { "CZ" }
        val obec = s.str("nazevObce")
        if (country != "CZ" || obec.isEmpty()) {
            // zahraniční sídlo: jen textová adresa
            return listOf(s.str("textovaAdresa"), "", "", country)
        }
        val cp = s.str("cisloDomovni")
        val co = s.str("cisloOrientacni") + s.str("cisloOrientacniPismeno")
        val evidencni = s.str("typCisloDomovni") == "2"
        val number = when {
            cp.isEmpty() -> co
            evidencni -> "č. ev. $cp" + if (co.isNotEmpty()) "/$co" else ""
            co.isNotEmpty() -> "$cp/$co"
            else -> cp
        }
        val streetName = s.str("nazevUlice").ifEmpty { s.str("nazevCastiObce").ifEmpty { obec } }
        val street = if (number.isEmpty()) streetName else if (s.str("nazevUlice").isEmpty() && !evidencni) "$streetName č. p. $number" else "$streetName $number"
        val psc = s.str("psc").padStart(5, '0').let { if (it.length == 5 && it.all(Char::isDigit) && it != "00000") it.substring(0, 3) + " " + it.substring(3) else "" }
        val district = s.str("nazevMestskeCastiObvodu")
        val city = if (district.startsWith(obec) && district.length > obec.length) district else obec
        return listOf(street, psc, city, country)
    }
}

/** Ověření DIČ v systému VIES (EU). */
object Vies {
    data class Result(val valid: Boolean, val name: String = "", val street: String = "", val zip: String = "", val city: String = "")

    /** „CZ27082440“ → (CZ, 27082440); null = chybí kód státu. Řecko má ve VIES kód EL. */
    fun split(dic: String): Pair<String, String>? {
        val s = dic.uppercase().filter { it.isLetterOrDigit() }
        if (s.length < 4 || !s[0].isLetter() || !s[1].isLetter()) return null
        val cc = s.substring(0, 2).let { if (it == "GR") "EL" else it }
        return cc to s.substring(2)
    }

    fun url(dic: String): String? = split(dic)?.let { (cc, n) ->
        "https://ec.europa.eu/taxation_customs/vies/rest-api/ms/$cc/vat/$n"
    }

    fun parse(json: String): Result? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        val valid = o["isValid"]?.jsonPrimitive?.booleanOrNull ?: return null
        fun clean(v: String?) = v?.trim()?.takeIf { it.isNotEmpty() && it != "---" }.orEmpty()
        val name = clean(o["name"]?.jsonPrimitive?.contentOrNull)
        val lines = clean(o["address"]?.jsonPrimitive?.contentOrNull).lines().map { it.trim() }.filter { it.isNotEmpty() }
        // poslední řádek bývá „170 00  PRAHA 7“
        val last = lines.lastOrNull().orEmpty()
        val m = Regex("^(\\d{3}\\s?\\d{2}|\\d{4,5}|[A-Z0-9-]{3,8}\\s[A-Z0-9]{3})\\s+(.+)$").find(last)
        Result(
            valid, name,
            street = lines.dropLast(1).firstOrNull() ?: if (m == null) last else "",
            zip = m?.groupValues?.get(1)?.trim().orEmpty(),
            city = m?.groupValues?.get(2)?.trim() ?: if (lines.size > 1) last else "",
        )
    }.getOrNull()
}
