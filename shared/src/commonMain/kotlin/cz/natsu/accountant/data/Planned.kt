package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class Recurrence(val label: String, val unit: String) {
    NONE("Jednorázově", ""), DAILY("Denně", "dní"), WEEKLY("Týdně", "týdnů"),
    MONTHLY("Měsíčně", "měsíců"), YEARLY("Ročně", "let"),
}

enum class EndType(val label: String) { NEVER("Bez konce"), DATE("Do data"), COUNT("Počet opakování") }

/**
 * Plánovaný pohyb (platba nebo příjem). Data jsou ve dnech od epochy (LocalDate.toEpochDay).
 * [windowDays] > 0 = nejistý termín: přijde mezi datem výskytu a datem + windowDays.
 * [useFormula] = částka se počítá vzorcem z [expression] pro každý výskyt zvlášť (např. pracovni_dny() * 1200).
 */
@Serializable
@Entity(tableName = "planned", indices = [Index(value = ["alias"], unique = true), Index("accountId")])
data class PlannedPayment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val title: String,
    val kind: TxKind,
    val accountId: Long,
    val categoryId: Long? = null,
    val amount: Long = 0,
    val expression: String = "",
    val useFormula: Boolean = false,
    val startDate: Long,
    val recurrence: Recurrence = Recurrence.NONE,
    val interval: Int = 1,
    val windowDays: Int = 0,
    val endType: EndType = EndType.NEVER,
    val endDate: Long? = null,
    val endCount: Int? = null,
    /** Kolik dní předem upozornit; null = výchozí z nastavení. */
    val reminderDays: Int? = null,
    val note: String = "",
    val active: Boolean = true,
    val createdAt: Long = nowMillis(),
    /** Termín musí být pracovní den: sobota → pátek, neděle → pondělí, svátek → další pracovní den. */
    @ColumnInfo(defaultValue = "0") val workdayOnly: Boolean = false,
    /** Pozastaveno od dne (epoch day); null = běží. */
    val pausedFrom: Long? = null,
    /** Pozastaveno do dne včetně; null = do odvolání. */
    val pausedUntil: Long? = null,
    /** Automaticky potvrzovat termíny od tohoto dne (epoch day); null = vypnuto. */
    val autoConfirmFrom: Long? = null,
    /** Částka v cizí měně: při potvrzení po termínu použít kurz ze dne splatnosti. */
    @ColumnInfo(defaultValue = "1") val dueDateRate: Boolean = true,
    /** Štítky oddělené čárkou („jídlo,dovolená“). */
    @androidx.room.ColumnInfo(defaultValue = "") val tags: String = "",
    /** Převod ([kind] = TRANSFER): cílový účet. */
    val toAccountId: Long? = null,
    /** Termíny podle jiného plánu (výplaty): výskyt [followDays] dní po každém jeho výskytu. */
    val followsPlanId: Long? = null,
    @ColumnInfo(defaultValue = "0") val followDays: Int = 0,
    /** Podíly lidí (sdílené předplatné) – viz [PlanShares]; za potvrzený termín vznikne dluh. */
    @ColumnInfo(defaultValue = "") val shares: String = "",
    /** Příjem od osoby (alias): potvrzený termín se zapíše jako splátka jejího dluhu. */
    @ColumnInfo(defaultValue = "") val payer: String = "",
) {
    val isTransfer get() = kind == TxKind.TRANSFER && toAccountId != null

    /**
     * Pevná částka zadaná výrazem s měnou nebo odkazem (např. „50 USD“) se nepočítá jednou při uložení,
     * ale znovu při každém zobrazení – sleduje aktuální kurz, dokud se platba nepotvrdí.
     */
    val followsRate: Boolean
        get() = !useFormula && expression.any { it.isLetter() || it in "€$¥£@" }

    fun isPausedOn(day: Long): Boolean =
        pausedFrom != null && day >= pausedFrom && (pausedUntil == null || day <= pausedUntil)
}

@Serializable
@Entity(
    tableName = "planned_sub_items",
    foreignKeys = [ForeignKey(
        entity = PlannedPayment::class, parentColumns = ["id"], childColumns = ["plannedId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("plannedId")],
)
data class PlannedSubItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plannedId: Long,
    val name: String,
    val amount: Long,
    val expression: String = "",
    val sortOrder: Int = 0,
)

/** Výjimka pro jeden výskyt: zrušit, posunout, jiná částka. [occurrenceDate] = původní datum výskytu. */
@Serializable
@Entity(
    tableName = "planned_exceptions",
    foreignKeys = [ForeignKey(
        entity = PlannedPayment::class, parentColumns = ["id"], childColumns = ["plannedId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["plannedId", "occurrenceDate"], unique = true)],
)
data class PlannedException(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plannedId: Long,
    val occurrenceDate: Long,
    val skip: Boolean = false,
    val movedTo: Long? = null,
    val amount: Long? = null,
)

/**
 * Změna ceny plánu (např. zdražení nájmu). Pevná částka platí od [effectiveFrom] (epoch day);
 * starší termíny se počítají starou cenou. U vzorce se jen zaznamená změna vzorce.
 */
@Serializable
@Entity(
    tableName = "planned_price_changes",
    foreignKeys = [ForeignKey(
        entity = PlannedPayment::class, parentColumns = ["id"], childColumns = ["plannedId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("plannedId")],
)
data class PlannedPriceChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plannedId: Long,
    val effectiveFrom: Long,
    val oldAmount: Long?,
    val newAmount: Long?,
    val oldExpression: String = "",
    val newExpression: String = "",
    val changedAt: Long = nowMillis(),
)

/** Cena plánu v daný den podle historie změn. */
object PriceHistory {
    fun amountOn(p: PlannedPayment, changes: List<PlannedPriceChange>, day: Long): Long {
        val fixed = changes.filter { it.newAmount != null && it.oldAmount != null }
            .sortedWith(compareBy({ it.effectiveFrom }, { it.changedAt }))
        if (fixed.isEmpty()) return p.amount
        if (day < fixed.first().effectiveFrom) return fixed.first().oldAmount!!
        return fixed.last { it.effectiveFrom <= day }.newAmount!!
    }
}
