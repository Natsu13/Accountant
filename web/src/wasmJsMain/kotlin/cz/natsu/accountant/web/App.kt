package cz.natsu.accountant.web

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.sync.SyncServers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Light = lightColorScheme(
    primary = Color(0xFF2E6B4F), onPrimary = Color.White,
    primaryContainer = Color(0xFFB2F0CF), onPrimaryContainer = Color(0xFF002114),
    background = Color(0xFFF5F5F7), surface = Color(0xFFFBFBFD),
)

@Composable
fun App() {
    MaterialTheme(colorScheme = Light) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var session by remember { mutableStateOf(Session.restore()) }
            val s = session
            if (s == null) LoginScreen { session = it }
            else {
                val store = remember(s) { VaultStore(s) }
                MainScreen(store, onLogout = {
                    Session.clear(); session = null
                })
            }
        }
    }
}

@Composable
private fun LoginScreen(onLoggedIn: (Session) -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(LocalStorage["lastServer"] ?: origin()) }
    var email by remember { mutableStateOf(LocalStorage["lastEmail"] ?: "") }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    var needTotp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val url = SyncServers.normalize(server)
                onLoggedIn(Session.login(url, email.trim(), password, totp.trim().ifEmpty { null }))
            } catch (e: ApiException) {
                when (e.code) {
                    "totp_required" -> { needTotp = true; error = "Zadej kód z ověřovací aplikace" }
                    "bad_credentials" -> error = "Špatný e-mail nebo heslo"
                    "bad_totp" -> error = "Špatný kód 2FA"
                    else -> error = "Server: ${e.message}"
                }
            } catch (e: Throwable) {
                error = "Nepodařilo se přihlásit: ${e.message ?: e.toString()}"
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Card(Modifier.padding(24.dp).widthIn(max = 420.dp)) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Accountant", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text("Přihlas se stejným účtem jako v aplikaci. Data se dešifrují až v prohlížeči.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(server, { server = it }, label = { Text("Server") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (!server.startsWith("https://") && !SyncServers.isLocalHost(server.substringAfter("://").substringBefore('/').substringBefore(':'))) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                        Text("Server nepoužívá HTTPS. Přihlašuj se jen přes zabezpečené spojení.",
                            Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                OutlinedTextField(password, { password = it }, label = { Text("Heslo") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
                if (needTotp) OutlinedTextField(totp, { totp = it }, label = { Text("Kód 2FA") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Button(::submit, enabled = !busy && email.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Odemykám klíč…") }
                    else Text("Přihlásit")
                }
                Text("Účet a klíč pro obnovení se zakládají v aplikaci (Více → Synchronizace).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

enum class Page(val label: String, val icon: String) { OVERVIEW("Přehled", "◧"), TRANSACTIONS("Pohyby", "☰") }

@Composable
private fun MainScreen(store: VaultStore, onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(Page.OVERVIEW) }
    // první načtení a pak pravidelně (změny z telefonu)
    LaunchedEffect(store) {
        while (true) { store.sync(); delay(60_000) }
    }
    val fin = remember(store.version) { Finance.from(store) }
    val loaded = store.lastSync != null || store.lastError != null

    Row(Modifier.fillMaxSize()) {
        NavigationRail(Modifier.fillMaxHeight()) {
            Spacer(Modifier.height(12.dp))
            for (p in Page.entries) NavigationRailItem(page == p, { page = p },
                icon = { Text(p.icon, style = MaterialTheme.typography.titleLarge) }, label = { Text(p.label) })
            Spacer(Modifier.weight(1f))
            NavigationRailItem(false, { store.syncInBackground() }, enabled = !store.syncing,
                icon = { if (store.syncing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("⟳", style = MaterialTheme.typography.titleLarge) },
                label = { Text("Sync") })
            NavigationRailItem(false, {
                scope.launch { runCatching { store.session.api.logout() }; onLogout() }
            }, icon = { Text("⎋", style = MaterialTheme.typography.titleLarge) }, label = { Text("Odhlásit") })
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.fillMaxSize()) {
            StatusBar(store)
            if (!loaded) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else when (page) {
                Page.OVERVIEW -> OverviewScreen(fin, onOpenTransactions = { page = Page.TRANSACTIONS })
                Page.TRANSACTIONS -> TransactionsScreen(store, fin)
            }
        }
    }
}

@Composable
private fun StatusBar(store: VaultStore) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(store.session.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        val err = store.lastError
        val text = when {
            err != null -> "Chyba synchronizace: $err"
            store.syncing -> "Synchronizuji…"
            store.pending > 0 -> "Čeká na odeslání: ${store.pending}"
            store.lastSync != null -> "Synchronizováno ${formatDateTime(store.lastSync!!)}"
            else -> ""
        }
        Text(text, style = MaterialTheme.typography.bodySmall,
            color = if (err != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (store.conflicts > 0) Text("  · sloučené konflikty: ${store.conflicts}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
