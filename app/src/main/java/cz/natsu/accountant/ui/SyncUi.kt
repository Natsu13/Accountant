package cz.natsu.accountant.ui

import android.content.Context
import android.widget.Toast
import cz.natsu.accountant.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Výsledek synchronizace jednou větou. */
fun syncReportText(r: cz.natsu.accountant.sync.SyncEngine.Report): String = buildString {
    // toast má od Androidu 12 nejvýš dva řádky: rozpis místo celkového počtu, celé je v historii na obrazovce stavu
    val breakdown = pulledBreakdown(r.pulledBy)
    when {
        r.pulled + r.pushed == 0 -> append("Synchronizováno, vše aktuální")
        breakdown != null -> { append("Staženo: ").append(breakdown); if (r.pushed > 0) append("; odesláno ${r.pushed}") }
        else -> append("Synchronizováno: staženo ${r.pulled}, odesláno ${r.pushed}")
    }
    if (r.conflicts > 0) append(", konfliktů ${r.conflicts}")
    if (r.errors > 0) append(", chyb ${r.errors}")
}

/** Krátké shrnutí běhu pro historii: „staženo 3, odesláno 1, souborů ↓2“. */
fun syncRunSummary(r: cz.natsu.accountant.sync.SyncEngine.Report): String = buildList {
    if (r.pulled + r.pushed == 0) add("bez změn") else { add("staženo ${r.pulled}"); add("odesláno ${r.pushed}") }
    if (r.filesDown > 0) add("souborů staženo ${r.filesDown}")
    if (r.filesUp > 0) add("souborů odesláno ${r.filesUp}")
    if (r.conflicts > 0) add("konfliktů ${r.conflicts}")
    if (r.errors > 0) add("chyb ${r.errors}")
}.joinToString(", ")

/** Délka běhu: „0,4 s“, „12 s“, „2 min 5 s“. */
fun syncDuration(ms: Long): String = when {
    ms < 10_000 -> "%.1f s".format(java.util.Locale("cs"), ms / 1000.0)
    ms < 60_000 -> "${ms / 1000} s"
    else -> "${ms / 60_000} min ${ms % 60_000 / 1000} s"
}

/** Kolekce synchronizace → čitelný název skupiny; podřízené tabulky se sčítají k nadřazené. */
private val SYNC_GROUPS: List<Pair<String, List<String>>> = listOf(
    "transakce" to listOf("transactions", "transaction_items"),
    "faktury" to listOf("invoices", "invoice_items"),
    "odběratelé" to listOf("invoice_clients"),
    "dodavatelé a řady" to listOf("invoice_suppliers", "invoice_series"),
    "plánované platby" to listOf("planned", "planned_sub_items", "planned_exceptions", "planned_price_changes"),
    "dluhy" to listOf("debt_imports", "debt_items", "debt_sub_items", "debt_history"),
    "osoby" to listOf("persons"),
    "účty" to listOf("account_types", "accounts"),
    "kategorie" to listOf("categories"),
    "cíle" to listOf("goals"),
    "výlety" to listOf("trips"),
    "poznámky" to listOf("notes"),
    "přehled" to listOf("dashboard_widgets"),
    "soubory" to listOf("files"),
    "nastavení" to listOf("shared"),
)

/** Název skupiny pro kolekci synchronizace (např. „transaction_items“ → „transakce“). */
fun syncGroupLabel(collection: String): String =
    SYNC_GROUPS.firstOrNull { collection in it.second }?.first ?: "ostatní"

/** „5 transakce, 2 faktury, …“ podle počtu sestupně; null když není co vypsat. */
internal fun pulledBreakdown(by: Map<String, Int>): String? {
    if (by.isEmpty()) return null
    val known = SYNC_GROUPS.flatMap { it.second }.toSet()
    val parts = SYNC_GROUPS.map { (label, cols) -> label to cols.sumOf { by[it] ?: 0 } }.toMutableList()
    val other = by.filterKeys { it !in known }.values.sum()
    if (other > 0) parts += "ostatní" to other
    return parts.filter { it.second > 0 }.sortedByDescending { it.second }
        .joinToString(", ") { "${it.first} ${it.second}" }.ifEmpty { null }
}

/**
 * Ruční synchronizace (tlačítko v menu nebo v liště). Běží v rozsahu aplikace, takže doběhne i po odchodu
 * z obrazovky; výsledek ukáže krátkou zprávou. Vrací false, když zařízení není přihlášené.
 */
fun AppContainer.syncNow(context: Context): Boolean {
    if (!syncAccount.isLoggedIn) return false
    if (sync.running.value) {
        Toast.makeText(context, "Synchronizace už běží", Toast.LENGTH_SHORT).show()
        return true
    }
    val app = context.applicationContext
    scope.launch {
        val msg = runCatching { sync.sync() }.fold(::syncReportText) { "Synchronizace selhala: ${it.message ?: it.javaClass.simpleName}" }
        withContext(Dispatchers.Main) { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
    }
    return true
}
