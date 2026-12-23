package cz.natsu.accountant.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import cz.natsu.accountant.time.*
import kotlinx.serialization.Serializable

/*
 * Fakturace. Částky jsou v nejmenší jednotce měny faktury (haléře, centy), data jako epoch day.
 * Faktura je koncept, dokud se nevystaví; pak se do ní zkopírují údaje dodavatele a odběratele
 * ([Invoice.supplierSnapshot], [Invoice.clientSnapshot]) a už se nemění – opravuje se dobropisem.
 */

/** Dodavatel (já / moje firma). Obvykle jeden; víc jich je pro víc živností nebo firem. */
@Serializable
@Entity(tableName = "invoice_suppliers")
data class InvoiceSupplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ico: String = "",
    val dic: String = "",
    val street: String = "",
    val city: String = "",
    val zip: String = "",
    val country: String = "CZ",
    val vatPayer: Boolean = false,
    /** Zápis v rejstříku, např. „Fyzická osoba zapsaná v živnostenském rejstříku.“ */
    val registryNote: String = "",
    val email: String = "",
    val phone: String = "",
    val web: String = "",
    /** Výchozí splatnost ve dnech. */
    val dueDays: Int = 14,
    val currency: String = "CZK",
    /** Text v patičce faktury. */
    val footer: String = "",
    /** Výchozí účet v aplikaci pro platbu faktur (viz [PaymentAccounts]); null = první vhodný. */
    val defaultAccountId: Long? = null,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
    /** Vzhled PDF: id vestavěné šablony (viz [InvoiceTemplates]) nebo „custom“. */
    @androidx.room.ColumnInfo(defaultValue = "classic") val template: String = "classic",
    @androidx.room.ColumnInfo(defaultValue = "#1E6FD9") val accentColor: String = "#1E6FD9",
    /** Vlastní šablona (HTML s Mustache), použije se při template = „custom“. */
    @androidx.room.ColumnInfo(defaultValue = "") val customTemplate: String = "",
    /** Logo jako data URI (PNG, zmenšené). */
    @androidx.room.ColumnInfo(defaultValue = "") val logo: String = "",
    /** Šablona upomínky (předmět a text); prázdné = výchozí ([InvoiceReminder]). */
    @androidx.room.ColumnInfo(defaultValue = "") val reminderSubject: String = "",
    @androidx.room.ColumnInfo(defaultValue = "") val reminderText: String = "",
    /** Výdaje u daně z příjmů: procento paušálu (80, 60, 40, 30), 0 = skutečné, -1 = paušální daň (viz [TaxExpenses]). */
    @androidx.room.ColumnInfo(defaultValue = "60") val taxExpenses: Int = 60,
    /** Zdaňovací období DPH v měsících (1 nebo 3). */
    @androidx.room.ColumnInfo(defaultValue = "1") val vatMonths: Int = 1,
    /** Štítek pohybů, které patří k podnikání (skutečné výdaje, příjmy bez faktury). */
    @androidx.room.ColumnInfo(defaultValue = "podnikání") val taxTag: String = TaxExpenses.DEFAULT_TAG,
    /** Údaje pro daňové přiznání a přehled pro ČSSZ (JSON, viz [TaxReturn]). */
    @androidx.room.ColumnInfo(defaultValue = "") val taxData: String = "",
)

enum class InvoiceKind(val label: String) {
    INVOICE("Faktura"), PROFORMA("Zálohová faktura"), CREDIT_NOTE("Dobropis")
}

/** Číselná řada. Další číslo se počítá z vystavených faktur ([InvoiceNumbering.next]), ne z počítadla. */
@Serializable
@Entity(tableName = "invoice_series", indices = [Index("supplierId")])
data class InvoiceSeries(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val supplierId: Long,
    val name: String,
    val kind: InvoiceKind = InvoiceKind.INVOICE,
    /** Formát čísla: {RRRR} / {RR} rok, {MM} měsíc, {NNNN} pořadí (počet N = počet číslic). */
    val format: String = "{RRRR}{NNNN}",
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
)

/** Odběratel. */
@Serializable
@Entity(tableName = "invoice_clients")
data class InvoiceClient(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ico: String = "",
    val dic: String = "",
    val street: String = "",
    val city: String = "",
    val zip: String = "",
    val country: String = "CZ",
    val email: String = "",
    val phone: String = "",
    /** Vlastní splatnost ve dnech; null = podle dodavatele. */
    val dueDays: Int? = null,
    val note: String = "",
    val archived: Boolean = false,
    val createdAt: Long = nowMillis(),
)

enum class InvoiceStatus(val label: String) { DRAFT("Koncept"), ISSUED("Vystavená"), CANCELLED("Stornovaná") }

enum class PaymentMethod(val label: String) { TRANSFER("Převodem"), CASH("Hotově"), CARD("Kartou"), OTHER("Jinak") }

/** Jak jsou zadané ceny položek. U neplátce DPH vždy [NONE]. */
enum class VatMode(val label: String) { NONE("Bez DPH (neplátce)"), WITHOUT_VAT("Ceny bez DPH"), WITH_VAT("Ceny s DPH") }

@Serializable
@Entity(
    tableName = "invoices",
    indices = [Index("supplierId"), Index("clientId"), Index("seriesId"), Index("issueDate")],
)
data class Invoice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: InvoiceKind = InvoiceKind.INVOICE,
    val status: InvoiceStatus = InvoiceStatus.DRAFT,
    val supplierId: Long,
    val seriesId: Long? = null,
    val clientId: Long? = null,
    /** Číslo faktury; u konceptu prázdné (přidělí se při vystavení). */
    val number: String = "",
    val issueDate: Long,
    /** DUZP. */
    val taxDate: Long,
    val dueDate: Long,
    val currency: String = "CZK",
    /** Kurz ČNB k DUZP (Kč za 1 jednotku) u faktury v cizí měně, kvůli DPH v Kč. */
    val exchangeRate: Double? = null,
    val vatMode: VatMode = VatMode.NONE,
    /** Účet v aplikaci, na který se má platit (jeho číslo účtu / IBAN se tiskne na fakturu a do QR). */
    val bankAccountId: Long? = null,
    val paymentMethod: PaymentMethod = PaymentMethod.TRANSFER,
    /** Variabilní symbol; prázdný = číslice z čísla faktury. */
    val variableSymbol: String = "",
    /** Objednávka / číslo zakázky odběratele. */
    val orderNumber: String = "",
    /** Text před položkami („Fakturuji vám…“). */
    val introText: String = "",
    /** Text za položkami. */
    val note: String = "",
    /** U dobropisu opravovaná faktura. */
    val relatedInvoiceId: Long? = null,
    /** Datum úhrady; null = neuhrazeno. */
    val paidDate: Long? = null,
    /** Údaje dodavatele a odběratele v okamžiku vystavení (JSON [InvoiceParty]); u konceptu prázdné. */
    val supplierSnapshot: String = "",
    val clientSnapshot: String = "",
    val createdAt: Long = nowMillis(),
    /** Veřejný odkaz na web: id dokumentu na serveru; prázdné = faktura se nesdílí. */
    @androidx.room.ColumnInfo(defaultValue = "") val publicId: String = "",
    /** Klíč, kterým je dokument šifrovaný (base64url); je jen v odkazu za # a v šifrovaných datech uživatele. */
    @androidx.room.ColumnInfo(defaultValue = "") val publicKey: String = "",
    /** Poslední den platnosti odkazu (epochDay); null = bez omezení. */
    val publicExpires: Long? = null,
    /** Příjem (pohyb na účtu), kterým byla faktura uhrazena; null = bez spárovaného pohybu. */
    val paymentTxId: Long? = null,
    /** Den poslední upomínky (epochDay). */
    val reminderDate: Long? = null,
    /** Opakování: po kolika měsících vystavit další fakturu (0 = neopakuje se). */
    @androidx.room.ColumnInfo(defaultValue = "0") val repeatMonths: Int = 0,
    /** Den vystavení další faktury z opakování (epochDay). */
    val repeatNext: Long? = null,
    /** Poslední den, kdy se ještě smí vystavit (epochDay); null = bez konce. */
    val repeatUntil: Long? = null,
    /** Další fakturu rovnou vystavit (s číslem); jinak vznikne koncept. */
    @androidx.room.ColumnInfo(defaultValue = "0") val repeatIssue: Boolean = false,
    /** Opakování podle plánovaného příjmu: faktura se vystaví [repeatDaysBefore] dní před každým výskytem (splatnost = den výskytu). */
    val repeatPlannedId: Long? = null,
    @androidx.room.ColumnInfo(defaultValue = "7") val repeatDaysBefore: Int = 7,
    /** Faktura vytvořená k výskytu plánované platby (plán a původní den výskytu); potvrzením platby se uhradí. */
    val plannedId: Long? = null,
    val occurrenceDate: Long? = null,
    /** Interní štítek jen pro mě (netiskne se na fakturu). */
    @androidx.room.ColumnInfo(defaultValue = "") val label: String = "",
    /** Zamčená vystavená faktura: nejde upravit ani stornovat, dokud ji uživatel neodemkne. */
    @androidx.room.ColumnInfo(defaultValue = "0") val locked: Boolean = false,
)

@Serializable
@Entity(
    tableName = "invoice_items",
    foreignKeys = [ForeignKey(
        entity = Invoice::class, parentColumns = ["id"], childColumns = ["invoiceId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("invoiceId")],
)
data class InvoiceItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceId: Long,
    val name: String,
    val quantity: Double = 1.0,
    val unit: String = "",
    /** Cena za jednotku (podle [Invoice.vatMode] s DPH nebo bez). Záporná = sleva. */
    val unitPrice: Long,
    /** Sazba DPH v procentech (21, 12, 0). */
    val vatRate: Int = 0,
    val sortOrder: Int = 0,
)

/**
 * Účty v aplikaci, na které se dá fakturovat: typ účtu má pole druhu „Číslo účtu / IBAN“ a je vyplněné.
 * SWIFT se vezme z pole, jehož název obsahuje „SWIFT“ nebo „BIC“.
 */
object PaymentAccounts {
    data class Info(val accountNumber: String, val iban: String, val swift: String) {
        /** „19-2000145399/0800 · CZ65 0800 …“ */
        val text: String get() = listOf(accountNumber, iban.chunked(4).joinToString(" ")).filter(String::isNotBlank).joinToString(" · ")
    }

    fun of(a: Account, type: AccountType?): Info? {
        if (type == null) return null
        var number = ""; var iban = ""; var swift = ""
        for (f in type.fields) {
            val v = a.fieldValues[f.key]?.trim().orEmpty().replace(" ", "")
            if (v.isEmpty()) continue
            val name = (f.label + " " + f.key).lowercase()
            when {
                f.kind == FieldKind.ACCOUNT_NUMBER ->
                    if (v.length >= 15 && v[0].isLetter() && v[1].isLetter()) { if (iban.isEmpty()) iban = v.uppercase() }
                    else if (number.isEmpty()) number = v
                "swift" in name || "bic" in name -> swift = v.uppercase()
            }
        }
        if (iban.isEmpty()) iban = CzechIban.fromAccount(number) ?: ""
        if (number.isEmpty() && iban.isEmpty()) return null
        return Info(number, iban, swift)
    }

    private fun isSwift(f: FieldDef) = (f.label + " " + f.key).lowercase().let { "swift" in it || "bic" in it }
    fun hasAccountField(t: AccountType) = t.fields.any { it.kind == FieldKind.ACCOUNT_NUMBER }
    fun hasSwiftField(t: AccountType) = t.fields.any { isSwift(it) }

    /** Typ, který vypadá jako bankovní účet (ikona banky / spoření, pole „Banka“, název s „účet“ nebo „bank“). */
    fun looksLikeBank(t: AccountType): Boolean {
        val n = t.name.lowercase()
        return t.icon in setOf("bank", "savings") || t.fields.any { it.key == "banka" || it.label.lowercase() == "banka" } ||
            "účet" in n || "ucet" in n || "bank" in n
    }

    /** Typ s doplněnými poli pro faktury: „Číslo účtu / IBAN“, a když [swift], i „SWIFT / BIC“. Existující pole zůstanou. */
    fun withInvoiceFields(t: AccountType, swift: Boolean): AccountType {
        val keys = t.fields.map { it.key }.toMutableSet()
        fun key(base: String) = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.first { it !in keys }.also { keys += it }
        val add = buildList {
            if (!hasAccountField(t)) add(FieldDef(key("cislo_uctu"), "Číslo účtu / IBAN", FieldKind.ACCOUNT_NUMBER))
            if (swift && !hasSwiftField(t)) add(FieldDef(key("swift"), "SWIFT / BIC"))
        }
        return if (add.isEmpty()) t else t.copy(fields = t.fields + add)
    }

    /** Účty pro výběr na faktuře (nearchivované, s číslem účtu nebo IBAN). */
    fun list(accounts: List<Account>, types: List<AccountType>): List<Pair<Account, Info>> {
        val byId = types.associateBy { it.id }
        return accounts.filter { !it.archived }.mapNotNull { a -> of(a, byId[a.typeId])?.let { a to it } }
    }
}

/** Údaje strany faktury zmrazené při vystavení. */
@Serializable
data class InvoiceParty(
    val name: String,
    val ico: String = "",
    val dic: String = "",
    val street: String = "",
    val city: String = "",
    val zip: String = "",
    val country: String = "CZ",
    val email: String = "",
    val phone: String = "",
    val web: String = "",
    val registryNote: String = "",
    val vatPayer: Boolean = false,
) {
    companion object {
        fun of(s: InvoiceSupplier) = InvoiceParty(s.name, s.ico, s.dic, s.street, s.city, s.zip, s.country, s.email, s.phone,
            s.web, s.registryNote, s.vatPayer)
        fun of(c: InvoiceClient) = InvoiceParty(c.name, c.ico, c.dic, c.street, c.city, c.zip, c.country, c.email, c.phone)
    }
}

/** Výpočet součtů faktury včetně rekapitulace DPH. */
object InvoiceMath {
    data class Line(val item: InvoiceItem, val base: Long, val vat: Long, val total: Long)
    data class VatRow(val rate: Int, val base: Long, val vat: Long, val total: Long)
    data class Totals(val lines: List<Line>, val vatRows: List<VatRow>, val base: Long, val vat: Long, val total: Long)

    /** a / b zaokrouhlené matematicky (polovina od nuly), b > 0. */
    private fun roundDiv(a: Long, b: Long): Long = if (a >= 0) (a + b / 2) / b else -((-a + b / 2) / b)

    /** Cena řádku = množství × jednotková cena (množství na tisíciny). */
    fun lineAmount(i: InvoiceItem): Long {
        val milli = kotlin.math.floor(i.quantity * 1000 + 0.5).toLong()
        return roundDiv(i.unitPrice * milli, 1000)
    }

    /**
     * DPH se počítá za každou sazbu ze součtu řádků (ne po řádcích). U cen s DPH:
     * daň = celkem × sazba / (100 + sazba) (§ 37 ZDPH), základ = celkem − daň.
     */
    fun totals(items: List<InvoiceItem>, mode: VatMode): Totals {
        val sorted = items.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        if (mode == VatMode.NONE) {
            val lines = sorted.map { val a = lineAmount(it); Line(it, a, 0, a) }
            val sum = lines.sumOf { it.total }
            return Totals(lines, emptyList(), sum, 0, sum)
        }
        val rows = sorted.groupBy { it.vatRate }.entries.sortedByDescending { it.key }.map { (rate, list) ->
            val sum = list.sumOf { lineAmount(it) }
            if (mode == VatMode.WITHOUT_VAT) { val vat = roundDiv(sum * rate, 100); VatRow(rate, sum, vat, sum + vat) }
            else { val vat = roundDiv(sum * rate, 100L + rate); VatRow(rate, sum - vat, vat, sum) }
        }
        val lines = sorted.map {
            val a = lineAmount(it)
            if (mode == VatMode.WITHOUT_VAT) { val vat = roundDiv(a * it.vatRate, 100); Line(it, a, vat, a + vat) }
            else { val vat = roundDiv(a * it.vatRate, 100L + it.vatRate); Line(it, a - vat, vat, a) }
        }
        return Totals(lines, rows, rows.sumOf { it.base }, rows.sumOf { it.vat }, rows.sumOf { it.total })
    }
}

/** Čísla faktur podle formátu řady. */
object InvoiceNumbering {
    private val TOKEN = Regex("\\{(RRRR|RR|MM|N+)\\}")

    fun format(format: String, year: Int, month: Int, n: Int): String = TOKEN.replace(format) { m ->
        val t = m.groupValues[1]
        when {
            t == "RRRR" -> year.toString()
            t == "RR" -> (year % 100).toString().padStart(2, '0')
            t == "MM" -> month.toString().padStart(2, '0')
            else -> n.toString().padStart(t.length, '0')
        }
    }

    /** Pořadí z čísla [number] vystaveného v daném roce a měsíci, nebo null, když do formátu nepatří. */
    fun sequenceOf(format: String, number: String, year: Int, month: Int): Int? {
        val sb = StringBuilder("^")
        var last = 0
        var hasN = false
        for (m in TOKEN.findAll(format)) {
            sb.append(Regex.escape(format.substring(last, m.range.first)))
            val t = m.groupValues[1]
            sb.append(when {
                t == "RRRR" -> year.toString()
                t == "RR" -> (year % 100).toString().padStart(2, '0')
                t == "MM" -> month.toString().padStart(2, '0')
                else -> { hasN = true; "(\\d{${t.length},})" }
            })
            last = m.range.last + 1
        }
        sb.append(Regex.escape(format.substring(last))).append("$")
        if (!hasN) return null
        return Regex(sb.toString()).find(number)?.groupValues?.get(1)?.toIntOrNull()
    }

    /**
     * Další číslo v řadě pro datum vystavení: o jedno vyšší než nejvyšší číslo, které do řady v tom období patří.
     * Řada s {RRRR}/{RR} začíná každý rok znovu od 1, s {MM} každý měsíc.
     */
    fun next(format: String, existing: Collection<String>, year: Int, month: Int): String {
        val max = existing.mapNotNull { sequenceOf(format, it, year, month) }.maxOrNull() ?: 0
        return format(format, year, month, max + 1)
    }

    /** Variabilní symbol z čísla faktury: jen číslice, nejvýš 10. */
    fun variableSymbol(number: String): String = number.filter { it.isDigit() }.takeLast(10)
}

object Ico {
    /** IČO: 8 číslic (kratší se doplní nulami zleva) s kontrolní číslicí (vážený součet mod 11). */
    fun isValid(ico: String): Boolean {
        val s = ico.trim().padStart(8, '0')
        if (s.length != 8 || !s.all { it.isDigit() }) return false
        val sum = (0 until 7).sumOf { (s[it] - '0') * (8 - it) }
        return (11 - sum % 11) % 10 == s[7] - '0'
    }
}

/** České číslo účtu → IBAN. */
object CzechIban {
    private val ACC = Regex("^(?:(\\d{1,6})-)?(\\d{2,10})/(\\d{4})$")

    /** „19-2000145399/0800“ → „CZ6508000000192000145399“; null = neplatný formát nebo kontrolní součet. */
    fun fromAccount(account: String): String? {
        val m = ACC.find(account.replace(" ", "")) ?: return null
        val prefix = m.groupValues[1].padStart(6, '0')
        val number = m.groupValues[2].padStart(10, '0')
        val bank = m.groupValues[3]
        if (!mod11(prefix) || !mod11(number)) return null
        val bban = bank + prefix + number
        val check = 98 - mod97(bban + "123500") // C=12, Z=35, „00“
        return "CZ" + check.toString().padStart(2, '0') + bban
    }

    /** Kontrolní součet IBAN (jakékoli země). */
    fun isValidIban(iban: String): Boolean {
        val s = iban.replace(" ", "").uppercase()
        if (s.length < 15 || s.length > 34 || !s.all { it.isLetterOrDigit() }) return false
        val r = s.substring(4) + s.substring(0, 4)
        val digits = buildString { for (c in r) if (c.isDigit()) append(c) else append(c - 'A' + 10) }
        return mod97(digits) == 1
    }

    private fun mod97(digits: String): Int = digits.fold(0) { acc, c -> (acc * 10 + (c - '0')) % 97 }

    private val W = intArrayOf(6, 3, 7, 9, 10, 5, 8, 4, 2, 1)
    private fun mod11(part: String): Boolean {
        val p = part.padStart(10, '0')
        return p.indices.sumOf { (p[it] - '0') * W[it] } % 11 == 0
    }
}
