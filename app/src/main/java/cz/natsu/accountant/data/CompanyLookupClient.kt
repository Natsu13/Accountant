package cz.natsu.accountant.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Dotazy do ARES a VIES (zpracování odpovědí je v :shared – [Ares], [Vies]). */
object CompanyLookupClient {
    private class HttpStatus(val code: Int, val body: String)

    private fun request(url: String, postJson: String? = null): HttpStatus {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("Accept", "application/json")
        try {
            if (postJson != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(postJson.toByteArray()) }
            }
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return HttpStatus(code, body)
        } finally {
            c.disconnect()
        }
    }

    /** Firma podle IČ; null = IČ v registru není. Výjimka = síť nebo chyba ARES. */
    suspend fun aresByIco(ico: String): InvoiceClient? = withContext(Dispatchers.IO) {
        val r = request(Ares.subjectUrl(ico))
        when (r.code) {
            200 -> Ares.parseSubject(r.body) ?: error("ARES vrátil neznámou odpověď")
            400, 404 -> null
            else -> error("ARES vrátil chybu ${r.code}")
        }
    }

    /** Hledání firem podle názvu. */
    suspend fun aresSearch(name: String): List<InvoiceClient> = withContext(Dispatchers.IO) {
        val r = request(Ares.SEARCH_URL, Ares.searchBody(name))
        when (r.code) {
            200 -> Ares.parseSearch(r.body)
            400, 404 -> emptyList()
            else -> error("ARES vrátil chybu ${r.code}")
        }
    }

    /** Ověření DIČ ve VIES; null = DIČ bez kódu státu. Výjimka = síť nebo nedostupná služba (např. MS_UNAVAILABLE). */
    suspend fun vies(dic: String): Vies.Result? = withContext(Dispatchers.IO) {
        val url = Vies.url(dic) ?: return@withContext null
        val r = request(url)
        if (r.code != 200) error("VIES vrátil chybu ${r.code}")
        Vies.parse(r.body) ?: error("Služba VIES teď neodpovídá, zkus to později")
    }
}
