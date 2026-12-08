package cz.natsu.accountant.bank

import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

enum class RowStatus(val label: String) {
    NEW("Nespárované – přidají se jako nové"),
    PLANNED("Potvrdí plánovanou platbu"),
    MATCHED("Spárované s pohybem v aplikaci"),
    DUPLICATE("Už importované – přeskočí se"),
}

/** Řádek importu s tím, co se s ním stane. Uživatel může měnit [include], [kind], [title], [categoryId], [otherAccountId]. */
data class ImportRow(
    val bank: BankRow,
    val status: RowStatus,
    val include: Boolean,
    val kind: TxKind,
    val title: String,
    val categoryId: Long?,
    /** Druhý účet převodu (odkud přišly / kam odešly peníze). */
    val otherAccountId: Long? = null,
    val matchedTx: Transaction? = null,
    val occurrence: Occurrence? = null,
) {
    val externalId: String get() = BankImport.externalId(bank)
}

/** Kontrola zůstatku: [statement] podle banky, [app] podle aplikace (po importu vybraných řádků). */
data class BalanceCheck(val date: LocalDate, val statement: Long, val app: Long) {
    val diff: Long get() = statement - app
}

object BankImport {
    /** Tolerance data při párování (dny): karta se zaúčtuje i pár dní po zaplacení. */
    const val DAYS = 5

    fun externalId(r: BankRow) = "${r.source}:${r.code}"

    /** Jen číslice čísla účtu bez kódu banky: „1692399044 / 3030“ → „1692399044“. */
    fun accountDigits(s: String): String = s.substringBefore('/').filter(Char::isDigit).trimStart('0')

    /** Účet v aplikaci, jehož číslo účtu nebo IBAN odpovídá [number]. */
    fun findAccount(accounts: List<Account>, number: String?): Account? {
        val d = number?.let(::accountDigits)?.takeIf { it.length >= 4 } ?: return null
        return accounts.firstOrNull { a ->
            a.fieldValues.values.any { v ->
                val digits = v.filter(Char::isDigit)
                if (v.trim().startsWith("CZ", ignoreCase = true)) digits.trimStart('0').endsWith(d) || digits.endsWith(d)
                else accountDigits(v) == d
            }
        }
    }

    /** O kolik pohyb změnil zůstatek účtu [accountId] (null = účtu se netýká). */
    fun effect(t: Transaction, accountId: Long): Long? = when {
        t.kind == TxKind.TRANSFER && t.toAccountId == accountId && t.accountId != accountId -> t.toAmount ?: t.amount
        t.accountId != accountId -> null
        t.kind == TxKind.EXPENSE || t.kind == TxKind.TRANSFER -> -t.amount
        else -> t.amount
    }

    private fun day(ts: Long) = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun near(d: LocalDate, r: BankRow, days: Int = DAYS) =
        abs(d.toEpochDay() - r.booked.toEpochDay()) <= days || abs(d.toEpochDay() - r.executed.toEpochDay()) <= days

    /** Klíč obchodníka pro učení kategorií: první dvě slova bez diakritiky. */
    fun key(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
            .split(Regex("[^a-z0-9*]+")).filter { it.isNotBlank() }.take(2).joinToString(" ")

    /**
     * Připraví import: už importované, spárované s existujícím pohybem, potvrzení plánované platby a nové.
     * [occurrences] = výskyty plánů kolem období výpisu.
     */
    fun plan(st: BankStatement, accountId: Long, fin: FinanceState, occurrences: List<Occurrence>): List<ImportRow> {
        val byExternal = fin.transactions.filter { it.externalId != null }.associateBy { it.externalId }
        val free = fin.transactions.filter { it.externalId == null && effect(it, accountId) != null }.toMutableList()
        val prefix = st.rows.firstOrNull()?.source?.let { "$it:" }
        val importedOther = fin.transactions.filter { t ->
            t.externalId != null && prefix != null && !t.externalId.startsWith(prefix) && effect(t, accountId) != null
        }.toMutableList()
        val freeOcc = occurrences.filter {
            it.touches(listOf(accountId)) && it.confirmedTx == null && !it.skipped && it.amount != null
        }.toMutableList()
        // Naučené kategorie: obchodník → kategorie nejnovějšího pohybu se stejným klíčem
        val learned = HashMap<Pair<TxKind, String>, Long>()
        val learnedFirst = HashMap<Pair<TxKind, String>, Long>()
        fin.transactions.sortedBy { it.timestamp }.forEach { t ->
            if (t.categoryId != null) {
                learned[t.kind to key(t.title)] = t.categoryId
                learnedFirst[t.kind to key(t.title).substringBefore(' ')] = t.categoryId
            }
        }
        fun category(kind: TxKind, title: String) =
            learned[kind to key(title)] ?: learnedFirst[kind to key(title).substringBefore(' ')]
        val others = fin.accounts.filter { it.id != accountId }

        return st.rows.map { r ->
            val ext = externalId(r)
            byExternal[ext]?.let { t ->
                return@map ImportRow(r, RowStatus.DUPLICATE, false, t.kind, t.title, t.categoryId, matchedTx = t)
            }
            // Pohyb už naimportovaný z jiného souboru (jiné ID): stejná částka a datum zaúčtování ±1 den
            importedOther.firstOrNull { effect(it, accountId) == r.amount && abs(day(it.timestamp).toEpochDay() - r.booked.toEpochDay()) <= 1 }
                ?.let { t ->
                    importedOther.remove(t)
                    return@map ImportRow(r, RowStatus.DUPLICATE, false, t.kind, t.title, t.categoryId, matchedTx = t)
                }
            // Existující pohyb se stejnou částkou v okolí data
            free.filter { effect(it, accountId) == r.amount && near(day(it.timestamp), r) }
                .minByOrNull { abs(day(it.timestamp).toEpochDay() - r.executed.toEpochDay()) }
                ?.let { t ->
                    free.remove(t)
                    return@map ImportRow(r, RowStatus.MATCHED, true, t.kind, t.title, t.categoryId, matchedTx = t)
                }
            // Plánovaná platba se stejnou částkou, jejíž termín (± tolerance) sedí
            freeOcc.firstOrNull { o ->
                val signed = o.signIn(listOf(accountId)) * o.amount!!
                signed == r.amount &&
                    (r.executed in o.date.minusDays(DAYS.toLong())..o.windowEnd.plusDays(DAYS.toLong()) ||
                        r.booked in o.date.minusDays(DAYS.toLong())..o.windowEnd.plusDays(DAYS.toLong()))
            }?.let { o ->
                freeOcc.remove(o)
                return@map ImportRow(r, RowStatus.PLANNED, true, o.planned.kind, o.planned.title, o.planned.categoryId, occurrence = o)
            }
            // Nové: převod mezi vlastními účty, jinak výdaj / příjem s naučenou kategorií
            val title = AirBankPdf.title(r, st.owner)
            val own = if (r.isCard) null else findAccount(others, r.counterAccount)
            if (own != null) {
                ImportRow(r, RowStatus.NEW, true, TxKind.TRANSFER, title.takeIf { it != r.type } ?: "Převod", null,
                    otherAccountId = own.id)
            } else {
                val kind = if (r.amount < 0) TxKind.EXPENSE else TxKind.INCOME
                ImportRow(r, RowStatus.NEW, true, kind, title, category(kind, title))
            }
        }.filter { it.bank.amount != 0L }
    }

    /** Zůstatek účtu v aplikaci na konci dne [date] (bez importu). */
    fun appBalance(fin: FinanceState, accountId: Long, date: LocalDate): Long {
        val a = fin.accountById[accountId] ?: return 0
        return a.initialBalance + fin.transactions.filter { day(it.timestamp) <= date }.sumOf { effect(it, accountId) ?: 0 }
    }

    /** Kolik vybrané nové řádky změní zůstatek do [date] včetně. */
    fun importedEffect(rows: List<ImportRow>, date: LocalDate): Long =
        rows.filter { it.include && (it.status == RowStatus.NEW || it.status == RowStatus.PLANNED) && it.bank.booked <= date }
            .sumOf { it.bank.amount }
}
