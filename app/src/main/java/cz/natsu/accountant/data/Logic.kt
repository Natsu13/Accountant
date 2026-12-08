package cz.natsu.accountant.data

import java.text.Normalizer

object Aliases {
    private val VALID = Regex("[\\p{L}\\p{N}_]+")

    /** „Fio – běžný účet“ → „fio_bezny_ucet“. */
    fun slug(name: String): String {
        val ascii = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val s = ascii.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).trimEnd('_')
        return s.ifEmpty { "x" }
    }

    fun unique(base: String, taken: Set<String>): String {
        if (base !in taken) return base
        var i = 2
        while ("${base}_$i" in taken) i++
        return "${base}_$i"
    }

    fun isValid(alias: String) = VALID.matches(alias)
}

object Balances {
    /** Zůstatky účtů v nejmenší jednotce jejich měny. */
    fun compute(accounts: List<Account>, txs: List<Transaction>): Map<Long, Long> {
        val m = HashMap<Long, Long>()
        for (a in accounts) m[a.id] = a.initialBalance
        fun add(id: Long?, delta: Long) {
            if (id != null) m.computeIfPresent(id) { _, v -> v + delta }
        }
        for (t in txs) when (t.kind) {
            TxKind.EXPENSE -> add(t.accountId, -t.amount)
            TxKind.INCOME, TxKind.ADJUSTMENT -> add(t.accountId, t.amount)
            TxKind.TRANSFER -> {
                add(t.accountId, -t.amount)
                add(t.toAccountId, t.toAmount ?: t.amount)
            }
        }
        return m
    }
}
