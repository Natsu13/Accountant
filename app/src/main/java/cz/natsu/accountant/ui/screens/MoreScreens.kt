package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.House
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.NotificationImportant
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SegmentedButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.settings.DecimalMode
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.searchTarget
import cz.natsu.accountant.ui.findActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import cz.natsu.accountant.data.Backup
import cz.natsu.accountant.settings.SettingsRepository
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import cz.natsu.accountant.ui.syncNow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.format.DateTimeFormatter

@Composable
fun MoreScreen(nav: NavController) {
    AppScaffold(title = "Více", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            SyncNowItem(nav)
            MoreItem("Hledat", "Pohyby, položky účtenek, plány, faktury, poznámky, lidé – vše najednou", Icons.Default.Search) { nav.navigate(Routes.SEARCH) }
            SectionTitle("Plánování")
            MoreItem("Plánované pohyby", "Platby, příjmy a převody – opakované i jednorázové, výjimky, potvrzování", Icons.Default.EventRepeat) {
                nav.navigate(Routes.PLANNED)
            }
            MoreItem("Rozpočty", "Měsíční limity výdajů podle kategorií", Icons.Default.Savings) { nav.navigate(Routes.BUDGETS) }
            MoreItem("Předplatné", "Kolik měsíčně a ročně stojí pravidelné platby, zdražení, podíly lidí", Icons.Default.Subscriptions) { nav.navigate(Routes.SUBSCRIPTIONS) }
            MoreItem("Spořicí cíle", "Na co šetříš, kolik měsíčně a kdy to bude", Icons.Default.Flag) { nav.navigate(Routes.GOALS) }
            MoreItem("Kolik můžu dnes utratit", "Částka na den do výplaty po plánovaných platbách a rezervě", Icons.Default.Today) { nav.navigate(Routes.DAILY) }
            MoreItem("Půjčky a hypotéka", "Zbývající dluh, úroky a co udělá mimořádná splátka", Icons.Default.House) { nav.navigate(Routes.LOANS) }
            MoreItem("Výlety a projekty", "Rozpočet na dovolenou nebo rekonstrukci, kolik zbývá a za co to bylo", Icons.Default.Luggage) { nav.navigate(Routes.TRIPS) }
            MoreItem("Najít opakované platby", "Pravidelné pohyby z historie, ze kterých jde udělat plán", Icons.Default.EventRepeat) { nav.navigate(Routes.RECURRING) }

            SectionTitle("Fakturace")
            MoreItem("Faktury", "Vystavení, úhrady, QR platba, dobropisy", Icons.Default.Description) {
                nav.navigate(Routes.INVOICES)
            }
            MoreItem("Odběratelé", "Klienti pro faktury, načtení údajů z ARES podle IČ", Icons.Default.People) {
                nav.navigate(Routes.INVOICE_CLIENTS)
            }
            MoreItem("Daně a DPH", "Podklad pro přiznání: příjmy, výdaje, DPH a kontrolní hlášení", Icons.Default.Gavel) { nav.navigate(Routes.TAXES) }
            MoreItem("Nastavení fakturace", "Dodavatel, plátce DPH, účty pro platbu, číselné řady", Icons.Default.Tune) {
                nav.navigate(Routes.INVOICE_SETTINGS)
            }

            SectionTitle("Přehledy")
            MoreItem("Výhled zůstatku", "Kolik budeš mít za měsíc až rok, nejnižší bod", Icons.AutoMirrored.Filled.ShowChart) {
                nav.navigate(Routes.forecast())
            }
            MoreItem("Vývoj majetku", "Čisté jmění v čase – všechny účty a dluhy lidí", Icons.AutoMirrored.Filled.TrendingUp) { nav.navigate(Routes.NET_WORTH) }
            MoreItem("Tok peněz", "Odkud peníze přišly, přes které účty a kam odešly (graf)", Icons.Default.AccountTree) { nav.navigate(Routes.FLOW) }
            MoreItem("Měsíční přehled", "Report za měsíc jako HTML – náhled, uložení, sdílení", Icons.Default.Assessment) { nav.navigate(Routes.REPORT) }
            MoreItem("Roční přehled", "Rok v číslech – měsíce, majetek, největší výdaje a obchody", Icons.Default.Insights) { nav.navigate(Routes.YEAR_REPORT) }
            MoreItem("Měsíční uzávěrka", "Kategorie, nepotvrzené termíny, rozpočty a kontrola zůstatků", Icons.Default.TaskAlt) { nav.navigate(Routes.MONTH_CLOSE) }
            MoreItem("Neobvyklé platby", "Zdražení, stejná platba dvakrát, útrata nad průměrem", Icons.Default.NotificationImportant) { nav.navigate(Routes.UNUSUAL) }
            MoreItem("Ceny z účtenek", "Najdi položku a porovnej ceny mezi obchody a v čase", Icons.Default.ShoppingCart) { nav.navigate(Routes.PRICES) }
            MoreItem("Osobní inflace", "O kolik zdražil tvůj nákup z účtenek a jak je na tom ČSÚ", Icons.Default.Percent) { nav.navigate(Routes.INFLATION) }
            MoreItem("Energie a zálohy", "Odečty elektřiny, plynu a vody, odhad přeplatku nebo nedoplatku", Icons.Default.Bolt) { nav.navigate(Routes.METERS) }
            MoreItem("Záruky", "Do kdy platí záruka na věci z účtenek", Icons.Default.VerifiedUser) { nav.navigate(Routes.WARRANTIES) }

            SectionTitle("Nástroje")
            MoreItem("Nákupní kalkulačka", "Sčítej nákup v obchodě: DPH, měny, dělení mezi lidi a kolik zbude na účtu", Icons.Default.ShoppingBasket) { nav.navigate(Routes.SHOPPING) }
            MoreItem("Poukazy a karty", "Dárkové poukazy a věrnostní karty s kódem pro pokladnu", Icons.Default.CardGiftcard) { nav.navigate(Routes.VOUCHERS) }
            MoreItem("Poznámky", "Poznámky s výpočty, proměnnými a převody měn", Icons.Default.Calculate) {
                nav.navigate(Routes.NOTES)
            }
            MoreItem("Import výpisu z banky", "PDF Air Bank nebo CSV: spárování, kontrola zůstatku", Icons.Default.UploadFile) {
                nav.navigate(Routes.bankImport())
            }
            MoreItem("Kurzy měn", "Kurzovní lístek ČNB a jeho stažení", Icons.Default.CurrencyExchange) { nav.navigate(Routes.RATES) }
            MoreItem("Export a import", "Všechna data do souboru a zpět", Icons.Default.ImportExport) { nav.navigate(Routes.BACKUP) }

            SectionTitle("Nastavení")
            MoreItem("Synchronizace", "Účet na serveru, šifrování, klíč pro obnovení", Icons.Default.Sync) { nav.navigate(Routes.SYNC) }
            MoreItem("Nastavení", "Měna, oddělovač, upozornění, barvy kalendáře", Icons.Default.Settings) { nav.navigate(Routes.SETTINGS) }
            MoreItem("Dolní lišta", "Které sekce jsou dole v liště a v jakém pořadí", Icons.Default.Apps) {
                nav.navigate(Routes.NAV_BAR)
            }
            MoreItem("Lišta přehledu a rychlé akce", "Tlačítka nahoře na přehledu, pořadí, šablony pohybů", Icons.Default.Bolt) {
                nav.navigate(Routes.QUICK_ACTIONS)
            }
            MoreItem("Kategorie", "Výdaje a příjmy, barvy, podkategorie", Icons.Default.Category) { nav.navigate(Routes.CATEGORIES) }
            MoreItem("Typy účtů", "Šablony účtů a jejich vlastní pole", Icons.Default.Tune) { nav.navigate(Routes.TYPES) }
        }
    }
}

/** Rychlá synchronizace nahoře v menu (jen když je zařízení přihlášené k serveru). */
@Composable
private fun SyncNowItem(nav: NavController) {
    val c = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!remember { c.syncAccount.isLoggedIn }) return
    val running by c.sync.running.collectAsStateWithLifecycle()
    val last = remember(running) { c.syncAccount.state()?.lastSync ?: 0 }
    ListItem(
        modifier = Modifier.clickable(enabled = !running) { c.syncNow(context) },
        leadingContent = {
            if (running) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.Sync, null)
        },
        headlineContent = { Text(if (running) "Synchronizuji…" else "Synchronizovat") },
        supportingContent = { Text(cz.natsu.accountant.ui.screens.lastSyncText(last)) },
        trailingContent = { TextButton(onClick = { nav.navigate(Routes.SYNC_STATUS) }) { Text("Stav") } },
    )
}

@Composable
private fun MoreItem(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
    )
}

private val DATE = DateTimeFormatter.ofPattern("d. M. yyyy")

@Composable
fun RatesScreen(nav: NavController) {
    val container = LocalContainer.current
    val table = rememberRates()
    val s = rememberSettings()
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    AppScaffold(title = "Kurzy měn", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            table?.let { "Kurzovní lístek ČNB ze dne ${it.date.format(DATE)}" }
                                ?: "Kurzy zatím nejsou stažené – převody měn nebudou fungovat.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text("Kurzy se uloží do telefonu a fungují i bez internetu.", style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !syncing, onClick = {
                            syncing = true
                            message = null
                            scope.launch {
                                message = container.rates.sync().fold(
                                    { "Staženo: kurzy ze dne ${it.date.format(DATE)}" },
                                    { "Stažení se nepovedlo: ${it.message}" },
                                )
                                syncing = false
                            }
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (syncing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Sync, null)
                                Text("Sync")
                            }
                        }
                        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Aktualizovat automaticky")
                                Text("Po vyhlášení nového lístku (pracovní dny po 14:30), když je internet.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(s.autoRates, { on ->
                                container.settings.update { it.copy(autoRates = on) }
                                if (on) cz.natsu.accountant.rates.RatesWorker.runNow(context)
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("JPY, HUF… za 100 jednotek")
                                Text("Kurz jako na lístku ČNB (100 ¥ = …), jinak za 1 jednotku.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(s.ratesPer100, { on -> container.settings.update { it.copy(ratesPer100 = on) } })
                        }
                    }
                }
            }
            if (table != null) {
                item { SectionTitle("Kurz v Kč") }
                items(table.rates.entries.toList(), key = { it.key }) { (code, perOne) ->
                    val unit = Currencies.rateUnit(code, s.ratesPer100)
                    val rate = perOne.multiply(java.math.BigDecimal(unit))
                    ListItem(
                        modifier = Modifier.clickable { nav.navigate(cz.natsu.accountant.ui.Routes.rate(code)) },
                        headlineContent = { Text((if (unit > 1) "$unit " else "") + "$code (${Currencies.symbol(code)})") },
                        supportingContent = { Text("Klepni pro vývoj kurzu", style = MaterialTheme.typography.bodySmall) },
                        trailingContent = {
                            Text(Money.formatAmount(rate.setScale(4, RoundingMode.HALF_UP), null, s.decimalComma) + " Kč")
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(nav: NavController, focus: String = "") {
    val container = LocalContainer.current
    val s = rememberSettings()
    val rates = rememberRates()
    val currencies = (listOf(s.defaultCurrency) + Currencies.common + (rates?.rates?.keys ?: emptySet())).distinct()
    val systemSep = DecimalFormatSymbols.getInstance().decimalSeparator

    AppScaffold(title = "Nastavení", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = { nav.navigate(Routes.QUICK_ACTIONS) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Bolt, null)
                Text("  Lišta přehledu a rychlé akce")
            }
            OutlinedButton(onClick = { nav.navigate(Routes.BANK_NOTICES) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.NotificationsActive, null)
                Text("  Párování z notifikací")
            }
            Dropdown(
                "Výchozí měna", currencies, s.defaultCurrency, { "$it (${Currencies.symbol(it)})" },
                { c -> container.settings.update { it.copy(defaultCurrency = c) } }, Modifier.fillMaxWidth().searchTarget("currency", focus),
            )
            Text(
                "Do výchozí měny se přepočítávají přehledy. Nový účet ji dostane předvyplněnou.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Vzhled", Modifier.fillMaxWidth().searchTarget("theme", focus), style = MaterialTheme.typography.titleSmall)
            cz.natsu.accountant.settings.ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier.fillMaxWidth().selectable(s.theme == mode) { container.settings.update { it.copy(theme = mode) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.theme == mode, onClick = null)
                    Text(mode.label, Modifier.padding(start = 8.dp))
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) Row(Modifier.searchTarget("wallpaper", focus), verticalAlignment = Alignment.CenterVertically) {
                Text("Barvy podle tapety", Modifier.weight(1f))
                Switch(s.dynamicColor, { v -> container.settings.update { it.copy(dynamicColor = v) } })
            }
            Row(Modifier.searchTarget("calc", focus), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Plovoucí kalkulačka")
                    Text("Tlačítko na všech obrazovkách (dá se přetáhnout). Umí výpočty, měny, @id i \$součty.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(s.floatingCalc, { v -> container.settings.update { it.copy(floatingCalc = v) } })
            }
            Column(Modifier.searchTarget("icon", focus)) { AppIconPicker(s.appIcon) { key -> container.settings.update { it.copy(appIcon = key) } } }
            Text("Desetinný oddělovač", Modifier.fillMaxWidth().searchTarget("decimal", focus), style = MaterialTheme.typography.titleSmall)
            val options = listOf(
                DecimalMode.SYSTEM to "Podle telefonu ($systemSep)",
                DecimalMode.COMMA to "Čárka (12,50)",
                DecimalMode.DOT to "Tečka (12.50)",
            )
            options.forEach { (mode, label) ->
                Row(
                    Modifier.fillMaxWidth().selectable(s.decimalMode == mode) {
                        container.settings.update { it.copy(decimalMode = mode) }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = s.decimalMode == mode, onClick = null)
                    Text(label, Modifier.padding(start = 8.dp))
                }
            }
            Text(
                "Tečka funguje jako desetinná vždy. Při desetinné čárce odděluj argumenty funkcí středníkem: round(x; 2).",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Upozornění", Modifier.fillMaxWidth().searchTarget("notifications", focus), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Upozorňovat na plánované platby a příjmy", Modifier.weight(1f))
                Switch(s.notifications, { v -> container.settings.update { it.copy(notifications = v) } })
            }
            OutlinedTextField(
                s.reminderDays.toString(),
                { v -> v.filter(Char::isDigit).toIntOrNull()?.let { d -> container.settings.update { it.copy(reminderDays = d) } } },
                label = { Text("Výchozí počet dní předem") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            Text("Rozpočty", Modifier.fillMaxWidth().searchTarget("budget", focus), style = MaterialTheme.typography.titleSmall)
            cz.natsu.accountant.ui.Dropdown(
                "Rozpočtový měsíc začíná", (1..28).toList(), s.budgetStartDay,
                { if (it == 1) "1. dne (kalendářní měsíc)" else "$it. dne v měsíci" },
                { d -> container.settings.update { it.copy(budgetStartDay = d) } }, Modifier.fillMaxWidth(),
            )
            Text("Např. 15, když ti 15. chodí výplata: rozpočet pak běží od 15. do 14. dalšího měsíce.",
                style = MaterialTheme.typography.bodySmall)
            Text("DPH", Modifier.fillMaxWidth().searchTarget("vat", focus), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sazby zemí pro nákupní kalkulačku. Jdou upravit i načíst z internetu.", Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodySmall)
                ActionButton(Icons.Default.Percent, "Sazby DPH", primary = false) { nav.navigate(Routes.VAT) }
            }
            Text("Widget na ploše", Modifier.fillMaxWidth().searchTarget("widget", focus), style = MaterialTheme.typography.titleSmall)
            cz.natsu.accountant.ui.AccountScopePicker(
                cz.natsu.accountant.ui.AccountScope.decode(s.widgetAccounts),
                { sc -> container.settings.update { it.copy(widgetAccounts = sc.encode()) } },
                Modifier.fillMaxWidth(), label = "Účty ve widgetu",
            )
            Text("Widget ukáže součet těchto účtů a jejich nejbližší plánované pohyby.", style = MaterialTheme.typography.bodySmall)
            Text("Rychlé zadání", Modifier.fillMaxWidth().searchTarget("quicktile", focus), style = MaterialTheme.typography.titleSmall)
            Text(
                "Dlaždice v rychlém nastavení telefonu: napíšeš „oběd 150“ a zapíše se výdaj, kategorie a účet podle minula." +
                    if (android.os.Build.VERSION.SDK_INT < 33) " Přidáš ji v úpravách rychlého nastavení (tužka)." else "",
                style = MaterialTheme.typography.bodySmall,
            )
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                val tileContext = LocalContext.current
                ActionButton(Icons.Default.Add, "Přidat dlaždici", primary = false) {
                    cz.natsu.accountant.quick.QuickEntryTile.requestAdd(tileContext) {
                        android.widget.Toast.makeText(tileContext, it, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            Text("Zabezpečení", Modifier.fillMaxWidth().searchTarget("lock", focus), style = MaterialTheme.typography.titleSmall)
            val context = LocalContext.current
            val lockAvailable = remember { cz.natsu.accountant.ui.AppLock.available(context) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Zamykat aplikaci")
                    Text(
                        if (lockAvailable) "Otiskem nebo zámkem telefonu při spuštění a po 30 s v pozadí."
                        else "Nejdřív si v telefonu nastav zámek obrazovky (PIN, gesto, otisk).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(s.appLock, { on ->
                    val activity = context.findActivity()
                    if (activity != null) cz.natsu.accountant.ui.AppLock.prompt(
                        activity, if (on) "Zapnout zámek" else "Vypnout zámek",
                        { container.settings.update { it.copy(appLock = on) } },
                    )
                }, enabled = lockAvailable || s.appLock)
            }
            Text("Barvy kalendáře – součet účtů v přehledu", Modifier.fillMaxWidth().searchTarget("calendar", focus), style = MaterialTheme.typography.titleSmall)
            var red by remember { mutableStateOf(s.totalRed?.let { Money.toInput(it, s.defaultCurrency, s.decimalComma) } ?: "") }
            var green by remember { mutableStateOf(s.totalGreen?.let { Money.toInput(it, s.defaultCurrency, s.decimalComma) } ?: "") }
            val ctx = rememberCalcContext()
            AmountField(red, { v ->
                red = v
                val e = evaluateAmount(v, s.defaultCurrency, ctx)
                if (e.error == null) container.settings.update { it.copy(totalRed = e.minor) }
            }, s.defaultCurrency, "Červená pod", allowNegative = true, hint = "Prázdné = bez barev")
            AmountField(green, { v ->
                green = v
                val e = evaluateAmount(v, s.defaultCurrency, ctx)
                if (e.error == null) container.settings.update { it.copy(totalGreen = e.minor) }
            }, s.defaultCurrency, "Zelená nad", allowNegative = true, hint = "Mezi hranicemi přechod přes oranžovou")
            Text("Vlastní hranice jde nastavit i u každého účtu. Den se obarví podle nejhoršího z nich.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------- Export a import ----------------

@Composable
fun BackupScreen(nav: NavController) {
    val container = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<cz.natsu.accountant.data.BackupFile?>(null) }
    var busy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use {
                        container.backup.exportZip(container.backupSettings(), it)
                    }
                }
                "Exportováno."
            } catch (e: Exception) {
                "Export se nepovedl: ${e.message}"
            }
            busy = false
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    container.backup.read(context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
                }
            } catch (e: Exception) {
                message = "Soubor nejde načíst: ${e.message}"
            }
        }
    }

    AppScaffold(title = "Export a import", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Export uloží všechna data (účty, pohyby, dluhy, plány, nastavení) do ZIPu: data jsou v data.json, fotky účtenek zvlášť ve složce receipts. " +
                "Import je nahradí obsahem souboru.")
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                exportLauncher.launch("accountant-${java.time.LocalDate.now()}.zip")
            }) { Text("Exportovat do souboru") }
            OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "text/plain", "application/octet-stream"))
            }) { Text("Importovat ze souboru") }
            message?.let { Text(it) }
            AutoBackupSection(busy, { busy = it }, { message = it }) { entry ->
                scope.launch {
                    try {
                        pending = withContext(Dispatchers.IO) {
                            container.backup.read(container.autoBackup.open(entry).use { it.readBytes() })
                        }
                    } catch (e: Exception) {
                        message = "Zálohu nejde načíst: ${e.message}"
                    }
                }
            }
        }
    }

    pending?.let { b ->
        val date = java.time.Instant.ofEpochMilli(b.data.exportedAt).atZone(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d. M. yyyy H:mm"))
        cz.natsu.accountant.ui.ConfirmDialog(
            "Nahradit všechna data?",
            "Export z $date obsahuje: ${b.summary}.\n\nSoučasná data v aplikaci se smažou a nahradí. " +
                "Pokud si nejsi jistý, nejdřív udělej export.",
            "Nahradit",
            {
                scope.launch {
                    message = try {
                        container.backup.restore(b)
                        if (b.data.settings.isNotEmpty()) container.restoreSettings(b.data.settings)
                        "Importováno: ${b.summary}."
                    } catch (e: Exception) {
                        "Import se nepovedl, data zůstala beze změny: ${e.message}"
                    }
                }
            },
            { pending = null },
        )
    }
}

/** Denní automatické zálohy: zapnutí, složka, ruční spuštění a obnovení z některé z posledních. */
@Composable
private fun AutoBackupSection(
    busy: Boolean, setBusy: (Boolean) -> Unit, setMessage: (String) -> Unit,
    onRestore: (cz.natsu.accountant.backup.BackupEntry) -> Unit,
) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val auto = container.autoBackup
    var entries by remember { mutableStateOf<List<cz.natsu.accountant.backup.BackupEntry>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh, s.backupFolder) { entries = runCatching { auto.list() }.getOrDefault(emptyList()) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        container.settings.update { it.copy(backupFolder = uri.toString()) }
    }

    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text("Automatická záloha", style = MaterialTheme.typography.titleMedium)
    SwitchRow("Každý den zálohovat (drží posledních ${cz.natsu.accountant.backup.AutoBackup.KEEP})", s.autoBackup) { on ->
        container.settings.update { it.copy(autoBackup = on) }
    }
    Text(auto.location(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { pickFolder.launch(null) }) { Text("Vybrat složku") }
        if (s.backupFolder != null) TextButton(onClick = { container.settings.update { it.copy(backupFolder = null) } }) {
            Text("Složka aplikace")
        }
    }
    OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
        setBusy(true)
        scope.launch {
            try {
                val e = auto.run()
                setMessage("Záloha uložena: ${e.name}")
            } catch (e: Exception) {
                setMessage("Záloha se nepovedla: ${e.message}")
            }
            refresh++
            setBusy(false)
        }
    }) { Text("Zálohovat teď") }
    if (entries.isEmpty()) Text("Zatím žádná automatická záloha.", style = MaterialTheme.typography.bodySmall)
    entries.forEach { e ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.date?.format(DateTimeFormatter.ofPattern("d. M. yyyy")) ?: e.name)
                Text("${(e.size + 1023) / 1024} kB", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(enabled = !busy, onClick = { onRestore(e) }) { Text("Obnovit") }
        }
    }
}

private enum class RateRange(val label: String) { DAY("Den"), WEEK("Týden"), MONTH("Měsíc"), YEAR("Rok") }

/** Vývoj kurzu jedné měny: graf s přepínačem Den / Týden / Měsíc / Rok a změna za období. */
@Composable
fun RateDetailScreen(nav: NavController, code: String) {
    val container = LocalContainer.current
    val s = rememberSettings()
    val table = rememberRates()
    var range by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(RateRange.MONTH) }
    var points by remember { mutableStateOf<List<cz.natsu.accountant.rates.RatePoint>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var offline by remember { mutableStateOf(false) }
    val today = java.time.LocalDate.now()
    val from = when (range) {
        RateRange.DAY -> today.minusDays(14)
        RateRange.WEEK -> today.minusWeeks(1)
        RateRange.MONTH -> today.minusMonths(1)
        RateRange.YEAR -> today.minusYears(1)
    }
    LaunchedEffect(code, range) {
        loading = true
        // Nejdřív uložená historie, pak případně doplnit z ČNB
        points = container.rates.historySince(code, from)
        offline = container.rates.ensureHistory(from).isFailure
        points = container.rates.historySince(code, from)
        loading = false
    }
    val shown = if (range == RateRange.DAY) points.takeLast(2) else points
    val fmtDate = DateTimeFormatter.ofPattern("d. M. yyyy")
    // JPY apod. za 100 jednotek (podle nastavení)
    val unit = Currencies.rateUnit(code, s.ratesPer100)
    fun fmt(v: Double) = Money.formatAmount(java.math.BigDecimal(v * unit).setScale(4, RoundingMode.HALF_UP), null, s.decimalComma) + " Kč"

    AppScaffold(title = "$code (${Currencies.symbol(code)})", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val current = shown.lastOrNull()?.rate ?: table?.rates?.get(code)?.toDouble()
            Text("$unit $code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(current?.let { fmt(it) } ?: "—", style = MaterialTheme.typography.headlineMedium)
            if (shown.size >= 2) {
                val first = shown.first().rate
                val diff = shown.last().rate - first
                val pct = diff / first * 100
                val up = diff >= 0
                Text(
                    (if (up) "▲ +" else "▼ ") + fmt(diff).removeSuffix(" Kč") + " Kč  (" + (if (up) "+" else "") +
                        String.format(java.util.Locale.forLanguageTag("cs"), "%.2f", pct) + " %) za " +
                        when (range) { RateRange.DAY -> "den"; RateRange.WEEK -> "týden"; RateRange.MONTH -> "měsíc"; RateRange.YEAR -> "rok" },
                    color = if (up) cz.natsu.accountant.ui.IncomeColor else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                RateRange.entries.forEachIndexed { i, r ->
                    SegmentedButton(
                        selected = range == r, onClick = { range = r },
                        shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, RateRange.entries.size),
                    ) { Text(r.label) }
                }
            }
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                when {
                    shown.size >= 2 -> cz.natsu.accountant.ui.LineChart(
                        shown.map { java.time.LocalDate.ofEpochDay(it.date).format(fmtDate) to Math.round(it.rate * 10_000) },
                        // fmt násobí jednotkou (100 JPY)
                        { fmt(it / 10_000.0) }, MaterialTheme.colorScheme.primary, Modifier.fillMaxSize(), zeroBased = false,
                    )
                    loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else -> Text("Pro toto období zatím nejsou data.", Modifier.align(Alignment.Center))
                }
            }
            if (shown.size >= 2) Text(
                "${java.time.LocalDate.ofEpochDay(shown.first().date).format(fmtDate)} – " +
                    "${java.time.LocalDate.ofEpochDay(shown.last().date).format(fmtDate)} · ${shown.size} ${if (shown.size in 2..4) "kurzy" else "kurzů"} · " +
                    "min ${fmt(shown.minOf { it.rate })}, max ${fmt(shown.maxOf { it.rate })}. " +
                    "Klepnutím nebo tažením v grafu uvidíš kurz v daný den.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (offline) Text("Bez internetu – ukazuji uloženou historii.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
    }
}
