package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.*

/** Kde se hledá; pořadí = pořadí skupin ve výsledcích. */
enum class SearchGroup(val label: String) {
    TX("Pohyby"), ITEM("Položky účtenek"), RECEIPT("Účtenky"), PLAN("Plánované pohyby"), INVOICE("Faktury"), CLIENT("Odběratelé"),
    PERSON("Lidé"), DEBT("Dluhy"), NOTE("Poznámky"), ACCOUNT("Účty"), CATEGORY("Kategorie"), GOAL("Spořicí cíle"),
}

/**
 * Nalezený záznam. [id] = co se má otevřít (u položky účtenky pohyb), [parentId] = osoba u dluhu,
 * [image] = fotka účtenky (jen skupina RECEIPT, [id] je tam 0).
 * [snippet] = kus poznámky nebo položek, kvůli kterému se záznam našel, i když to není vidět z názvu.
 */
data class SearchHit(
    val group: SearchGroup, val id: Long, val title: String, val subtitle: String,
    val amount: Long? = null, val currency: String = "CZK", /** −1 výdaj, 1 příjem, 0 bez znaménka */ val sign: Int = 0,
    val parentId: Long? = null, val snippet: String = "", val image: String? = null,
)

/** Uložená fotka účtenky s tím, co se z ní přečetlo. [image] = stejná hodnota jako `receiptImage` u pohybu, [savedAt] = ms, 0 = neznámé. */
data class SearchReceipt(
    val image: String, val shop: String = "", val total: String = "", val code: String = "", val items: List<String> = emptyList(), val savedAt: Long = 0,
)

/** [count] = kolik se toho našlo celkem, [hits] může být zkrácené. */
data class SearchResult(val group: SearchGroup, val hits: List<SearchHit>, val count: Int = hits.size)

/**
 * Hledání napříč aplikací. Všechna slova dotazu musí v záznamu být (na pořadí, velikosti písmen a diakritice nezáleží).
 * Slovo stačí od začátku, od tří písmen i uvnitř slova. Číslo najde i částku („1 290“, „89,90“).
 *
 * Při vytvoření se postaví index: každé různé slovo má seznam záznamů, ve kterých je. Hledání pak projde jen různá slova
 * (těch je řádově méně než záznamů) a seznamy protne, takže rychlost skoro nezávisí na tom, kolik je v aplikaci pohybů.
 */
class GlobalSearch(
    private val fin: FinanceState,
    items: List<TransactionItem> = emptyList(),
    notes: List<Note> = emptyList(),
    invoices: List<Invoice> = emptyList(),
    invoiceItems: List<InvoiceItem> = emptyList(),
    clients: List<InvoiceClient> = emptyList(),
    goals: List<Goal> = emptyList(),
    receipts: List<SearchReceipt> = emptyList(),
    today: Long = todayDate().toEpochDay(),
) {
    /** [order] = řazení ve skupině (větší dřív), [extra] = text, ze kterého se bere [SearchHit.snippet]. */
    private class Doc(val hit: SearchHit, val order: Long, val extra: String, hidden: List<String>, val code: String = "") {
        val title = norm(hit.title)
        val text = (listOf(hit.title, hit.subtitle, extra) + hidden).joinToString(" ") { norm(it) } +
            (hit.amount?.let { " " + Money.fromMinor(if (it < 0) -it else it, hit.currency).dPlain() } ?: "")
    }

    /** Rovnou v pořadí výsledků: skupina, nejnovější, název. */
    private val docs: List<Doc> = buildList {
        fun account(id: Long?) = id?.let { fin.accountById[it]?.name }
        val txById = fin.transactions.associateBy { it.id }
        val dates = HashMap<Long, String>() // datum pohybu i pro jeho položky
        for (t in fin.transactions) add(Doc(
            SearchHit(SearchGroup.TX, t.id, t.title,
                line(if (t.kind == TxKind.TRANSFER) "${account(t.accountId) ?: "?"} → ${account(t.toAccountId) ?: "?"}" else account(t.accountId),
                    t.categoryId?.let { fin.categoryById[it]?.name }, date(dateOfMillis(t.timestamp)).also { dates[t.id] = it }),
                t.amount, fin.currencyOf(t), when (t.kind) { TxKind.EXPENSE -> -1; TxKind.INCOME -> 1; else -> 0 }),
            t.timestamp, t.note, listOf(t.tags.replace(',', ' '), t.alias, t.personId?.let { fin.personById[it]?.name }.orEmpty())))
        for (i in items) {
            val t = txById[i.transactionId] ?: continue
            if (i.name.isBlank()) continue
            add(Doc(SearchHit(SearchGroup.ITEM, t.id, i.name, line(t.title, dates[t.id],
                i.warrantyMonths?.takeIf { it > 0 }?.let { "záruka do " + date(Warranties.until(t.timestamp, it)) }), i.amount, fin.currencyOf(t)),
                t.timestamp, "", listOf(i.personId?.let { fin.personById[it]?.name }.orEmpty())))
        }
        for (p in fin.planned) add(Doc(
            SearchHit(SearchGroup.PLAN, p.id, p.title,
                line(p.recurrence.label, account(p.accountId), p.categoryId?.let { fin.categoryById[it]?.name }, if (p.active) null else "vypnutý"),
                // u vzorce a cizí měny se částka mění s termínem a kurzem
                p.amount.takeUnless { p.useFormula || p.followsRate }, fin.accountById[p.accountId]?.currency ?: "CZK",
                when (p.kind) { TxKind.EXPENSE -> -1; TxKind.INCOME -> 1; else -> 0 }),
            (if (p.active) 1L shl 50 else 0) + p.startDate, p.note, listOf(p.tags.replace(',', ' '), p.alias, p.expression)))
        val clientById = clients.associateBy { it.id }
        val itemsOf = invoiceItems.groupBy { it.invoiceId }
        for (i in invoices) {
            val list = itemsOf[i.id].orEmpty()
            val c = InvoiceFlow.party(i.clientSnapshot) ?: i.clientId?.let { clientById[it] }?.let(InvoiceParty::of)
            add(Doc(
                SearchHit(SearchGroup.INVOICE, i.id,
                    if (i.status == InvoiceStatus.DRAFT) "Koncept – ${i.kind.label.lowercase()}" else "${i.kind.label} ${i.number}",
                    line(c?.name, InvoiceFlow.state(i, today).label, date(dateOfEpochDay(i.issueDate))),
                    InvoiceMath.totals(list, i.vatMode).total, i.currency),
                i.issueDate, (list.map { it.name } + i.note + i.introText).joinToString("\n"),
                listOf(i.number, i.variableSymbol, i.orderNumber, i.label, c?.ico.orEmpty())))
        }
        for (c in clients) add(Doc(
            SearchHit(SearchGroup.CLIENT, c.id, c.name, line(c.ico.takeIf { it.isNotBlank() }?.let { "IČ $it" }, c.city, if (c.archived) "archiv" else null)),
            if (c.archived) 0 else 1, c.note, listOf(c.dic, c.street, c.email, c.phone)))
        for (p in fin.persons) add(Doc(SearchHit(SearchGroup.PERSON, p.id, p.name, if (p.archived) "archiv" else ""),
            if (p.archived) 0 else 1, p.note, listOf(p.alias)))
        for (d in fin.debtItems) add(Doc(
            SearchHit(SearchGroup.DEBT, d.id, d.title.ifBlank { if (d.amount < 0) "Splátka" else "Dluh" },
                line(fin.personById[d.personId]?.name, d.direction.label.lowercase(), date(dateOfMillis(d.timestamp))),
                d.amount, d.currency, parentId = d.personId),
            d.timestamp, d.note, emptyList()))
        for (n in notes) add(Doc(SearchHit(SearchGroup.NOTE, n.id, n.title.ifBlank { "Bez názvu" }, date(dateOfMillis(n.updatedAt))),
            n.updatedAt, n.content, emptyList()))
        for (a in fin.accounts) add(Doc(
            SearchHit(SearchGroup.ACCOUNT, a.id, a.name, line(fin.typeById[a.typeId]?.name, a.groupName, if (a.archived) "archiv" else null),
                fin.balance(a.id), a.currency),
            if (a.archived) 0 else 1, a.note, a.fieldValues.values + a.alias))
        for (c in fin.categories) add(Doc(
            SearchHit(SearchGroup.CATEGORY, c.id, c.name, line(c.kind.label, c.parentId?.let { fin.categoryById[it]?.name })), 0, "", emptyList()))
        for (g in goals) add(Doc(SearchHit(SearchGroup.GOAL, g.id, g.name, if (g.archived) "archiv" else "", g.target, g.currency),
            if (g.archived) 0 else 1, g.note, emptyList()))
    }.sortedWith(compareBy<Doc> { it.hit.group.ordinal }.thenByDescending { it.order }.thenBy { it.title })

    private var receiptDocs: List<Doc> = emptyList()

    init { setReceipts(receipts) }

    /** Účtenky jsou mimo index: bývá jich málo a na webu se dočítají později, tak ať se kvůli nim nestaví celý znovu. */
    fun setReceipts(list: List<SearchReceipt>) {
        val txOf = fin.transactions.filter { it.receiptImage != null }.associateBy { it.receiptImage }
        val debtOf = fin.debtItems.filter { it.receiptImage != null }.associateBy { it.receiptImage }
        receiptDocs = list.map { r ->
            val t = txOf[r.image]
            val d = debtOf[r.image]
            val at = t?.timestamp ?: d?.timestamp ?: r.savedAt
            val currency = t?.let { fin.currencyOf(it) } ?: d?.currency ?: "CZK"
            Doc(
                SearchHit(SearchGroup.RECEIPT, 0, r.shop.ifBlank { t?.title.orEmpty() }.ifBlank { "Účtenka" },
                    line(if (at > 0) date(dateOfMillis(at)) else null, r.code.takeIf { it.isNotBlank() }?.let { "kód " + it.take(CODE) + if (it.length > CODE) "…" else "" }),
                    r.total.takeIf { it.isNotBlank() }?.let { runCatching { Money.toMinor(decimal(it.replace(',', '.').filterNot { c -> c.isWhitespace() }), currency) }.getOrNull() }, currency, image = r.image),
                at, r.items.joinToString("\n"), listOf(r.code), r.code)
        }.sortedByDescending { it.order }
    }

    /** Různá slova ze všech záznamů a ke každému vzestupně čísla záznamů. */
    private val vocabulary: Array<String>
    private val postings: Array<IntArray>

    init {
        val map = HashMap<String, IntList>()
        docs.forEachIndexed { n, d -> for (w in d.text.split(' ')) if (w.isNotEmpty()) map.getOrPut(w) { IntList() }.addOnce(n) }
        vocabulary = map.keys.toTypedArray()
        postings = Array(vocabulary.size) { map.getValue(vocabulary[it]).toArray() }
    }

    private class IntList {
        private var a = IntArray(2)
        private var n = 0
        fun addOnce(v: Int) {
            if (n > 0 && a[n - 1] == v) return
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
        fun toArray() = a.copyOf(n)
    }

    /** Skupiny s nálezy, v každé nejvýš [limit]. Ve skupině jsou první ty, kde se vše našlo už v názvu, pak nejnovější. */
    fun search(query: String, limit: Int = Int.MAX_VALUE): List<SearchResult> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        // hits[n] = kolik slov dotazu už v záznamu je; dotaz nemá mezery, takže se vždy vejde do jednoho slova záznamu
        val hits = IntArray(docs.size)
        words.forEachIndexed { k, w ->
            for (v in vocabulary.indices) if (has(vocabulary[v], w)) for (n in postings[v]) if (hits[n] == k) hits[n] = k + 1
        }
        val found = HashMap<SearchGroup, MutableList<Doc>>()
        for (n in docs.indices) {
            val d = docs[n]
            if (hits[n] == words.size) found.getOrPut(d.hit.group) { mutableListOf() }.add(d)
        }
        receiptDocs.filterTo(mutableListOf()) { d -> receiptCodeMatches(d.code, query) || words.all { has(d.text, it) } }
            .let { if (it.isNotEmpty()) found[SearchGroup.RECEIPT] = it }
        return SearchGroup.entries.mapNotNull { g ->
            val list = found[g] ?: return@mapNotNull null
            val (inTitle, rest) = list.partition { d -> words.all { has(d.title, it) } }
            SearchResult(g, (inTitle.asSequence() + rest).take(limit).map { it.hit.copy(snippet = snippet(it, words)) }.toList(), list.size)
        }
    }

    private fun snippet(d: Doc, words: List<String>): String {
        if (d.extra.isBlank()) return ""
        val shown = d.title + " " + norm(d.hit.subtitle)
        val missing = words.filterNot { has(shown, it) }
        if (missing.isEmpty()) return ""
        val line = d.extra.lineSequence().map { it.trim() }.firstOrNull { l -> missing.any { has(norm(l), it) } } ?: return ""
        if (line.length <= SNIPPET) return line
        // dlouhý řádek: okolí prvního nálezu (odstranění diakritiky délku znaků v češtině nemění)
        val at = missing.map { norm(line).indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
        val from = (at - SNIPPET / 3).coerceIn(0, line.length - SNIPPET)
        return (if (from > 0) "…" else "") + line.substring(from, from + SNIPPET).trim() + (if (from + SNIPPET < line.length) "…" else "")
    }

    companion object {
        private const val SNIPPET = 90
        private const val CODE = 30
        private val SPACES = Regex("[\\s\\u00a0\\u202f]+")
        private val GROUPED = Regex("(^|[^0-9.])([0-9]{1,3}(?: [0-9]{3})+)(?![0-9])")
        private val COMMA = Regex("([0-9]),([0-9])")

        /** Písmena, která jdou převést rovnou; ostatní jdou přes obecný (pomalejší) rozklad. */
        private const val FROM = "áčďéěíňóřšťúůýžäëïöüľĺŕô"
        private const val TO = "acdeeinorstuuyzaeioullro"
        private const val SAFE = "·„“”–—…→€×°"

        /** Malá písmena bez diakritiky, desetinná tečka, jedna mezera mezi slovy. */
        internal fun norm(s: String): String {
            val sb = StringBuilder(s.length)
            for (i in s.indices) {
                val c = s[i].lowercaseChar()
                when {
                    c == ' ' || c == '\u00a0' || c == '\u202f' || c in '\u0009'..'\u000d' -> if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    c == ',' && i > 0 && i < s.length - 1 && s[i - 1] in '0'..'9' && s[i + 1] in '0'..'9' -> sb.append('.')
                    c.code < 128 || c in SAFE -> sb.append(c)
                    else -> {
                        val at = FROM.indexOf(c)
                        if (at < 0) return normSlow(s)
                        sb.append(TO[at])
                    }
                }
            }
            return sb.toString().trimEnd()
        }

        private fun normSlow(s: String) = stripDiacritics(s).lowercase().replace(COMMA, "$1.$2").replace(SPACES, " ").trim()

        /** Slova dotazu; „1 290“ je jedno číslo. */
        internal fun words(query: String): List<String> =
            norm(query).replace(GROUPED) { it.groupValues[1] + it.groupValues[2].replace(" ", "") }.split(' ').map { it.trim('„', '“', '"') }.filter { it.isNotEmpty() }

        /**
         * Kód z účtenky: stejný, nebo od 6 znaků jeden obsahuje druhý (čtečka občas vynechá číslici na kraji).
         */
        fun receiptCodeMatches(stored: String, query: String): Boolean {
            val v = stored.filterNot { it.isWhitespace() }
            val q = query.filterNot { it.isWhitespace() }
            if (v.isEmpty() || q.isEmpty()) return false
            return v.equals(q, ignoreCase = true) || (minOf(v.length, q.length) >= 6 && (v.contains(q) || q.contains(v)))
        }

        /**
         * Pořadí shody názvu sekce nebo nastavení s dotazem: 0 = všechna slova v názvu, 1 = i v [keywords], null = neshoduje se.
         */
        fun placeRank(label: String, keywords: String, query: String): Int? {
            val words = words(query).ifEmpty { return null }
            val l = norm(label)
            if (words.all { has(l, it) }) return 0
            val all = l + " " + norm(keywords)
            return if (words.all { has(all, it) }) 1 else null
        }

        private fun has(text: String, w: String): Boolean {
            // číslo uvnitř jiného čísla až od čtyř číslic (konec čísla faktury), jinak by „50“ našlo skoro vše
            val inside = if (w.all { it.isDigit() || it == '.' }) w.length >= 4 else w.length >= 3
            var i = text.indexOf(w)
            while (i >= 0) {
                if (inside || i == 0 || !text[i - 1].isLetterOrDigit() && !(text[i - 1] == '.' && w[0].isDigit())) return true
                i = text.indexOf(w, i + 1)
            }
            return false
        }

        private fun line(vararg parts: String?) = parts.filter { !it.isNullOrBlank() }.joinToString(" · ")
        private fun date(d: LocalDate) = "${d.dayOfMonth}. ${d.monthValue}. ${d.year}"
    }
}
