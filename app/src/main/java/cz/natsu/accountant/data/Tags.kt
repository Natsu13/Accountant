package cz.natsu.accountant.data

/** Štítky (tagy): ukládají se jako text oddělený čárkou, porovnávají se bez ohledu na velikost písmen. */
object Tags {
    fun parse(s: String): List<String> =
        s.split(',', '\n', ';').map { it.trim().removePrefix("#").trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

    fun join(tags: List<String>): String = parse(tags.joinToString(",")).joinToString(",")

    fun has(s: String, tag: String) = parse(s).any { it.equals(tag, ignoreCase = true) }

    /** Všechny použité štítky, nejčastější první. */
    fun all(fin: FinanceState): List<String> =
        (fin.transactions.map { it.tags } + fin.debtItems.map { it.tags } + fin.planned.map { it.tags })
            .flatMap(::parse).groupBy { it.lowercase() }
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<String>>> { it.value.size }.thenBy { it.key })
            .map { it.value.first() }
}
