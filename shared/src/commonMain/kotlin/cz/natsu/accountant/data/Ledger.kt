package cz.natsu.accountant.data

import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.*

/** Pohyby a zůstatky účtu (dřív v BankImport; aplikace je tam dál najde přes delegaci). */
object Ledger {
    /** Vliv pohybu na zůstatek účtu [accountId]; null = pohyb se účtu netýká. */
    fun effect(t: Transaction, accountId: Long): Long? = when {
        t.kind == TxKind.TRANSFER && t.toAccountId == accountId && t.accountId != accountId -> t.toAmount ?: t.amount
        t.accountId != accountId -> null
        t.kind == TxKind.EXPENSE || t.kind == TxKind.TRANSFER -> -t.amount
        else -> t.amount
    }

    /** Zůstatek účtu podle aplikace ke konci dne [date]. */
    fun appBalance(fin: FinanceState, accountId: Long, date: LocalDate): Long {
        val a = fin.accountById[accountId] ?: return 0
        return a.initialBalance + fin.transactions.filter { dateOfMillis(it.timestamp) <= date }.sumOf { effect(it, accountId) ?: 0 }
    }

    /** Klíč obchodníka pro učení kategorií: první dvě slova bez diakritiky. */
    fun key(title: String): String =
        stripDiacritics(title).lowercase()
            .split(Regex("[^a-z0-9*]+")).filter { it.isNotBlank() }.take(2).joinToString(" ")
}
