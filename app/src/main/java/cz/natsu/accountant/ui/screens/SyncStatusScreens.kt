package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.sync.SharedSync
import cz.natsu.accountant.sync.SyncEngine
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.formatDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private val TABLE_LABELS = mapOf(
    "account_types" to "Typ účtu", "accounts" to "Účet", "categories" to "Kategorie", "persons" to "Osoba",
    "notes" to "Poznámka", "planned" to "Plánovaný pohyb", "transactions" to "Pohyb", "transaction_items" to "Položka pohybu",
    "debt_imports" to "Import dluhů", "debt_items" to "Dluh", "debt_sub_items" to "Položka dluhu", "debt_history" to "Historie dluhu",
    "planned_sub_items" to "Položka plánu", "planned_exceptions" to "Výjimka plánu", "planned_price_changes" to "Změna ceny plánu",
    "goals" to "Spořicí cíl", "dashboard_widgets" to "Dlaždice přehledu",
    "invoice_suppliers" to "Dodavatel (faktury)", "invoice_series" to "Číselná řada",
    "invoice_clients" to "Odběratel", "invoices" to "Faktura", "invoice_items" to "Položka faktury", SharedSync.COLLECTION to "Nastavení",
)

private fun bytes(n: Long): String = when {
    n >= 1L shl 30 -> "%.1f GB".format(n / (1L shl 30).toDouble())
    n >= 1L shl 20 -> "%.1f MB".format(n / (1L shl 20).toDouble())
    n >= 1L shl 10 -> "%.0f kB".format(n / 1024.0)
    else -> "$n B"
}

private fun dateTime(ms: Long) = formatDate(ms) + " " +
    java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalTime().toString().take(5)

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------- stav synchronizace ----------

@Composable
fun SyncStatusScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val running by c.sync.running.collectAsStateWithLifecycle()
    var version by remember { mutableIntStateOf(0) }
    val state = remember(version, running) { c.syncAccount.state() }
    var pending by remember { mutableStateOf<Int?>(null) }
    var conflicts by remember { mutableStateOf<List<SyncEngine.Conflict>>(emptyList()) }
    var info by remember { mutableStateOf<JsonObject?>(null) }
    var account by remember { mutableStateOf<JsonObject?>(null) }
    var sessions by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var serverError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(version, running) {
        if (running) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            pending = c.sync.pendingCount()
            conflicts = c.sync.conflicts()
        }
        if (!c.syncAccount.isLoggedIn) return@LaunchedEffect
        // údaje serveru (i bez platného přihlášení)
        c.syncAccount.state()?.server?.let { url ->
            runCatching { withContext(Dispatchers.IO) { cz.natsu.accountant.sync.SyncApi(url).info() } }.onSuccess { info = it }
        }
        runCatching {
            c.sync.serverCall { api -> Triple(api.info(), api.account(), (api.sessions()["sessions"] as JsonArray).map { it.jsonObject }) }
        }.onSuccess { (i, a, s) -> info = i; account = a; sessions = s; serverError = null }
            .onFailure { serverError = it.message ?: it.javaClass.simpleName }
    }

    AppScaffold(title = "Stav synchronizace", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            if (state == null) { Text("Nepřihlášeno.", Modifier.padding(16.dp)); return@Column }
            SectionTitle("Toto zařízení")
            InfoRow("Poslední synchronizace", if (state.lastSync > 0) dateTime(state.lastSync) else "zatím ne")
            InfoRow("Čeká na odeslání", pending?.let { "$it změn" } ?: "…")
            InfoRow("Stažené změny do", "č. ${state.cursor}")
            InfoRow("Název zařízení", state.device)
            state.lastError?.let { Text("Poslední chyba: $it", color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            if (running) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text("  Synchronizuji…")
            }

            SectionTitle("Server", Modifier.padding(top = 8.dp))
            InfoRow("Adresa", state.server)
            serverError?.let { Text("Server nedostupný: $it", color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            info?.let { i ->
                InfoRow("Verze serveru", i["version"]?.jsonPrimitive?.content ?: "?")
                InfoRow("Režim", if (i["mode"]?.jsonPrimitive?.content == "single") "pro jednoho" else "pro více lidí")
                InfoRow("Soubory (účtenky, přílohy)", if (i["files"]?.jsonPrimitive?.content == "false") "jen data" else "synchronizují se")
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { ServerFilesNote(i) }
            }
            account?.let { a ->
                val quota = a["quotaBytes"]?.jsonPrimitive?.longOrNull ?: 0
                val used = (a["vaults"] as? JsonArray)?.sumOf { it.jsonObject["usedBytes"]?.jsonPrimitive?.longOrNull ?: 0 } ?: 0
                InfoRow("Využité místo", if (quota > 0) "${bytes(used)} z ${bytes(quota)}" else bytes(used))
                InfoRow("Dvoufázové ověření", if (a["totp"]?.jsonPrimitive?.content == "true") "zapnuté" else "vypnuté")
            }

            if (sessions.isNotEmpty()) {
                SectionTitle("Přihlášená zařízení", Modifier.padding(top = 8.dp))
                sessions.forEach { s ->
                    val id = s["id"]?.jsonPrimitive?.longOrNull ?: return@forEach
                    val current = s["current"]?.jsonPrimitive?.content == "true"
                    val seen = s["last_seen"]?.jsonPrimitive?.longOrNull ?: 0
                    ListItem(
                        headlineContent = { Text((s["device"]?.jsonPrimitive?.content ?: "?") + if (current) " (toto)" else "") },
                        supportingContent = { Text("Naposledy ${dateTime(seen * 1000)} · ${s["ip"]?.jsonPrimitive?.content ?: ""}") },
                        trailingContent = {
                            if (!current) TextButton(onClick = {
                                scope.launch {
                                    runCatching { c.sync.serverCall { it.revokeSession(id) } }
                                    version++
                                }
                            }) { Text("Odhlásit") }
                        },
                    )
                }
            }

            SectionTitle("Konflikty", Modifier.padding(top = 8.dp))
            if (conflicts.isEmpty()) Text("Žádné. Když dvě zařízení změní stejné pole, vyhraje novější změna a zapíše se sem.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            else {
                conflicts.forEach { k ->
                    ListItem(
                        headlineContent = { Text("${TABLE_LABELS[k.table] ?: k.table} · ${dateTime(k.ts)}") },
                        supportingContent = {
                            Text("Pole: ${k.fields}\nPonecháno: ${k.kept}\nPřepsáno: ${k.lost}", style = MaterialTheme.typography.bodySmall)
                        },
                    )
                }
                TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { c.sync.clearConflicts() }; version++ } },
                    modifier = Modifier.padding(horizontal = 8.dp)) { Text("Vymazat seznam") }
            }
        }
    }
}

// ---------- zabezpečení ----------

@Composable
private fun CheckRow(ok: Boolean?, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when (ok) {
            null -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            true -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            false -> Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ColumnScope.Bullets(icon: ImageVector, title: String, items: List<String>) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, modifier = Modifier.size(20.dp)); Text(title, style = MaterialTheme.typography.titleSmall)
    }
    items.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 44.dp, end = 16.dp)) }
}

@Composable
fun SyncSecurityScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val state = remember { c.syncAccount.state() }
    val https = state?.server?.startsWith("https://") == true
    val fingerprint by androidx.compose.runtime.produceState<String?>(null) { value = runCatching { c.sync.fingerprint() }.getOrNull() }
    var verify by remember { mutableStateOf<SyncEngine.Verify?>(null) }
    var verifyError by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun runCheck() {
        checking = true; verifyError = null
        scope.launch {
            runCatching { c.sync.verifyEncryption() }.onSuccess { verify = it }.onFailure { verifyError = it.message ?: it.javaClass.simpleName }
            checking = false
        }
    }
    LaunchedEffect(Unit) { if (state != null) runCheck() }

    AppScaffold(title = "Zabezpečení synchronizace", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            if (state == null) { Text("Nepřihlášeno.", Modifier.padding(16.dp)); return@Column }
            SectionTitle("Kontrola")
            CheckRow(true, "Šifrování v telefonu (end-to-end)",
                "Každý záznam se před odesláním zašifruje (XChaCha20-Poly1305). Klíč vzniká z hesla (Argon2id) a nikdy neopustí zařízení.")
            CheckRow(https, if (https) "Šifrovaný přenos (HTTPS)" else "Přenos bez HTTPS",
                if (https) "Spojení se serverem je navíc šifrované a server je ověřený certifikátem."
                else "Jde jen v domácí síti. Data jsou zašifrovaná i tak, ale kdo vidí do sítě, pozná e-mail a kdy synchronizuješ.")
            val v = verify
            CheckRow(
                when { checking -> null; v == null -> false; else -> v.checked == v.encrypted && v.checked == v.opened },
                "Data na serveru",
                when {
                    checking -> "Stahuji vzorek dat ze serveru…"
                    verifyError != null -> "Kontrola selhala: $verifyError"
                    v == null -> ""
                    v.checked == 0 -> "Na serveru zatím nejsou žádná data."
                    else -> "Zkontrolováno ${v.checked} záznamů tak, jak je server ukládá: šifrovaných ${v.encrypted}, " +
                        "otevřených naším klíčem ${v.opened}." + (v.sample?.let { "\nUkázka začátku záznamu: $it…" } ?: "")
                },
            )
            OutlinedButton(onClick = { runCheck() }, enabled = !checking, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text("Zkontrolovat znovu")
            }

            SectionTitle("Otisk klíče", Modifier.padding(top = 8.dp))
            Text("Na všech zařízeních jednoho účtu musí být stejný. Když se liší, zařízení nepoužívá stejný klíč.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary)
                    Text(fingerprint ?: "klíč chybí – přihlas se znovu", fontFamily = FontFamily.Monospace)
                }
            }

            SectionTitle("Co server vidí", Modifier.padding(top = 8.dp))
            Bullets(Icons.Default.Visibility, "Vidí", listOf(
                "e-mail účtu a názvy přihlášených zařízení",
                "kolik je záznamů, jak jsou velké a kdy se změnily",
                "druh záznamu (účet, pohyb, kategorie…) a náhodné identifikátory",
                "IP adresu při připojení",
            ))
            Bullets(Icons.Default.VisibilityOff, "Nevidí", listOf(
                "částky, názvy, kategorie, poznámky, osoby ani dluhy",
                "účtenky a přílohy (šifrují se stejně)",
                "heslo ani klíč pro obnovení",
            ))
        }
    }
}
