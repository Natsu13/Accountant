package cz.natsu.accountant.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.GlobalSearch
import kotlinx.coroutines.delay

/** Místo v aplikaci, které jde najít hledáním: sekce nebo jedno nastavení. [words] = další slova, podle kterých se najde. */
data class SearchPlace(val label: String, val icon: ImageVector, val route: String, val words: String = "", val setting: Boolean = false)

object SearchPlaces {
    /** Slova navíc k názvům sekcí. */
    private val SECTION_WORDS = mapOf(
        NavSection.HOME to "domů widgety dlaždice",
        NavSection.ACCOUNTS to "peněženka banka zůstatek",
        NavSection.TXS to "transakce platby výdaje příjmy převody historie",
        NavSection.PEOPLE to "půjčky dlužníci osoby",
        NavSection.PLANNED to "trvalé příkazy opakované jednorázové termíny",
        NavSection.BUDGETS to "limity",
        NavSection.GOALS to "spoření úspory",
        NavSection.TRIPS to "dovolená cesta rekonstrukce štítek rozpočet",
        NavSection.RECURRING to "pravidelné",
        NavSection.INVOICES to "fakturace dobropis záloha",
        NavSection.PRICE_LIST to "zboží služby rychlá faktura prodej položky",
        NavSection.CLIENTS to "klienti zákazníci ares ič",
        NavSection.FORECAST to "předpověď budoucnost",
        NavSection.NET_WORTH to "čisté jmění graf",
        NavSection.FLOW to "graf sankey",
        NavSection.REPORT to "statistiky html",
        NavSection.YEAR_REPORT to "statistiky html souhrn roku největší výdaje obchody ušetřeno",
        NavSection.MONTH_CLOSE to "kontrola",
        NavSection.UNUSUAL to "upozornění zdražení dvakrát duplicitní platba nad průměrem",
        NavSection.INFLATION to "zdražení zdražování ceny nákup účtenky čsú",
        NavSection.PRICES to "zboží obchody porovnání",
        NavSection.TAXES to "daňové přiznání osvč paušál kontrolní hlášení základ obrat",
        NavSection.DAILY to "denní limit výplata rezerva útrata",
        NavSection.LOANS to "úvěr úrok splátka fixace dluh banka",
        NavSection.METERS to "elektřina plyn voda odečet měřič přeplatek nedoplatek",
        NavSection.SHOPPING to "obchod košík dph účtenka rozdělit seznam",
        NavSection.VOUCHERS to "dárkové karty věrnostní čárový kód slevy",
        NavSection.WARRANTIES to "reklamace doklady účtenky",
        NavSection.NOTES to "výpočty kalkulačka",
        NavSection.BANK_IMPORT to "banka csv pdf air bank",
        NavSection.RATES to "čnb euro dolar převod",
        NavSection.BACKUP to "záloha obnovení zip",
        NavSection.CATEGORIES to "podkategorie barvy",
        NavSection.SYNC to "server účet přihlášení web šifrování",
        NavSection.SETTINGS to "možnosti předvolby",
    )

    private fun setting(label: String, icon: ImageVector, focus: String, words: String) = SearchPlace(label, icon, Routes.settings(focus), words, true)

    val ALL: List<SearchPlace> = buildList {
        NavSection.entries.filter { it != NavSection.SEARCH }.forEach { add(SearchPlace(it.label, it.icon, it.route, it.short + " " + SECTION_WORDS[it].orEmpty())) }
        add(SearchPlace("Najít účtenku podle kódu", Icons.Default.DocumentScanner, Routes.RECEIPT_SEARCH, "qr čárový kód fotka paragon"))
        add(setting("Výchozí měna", Icons.Default.Payments, "currency", "koruna euro"))
        add(setting("Vzhled aplikace", Icons.Default.DarkMode, "theme", "tmavý světlý režim motiv"))
        if (Build.VERSION.SDK_INT >= 31) add(setting("Barvy podle tapety", Icons.Default.Wallpaper, "wallpaper", "dynamické"))
        add(setting("Plovoucí kalkulačka", Icons.Default.Calculate, "calc", "výpočty tlačítko"))
        add(setting("Ikona aplikace", Icons.Default.Palette, "icon", "barva"))
        add(setting("Desetinný oddělovač", Icons.Default.Pin, "decimal", "čárka tečka čísla"))
        add(setting("Upozornění na plány", Icons.Default.NotificationsActive, "notifications", "notifikace oznámení připomenutí dní předem"))
        add(setting("Začátek rozpočtového měsíce", Icons.Default.Savings, "budget", "výplata den rozpočty"))
        add(SearchPlace("Sazby DPH", Icons.Default.Percent, Routes.VAT, "daň procenta země obchod nákup"))
        add(setting("Widget na ploše", Icons.Default.Widgets, "widget", "účty"))
        add(setting("Rychlé zadání (dlaždice)", Icons.Default.Bolt, "quicktile", "rychlé nastavení lišta výdaj"))
        add(setting("Zamykat aplikaci", Icons.Default.Lock, "lock", "zámek otisk pin zabezpečení"))
        add(setting("Barvy kalendáře", Icons.Default.CalendarMonth, "calendar", "červená zelená hranice součet"))
        add(SearchPlace("Párování z notifikací", Icons.Default.NotificationsActive, Routes.BANK_NOTICES, "banka oznámení", true))
        add(SearchPlace("Slova v oznámeních", Icons.Default.Spellcheck, Routes.BANK_NOTICE_WORDS, "banka notifikace", true))
        add(SearchPlace("Dolní lišta", Icons.Default.Apps, Routes.NAV_BAR, "menu navigace připnout", true))
        add(SearchPlace("Lišta přehledu a rychlé akce", Icons.Default.Bolt, Routes.QUICK_ACTIONS, "šablony tlačítka ikony", true))
        add(SearchPlace("Typy účtů", Icons.Default.Tune, Routes.TYPES, "šablony pole", true))
        add(SearchPlace("Automatická záloha", Icons.Default.Backup, Routes.BACKUP, "složka každý den", true))
        add(SearchPlace("Aktualizace kurzů", Icons.Default.CurrencyExchange, Routes.RATES, "automaticky čnb lístek 100 jednotek", true))
        add(SearchPlace("Stav synchronizace", Icons.Default.Devices, Routes.SYNC_STATUS, "zařízení konflikty historie server", true))
        add(SearchPlace("Zabezpečení synchronizace", Icons.Default.Security, Routes.SYNC_SECURITY, "heslo klíč otisk šifrování", true))
        add(SearchPlace("Přijaté doklady", Icons.Default.Receipt, Routes.RECEIVED, "odpočet dph na vstupu nákupy výdaje účtenka isdoc dodavatel"))
        add(SearchPlace("Přiznání k dani a pojištění", Icons.Default.Description, Routes.TAX_RETURN, "daň z příjmů daňové přiznání přehled osvč sociální zdravotní pojištění pojišťovna vzp čssz xml epo finanční úřad"))
        add(SearchPlace("Export faktur", Icons.Default.FileDownload, Routes.INVOICE_EXPORT, "hromadný pdf zip excel csv isdoc pohoda účetní"))
        add(SearchPlace("Import faktur", Icons.Default.FileUpload, Routes.INVOICE_IMPORT, "fakturoid isdoc peppol ubl převod"))
        add(SearchPlace("Dodavatel na fakturách", Icons.Default.Business, Routes.invoiceSettings("SUPPLIER"), "nastavení fakturace dph plátce ič adresa", true))
        add(SearchPlace("Číselné řady faktur", Icons.Default.FormatListNumbered, Routes.invoiceSettings("DOCS"), "nastavení fakturace doklady splatnost číslování", true))
        add(SearchPlace("Vzhled faktur", Icons.Default.Palette, Routes.invoiceSettings("LOOK"), "nastavení fakturace šablona logo barva", true))
        add(SearchPlace("Účet na fakturách", Icons.Default.AccountBalance, Routes.invoiceSettings("PAYMENT"), "nastavení fakturace platby iban qr", true))
        add(SearchPlace("Text upomínky", Icons.Default.Email, Routes.invoiceSettings("REMINDER"), "nastavení fakturace upomínky", true))
    }

    /** Nejdřív shoda v názvu, pak podle dalších slov; jinak v pořadí seznamu (sekce před nastavením). */
    fun find(query: String): List<SearchPlace> =
        ALL.mapNotNull { p -> GlobalSearch.placeRank(p.label, p.words, query)?.let { it to p } }.sortedBy { it.first }.map { it.second }
}

/** Nastavení [key] otevřené z hledání ([focus]): odroluje se k němu a na chvíli se zvýrazní. */
fun Modifier.searchTarget(key: String, focus: String): Modifier = if (key != focus) this else composed {
    val requester = remember { BringIntoViewRequester() }
    var done by rememberSaveable { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    val below = with(LocalDensity.current) { 320.dp.toPx() }
    LaunchedEffect(Unit) {
        if (done) return@LaunchedEffect
        done = true
        delay(300) // až doběhne přechod mezi obrazovkami
        on = true
        requester.bringIntoView(Rect(0f, 0f, 1f, below)) // i s tím, co je pod nadpisem
        delay(1500)
        on = false
    }
    val color by animateColorAsState(if (on) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent, tween(500), label = "searchTarget")
    bringIntoViewRequester(requester).background(color, RoundedCornerShape(8.dp))
}
