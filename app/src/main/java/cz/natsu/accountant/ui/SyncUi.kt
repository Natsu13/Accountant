package cz.natsu.accountant.ui

import android.content.Context
import android.widget.Toast
import cz.natsu.accountant.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Výsledek synchronizace jednou větou. */
fun syncReportText(r: cz.natsu.accountant.sync.SyncEngine.Report): String = buildString {
    append("Synchronizováno")
    if (r.pulled + r.pushed == 0) append(", vše aktuální")
    else append(": staženo ${r.pulled}, odesláno ${r.pushed}")
    if (r.conflicts > 0) append(", konfliktů ${r.conflicts}")
    if (r.errors > 0) append(", chyb ${r.errors}")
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
