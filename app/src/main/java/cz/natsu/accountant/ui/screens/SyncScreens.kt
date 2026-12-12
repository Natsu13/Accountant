package cz.natsu.accountant.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import cz.natsu.accountant.sync.ApiException
import cz.natsu.accountant.sync.SyncApi
import cz.natsu.accountant.sync.SyncAuth
import cz.natsu.accountant.sync.SyncServers
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.syncNow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

private const val MIN_PASSWORD = 10

private fun deviceName() = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

/** Srozumitelná hláška k chybě ze serveru nebo sítě. */
private fun errorText(e: Throwable): String = when (e) {
    is ApiException -> when (e.code) {
        "bad_credentials" -> "Špatný e-mail, heslo nebo klíč pro obnovení."
        "totp_required" -> "Zadej kód z aplikace pro dvoufázové ověření."
        "bad_totp" -> "Kód pro dvoufázové ověření nesedí."
        "email_taken" -> "Účet s tímto e-mailem už na serveru je. Přihlas se."
        "registration_closed" -> "Server nepřijímá nové účty."
        "invite_required" -> "Server vyžaduje pozvánku, nebo je pozvánka neplatná."
        "rate_limited" -> "Moc pokusů. Zkus to za chvíli."
        "blocked" -> "Účet je na serveru zablokovaný."
        "vault_exists" -> "Na tomto serveru už je jeden účet pro jednoho uživatele."
        "no_recovery" -> "Účet nemá klíč pro obnovení."
        else -> "Server odmítl požadavek (${e.status} ${e.code})."
    }
    is cz.natsu.accountant.sync.crypto.CryptoException -> "Klíč nesedí. Zkontroluj, že je opsaný celý a bez překlepu."
    is java.net.UnknownHostException -> "Server se nepodařilo najít. Zkontroluj adresu a připojení."
    is java.net.ConnectException, is java.net.SocketTimeoutException -> "Server neodpovídá."
    is javax.net.ssl.SSLException -> "Zabezpečené spojení se nepodařilo navázat (certifikát serveru)."
    else -> e.message ?: e.toString()
}

// ---------- hlavní obrazovka: účet ----------

@Composable
fun SyncAccountScreen(nav: NavController) {
    val c = LocalContainer.current
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val state = remember(version) { c.syncAccount.state()?.takeIf { c.syncAccount.isLoggedIn } }
    // klíč pro obnovení po registraci; dokud ho uživatel nepotvrdí, nepustíme ho dál
    var recovery by remember { mutableStateOf<RecoveryInfo?>(null) }

    // klíč se zobrazí jen jednou: zpět ho nesmí omylem zavřít
    androidx.activity.compose.BackHandler(enabled = recovery != null) {}
    AppScaffold(title = "Synchronizace", onBack = { if (recovery == null) nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val r = recovery
            when {
                r != null -> RecoveryKeyView(r) { recovery = null; c.syncNow(context); version++ }
                state != null -> LoggedInView(state, nav) { version++ }
                else -> SignInView(
                    onRegistered = { recovery = it; c.syncAccountChanged(); version++ },
                    onLoggedIn = { c.syncAccountChanged(); c.syncNow(context); version++ },
                )
            }
        }
    }
}

class RecoveryInfo(val text: String, val qr: String, val email: String, val server: String)

@Composable
private fun ColumnScope.LoggedInView(state: cz.natsu.accountant.sync.SyncAccount.State, nav: NavController, onChange: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by c.sync.running.collectAsStateWithLifecycle()
    val prefs by c.syncPrefs.settings.collectAsStateWithLifecycle()
    var confirmLogout by remember { mutableStateOf(false) }
    // po doběhnutí synchronizace obnovit údaje (čas, chyba)
    LaunchedEffect(running) { if (!running) onChange() }
    // oznámení správce serveru (/.well-known)
    var serverInfo by remember { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(state.server) { serverInfo = runCatching { withContext(Dispatchers.IO) { SyncApi(state.server).info() } }.getOrNull() }
    serverInfo?.let { ServerMessageCard(it); ServerFilesNote(it) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary)
                Text("Šifrováno v telefonu", style = MaterialTheme.typography.titleMedium)
            }
            Text(state.email)
            Text(state.server, style = MaterialTheme.typography.bodySmall)
            Text(lastSyncText(state.lastSync), style = MaterialTheme.typography.bodySmall)
            state.lastError?.let { Text("Poslední chyba: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
    Button(enabled = !running, onClick = { c.syncNow(context) }, modifier = Modifier.fillMaxWidth()) {
        if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(if (running) "  Synchronizuji…" else "Synchronizovat teď")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { nav.navigate(cz.natsu.accountant.ui.Routes.SYNC_STATUS) }, modifier = Modifier.weight(1f)) { Text("Stav") }
        OutlinedButton(onClick = { nav.navigate(cz.natsu.accountant.ui.Routes.SYNC_SECURITY) }, modifier = Modifier.weight(1f)) { Text("Zabezpečení") }
    }

    SectionTitle("Kdy synchronizovat", Modifier.padding(top = 8.dp))
    SwitchRow("Automaticky (po změnách a pravidelně)", prefs.auto) { v -> c.syncPrefs.update { it.copy(auto = v) } }
    if (prefs.auto) {
        SwitchRow("Jen přes Wi-Fi", prefs.wifiOnly) { v -> c.syncPrefs.update { it.copy(wifiOnly = v) } }
        SwitchRow("Jen při nabíjení", prefs.chargingOnly) { v -> c.syncPrefs.update { it.copy(chargingOnly = v) } }
        val intervals = listOf(15 to "15 min", 60 to "1 h", 360 to "6 h", 1440 to "1 den")
        Text("Pravidelně každých", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            intervals.forEachIndexed { i, (min, label) ->
                SegmentedButton(prefs.intervalMin == min, { c.syncPrefs.update { it.copy(intervalMin = min) } },
                    SegmentedButtonDefaults.itemShape(i, intervals.size)) { Text(label) }
            }
        }
    } else Text("Synchronizuje se jen tlačítkem (tady, v menu Více nebo v liště přehledu).",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
    SwitchRow("Účtenky a přílohy jen přes Wi-Fi", prefs.receiptsWifiOnly) { v -> c.syncPrefs.update { it.copy(receiptsWifiOnly = v) } }
    Text("Tlačítko „Synchronizovat“ funguje vždy, i na mobilních datech.",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))

    OutlinedButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Odhlásit") }
    if (confirmLogout) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Odhlásit ze serveru?") },
        text = { Text("Data v telefonu zůstanou. Na serveru zůstanou taky a po novém přihlášení se zase spojí.") },
        confirmButton = {
            TextButton(onClick = {
                confirmLogout = false
                scope.launch { c.syncAuth.logout(); c.syncAccountChanged(); onChange() }
            }) { Text("Odhlásit") }
        },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Zrušit") } },
    )
}

/** Krátké stáří synchronizace pro ikonku v liště: 5s, 3m, 2h, starší jako datum „12. 12.“ (stejně jako web). */
fun syncAgeShort(ms: Long, now: Long = System.currentTimeMillis()): String {
    val s = ((now - ms) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m"
        s < 86400 -> "${s / 3600}h"
        else -> java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { "${it.dayOfMonth}. ${it.monthValue}." }
    }
}

fun lastSyncText(ms: Long): String =
    if (ms <= 0) "Zatím nesynchronizováno"
    else "Naposledy synchronizováno: ${formatDate(ms)} " +
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalTime().toString().take(5)

// ---------- výběr serveru a přihlášení ----------

@Composable
private fun ColumnScope.SignInView(onRegistered: (RecoveryInfo) -> Unit, onLoggedIn: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val official = SyncServers.OFFICIAL
    val last = c.syncAccount.lastServer
    val lastOfficial = official.any { it.url == last }
    var custom by remember { mutableStateOf(official.isEmpty() || (last != null && !lastOfficial)) }
    var pick by remember { mutableStateOf(if (lastOfficial) last!! else official.firstOrNull()?.url ?: "") }
    var customUrl by remember { mutableStateOf(if (lastOfficial) "" else last ?: "") }
    val server = if (custom) SyncServers.normalize(customUrl) else pick
    var info by remember { mutableStateOf<JsonObject?>(null) }
    var infoError by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    LaunchedEffect(server) { info = null; infoError = null }

    Text("Data se zašifrují v telefonu. Server dostane jen zašifrované bloky a heslo nikdy neuvidí.",
        style = MaterialTheme.typography.bodyMedium)
    SectionTitle("Server", Modifier.padding(top = 4.dp))
    official.forEach { s ->
        ListItem(
            modifier = Modifier.clickable { custom = false; pick = s.url },
            leadingContent = { RadioButton(!custom && pick == s.url, onClick = { custom = false; pick = s.url }) },
            headlineContent = { Text(s.name) },
            supportingContent = { Text("${s.url}\n${s.note}") },
        )
    }
    if (official.isNotEmpty()) ListItem(
        modifier = Modifier.clickable { custom = true },
        leadingContent = { RadioButton(custom, onClick = { custom = true }) },
        headlineContent = { Text("Vlastní server") },
    ) else Text("Oficiální servery zatím nejsou. Zadej adresu svého serveru.", style = MaterialTheme.typography.bodySmall)
    if (custom) OutlinedTextField(
        customUrl, { customUrl = it }, label = { Text("Adresa serveru") },
        placeholder = { Text("https://sync.example.cz") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
    )
    val allowed = server.isNotEmpty() && SyncApi.isAllowedUrl(server)
    if (server.isNotEmpty() && !allowed) Text(
        "Bez HTTPS jde jen server v domácí síti (localhost, 192.168.x.x, 10.x.x.x).",
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
    )
    suspend fun check() {
        checking = true; infoError = null
        runCatching { withContext(Dispatchers.IO) { SyncApi(server).info() } }
            .onSuccess { if (it["app"]?.jsonPrimitive?.content == "accountant") info = it else infoError = "Na adrese neběží server pro Accountant." }
            .onFailure { infoError = errorText(it) }
        checking = false
    }
    // naposledy použitý server rovnou ověřit
    LaunchedEffect(Unit) { if (last != null && server == last && allowed) check() }
    OutlinedButton(
        enabled = allowed && !checking,
        onClick = { scope.launch { check() } },
    ) { Text(if (checking) "Ověřuji…" else "Ověřit server") }
    infoError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val i = info ?: return
    ServerInfoCard(i, server)

    val registration = i["registration"]?.jsonPrimitive?.content ?: "closed"
    var tab by remember { mutableIntStateOf(0) }
    val tabs = buildList {
        add("Přihlásit")
        if (registration != "closed") add("Nový účet")
        add("Zapomenuté heslo")
    }
    SecondaryTabRow(selectedTabIndex = tab.coerceAtMost(tabs.lastIndex)) {
        tabs.forEachIndexed { n, t -> Tab(tab == n, onClick = { tab = n }, text = { Text(t) }) }
    }
    when (tabs[tab.coerceAtMost(tabs.lastIndex)]) {
        "Přihlásit" -> LoginForm(c.syncAuth, server, c.syncAccount.lastEmail, onLoggedIn)
        "Nový účet" -> RegisterForm(c.syncAuth, server, registration == "invite", onRegistered)
        else -> RecoverForm(c.syncAuth, server, c.syncAccount.lastEmail, onLoggedIn)
    }
}

/** Oznámení správce serveru (např. plánovaná údržba); nic, když žádné není. */
@Composable
fun ServerMessageCard(info: JsonObject) {
    val text = (info["message"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
    if (text.isNullOrEmpty()) return
    val warn = info["messageLevel"]?.jsonPrimitive?.content == "warn"
    Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (warn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (warn) Icons.Default.Warning else Icons.Default.Campaign, null,
                tint = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Oznámení serveru", style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Server bez synchronizace souborů: upozornit, že účtenky a přílohy zůstanou jen v telefonu. */
@Composable
fun ServerFilesNote(info: JsonObject) {
    if (info["files"]?.jsonPrimitive?.content != "false") return
    Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.CloudOff, null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Server nepodporuje synchronizaci souborů", style = MaterialTheme.typography.titleSmall)
                Text("Synchronizují se jen data. Fotky účtenek a přílohy zůstanou jen v tomto zařízení " +
                    "(zálohuj je exportem zálohy).", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun ServerInfoCard(i: JsonObject, url: String) {
    ServerMessageCard(i)
    ServerFilesNote(i)
    fun s(k: String) = i[k]?.jsonPrimitive?.content
    val tls = url.startsWith("https://")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s("name") ?: "Server", style = MaterialTheme.typography.titleMedium)
            Text("Verze ${s("version")} · " + if (s("mode") == "single") "pro jednoho uživatele" else "pro více uživatelů")
            Text(when (s("registration")) {
                "open" -> "Registrace otevřená"
                "invite" -> "Registrace jen s pozvánkou"
                else -> "Registrace zavřená"
            })
            if (tls) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Přenos šifrovaný (HTTPS)", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (!tls) Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Spojení bez HTTPS", style = MaterialTheme.typography.titleSmall)
                Text("Přenos není šifrovaný, proto to jde jen v domácí síti. Data i heslo jsou šifrovaná v telefonu, " +
                    "ale kdo vidí do sítě, pozná třeba e-mail a kdy synchronizuješ. Pro server z internetu použij HTTPS.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun EmailField(value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, label = { Text("E-mail") }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun SubmitButton(text: String, busy: Boolean, enabled: Boolean, error: String?, onClick: () -> Unit) {
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (busy) "Pracuji… (odvozuji klíč z hesla)" else text)
    }
}

@Composable
private fun LoginForm(auth: SyncAuth, server: String, lastEmail: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(lastEmail ?: "") }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    var needTotp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    EmailField(email) { email = it }
    PasswordField(password, { password = it }, "Heslo")
    if (needTotp) OutlinedTextField(totp, { totp = it.filter(Char::isDigit).take(8) }, label = { Text("Kód z aplikace (2FA)") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
    SubmitButton("Přihlásit", busy, email.isNotBlank() && password.isNotEmpty(), error) {
        busy = true; error = null
        scope.launch {
            runCatching { auth.login(server, email, password, deviceName(), totp.takeIf { needTotp && it.isNotEmpty() }) }
                .onSuccess { onDone() }
                .onFailure { if (it is ApiException && it.code == "totp_required") needTotp = true; error = errorText(it) }
            busy = false
        }
    }
    Text("Data z telefonu se po přihlášení spojí s daty na serveru.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RegisterForm(auth: SyncAuth, server: String, needInvite: Boolean, onDone: (RecoveryInfo) -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var understood by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    EmailField(email) { email = it }
    PasswordField(password, { password = it }, "Heslo (aspoň $MIN_PASSWORD znaků)")
    PasswordField(password2, { password2 = it }, "Heslo znovu")
    if (password2.isNotEmpty() && password != password2) Text("Hesla se liší.", color = MaterialTheme.colorScheme.error)
    if (needInvite) OutlinedTextField(invite, { invite = it }, label = { Text("Pozvánka") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.clickable { understood = !understood }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(understood, { understood = it })
        Text("Rozumím, že heslo nikdo nezná. Když zapomenu heslo i klíč pro obnovení, data ze serveru nepůjdou otevřít.",
            style = MaterialTheme.typography.bodySmall)
    }
    val ok = email.contains('@') && password.length >= MIN_PASSWORD && password == password2 && understood &&
        (!needInvite || invite.isNotBlank())
    SubmitButton("Vytvořit účet", busy, ok, error) {
        busy = true; error = null
        scope.launch {
            runCatching { auth.register(server, email, password, deviceName(), invite.takeIf { needInvite }) }
                .onSuccess { onDone(RecoveryInfo(it.text, it.qr, email.trim(), server)) }
                .onFailure { error = errorText(it) }
            busy = false
        }
    }
}

@Composable
private fun RecoverForm(auth: SyncAuth, server: String, lastEmail: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(lastEmail ?: "") }
    var key by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Text("Klíčem pro obnovení nastavíš nové heslo. Data na serveru zůstanou. Ostatní zařízení se pak musí přihlásit znovu.",
        style = MaterialTheme.typography.bodySmall)
    EmailField(email) { email = it }
    OutlinedTextField(key, { key = it.uppercase() }, label = { Text("Klíč pro obnovení") },
        placeholder = { Text("XXXXX-XXXXX-…") }, minLines = 2, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier.fillMaxWidth())
    PasswordField(password, { password = it }, "Nové heslo (aspoň $MIN_PASSWORD znaků)")
    PasswordField(password2, { password2 = it }, "Nové heslo znovu")
    if (password2.isNotEmpty() && password != password2) Text("Hesla se liší.", color = MaterialTheme.colorScheme.error)
    val ok = email.contains('@') && key.count { it.isLetterOrDigit() } >= 55 && password.length >= MIN_PASSWORD && password == password2
    SubmitButton("Obnovit a přihlásit", busy, ok, error) {
        busy = true; error = null
        scope.launch {
            runCatching { auth.recover(server, email, key, password, deviceName()) }
                .onSuccess { onDone() }
                .onFailure { error = errorText(it) }
            busy = false
        }
    }
}

// ---------- klíč pro obnovení ----------

fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val px = IntArray(size * size) { if (m[it % size, it / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

/** List A4 (150 dpi) s QR kódem a textem klíče na uložení. */
private fun recoverySheet(r: RecoveryInfo): Bitmap {
    val w = 1240; val h = 1754
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(android.graphics.Color.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
    var y = 160f
    fun line(t: String, size: Float, bold: Boolean = false, mono: Boolean = false, gap: Float = 1.6f) {
        p.textSize = size
        p.typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        cv.drawText(t, 120f, y, p); y += size * gap
    }
    line("Accountant – klíč pro obnovení", 56f, bold = true)
    line("Účet: ${r.email}", 34f)
    line("Server: ${r.server}", 34f)
    line("Vytvořeno: ${LocalDate.now()}", 34f, gap = 2.4f)
    cv.drawBitmap(qrBitmap(r.qr, 620), 120f, y, null); y += 620f + 90f
    r.text.split('-').chunked(4).forEach { line(it.joinToString("-"), 52f, bold = true, mono = true, gap = 1.5f) }
    y += 40f
    listOf(
        "Klíčem jde nastavit nové heslo, když to staré zapomeneš.",
        "Kdo má tento klíč a zná tvůj e-mail, dostane se k datům.",
        "Ulož ho na bezpečné místo, ne do stejného telefonu bez zámku.",
    ).forEach { line(it, 30f) }
    return bmp
}

private fun printRecovery(context: Context, r: RecoveryInfo) {
    val png = java.io.ByteArrayOutputStream().also { qrBitmap(r.qr, 600).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    val b64 = android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP)
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
    val html = """<html><body style="font-family:sans-serif;padding:24px">
        <h1>Accountant – klíč pro obnovení</h1>
        <p>Účet: ${esc(r.email)}<br>Server: ${esc(r.server)}<br>Vytvořeno: ${LocalDate.now()}</p>
        <img src="data:image/png;base64,$b64" style="width:7cm;height:7cm">
        <p style="font-family:monospace;font-size:22pt;font-weight:bold">${r.text.split('-').chunked(4).joinToString("<br>") { it.joinToString("-") }}</p>
        <p>Klíčem jde nastavit nové heslo, když to staré zapomeneš.<br>Kdo má tento klíč a zná tvůj e-mail, dostane se k datům.</p>
        </body></html>"""
    val web = WebView(context)
    PrintHolder.view = web // tisk běží asynchronně, WebView musí přežít
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print("Accountant – klíč pro obnovení", view.createPrintDocumentAdapter("accountant-klic"), null)
        }
    }
    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
}

private object PrintHolder { var view: WebView? = null }

@Composable
private fun ColumnScope.RecoveryKeyView(r: RecoveryInfo, onDone: () -> Unit) {
    val context = LocalContext.current
    val qr = remember(r.qr) { qrBitmap(r.qr, 512).asImageBitmap() }
    val groups = remember(r.text) { r.text.split('-') }
    // dvě náhodné skupiny k opsání: ověří, že si klíč opravdu uložil
    val ask = remember(r.text) { groups.indices.shuffled().take(2).sorted() }
    val answers = remember(r.text) { mutableStateOf(List(2) { "" }) }
    var saved by remember { mutableStateOf<String?>(null) }
    // 0 = ukázat klíč, 1 = kontrola bez klíče na obrazovce (ověří, že si ho opravdu uložil)
    var step by remember { mutableIntStateOf(0) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) saved = runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { recoverySheet(r).compress(Bitmap.CompressFormat.PNG, 100, it) }
            "Uloženo."
        }.getOrElse { "Uložení selhalo: ${it.message}" }
    }

    if (step == 1) {
        RecoveryCheck(groups, ask, answers, onBack = { step = 0 }, onDone = onDone)
        return
    }
    Text("Klíč pro obnovení", style = MaterialTheme.typography.headlineSmall)
    Text("Když zapomeneš heslo, jen tímto klíčem se dostaneš k datům. Server ho nezná a nikdo ho nedokáže obnovit. " +
        "Vytiskni si ho nebo ulož na bezpečné místo.", style = MaterialTheme.typography.bodyMedium)
    Image(qr, "QR kód klíče", Modifier.size(220.dp).align(Alignment.CenterHorizontally).background(Color.White))
    Card(Modifier.fillMaxWidth()) {
        Text(groups.chunked(4).joinToString("\n") { it.joinToString("-") },
            fontFamily = FontFamily.Monospace, fontSize = 18.sp, modifier = Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { printRecovery(context, r) }) { Icon(Icons.Default.Print, null); Text(" Tisk") }
        OutlinedButton(onClick = { save.launch("accountant-klic-pro-obnoveni.png") }) { Icon(Icons.Default.Save, null); Text(" Uložit") }
        OutlinedButton(onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Klíč pro obnovení", r.text).apply {
                description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            })
            saved = "Zkopírováno. Vlož ho hned do správce hesel."
        }) { Icon(Icons.Default.ContentCopy, null); Text(" Kopírovat") }
    }
    saved?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

    Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) { Text("Klíč mám uložený, pokračovat") }
}

@Composable
private fun ColumnScope.RecoveryCheck(
    groups: List<String>, ask: List<Int>, answers: androidx.compose.runtime.MutableState<List<String>>,
    onBack: () -> Unit, onDone: () -> Unit,
) {
    fun norm(s: String) = s.uppercase().replace('I', '1').replace('L', '1').replace('O', '0')
    Text("Kontrola klíče", style = MaterialTheme.typography.headlineSmall)
    Text("Vezmi uložený nebo vytištěný klíč a opiš z něj skupiny č. ${ask[0] + 1} a ${ask[1] + 1} " +
        "(skupiny se počítají zleva, oddělují je pomlčky).", style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ask.forEachIndexed { n, g ->
            OutlinedTextField(
                answers.value[n], { v -> answers.value = answers.value.toMutableList().also { it[n] = v.uppercase().filter(Char::isLetterOrDigit).take(5) } },
                label = { Text("Skupina ${g + 1}") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1f),
            )
        }
    }
    val filled = answers.value.all { it.length == 5 }
    val ok = ask.indices.all { norm(answers.value[it]) == groups[ask[it]] }
    if (filled && !ok) Text("Nesedí. Zkontroluj, že máš klíč uložený správně.", color = MaterialTheme.colorScheme.error)
    Button(onClick = onDone, enabled = ok, modifier = Modifier.fillMaxWidth()) { Text("Hotovo") }
    TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Ukázat klíč znovu") }
}
