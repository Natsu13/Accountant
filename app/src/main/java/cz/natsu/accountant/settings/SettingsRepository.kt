package cz.natsu.accountant.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.DecimalFormatSymbols

enum class DecimalMode { SYSTEM, COMMA, DOT }

enum class AccountSort(val label: String) {
    CUSTOM("Vlastní pořadí"), NAME("Podle názvu"), BALANCE_DESC("Od největšího zůstatku"), BALANCE_ASC("Od nejmenšího zůstatku"),
}

enum class AccountGroup(val label: String) {
    TYPE("Podle typu účtu"), CUSTOM("Podle vlastních skupin"), BANK("Podle banky"), CURRENCY("Podle měny"), NONE("Neseskupovat"),
}

enum class ThemeMode(val label: String) { SYSTEM("Podle telefonu"), LIGHT("Světlý"), DARK("Tmavý") }

data class AppSettings(
    val defaultCurrency: String = "CZK",
    val decimalMode: DecimalMode = DecimalMode.SYSTEM,
    /** Výchozí počet dní předem pro upozornění na plánovaný pohyb. */
    val reminderDays: Int = 3,
    val notifications: Boolean = true,
    /** Hranice barev kalendáře pro součet (ve výchozí měně, nejmenší jednotka). */
    val totalRed: Long? = 100_000,
    val totalGreen: Long? = 2_000_000,
    /** Kalendář: počítat nejisté termíny optimisticky (v závorce). */
    val optimistic: Boolean = false,
    /** Denní automatická záloha (drží posledních AutoBackup.KEEP). */
    val autoBackup: Boolean = true,
    /** Složka pro zálohy (URI ze systémového výběru); null = složka aplikace. */
    val backupFolder: String? = null,
    /** Zámek aplikace otiskem / zámkem telefonu. */
    val appLock: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Barvy z tapety (Android 12+), jinak vlastní paleta aplikace. */
    val dynamicColor: Boolean = true,
    val accountSort: AccountSort = AccountSort.CUSTOM,
    val accountGroup: AccountGroup = AccountGroup.TYPE,
    /** Účty v kalendáři: overview / all / ids:1,2 */
    val calendarAccounts: String = "overview",
    /** Účty ve widgetu na ploše (stejný zápis). */
    val widgetAccounts: String = "overview",
    /** Stahovat kurzy ČNB automaticky (jinak jen tlačítkem). */
    val autoRates: Boolean = false,
    /** Kurz JPY, HUF… za 100 jednotek (jako na lístku ČNB), jinak za 1. */
    val ratesPer100: Boolean = true,
    /** Lišta přehledu a šablony pohybů – JSON [QuickActions]; prázdné = výchozí. */
    val quickActions: String = "",
    /** Den, kterým začíná rozpočtový měsíc (např. 15 = den výplaty); 1 = kalendářní měsíc. */
    val budgetStartDay: Int = 1,
    /** Plovoucí tlačítko kalkulačky na všech obrazovkách. */
    val floatingCalc: Boolean = false,
    /** Barva ikony aplikace – název z [AppIcon]. */
    val appIcon: String = "DEFAULT",
    /** Dolní lišta – klíče sekcí v pořadí (čárkami); prázdné = výchozí. Zbytek je pod „Více“. */
    val navBar: String = "",
    /** Uzavřené měsíce („2026-11,2026-10“) a účty zkontrolované v rozdělané uzávěrce – viz MonthClose. */
    val closedMonths: String = "",
    val closeChecked: String = "",
    /** Skrytá upozornění na neobvyklé platby (klíče čárkami) – viz Unusual. */
    val dismissedAlerts: String = "",
    /** „Kolik můžu dnes utratit“: účty (AccountScope) a rezerva v nejmenší jednotce výchozí měny. */
    val dailyAccounts: String = "overview",
    val dailyReserve: Long = 0,
    /** Upravené sazby DPH (VatEdits), prázdné = výchozí. */
    val vatRates: String = "",
) {
    val quick: QuickActions get() = QuickActions.parse(quickActions)

    val decimalComma: Boolean
        get() = when (decimalMode) {
            DecimalMode.COMMA -> true
            DecimalMode.DOT -> false
            DecimalMode.SYSTEM -> DecimalFormatSymbols.getInstance().decimalSeparator == ','
        }
}

class SettingsRepository(context: Context, prefsName: String = "settings") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read() = fromMap(prefs.all.mapValues { it.value.toString() })

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_settings.value)
        prefs.edit().apply {
            clear()
            toMap(s).forEach { (k, v) -> putString(k, v) }
        }.apply()
        _settings.value = s
    }

    companion object {
        fun toMap(s: AppSettings): Map<String, String> = buildMap {
            put("defaultCurrency", s.defaultCurrency)
            put("decimalMode", s.decimalMode.name)
            put("reminderDays", s.reminderDays.toString())
            put("notifications", s.notifications.toString())
            s.totalRed?.let { put("totalRed", it.toString()) }
            s.totalGreen?.let { put("totalGreen", it.toString()) }
            put("thresholdsSet", "true")
            put("optimistic", s.optimistic.toString())
            put("autoBackup", s.autoBackup.toString())
            s.backupFolder?.let { put("backupFolder", it) }
            put("appLock", s.appLock.toString())
            put("theme", s.theme.name)
            put("dynamicColor", s.dynamicColor.toString())
            put("accountSort", s.accountSort.name)
            put("accountGroup", s.accountGroup.name)
            put("calendarAccounts", s.calendarAccounts)
            put("widgetAccounts", s.widgetAccounts)
            put("autoRates", s.autoRates.toString())
            put("ratesPer100", s.ratesPer100.toString())
            if (s.quickActions.isNotBlank()) put("quickActions", s.quickActions)
            put("budgetStartDay", s.budgetStartDay.toString())
            put("floatingCalc", s.floatingCalc.toString())
            put("appIcon", s.appIcon)
            if (s.navBar.isNotBlank()) put("navBar", s.navBar)
            if (s.closedMonths.isNotBlank()) put("closedMonths", s.closedMonths)
            if (s.closeChecked.isNotBlank()) put("closeChecked", s.closeChecked)
            if (s.dailyAccounts != "overview") put("dailyAccounts", s.dailyAccounts)
            if (s.dailyReserve != 0L) put("dailyReserve", s.dailyReserve.toString())
            if (s.vatRates.isNotBlank()) put("vatRates", s.vatRates)
            if (s.dismissedAlerts.isNotBlank()) put("dismissedAlerts", s.dismissedAlerts)
        }

        fun fromMap(m: Map<String, String>): AppSettings {
            val d = AppSettings()
            val thresholdsSet = m["thresholdsSet"] == "true"
            return AppSettings(
                defaultCurrency = m["defaultCurrency"] ?: d.defaultCurrency,
                decimalMode = runCatching { DecimalMode.valueOf(m["decimalMode"]!!) }.getOrDefault(d.decimalMode),
                reminderDays = m["reminderDays"]?.toIntOrNull() ?: d.reminderDays,
                notifications = m["notifications"]?.toBooleanStrictOrNull() ?: d.notifications,
                totalRed = if (thresholdsSet) m["totalRed"]?.toLongOrNull() else d.totalRed,
                totalGreen = if (thresholdsSet) m["totalGreen"]?.toLongOrNull() else d.totalGreen,
                optimistic = m["optimistic"]?.toBooleanStrictOrNull() ?: d.optimistic,
                autoBackup = m["autoBackup"]?.toBooleanStrictOrNull() ?: d.autoBackup,
                backupFolder = m["backupFolder"],
                appLock = m["appLock"]?.toBooleanStrictOrNull() ?: d.appLock,
                theme = runCatching { ThemeMode.valueOf(m["theme"]!!) }.getOrDefault(d.theme),
                dynamicColor = m["dynamicColor"]?.toBooleanStrictOrNull() ?: d.dynamicColor,
                accountSort = runCatching { AccountSort.valueOf(m["accountSort"]!!) }.getOrDefault(d.accountSort),
                accountGroup = runCatching { AccountGroup.valueOf(m["accountGroup"]!!) }.getOrDefault(d.accountGroup),
                calendarAccounts = m["calendarAccounts"] ?: d.calendarAccounts,
                widgetAccounts = m["widgetAccounts"] ?: d.widgetAccounts,
                autoRates = m["autoRates"]?.toBooleanStrictOrNull() ?: d.autoRates,
                ratesPer100 = m["ratesPer100"]?.toBooleanStrictOrNull() ?: d.ratesPer100,
                quickActions = m["quickActions"] ?: d.quickActions,
                budgetStartDay = m["budgetStartDay"]?.toIntOrNull()?.coerceIn(1, 31) ?: d.budgetStartDay,
                floatingCalc = m["floatingCalc"]?.toBooleanStrictOrNull() ?: d.floatingCalc,
                appIcon = m["appIcon"] ?: d.appIcon,
                navBar = m["navBar"] ?: d.navBar,
                closedMonths = m["closedMonths"] ?: d.closedMonths,
                closeChecked = m["closeChecked"] ?: d.closeChecked,
                dismissedAlerts = m["dismissedAlerts"] ?: d.dismissedAlerts,
                dailyAccounts = m["dailyAccounts"] ?: d.dailyAccounts, dailyReserve = m["dailyReserve"]?.toLongOrNull() ?: 0,
                vatRates = m["vatRates"] ?: d.vatRates,
            )
        }
    }

    /** Import nastavení ze zálohy – složku záloh a zámek ponechá podle tohoto telefonu. */
    fun replaceAll(m: Map<String, String>) = update { cur ->
        fromMap(m).copy(backupFolder = cur.backupFolder, appLock = cur.appLock)
    }
}
