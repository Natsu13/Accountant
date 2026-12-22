package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/** Měsíční uzávěrka: co je potřeba za období dořešit. Období je rozpočtové (viz [Budgets.period]). */
object MonthClose {
    /** Kolik dní po konci období připomínat neuzavřený měsíc. */
    const val REMIND_DAYS = 7

    /** Poslední skončené období – to se uzavírá. */
    fun lastFinished(today: LocalDate, startDay: Int): YearMonth = Budgets.monthOf(today, startDay).minusMonths(1)

    /** Příjmy a výdaje bez kategorie, nejnovější první. Splátky od lidí kategorii nepotřebují. */
    fun uncategorized(fin: FinanceState, range: DateRange): List<Transaction> = fin.transactions.filter {
        (it.kind == TxKind.EXPENSE || it.kind == TxKind.INCOME) && it.personId == null &&
            (it.categoryId == null || fin.categoryById[it.categoryId] == null) && dateOfMillis(it.timestamp) in range
    }.sortedByDescending { it.timestamp }

    /** Termíny z období, které čekají na potvrzení. */
    fun waiting(occurrences: List<Occurrence>, range: DateRange, today: LocalDate): List<Occurrence> =
        occurrences.filter { it.date in range && it.needsAction(today) }

    /** Návrh kategorie: poslední pohyb stejného druhu se stejným obchodníkem ([Ledger.key]); null = neznámý. */
    fun suggestCategory(t: Transaction, fin: FinanceState): Long? {
        val key = Ledger.key(t.title)
        if (key.isBlank()) return null
        return fin.transactions
            .filter { it.id != t.id && it.kind == t.kind && fin.categoryById[it.categoryId] != null && Ledger.key(it.title) == key }
            .maxByOrNull { it.timestamp }?.categoryId
    }

    /** Připomenout uzávěrku: začátek nového období, minulé není uzavřené a něco se v něm dělo. */
    fun shouldRemind(fin: FinanceState, today: LocalDate, startDay: Int, closed: Set<String>): YearMonth? {
        val month = lastFinished(today, startDay)
        val range = Budgets.period(month, startDay)
        if (today.toEpochDay() - range.endInclusive.toEpochDay() > REMIND_DAYS || month.toString() in closed) return null
        return month.takeIf { fin.transactions.any { dateOfMillis(it.timestamp) in range } }
    }

    // Zkontrolované účty se ukládají jako „2026-11:1,2“ – platí jen pro jeden měsíc.
    fun checkedAccounts(saved: String, month: YearMonth): Set<Long> =
        if (saved.substringBefore(':') != month.toString()) emptySet()
        else saved.substringAfter(':', "").split(',').mapNotNull { it.toLongOrNull() }.toSet()

    fun saveChecked(month: YearMonth, ids: Set<Long>): String = "$month:${ids.sorted().joinToString(",")}"

    fun closedMonths(saved: String): Set<String> = saved.split(',').filter { it.isNotBlank() }.toSet()
}
