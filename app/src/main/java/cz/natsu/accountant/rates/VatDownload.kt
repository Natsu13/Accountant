package cz.natsu.accountant.rates

import cz.natsu.accountant.data.VatSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/** Stažení aktuálních sazeb DPH; posílá se jen obyčejný dotaz na veřejný soubor. */
object VatDownload {
    suspend fun load(today: LocalDate): Map<String, List<Int>> = withContext(Dispatchers.IO) {
        val c = URL(VatSource.URL).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        try {
            check(c.responseCode == 200) { "Server odpověděl ${c.responseCode}" }
            VatSource.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }, today)
        } finally {
            c.disconnect()
        }
    }
}
