package cz.natsu.accountant.sync

import cz.natsu.accountant.data.TaxYears
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Pravidla pro daně stažená ze serveru, uložená v telefonu. Bez serveru platí jen zabudovaná ([TaxYears]). */
class TaxYearsStore(private val file: File, private val account: SyncAccount, private val sync: SyncEngine) {
    private val _years = MutableStateFlow(TaxYears(runCatching { file.readText() }.getOrDefault("")))
    val years: StateFlow<TaxYears> = _years.asStateFlow()
    private var at = 0L

    /** Stáhne nová pravidla nejvýš jednou za hodinu; bez připojení nebo se starším serverem zůstanou poslední. */
    suspend fun refresh() {
        if (account.state() == null || System.currentTimeMillis() - at < 3600_000) return
        try {
            val text = sync.serverCall { it.call("GET", "/v1/tax-years") }.toString()
            at = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                if (!file.exists() || file.readText() != text) {
                    val tmp = File(file.path + ".tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                    _years.value = TaxYears(text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}
