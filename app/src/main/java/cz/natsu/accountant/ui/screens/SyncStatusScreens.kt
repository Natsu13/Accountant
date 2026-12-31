@file:OptIn(ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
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
import androidx.compose.material.icons.filled.MergeType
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
    "goals" to "Spořicí cíl", "trips" to "Výlet nebo projekt", "dashboard_widgets" to "Dlaždice přehledu",
    "invoice_suppliers" to "Dodavatel (faktury)", "invoice_series" to "Číselná řada",
    "invoice_clients" to "Odběratel", "invoices" to "Faktura", "invoice_items" to "Položka faktury", "received_docs" to "Přijatý doklad",
    "loans" to "Půjčka", "loan_events" to "Změna půjčky", "meters" to "Měřič", "meter_readings" to "Odečet", "vouchers" to "Poukaz nebo karta", "price_items" to "Položka ceníku", SharedSync.COLLECTION to "Nastavení",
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

/** Ikona skupiny dat v historii synchronizace (podle názvu skupiny ze [syncGroupLabel]). */
private fun syncGroupIcon(group: String): ImageVector = when (group) {
    "transakce" -> Icons.Default.SwapHoriz
    "faktury" -> Icons.Default.Description
    "odběratelé" -> Icons.Default.Business
    "dodavatelé a řady" -> Icons.Default.Storefront
    "plánované platby" -> Icons.Default.Event
    "dluhy" -> Icons.Default.Handshake
    "osoby" -> Icons.Default.Person
    "účty" -> Icons.Default.AccountBalance
    "kategorie" -> Icons.Default.Category
    "cíle" -> Icons.Default.Savings
    "poznámky" -> Icons.Default.StickyNote2
    "přehled" -> Icons.Default.Dashboard
    "soubory" -> Icons.Default.AttachFile
    "nastavení" -> Icons.Default.Settings
    else -> Icons.Default.MoreHoriz
}

/** „dnes 18:34“, „včera 9:05“, jinak datum a čas. */
private fun relativeTime(ms: Long): String {
    val z = java.time.ZoneId.systemDefault()
    val t = java.time.Instant.ofEpochMilli(ms).atZone(z)
    val days = java.time.temporal.ChronoUnit.DAYS.between(t.toLocalDate(), java.time.LocalDate.now(z))
    val hm = t.toLocalTime().toString().take(5)
    return when (days) { 0L -> "Dnes $hm"; 1L -> "Včera $hm"; else -> dateTime(ms) }
}

private const val GROUP_PREVIEW = 8

private class RunGroup(val label: String, val rows: List<SyncEngine.Described>, val deleted: Int, val missing: Int)

/** Malý štítek s ikonou a číslem. */
@Composable
private fun CountPill(icon: ImageVector, text: String, container: Color, content: Color, small: Boolean = false) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = if (small) 8.dp else 10.dp, vertical = if (small) 3.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(if (small) 14.dp else 16.dp))
            Text(" $text", style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
        }
    }
}

/** Jeden běh v historii jako karta; klepnutím se rozbalí stažené záznamy po skupinách s názvy podle dat v telefonu. */
@Composable
private fun SyncRunItem(run: cz.natsu.accountant.sync.SyncRun, engine: SyncEngine) {
    val r = run.report
    val items = r.pulledItems
    val cs = MaterialTheme.colorScheme
    var open by remember(run.ts) { mutableStateOf(false) }
    var groups by remember(run.ts) { mutableStateOf<List<RunGroup>?>(null) }
    var showAll by remember(run.ts) { mutableStateOf(setOf<String>()) }
    LaunchedEffect(open) {
        if (open && groups == null) groups = withContext(Dispatchers.IO) {
            val order = r.pulledBy.entries.groupBy({ cz.natsu.accountant.ui.syncGroupLabel(it.key) }, { it.value })
                .mapValues { it.value.sum() }
            items.groupBy { cz.natsu.accountant.ui.syncGroupLabel(it.collection) }
                .entries.sortedByDescending { order[it.key] ?: it.value.size }
                .map { (group, list) ->
                    val (deleted, live) = list.partition { it.deleted }
                    val rows = live.mapNotNull { runCatching { engine.describe(it) }.getOrNull() }
                    val files = live.count { it.collection == cz.natsu.accountant.sync.FileSync.COLLECTION }
                    RunGroup(group, rows + List(files) { SyncEngine.Described("Soubor (účtenka nebo příloha)") },
                        deleted.size, live.size - rows.size - files)
                }
        }
    }
    val failed = run.error != null
    val nothing = r.pulled + r.pushed + r.filesUp + r.filesDown + r.merged == 0
    val (statusIcon, statusColor) = when {
        failed -> Icons.Default.ErrorOutline to cs.error
        nothing -> Icons.Default.CloudDone to cs.outline
        else -> Icons.Default.CloudSync to cs.primary
    }
    OutlinedCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .then(if (items.isEmpty()) Modifier else Modifier.clickable { open = !open }),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = if (failed) cs.errorContainer else if (nothing) cs.surfaceVariant else cs.primaryContainer, contentColor = statusColor, shape = CircleShape) {
                    Icon(statusIcon, null, Modifier.padding(8.dp).size(22.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(relativeTime(run.ts), style = MaterialTheme.typography.titleMedium)
                    Text(
                        when { failed -> "Nedokončeno"; nothing -> "Vše bylo aktuální"; else -> "Hotovo" } +
                            " · " + cz.natsu.accountant.ui.syncDuration(run.durationMs),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                if (items.isNotEmpty()) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = cs.primary)
            }
            if (!nothing) FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CountPill(Icons.Default.CloudDownload, "${r.pulled} staženo", cs.primaryContainer, cs.onPrimaryContainer)
                if (r.pushed > 0) CountPill(Icons.Default.CloudUpload, "${r.pushed} odesláno", cs.secondaryContainer, cs.onSecondaryContainer)
                if (r.filesDown > 0) CountPill(Icons.Default.AttachFile, "↓ ${r.filesDown}", cs.tertiaryContainer, cs.onTertiaryContainer)
                if (r.filesUp > 0) CountPill(Icons.Default.AttachFile, "↑ ${r.filesUp}", cs.tertiaryContainer, cs.onTertiaryContainer)
                if (r.conflicts > 0) CountPill(Icons.Default.Warning, "${r.conflicts} konfliktů", cs.errorContainer, cs.onErrorContainer)
                if (r.merged > 0) CountPill(Icons.Default.MergeType, "${r.merged} sloučeno", cs.secondaryContainer, cs.onSecondaryContainer)
                if (r.errors > 0) CountPill(Icons.Default.ErrorOutline, "${r.errors} chyb", cs.errorContainer, cs.onErrorContainer)
            }
            // co se stáhlo: skupiny s ikonou a počtem
            val byGroup = r.pulledBy.entries.groupBy({ cz.natsu.accountant.ui.syncGroupLabel(it.key) }, { it.value })
                .mapValues { it.value.sum() }.entries.sortedByDescending { it.value }
            if (byGroup.isNotEmpty()) FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((g, n) in byGroup) CountPill(syncGroupIcon(g), "$g $n", cs.surfaceVariant, cs.onSurfaceVariant, small = true)
            }
            // chyby u jednotlivých záznamů: co a proč (bez rozbalení, bývá jich málo)
            if (r.errorItems.isNotEmpty()) Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var allErrors by remember(run.ts) { mutableStateOf(false) }
                for (e in if (allErrors) r.errorItems else r.errorItems.take(5)) Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.ErrorOutline, null, Modifier.padding(top = 2.dp).size(16.dp), tint = cs.error)
                    Column(Modifier.padding(start = 6.dp)) {
                        Text(cz.natsu.accountant.ui.syncGroupLabel(e.collection).replaceFirstChar { it.uppercase() } +
                            (e.title?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelLarge)
                        Text(e.reason, style = MaterialTheme.typography.bodySmall, color = cs.error)
                    }
                }
                if (r.errorItems.size > 5 && !allErrors) TextButton(onClick = { allErrors = true }) {
                    Text("Zobrazit všech ${r.errorItems.size}")
                }
                if (r.errors > r.errorItems.size) Text("…a další (${r.errors - r.errorItems.size}) bez uloženého důvodu",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            run.error?.let {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, Modifier.size(16.dp), tint = cs.error)
                    Text(" $it", color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (open) {
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                val gs = groups
                if (gs == null) Text("Načítám…", style = MaterialTheme.typography.bodySmall)
                else for (g in gs) {
                    Row(Modifier.padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = CircleShape) {
                            Icon(syncGroupIcon(g.label), null, Modifier.padding(6.dp).size(18.dp))
                        }
                        Text(g.label.replaceFirstChar { it.uppercase() }, Modifier.weight(1f).padding(start = 10.dp),
                            style = MaterialTheme.typography.titleSmall)
                        Text("${g.rows.size + g.deleted + g.missing}", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    }
                    val all = g.label in showAll
                    for (d in if (all) g.rows else g.rows.take(GROUP_PREVIEW)) Row(Modifier.fillMaxWidth().padding(start = 40.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(d.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        d.amountMinor?.let { a ->
                            val color = when (d.kind) { "INCOME" -> Color(0xFF2E7D32); "EXPENSE" -> cs.error; else -> cs.onSurface }
                            val sign = when (d.kind) { "INCOME" -> "+"; "EXPENSE" -> "−"; else -> "" }
                            Text(sign + "%,.2f".format(java.util.Locale("cs"), a / 100.0), color = color,
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    if (!all && g.rows.size > GROUP_PREVIEW) TextButton(
                        onClick = { showAll = showAll + g.label }, modifier = Modifier.padding(start = 28.dp),
                    ) { Text("Zobrazit všech ${g.rows.size}") }
                    if (g.deleted > 0) Row(Modifier.padding(start = 40.dp, top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DeleteOutline, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                        Text(" smazáno ${g.deleted}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    if (g.missing > 0) Text("${g.missing} už v telefonu není", Modifier.padding(start = 40.dp, top = 3.dp),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                if (r.pulled > items.size) Text("Zobrazeno posledních ${items.size} z ${r.pulled}.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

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

            val history = remember(version, running) { c.syncAccount.history() }
            if (history.isNotEmpty()) {
                SectionTitle("Historie synchronizace", Modifier.padding(top = 8.dp))
                for (run in history) SyncRunItem(run, c.sync)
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
