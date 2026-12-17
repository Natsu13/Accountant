package cz.natsu.accountant.data

/**
 * Stejný termín potvrzený dvakrát (telefon + web, automatické potvrzení na dvou zařízeních).
 * Úplně stejné potvrzení = stejný plán, termín, typ, účet(y) a částka(y) → jedno se smaže.
 * Volba musí být na všech zařízeních stejná: nechá se to s víc údaji (položky, účtenka, přílohy, poznámka),
 * při shodě to s menším uid (uid je na všech zařízeních stejné).
 */
object DoubleConfirmations {
    /** Potvrzený pohyb pro porovnání. [richness] = kolik údajů navíc má (položky, účtenka…). */
    data class Row(
        val id: Long, val uid: String, val plannedId: Long, val occurrenceDate: Long, val kind: String,
        val accountId: Long, val toAccountId: Long?, val amount: Long, val toAmount: Long?, val richness: Int,
    ) {
        val key get() = listOf(plannedId, occurrenceDate, kind, accountId, toAccountId, amount, toAmount)
    }

    /** Lokální id pohybů ke smazání. */
    fun toRemove(rows: List<Row>): List<Long> =
        rows.groupBy { it.key }.values.filter { it.size > 1 }.flatMap { g ->
            val keep = g.sortedWith(compareByDescending<Row> { it.richness }.thenBy { it.uid }).first()
            g.filter { it !== keep }.map { it.id }
        }
}
