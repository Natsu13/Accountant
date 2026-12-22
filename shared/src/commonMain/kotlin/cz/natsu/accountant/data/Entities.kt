package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
enum class FieldKind(val label: String) {
    TEXT("Text"), NUMBER("Číslo"), ACCOUNT_NUMBER("Číslo účtu / IBAN"), DATE("Datum"), SELECT("Výběr ze seznamu")
}

/** Vlastní pole typu účtu. [key] je stálý klíč, pod kterým se ukládá hodnota v účtu. */
@Serializable
data class FieldDef(
    val key: String,
    val label: String,
    val kind: FieldKind = FieldKind.TEXT,
    /** Možnosti pro [FieldKind.SELECT]. */
    val options: List<String> = emptyList(),
)

@Serializable
@Entity(tableName = "account_types")
data class AccountType(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String = "other",
    val fields: List<FieldDef> = emptyList(),
    val sortOrder: Int = 0,
)

@Serializable
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["alias"], unique = true), Index("typeId")],
)
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val name: String,
    val typeId: Long,
    val currency: String,
    val color: Int,
    /** Hranice pro barvy kalendáře (v měně účtu): pod [redBelow] červená, nad [greenAbove] zelená. */
    val redBelow: Long? = null,
    val greenAbove: Long? = null,
    /** Vlastní ikona; null = ikona typu účtu. */
    val icon: String? = null,
    /** Počáteční zůstatek v nejmenší jednotce měny. */
    val initialBalance: Long = 0,
    val initialExpression: String = "",
    /** Započítat do přehledu, kalendáře a celkové částky. */
    val inOverview: Boolean = true,
    val fieldValues: Map<String, String> = emptyMap(),
    val note: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
    /** Vlastní skupina v seznamu účtů (např. „Spoření“, „Rodina“); prázdné = bez skupiny. */
    @androidx.room.ColumnInfo(defaultValue = "") val groupName: String = "",
)

enum class TxKind(val label: String) {
    EXPENSE("Výdaj"), INCOME("Příjem"), TRANSFER("Převod"), ADJUSTMENT("Oprava zůstatku")
}

@Serializable
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["alias"], unique = true),
        Index("accountId"), Index("toAccountId"), Index("categoryId"), Index("timestamp"), Index("externalId"),
    ],
)
data class Transaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val kind: TxKind,
    val accountId: Long,
    /** Cílový účet u převodu. */
    val toAccountId: Long? = null,
    /** Kladná částka v měně účtu; jen u opravy zůstatku může být záporná. */
    val amount: Long,
    /** Připsaná částka u převodu mezi účty s různou měnou (v měně cílového účtu). */
    val toAmount: Long? = null,
    val categoryId: Long? = null,
    val timestamp: Long,
    val title: String,
    val note: String = "",
    /** Výraz, ze kterého částka vznikla (pro kontrolu). */
    val expression: String = "",
    /** Potvrzený výskyt plánovaného pohybu: jeho id a původní datum výskytu (epochDay). */
    val plannedId: Long? = null,
    val occurrenceDate: Long? = null,
    /** Fotka účtenky (cesta v telefonu). */
    val receiptImage: String? = null,
    /** Přílohy (PDF, obrázky…): cesty v telefonu, jedna na řádek. */
    @androidx.room.ColumnInfo(defaultValue = "") val attachments: String = "",
    /** Štítky oddělené čárkou („jídlo,dovolená“). */
    @androidx.room.ColumnInfo(defaultValue = "") val tags: String = "",
    /** Kód transakce z bankovního výpisu („airbank:172913087192“) – podle něj se pozná už importovaný pohyb. */
    val externalId: String? = null,
    /** Odkud pohyb přišel: „notice:Air Bank“ = zapsán z oznámení banky (automaticky „notice:auto:…“, viz NoticeSource); null = ručně. */
    val source: String? = null,
    /** Příjem od osoby = splátka jejího dluhu (vznikne k němu položka dluhu se značkou „tx:<alias>“). */
    val personId: Long? = null,
    /** Platba v cizí měně: původní částka a měna (50 USD); [amount] je dál v měně účtu. Viz [ForeignPay]. */
    val foreignAmount: Long? = null,
    val foreignCurrency: String? = null,
    /** [amount] je jen odhad podle ČNB, skutečně stržená částka se teprve doplní. */
    @androidx.room.ColumnInfo(defaultValue = "0") val foreignEstimate: Boolean = false,
) {
    val attachmentList: List<String> get() = attachments.lines().filter { it.isNotBlank() }
}

/** Položka účtenky. */
@Serializable
@Entity(
    tableName = "transaction_items",
    foreignKeys = [ForeignKey(
        entity = Transaction::class,
        parentColumns = ["id"],
        childColumns = ["transactionId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("transactionId")],
)
data class TransactionItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val name: String,
    val amount: Long,
    val categoryId: Long? = null,
    val expression: String = "",
    val sortOrder: Int = 0,
    /** Poloha položky na fotce účtenky „l,t,r,b“. */
    val receiptBox: String? = null,
    /** Množství (2 ks, 0,931 kg); null = neuvedeno (1 kus). [amount] je cena za celý řádek. */
    val quantity: Double? = null,
    /** Jednotka množství: ks, kg, g, l; null = kusy. */
    val unit: String? = null,
    /** Položku (nebo její část) platí jiná osoba → vznikne jí dluh „dluží mně“ s rozpisem. */
    val personId: Long? = null,
    /** Kolik z ceny řádku platí osoba; null = celá položka. */
    val personAmount: Long? = null,
    /** Výraz části („/ 5“, „50 %“) – počítá se z ceny položky i po její změně; prázdné = pevná [personAmount]. */
    @androidx.room.ColumnInfo(defaultValue = "") val personExpression: String = "",
    /** Záruka v měsících od data pohybu; null = nehlídá se (viz Warranties). */
    val warrantyMonths: Int? = null,
)

enum class CategoryKind(val label: String) { EXPENSE("Výdaje"), INCOME("Příjmy") }

@Serializable
@Entity(tableName = "categories", indices = [Index("parentId")])
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val parentId: Long? = null,
    val color: Int,
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val sortOrder: Int = 0,
    /** Měsíční rozpočet (limit výdajů) v nejmenší jednotce [budgetCurrency]; null = bez rozpočtu. */
    val budget: Long? = null,
    val budgetCurrency: String? = null,
)
