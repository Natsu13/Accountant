package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class WidgetType(val label: String, val description: String, val defaultWidth: Int, val defaultHeight: Int) {
    TOTAL("Celkem peněz", "Součet účtů v přehledu", 4, 1),
    ACCOUNT("Účet", "Zůstatek jednoho účtu", 2, 1),
    ACCOUNTS("Seznam účtů", "Účty v přehledu se zůstatky", 4, 3),
    PIE_CATEGORIES("Výdaje podle kategorií", "Koláč nebo sloupce za období", 4, 3),
    PIE_INCOME_EXPENSE("Příjmy a výdaje", "Koláč nebo sloupce za období", 2, 3),
    PIE_ACCOUNTS("Rozložení peněz", "Koláč nebo sloupce zůstatků účtů", 4, 3),
    FORECAST("Výhled zůstatku", "Graf předpokládaného součtu na dny dopředu", 4, 2),
    PENDING("Čeká na potvrzení", "Plánované pohyby k potvrzení a nadcházející", 4, 2),
    NOTE("Poznámka", "Hodnoty z poznámky s výpočty", 4, 2),
    DEBTS("Dluhy", "Kdo mi dluží a komu dlužím", 2, 2),
    RECENT("Poslední pohyby", "Nejnovější pohyby", 4, 3),
    MONTHLY("Po měsících", "Sloupcový graf příjmů a výdajů po měsících", 4, 3),
    NOTE_TEXT("Poznámka s čísly", "Celá poznámka s dosazenými hodnotami místo proměnných", 4, 3),
    NEXT_PAYMENT("Nejbližší platba", "Nejbližší nadcházející plánovaná platba a pár dalších", 2, 2),
    NOTE_VALUE("Hodnota z poznámky", "Jedna vybraná hodnota z poznámky velkým písmem", 2, 1),
    BUDGETS("Rozpočty", "Čerpání měsíčních rozpočtů kategorií", 4, 2),
    GOALS("Spořicí cíle", "Pokrok spořicích cílů", 4, 2),
    DEBTS_DUE("Očekávané splátky", "Dluhy se splatností: po splatnosti, dnes a nejbližší (všichni nebo jeden člověk)", 2, 2),
    DAILY("Dnes můžeš utratit", "Kolik vychází na den do výplaty po plánovaných platbách a rezervě", 2, 2),
    VOUCHERS("Poukazy a karty", "Platné poukazy a věrnostní karty, klepnutím se ukáže kód", 4, 2),
    INV_OPEN("Neuhrazené faktury", "Kolik čeká na úhradu a kolik je po splatnosti", 2, 2),
    INV_DUE("Splatnost faktur", "Faktury po splatnosti a ty, které brzy budou splatné", 4, 2),
    INV_BILLED("Vyfakturováno", "Součet vystavených faktur za období a srovnání s předchozím", 2, 2),
    INV_MONTHLY("Fakturace po měsících", "Sloupce: vyfakturováno a uhrazeno po měsících", 4, 3),
    INV_CLIENTS("Odběratelé", "Koláč nebo sloupce: komu jsi kolik vyfakturoval", 4, 3),
    INV_TURNOVER("Obrat a limit", "Letošní obrat podle DUZP proti limitu (DPH, paušál)", 4, 1),
    INV_RECENT("Poslední faktury", "Nejnovější faktury se stavem", 4, 3),
    TRIP_LEFT("Zbývá z výletu", "Zbytek rozpočtu v obou měnách a kolik je utraceno", 4, 2),
    TRIP_TODAY("Dnes na výletě", "Denní částka bez toho, co už dnes padlo", 2, 2),
    TRIP_COUNTDOWN("Odpočet výletu", "Za kolik dní začíná, kolikátý je den, po návratu souhrn", 2, 2),
    TRIP_CONVERT("Rychlý převod", "Cena v místní měně hned v korunách a kolik je to z denní částky", 4, 2),
    TRIP_RATE("Kurz měny", "Kurz ČNB, změna za týden a graf", 4, 2),
    TRIP_SPENDING("Výdaje výletu", "Poslední pohyby výletu v obou měnách", 4, 3),
    TRIP_CATEGORIES("Za co výlet", "Útrata výletu podle kategorií", 4, 3),
    TRIP_DAYS("Útrata po dnech", "Sloupec za každý den výletu a denní limit", 4, 3),
    TRIP_DEBTS("Dluhy z výletu", "Kdo ti za výlet dluží a kolik zbývá", 4, 2),
    ;

    val invoice: Boolean get() = name.startsWith("INV_")
    val trip: Boolean get() = name.startsWith("TRIP_")

    companion object {
        /** Výchozí dlaždice nového přehledu fakturace. */
        val INVOICE_PRESET = listOf(INV_OPEN, INV_BILLED, INV_TURNOVER, INV_DUE, INV_MONTHLY, INV_CLIENTS, INV_RECENT)
    }
}

enum class Period(val label: String) {
    THIS_MONTH("Tento měsíc"), LAST_MONTH("Minulý měsíc"), LAST_30("Posledních 30 dní"),
    THIS_YEAR("Tento rok"), ALL("Celé období");

    fun range(today: LocalDate): DateRange = when (this) {
        THIS_MONTH -> DateRange(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth()))
        LAST_MONTH -> today.minusMonths(1).let { DateRange(it.withDayOfMonth(1), it.withDayOfMonth(it.lengthOfMonth())) }
        LAST_30 -> DateRange(today.minusDays(29), today)
        THIS_YEAR -> DateRange(today.withDayOfYear(1), today.withDayOfYear(today.lengthOfYear()))
        ALL -> DateRange(localDate(1900, 1, 1), localDate(2999, 12, 31))
    }
}

/**
 * Dlaždice dashboardu. Mřížka má 4 sloupce: [width] 1–4 sloupců, [height] 1–4 řádků.
 * [config]: accountId, noteId, period, days…
 */
@Serializable
@Entity(tableName = "dashboard_widgets")
data class DashboardWidget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: WidgetType,
    val width: Int,
    val height: Int,
    val sortOrder: Int = 0,
    val config: Map<String, String> = emptyMap(),
) {
    val period: Period get() = config["period"]?.let { runCatching { Period.valueOf(it) }.getOrNull() } ?: Period.THIS_MONTH
    val accountId: Long? get() = config["accountId"]?.toLongOrNull()
    val noteId: Long? get() = config["noteId"]?.toLongOrNull()
    val tripId: Long? get() = config["tripId"]?.toLongOrNull()
    val days: Int get() = config["days"]?.toIntOrNull() ?: 30
    val title: String? get() = config["title"]?.takeIf { it.isNotBlank() }
    /** Zobrazení grafu: koláč nebo sloupce. */
    val bars: Boolean get() = config["style"] == "bars"
    val months: Int get() = config["months"]?.toIntOrNull() ?: 6
    /** Přehled (záložka), do kterého dlaždice patří; bez klíče = výchozí [DEFAULT_BOARD]. */
    val board: String get() = config["board"]?.takeIf { it.isNotBlank() } ?: DEFAULT_BOARD

    companion object {
        const val DEFAULT_BOARD = "Přehled"

        /** Přehledy v pořadí podle nejnižšího sortOrder jejich dlaždic (výchozí první, když nemá dlaždice jinde). */
        fun boards(widgets: List<DashboardWidget>): List<String> =
            widgets.groupBy { it.board }.entries.sortedBy { e -> e.value.minOf { it.sortOrder } }.map { it.key }
                .ifEmpty { listOf(DEFAULT_BOARD) }
    }
}
