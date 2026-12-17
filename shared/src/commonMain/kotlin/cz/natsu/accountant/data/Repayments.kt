package cz.natsu.accountant.data

/**
 * Příjem od osoby jako splátka dluhu. Splátka z pohybu má značku [source] „tx:<alias pohybu>“
 * (alias je stejný na všech zařízeních).
 */
object Repayments {
    fun source(tx: Transaction) = "tx:${tx.alias}"

    /** Dluh z rozpočítané účtenky (jeden na osobu a pohyb). */
    fun itemsSource(tx: Transaction) = "items:${tx.alias}"

    /** Rozpočítání účtenky: osoba → řádky rozpisu (název, částka), jen kladné částky. */
    fun itemShares(items: List<TransactionItem>): Map<Long, List<Pair<String, Long>>> =
        items.filter { it.personId != null }
            .map { it.personId!! to (it.name to (it.personAmount ?: it.amount).coerceAtMost(it.amount)) }
            .filter { it.second.second > 0 }
            .groupBy({ it.first }, { it.second })

    /** Z historie: komu patřil poslední příjem se stejným názvem (učení z ručního přiřazení). */
    fun guessPayer(title: String, accountId: Long, transactions: List<Transaction>): Long? {
        val key = Ledger.key(title)
        if (key.isBlank()) return null
        return transactions.filter { it.kind == TxKind.INCOME && it.personId != null && Ledger.key(it.title) == key }
            .sortedWith(compareByDescending<Transaction> { it.accountId == accountId }.thenByDescending { it.timestamp })
            .firstOrNull()?.personId
    }

    /**
     * Spáruje splátky z příjmů (bez vazby) s nezaplacenými dluhy „dluží mně“ téže osoby a stejné částky.
     * Nejstarší s nejstarším; splátka může přijít i dřív než dluh (kamarád pošle dopředu) – spáruje se,
     * až dluh vznikne. Vrací (splátka, dluh).
     */
    fun match(items: List<DebtItem>): List<Pair<DebtItem, DebtItem>> {
        val repaidIds = items.mapNotNull { it.relatedItemId }.toSet()
        val out = mutableListOf<Pair<DebtItem, DebtItem>>()
        items.filter { it.direction == DebtDirection.OWED_TO_ME }.groupBy { it.personId to it.currency }.values.forEach { list ->
            val reps = list.filter { it.amount < 0 && it.relatedItemId == null && it.source?.startsWith("tx:") == true }
                .sortedBy { it.timestamp }
            val debts = list.filter { it.amount > 0 && !it.paid && it.id !in repaidIds }.sortedBy { it.timestamp }.toMutableList()
            for (r in reps) {
                val d = debts.firstOrNull { it.amount == -r.amount } ?: continue
                debts.remove(d)
                out += r to d
            }
        }
        return out
    }

    /**
     * Kolik z položky platí osoba, jako výraz: „/ 5“, „* 0,5“, „50 %“ nebo „cena / 2“ se počítá
     * z ceny položky (i po její změně), jiný výraz („60“) platí sám.
     */
    fun partExpr(part: String, price: String): String {
        val p = part.trim()
        if (p.isEmpty()) return p
        val c = "(" + price.trim().ifBlank { "0" } + ")"
        if (Regex("""^\d+(?:[.,]\d+)?\s*%$""").matches(p)) return "$c * $p"
        if (p[0] in "/*×÷:") return "$c $p"
        return p.replace(Regex("""\bcena\b""", RegexOption.IGNORE_CASE), c)
    }
}
