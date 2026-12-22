package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.text.stripDiacritics

/**
 * Rychlé zadání jedním řádkem: „oběd 150“, „150 oběd“, „káva 2*65“, „hotel 40 €“, „výplata +25 000“.
 * Částka je číslo (nebo jednoduchý výpočet) na konci, jinak na začátku textu.
 */
object QuickEntry {
    /** [amount] = výraz s desetinnou tečkou a bez mezer; [currency] null = měna účtu. */
    data class Parsed(val title: String, val amount: String, val currency: String?, val income: Boolean) {
        val kind: TxKind get() = if (income) TxKind.INCOME else TxKind.EXPENSE
    }

    private const val NUM = """(?:\d{1,3}(?:[ \u00A0\u202F]\d{3})+(?!\d)|\d+)(?:[.,]\d+)?"""
    private const val EXPR = """$NUM(?:\s*[-+*/]\s*$NUM)*"""
    private const val CUR = """(?:\s*(\p{L}+|[€$£¥])\.?)?"""
    private val atEnd = Regex("""(?:^|\s)([-+]?)\s*($EXPR)(?:,-)?$CUR$""")
    private val atStart = Regex("""^([+]?)\s*($EXPR)(?:,-)?(?:\s*([€$£¥]|\p{L}+)\.?)?(?=\s|$)""")

    /** null = v textu není částka. */
    fun parse(text: String): Parsed? {
        val s = text.trim()
        atEnd.find(s)?.let { m ->
            val cur = currency(m.groupValues[3])
            // „mléko 2 l“ – za číslem je slovo, které není měna
            if (m.groupValues[3].isEmpty() || cur != null) return result(s.substring(0, m.range.first), m, cur)
        }
        val m = atStart.find(s) ?: return null
        val cur = currency(m.groupValues[3])
        // slovo za číslem není měna → patří do názvu
        val rest = if (cur != null || m.groupValues[3].isEmpty()) s.substring(m.range.last + 1)
            else s.substring(m.groups[2]!!.value.length + s.indexOf(m.groups[2]!!.value)).removePrefix(",-")
        return result(rest, m, cur)
    }

    private fun currency(word: String): String? = when {
        word.isEmpty() -> null
        word.length == 1 -> Currencies.symbols[word[0]]
        else -> Currencies.resolve(word)
    }

    private fun result(title: String, m: MatchResult, cur: String?) = Parsed(
        title.trim().trim('-', '–', ':', ',', '=').trim().replaceFirstChar { it.uppercase() },
        m.groupValues[2].replace(Regex("""[\s\u00A0\u202F]"""), "").replace(',', '.'),
        cur, m.groupValues[1] == "+",
    )

    private fun history(fin: FinanceState, kind: TxKind) =
        fin.transactions.filter { it.kind == kind }.sortedByDescending { it.timestamp }

    /**
     * Kategorie podle názvu: poslední pohyb se stejným názvem, pak kategorie, která se tak jmenuje,
     * nakonec pohyb se stejným prvním slovem. null = neznámá.
     */
    fun category(fin: FinanceState, kind: TxKind, title: String): Long? {
        val key = Ledger.key(title)
        if (key.isBlank()) return null
        val txs = history(fin, kind).filter { fin.categoryById[it.categoryId] != null }
        txs.firstOrNull { Ledger.key(it.title) == key }?.let { return it.categoryId }
        val catKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
        val plain = stripDiacritics(title.trim()).lowercase()
        fin.categories.firstOrNull { it.kind == catKind && stripDiacritics(it.name).lowercase() == plain }?.let { return it.id }
        val first = key.substringBefore(' ')
        return txs.firstOrNull { Ledger.key(it.title).substringBefore(' ') == first }?.categoryId
    }

    /** Účet: jako minule u stejného názvu, jinak z posledního ručně zapsaného pohybu, jinak první v přehledu. */
    fun account(fin: FinanceState, kind: TxKind, title: String): Long? {
        fun ok(id: Long) = fin.accountById[id]?.archived == false
        val txs = history(fin, kind).filter { ok(it.accountId) }
        val key = Ledger.key(title)
        return (if (key.isBlank()) null else txs.firstOrNull { Ledger.key(it.title) == key }?.accountId)
            ?: txs.firstOrNull { it.source == null && it.externalId == null && it.plannedId == null }?.accountId
            ?: (fin.accounts.firstOrNull { !it.archived && it.inOverview } ?: fin.accounts.firstOrNull { !it.archived })?.id
    }
}
