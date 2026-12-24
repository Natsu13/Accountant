package cz.natsu.accountant.rates

import cz.natsu.accountant.data.Inflation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Oficiální inflace z otevřených dat ČSÚ (CSV), uložená v telefonu; ČSÚ ji mění jednou za měsíc. */
class InflationStore(dir: File) {
    data class Data(val yearly: String = "", val rolling: String = "")

    private val files = listOf(File(dir, "csu_yearly.csv") to Inflation.YEARLY_URL, File(dir, "csu_rolling.csv") to Inflation.ROLLING_URL)
    private val _data = MutableStateFlow(Data())
    val data: StateFlow<Data> = _data.asStateFlow()

    private fun read(f: File) = runCatching { f.readText() }.getOrDefault("")

    /** Načte uložené a nejvýš jednou denně stáhne nové; bez připojení zůstanou poslední. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        _data.value = Data(read(files[0].first), read(files[1].first))
        for ((file, url) in files) {
            if (file.exists() && System.currentTimeMillis() - file.lastModified() < 24 * 3600_000L) continue
            runCatching {
                val text = download(url)
                check(Inflation.valid(text))
                file.writeText(text)
            }
        }
        _data.value = Data(read(files[0].first), read(files[1].first))
    }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            check(conn.responseCode == 200)
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }
}
