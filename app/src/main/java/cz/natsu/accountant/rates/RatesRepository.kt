package cz.natsu.accountant.rates

import android.content.Context
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Kurzy ČNB uložené v telefonu; nové se stáhnou jen tlačítkem Sync. */
class RatesRepository(context: Context, private val history: RateHistoryDao) {
    private val prefs = context.getSharedPreferences("rates", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "cnb_rates.txt")
    private val _table = MutableStateFlow(load())
    val table: StateFlow<RateTable?> = _table.asStateFlow()

    private fun load(): RateTable? =
        runCatching { if (file.exists()) RateTable.parseCnb(file.readText()) else null }.getOrNull()

    /** Aktuální kurzy pro výpočty (bez staženého lístku zná jen CZK). */
    val provider: RateProvider get() = _table.value ?: NoRates

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode != 200) error("ČNB vrátila chybu ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun sync(): Result<RateTable> = withContext(Dispatchers.IO) {
        runCatching {
            val text = download(RateTable.CNB_URL)
            val parsed = RateTable.parseCnb(text)
            file.writeText(text)
            _table.value = parsed
            // Každý stažený lístek jde i do historie
            history.upsert(parsed.rates.map { (code, r) -> RatePoint(parsed.date.toEpochDay(), code, r.toDouble()) })
            parsed
        }
    }

    /**
     * Doplní historii od [from] z ročních souborů ČNB. Uzavřené roky se stahují jen jednou,
     * aktuální rok nejvýš jednou za 6 hodin.
     */
    suspend fun ensureHistory(from: java.time.LocalDate): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val now = java.time.LocalDate.now()
            for (year in from.year..now.year) {
                val key = "year_$year"
                val last = prefs.getLong(key, 0L)
                // Uzavřený rok stačí mít staženy jednou po jeho skončení
                val yearEnd = java.time.LocalDate.of(year + 1, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val fresh = if (year < now.year) last >= yearEnd else System.currentTimeMillis() - last < 6 * 3600_000L
                if (fresh) continue
                history.upsert(CnbYear.parse(download(CnbYear.url(year))))
                prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            }
        }
    }

    /**
     * Kurzy platné v den [date] (poslední lístek nejpozději ten den). Chybí-li v historii,
     * zkusí ji doplnit z ČNB. null = nejsou k dispozici.
     */
    suspend fun ratesOn(date: java.time.LocalDate): RateTable? {
        fun table(points: List<RatePoint>) = points.firstOrNull()?.let { first ->
            RateTable(java.time.LocalDate.ofEpochDay(first.date), points.associate { it.code to java.math.BigDecimal(it.rate) })
        }
        var t = table(history.onOrBefore(date.toEpochDay()))
        // Starší než týden → historie asi chybí, doplnit
        if (t == null || t.date < date.minusDays(7)) {
            ensureHistory(date.minusDays(7))
            t = table(history.onOrBefore(date.toEpochDay())) ?: t
        }
        return t
    }

    suspend fun historySince(code: String, from: java.time.LocalDate): List<RatePoint> =
        history.since(code, from.toEpochDay())
}
