package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import cz.natsu.accountant.notify.AccountRule
import cz.natsu.accountant.notify.CustomApp
import cz.natsu.accountant.bank.BankProfile
import cz.natsu.accountant.bank.BankProfiles
import cz.natsu.accountant.ui.Dropdown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.produceState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.InputChip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import cz.natsu.accountant.bank.BankNotices
import cz.natsu.accountant.bank.NoticeAnalysis
import cz.natsu.accountant.bank.NoticeWords
import cz.natsu.accountant.bank.WordKind
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.notify.BankNoticeFlow
import cz.natsu.accountant.notify.PendingNotice
import cz.natsu.accountant.notify.RawNotice
import androidx.compose.material.icons.filled.Tune
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun timeText(ts: Long) = SimpleDateFormat("d. M. H:mm", Locale("cs")).format(Date(ts))

/** Nainstalovaná aplikace (z nabídky aplikací): balíček a název. */
private data class InstalledApp(val pkg: String, val label: String)

private fun installedApps(context: android.content.Context): List<InstalledApp> {
    val pm = context.packageManager
    val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.pkg != context.packageName }
        .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}

/** Nastavení: přístup k oznámením, které banky se čtou, účty a poslední zachycená oznámení. */
@Composable
fun BankNoticesSettingsScreen(nav: NavController) {
    val container = LocalContainer.current
    val store = container.bankNotices
    val context = LocalContext.current
    val fin = rememberFinance()
    val config by store.config.collectAsState()
    val accountId = config.account
    val rules = config.rules
    val enabled = config.banks
    val apps = config.apps
    val recent by store.recent.collectAsState()
    var preview by remember { mutableStateOf<RawNotice?>(null) }
    var access by remember { mutableStateOf(BankNoticeFlow.hasAccess(context)) }
    LifecycleResumeEffect(Unit) { access = BankNoticeFlow.hasAccess(context); onPauseOrDispose {} }
    val installed by produceState(emptyList<InstalledApp>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { installedApps(context) }
    }
    val profiles = remember(apps) { store.profiles() }
    fun inPhone(b: BankProfile) = installed.any { b.matches(it.pkg) }
    var showAll by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    AppScaffold(title = "Párování z notifikací", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Platba kartou nebo příchozí platba z oznámení banky se nabídne k zapsání jedním klepnutím. " +
                "Když odpovídá plánované platbě, potvrdí se termín. S automatickým potvrzováním se zapíše rovnou. Pozdější import výpisu ji jen spáruje.",
                style = MaterialTheme.typography.bodyMedium)
            Text(if (access) "Přístup k oznámením je povolený ✓" else "Aplikace zatím nemá přístup k oznámením.",
                color = if (access) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            ActionButton(Icons.Default.NotificationsActive, if (access) "Nastavení přístupu" else "Povolit přístup",
                Modifier.fillMaxWidth(), primary = !access) { context.startActivity(BankNoticeFlow.accessSettingsIntent()) }

            // --- banky ---
            Text("Banky", style = MaterialTheme.typography.titleSmall)
            Text("Čtou se jen oznámení ze zapnutých aplikací. Banky, které máš v telefonu, jsou nahoře.",
                style = MaterialTheme.typography.bodySmall)
            val sorted = profiles.sortedWith(compareByDescending<BankProfile> { it.id in enabled || inPhone(it) })
            val shown = if (showAll) sorted else sorted.filter { it.id in enabled || inPhone(it) || apps.any { a -> a.pkg == it.id } }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (shown.isEmpty()) Text("V telefonu jsem žádnou známou banku nenašel.", Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall)
                    shown.forEach { b ->
                        val custom = apps.any { it.pkg == b.id }
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(b.name, style = MaterialTheme.typography.bodyLarge)
                                Text(when {
                                    custom -> b.id
                                    inPhone(b) -> "v telefonu"
                                    else -> "v telefonu nenalezena"
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (custom) IconButton(onClick = { store.removeApp(b.id) }) { Icon(Icons.Default.Delete, "Odebrat") }
                            Switch(b.id in enabled, { store.setEnabled(b.id, it) })
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(if (showAll) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (showAll) "Jen moje" else "Všechny banky", Modifier.weight(1f), primary = false) { showAll = !showAll }
                ActionButton(Icons.Default.Add, "Jiná aplikace", Modifier.weight(1f), primary = false) { picking = true }
            }

            // --- účty ---
            val accounts = fin.accounts.filter { !it.archived }
            Text("Účty", style = MaterialTheme.typography.titleSmall)
            AccountDropdown("Výchozí účet", accounts, fin.accountById[accountId],
                { store.setAccount(it.id) }, Modifier.fillMaxWidth())
            Text(if (accountId == 0L) "Bez výchozího účtu se zpracují jen oznámení, která odpovídají některému pravidlu níže."
                else "Sem jde každé oznámení, které neodpovídá žádnému pravidlu níže.", style = MaterialTheme.typography.bodySmall)
            AutoSwitch(config.auto, "Platby z oznámení se rovnou zapíšou, bez klepnutí na „Zapsat“. V seznamu mají značku a jdou vrátit. " +
                "U pravidla níže to jde nastavit jinak.", accountId != 0L || rules.isNotEmpty()) { store.setAuto(it) }
            Text("Pravidlo pošle oznámení na jiný účet: podle banky (třeba vše z Fio na účet Fio), podle textu v oznámení " +
                "(název účtu, číslo účtu, konec čísla karty) nebo podle obojího. Pravidla s textem mají přednost; " +
                "na velikosti písmen a diakritice nezáleží.", style = MaterialTheme.typography.bodySmall)
            val ANY = BankProfile("", "Jakákoli banka", emptyList())
            val bankOptions = listOf(ANY) + profiles.filter { it.id in enabled }
            rules.forEachIndexed { i, r ->
                fun update(n: AccountRule?) = store.setRules(rules.toMutableList().also { if (n == null) it.removeAt(i) else it[i] = n })
                val bank = profiles.firstOrNull { it.id == r.bank } ?: ANY
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AccountDropdown("Účet", accounts, fin.accountById[r.accountId], { update(r.copy(accountId = it.id)) },
                                Modifier.weight(1f))
                            IconButton(onClick = { update(null) }) { Icon(Icons.Default.Delete, "Odebrat") }
                        }
                        Dropdown("Banka", (bankOptions + bank).distinctBy { it.id }, bank, { it.name },
                            { update(r.copy(bank = it.id)) }, Modifier.fillMaxWidth().padding(end = 8.dp))
                        OutlinedTextField(r.match, { update(r.copy(match = it)) }, Modifier.fillMaxWidth().padding(end = 8.dp),
                            label = { Text(if (r.bank.isEmpty()) "Text v oznámení" else "Text v oznámení (nepovinné)") },
                            placeholder = { Text("např. Spoření nebo *1234") }, singleLine = true,
                            isError = r.bank.isEmpty() && r.match.isBlank(),
                            supportingText = if (r.bank.isEmpty() && r.match.isBlank()) {
                                { Text("Vyber banku nebo zadej text") }
                            } else null)
                        // stejně jako společné nastavení = nic vlastního (pravidlo se pak mění s ním)
                        AutoSwitch(r.auto ?: config.auto, if (r.auto == null) "Podle společného nastavení" else "Vlastní nastavení pravidla") { on ->
                            update(r.copy(auto = on.takeIf { it != config.auto }))
                        }
                    }
                }
            }
            ActionButton(Icons.Default.Add, "Přidat pravidlo", Modifier.fillMaxWidth(), primary = false, enabled = accounts.isNotEmpty()) {
                store.setRules(rules + AccountRule(accounts.first().id, ""))
            }
            Text("Podrobné nastavení", style = MaterialTheme.typography.titleSmall)
            Text("Slova, podle kterých se pozná příjem, výdaj, zůstatek a co není platba. Tam si jde i vyzkoušet vlastní text.",
                style = MaterialTheme.typography.bodySmall)
            ActionButton(Icons.Default.Tune, "Slova a zkouška textu", Modifier.fillMaxWidth(), primary = false) {
                nav.navigate(Routes.BANK_NOTICE_WORDS)
            }
            Text("Nastavení se zálohuje a synchronizuje s ostatními zařízeními. Samotná oznámení zůstávají jen v tomhle telefonu.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (recent.isNotEmpty()) {
                Text("Poslední zachycená oznámení", style = MaterialTheme.typography.titleSmall)
                Text("Klepni na oznámení: ukáže se, co v něm aplikace našla a proč.",
                    style = MaterialTheme.typography.bodySmall)
                recent.forEach { r ->
                    Column(Modifier.fillMaxWidth().clickable { preview = r }.padding(vertical = 4.dp)) {
                        Text(listOf(timeText(r.ts), r.bank, if (r.parsed) "rozpoznáno" else "nerozpoznáno").filter { it.isNotBlank() }
                            .joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (r.parsed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(listOf(r.title, r.text).filter { it.isNotBlank() }.joinToString(" – "), style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    preview?.let { r -> NoticePreviewDialog(r.title, r.text, r.ts, r.pkg, r.bank, nav, onDismiss = { preview = null }) }
    if (picking) AppPickerDialog(installed.filter { a -> apps.none { it.pkg == a.pkg } }, onDismiss = { picking = false }) { a ->
        picking = false
        val known = BankProfiles.ALL.firstOrNull { it.matches(a.pkg) }
        if (known != null) store.setEnabled(known.id, true) else store.addApp(CustomApp(a.pkg, a.label))
    }
}

@Composable
private fun AutoSwitch(checked: Boolean, hint: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text("Automaticky potvrzovat")
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

/** Výběr aplikace z nainstalovaných (s hledáním). */
@Composable
private fun AppPickerDialog(apps: List<InstalledApp>, onDismiss: () -> Unit, onPick: (InstalledApp) -> Unit) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Číst oznámení z aplikace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Hledat") }, singleLine = true)
                val list = apps.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(list, key = { it.pkg }) { a ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 8.dp)) {
                            Text(a.label, style = MaterialTheme.typography.bodyLarge)
                            Text(a.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Karta na Přehledu: platby z oznámení čekající na zapsání. */
@Composable
fun BankNoticesCard(nav: NavController) {
    val container = LocalContainer.current
    val pending by container.bankNotices.pending.collectAsState()
    if (pending.isEmpty()) return
    val fin = rememberFinance()
    val s = rememberSettings()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) { if (message != null) { kotlinx.coroutines.delay(4000); message = null } }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Z oznámení banky", style = MaterialTheme.typography.titleMedium)
            pending.sortedByDescending { it.ts }.forEach { p -> NoticeRow(p, fin.loaded, s.decimalComma, link = fin.loaded && BankNoticeFlow.matchTx(container, fin, p) != null,
                describe = {
                    if (!fin.loaded) "" else listOfNotNull(
                        p.bank.takeIf { it.isNotBlank() && container.bankNotices.config.value.banks.size > 1 },
                        fin.accountById[container.bankNotices.accountOf(p)]?.name?.takeIf { container.bankNotices.config.value.rules.isNotEmpty() },
                        BankNoticeFlow.describe(container, fin, p),
                    ).joinToString(" · ")
                },
                onRecord = { scope.launch { message = BankNoticeFlow.record(container, p.id) ?: "Nejde zapsat – chybí účet nebo kurz" } },
                onEdit = { nav.navigate(Routes.txEdit(notice = p.id)) },
                onDismiss = { BankNoticeFlow.dismiss(container, p.id) },
            ) }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun NoticeRow(
    p: PendingNotice, loaded: Boolean, decimalComma: Boolean, link: Boolean, describe: () -> String,
    onRecord: () -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(BankNoticeFlow.title(p), style = MaterialTheme.typography.bodyLarge)
                Text(listOf(timeText(p.ts), describe()).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text((if (p.income) "+" else "−") + Money.format(p.amount, p.currency, decimalComma),
                color = if (p.income) cz.natsu.accountant.ui.IncomeColor else MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(if (link) Icons.Default.Link else Icons.Default.Check, if (link) "Propojit" else "Zapsat", Modifier.weight(1f), enabled = loaded, onClick = onRecord)
            ActionButton(Icons.Default.Edit, "Upravit", Modifier.weight(1f), primary = false, onClick = onEdit)
            ActionButton(Icons.Default.Close, "Zahodit", Modifier.weight(1f), primary = false, onClick = onDismiss)
        }
    }
}


// ---------------- podrobné nastavení: slova ----------------

private val WORD_HELP = mapOf(
    WordKind.INCOME to "Když je v oznámení některé z těchhle slov, jde o příjem (pokud před ním není slovo pro výdaj).",
    WordKind.OUTGOING to "Slova pro výdaj. Bez slova pro příjem je platba vždycky výdaj; tahle slova rozhodnou, když jsou obě.",
    WordKind.IGNORE to "Oznámení s tímhle slovem se nezapíše (zamítnutá platba, ověření, přihlášení, reklama…).",
    WordKind.BALANCE to "Částka hned za tímhle slovem je zůstatek nebo limit, ne platba – přeskočí se.",
)

/** Podrobné nastavení: slova pro příjem / výdaj / ignorovat / zůstatek a zkouška vlastního textu. */
@Composable
fun BankNoticeWordsScreen(nav: NavController) {
    val store = LocalContainer.current.bankNotices
    val config by store.config.collectAsState()
    val words = config.words
    var testTitle by remember { mutableStateOf("💳 Platba kartou") }
    var testText by remember { mutableStateOf("245,90 CZK u ALBERT 0123\nZůstatek je 12 345,67 CZK") }

    AppScaffold(title = "Slova v oznámeních", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Slova se hledají na začátku slova a nezáleží na velikosti písmen ani diakritice: „přišl“ najde " +
                "„Přišlo“ i „prisla“. Slovo v uvozovkách (\"kód\") musí být celé – tak „příjem“ nenajde „příjemce“.",
                style = MaterialTheme.typography.bodySmall)

            Text("Vyzkoušet text", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(testTitle, { testTitle = it }, Modifier.fillMaxWidth(), label = { Text("Titulek oznámení") }, singleLine = true)
            OutlinedTextField(testText, { testText = it }, Modifier.fillMaxWidth(), label = { Text("Text oznámení") }, minLines = 2)
            NoticePreview(testTitle, testText, System.currentTimeMillis(), "", "", Modifier.fillMaxWidth())

            WordKind.entries.forEach { k ->
                WordListEditor(k, words.of(k), NoticeWords.DEFAULT.of(k)) { store.setWords(words.with(k, it)) }
            }
            ActionButton(Icons.Default.Restore, "Vše na výchozí", Modifier.fillMaxWidth(), primary = false,
                enabled = words != NoticeWords.DEFAULT) { store.setWords(NoticeWords.DEFAULT) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WordListEditor(kind: WordKind, list: List<String>, defaults: List<String>, onChange: (List<String>) -> Unit) {
    var add by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(wordColor(kind), androidx.compose.foundation.shape.CircleShape))
                Text("  " + kind.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (list != defaults) TextButton(onClick = { onChange(defaults) }) { Text("Výchozí") }
            }
            Text(WORD_HELP[kind].orEmpty(), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                list.forEach { w ->
                    InputChip(selected = false, onClick = { onChange(list - w) }, label = { Text(w) },
                        trailingIcon = { Icon(Icons.Default.Close, "Odebrat", Modifier.size(16.dp)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(add, { add = it }, Modifier.weight(1f), label = { Text("Přidat slovo") }, singleLine = true)
                IconButton(enabled = add.isNotBlank(), onClick = {
                    val w = add.trim()
                    if (w.isNotEmpty() && w !in list) onChange(list + w)
                    add = ""
                }) { Icon(Icons.Default.Add, "Přidat") }
            }
        }
    }
}

// ---------------- náhled oznámení ----------------

@Composable
private fun wordColor(k: WordKind) = when (k) {
    WordKind.INCOME -> cz.natsu.accountant.ui.IncomeColor
    WordKind.OUTGOING -> MaterialTheme.colorScheme.error
    WordKind.IGNORE -> androidx.compose.ui.graphics.Color(0xFFE65100)
    WordKind.BALANCE -> MaterialTheme.colorScheme.outline
}

/** Text s barevně podloženými úseky (částka, obchodník, slova). */
@Composable
private fun highlighted(text: String, offset: Int, a: NoticeAnalysis): androidx.compose.ui.text.AnnotatedString {
    val amountBg = MaterialTheme.colorScheme.primaryContainer
    val merchantBg = MaterialTheme.colorScheme.tertiaryContainer
    val colors = WordKind.entries.associateWith { wordColor(it) }
    val outline = MaterialTheme.colorScheme.outline
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        fun mark(r: IntRange, style: androidx.compose.ui.text.SpanStyle) {
            val s = r.first - offset
            val e = r.last + 1 - offset
            if (e <= 0 || s >= text.length) return
            addStyle(style, maxOf(0, s), minOf(text.length, e))
        }
        a.balanceAmounts.forEach { mark(it, androidx.compose.ui.text.SpanStyle(color = outline,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)) }
        a.merchant?.let { mark(it, androidx.compose.ui.text.SpanStyle(background = merchantBg, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)) }
        a.amount?.let { mark(it, androidx.compose.ui.text.SpanStyle(background = amountBg, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)) }
        a.hits.forEach { h -> mark(h.range, androidx.compose.ui.text.SpanStyle(color = colors.getValue(h.kind),
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)) }
    }
}

/** Ikona aplikace z telefonu (nebo písmeno). */
@Composable
private fun AppIcon(pkg: String, name: String) {
    val context = LocalContext.current
    val bmp = remember(pkg) {
        runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
            ?.let { d -> d.toBitmap(64, 64).asImageBitmap() }
    }
    if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape))
    else Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape),
        contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase().ifEmpty { "?" }, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Oznámení vykreslené jako v liště telefonu, se zvýrazněním toho, co se našlo, a pod ním výsledek rozboru.
 * [pkg] / [bankName] = odkud oznámení přišlo (prázdné u zkoušky textu).
 */
@Composable
fun NoticePreview(title: String, text: String, ts: Long, pkg: String, bankName: String, modifier: Modifier = Modifier) {
    val container = LocalContainer.current
    val store = container.bankNotices
    val config by store.config.collectAsState()
    val fin = rememberFinance()
    val s = rememberSettings()
    val context = LocalContext.current
    val profile = remember(pkg, config) { if (pkg.isEmpty()) null else store.profileOf(pkg) }
    val a = remember(title, text, profile, config.words) { BankNotices.analyze(title, text, profile, config.words) }
    val appName = remember(pkg) {
        if (pkg.isEmpty()) "" else runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: ""
    }
    val shownName = appName.ifEmpty { profile?.name ?: bankName.ifEmpty { "Banka" } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // --- jako oznámení v liště ---
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest, tonalElevation = 2.dp, shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, shownName)
                    Text("  $shownName · ${SimpleDateFormat("H:mm", Locale("cs")).format(Date(ts))}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (title.isNotBlank()) Text(highlighted(title, 0, a), style = MaterialTheme.typography.titleSmall)
                if (text.isNotBlank()) Text(highlighted(text, title.length + 1, a), style = MaterialTheme.typography.bodyMedium)
            }
        }
        // --- legenda ---
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Legend(MaterialTheme.colorScheme.primaryContainer, "částka", filled = true)
            Legend(MaterialTheme.colorScheme.tertiaryContainer, "obchodník", filled = true)
            WordKind.entries.forEach { Legend(wordColor(it), it.label) }
        }
        // --- výsledek ---
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val n = a.notice
                Text(if (n != null) "✓ Rozpoznáno jako platba" else "✗ ${a.verdict}", style = MaterialTheme.typography.titleSmall,
                    color = if (n != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                if (pkg.isNotEmpty() || bankName.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            InfoLine("Aplikace", listOf(appName.ifEmpty { null }, pkg.ifEmpty { null }).filterNotNull().joinToString(" · ").ifEmpty { bankName })
                            InfoLine("Banka", when {
                                profile == null && pkg.isEmpty() -> "$bankName (starší záznam)"
                                profile == null -> "neznámá aplikace – přidej ji v Bankách přes „Jiná aplikace“"
                                profile.id in config.banks -> "${profile.name} · zapnutá"
                                else -> "${profile.name} · vypnutá – oznámení se nečtou"
                            })
                        }
                        if (profile != null) Switch(profile.id in config.banks, { store.setEnabled(profile.id, it) })
                    }
                }
                if (n != null) {
                    InfoLine("Částka", Money.format(n.amount, n.currency, s.decimalComma))
                    InfoLine("Směr", a.direction)
                    InfoLine("Obchodník", n.merchant.ifEmpty { "nenalezen (zapíše se „${if (n.income) "Příchozí platba" else "Platba kartou"}“)" })
                    val bankId = profile?.id ?: ""
                    val ri = store.ruleFor(bankId, a.all)
                    val accId = if (ri >= 0) config.rules[ri].accountId else config.account
                    InfoLine("Účet", when {
                        accId == 0L -> "žádný – nezapíše se (nastav výchozí účet nebo pravidlo)"
                        ri >= 0 -> "${fin.accountById[accId]?.name ?: "?"} · pravidlo ${ri + 1}" +
                            listOfNotNull(config.rules[ri].bank.ifEmpty { null }?.let { b -> store.profiles().firstOrNull { it.id == b }?.name ?: b },
                                config.rules[ri].match.ifBlank { null }?.let { "„$it“" }).joinToString(", ", " (", ")")
                        else -> "${fin.accountById[accId]?.name ?: "?"} · výchozí účet"
                    })
                    if (accId != 0L && fin.loaded) {
                        val p = PendingNotice("preview", ts, n.amount, n.currency, n.income, n.merchant, a.all, accId)
                        InfoLine("Zapíše se", BankNoticeFlow.describe(container, fin, p))
                    }
                }
                val found = a.hits.groupBy { it.kind }
                if (found.isNotEmpty()) InfoLine("Slova", found.entries.joinToString(" · ") { (k, l) ->
                    "${k.label}: " + l.map { it.word }.distinct().joinToString(", ") })
                if (a.balanceAmounts.isNotEmpty()) InfoLine("Přeskočeno", a.balanceAmounts.joinToString(", ") { a.all.substring(it) } + " (zůstatek)")
            }
        }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String, filled: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, if (filled) androidx.compose.foundation.shape.RoundedCornerShape(2.dp) else androidx.compose.foundation.shape.CircleShape))
        Text(" $label", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row {
        Text(label, Modifier.width(90.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

/** Náhled zachyceného oznámení: spodní panel vysunutý celý (výška podle obsahu, nejvýš obrazovka). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NoticePreviewDialog(title: String, text: String, ts: Long, pkg: String, bank: String, nav: NavController, onDismiss: () -> Unit) {
    val state = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)
            .navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Náhled oznámení", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); nav.navigate(Routes.BANK_NOTICE_WORDS) }
                }) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text(" Upravit slova")
                }
            }
            Spacer(Modifier.height(8.dp))
            NoticePreview(title, text, ts, pkg, bank, Modifier.fillMaxWidth())
        }
    }
}
