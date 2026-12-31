package cz.natsu.accountant.bank

import cz.natsu.accountant.data.ForeignPay
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.time.*
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * Platba z oznámení bankovní aplikace: [amount] kladná v nejmenší jednotce [currency],
 * [income] = připsáno na účet, [merchant] = obchodník / protistrana (může být prázdné).
 */
data class BankNotice(val amount: Long, val currency: String, val income: Boolean, val merchant: String)

/**
 * Banka (nebo jiná platební aplikace), jejíž oznámení se čtou. Aplikace se pozná podle začátku názvu balíčku
 * ([prefixes]: „cz.fio“ bere „cz.fio“ i „cz.fio.cokoli“), protože přesné názvy se mezi verzemi mění.
 * [titleIsMerchant]: titulek oznámení je obchodník (Google Wallet).
 */
data class BankProfile(val id: String, val name: String, val prefixes: List<String>, val titleIsMerchant: Boolean = false) {
    fun matches(pkg: String) = prefixes.any { pkg == it || pkg.startsWith("$it.") }
}

/** Známé banky a platební aplikace. Další aplikaci jde přidat ručně v nastavení ([custom]). */
object BankProfiles {
    val AIRBANK = BankProfile("airbank", "Air Bank", listOf("cz.airbank"))
    val ALL = listOf(
        AIRBANK,
        BankProfile("fio", "Fio banka", listOf("cz.fio")),
        BankProfile("csas", "Česká spořitelna (George)", listOf("cz.csas")),
        BankProfile("csob", "ČSOB", listOf("cz.csob")),
        BankProfile("kb", "Komerční banka", listOf("cz.kb")),
        BankProfile("moneta", "MONETA Money Bank", listOf("cz.moneta")),
        BankProfile("rb", "Raiffeisenbank", listOf("cz.rb")),
        BankProfile("unicredit", "UniCredit Bank", listOf("cz.unicreditbank", "cz.unicredit", "eu.unicredit")),
        BankProfile("mbank", "mBank", listOf("cz.mbank", "pl.mbank")),
        BankProfile("creditas", "Banka CREDITAS", listOf("cz.creditas")),
        BankProfile("revolut", "Revolut", listOf("com.revolut")),
        BankProfile("wise", "Wise", listOf("com.transferwise")),
        BankProfile("gwallet", "Google Wallet", listOf("com.google.android.apps.walletnfcrel"), titleIsMerchant = true),
    )

    fun byId(id: String) = ALL.firstOrNull { it.id == id }

    /** Ručně přidaná aplikace: id = název balíčku. */
    fun custom(pkg: String, label: String) = BankProfile(pkg, label, listOf(pkg))
}

/** Druh klíčového slova v oznámení. */
enum class WordKind(val label: String) { INCOME("příjem"), OUTGOING("výdaj"), IGNORE("ignorovat"), BALANCE("zůstatek") }

/**
 * Slova, podle kterých se oznámení čte. Hledají se bez ohledu na velikost písmen a diakritiku a na začátku
 * slova („přišl“ najde „přišlo“ i „přišla“). Slovo v uvozovkách („"kód"“) musí být celé.
 * Výchozí hodnoty se neukládají, takže nová verze aplikace je může vylepšit.
 */
@Serializable
data class NoticeWords(
    /** Příjem (jinak výdaj). */
    val income: List<String> = DEF_INCOME,
    /** Výdaj – má přednost, když je v textu dřív než slovo pro příjem. */
    val outgoing: List<String> = DEF_OUTGOING,
    /** Oznámení s tímhle slovem není platba (zamítnutá platba, ověření, reklama…). */
    val ignore: List<String> = DEF_IGNORE,
    /** Částka hned za tímhle slovem je zůstatek, ne platba. */
    val balance: List<String> = DEF_BALANCE,
) {
    fun of(k: WordKind) = when (k) { WordKind.INCOME -> income; WordKind.OUTGOING -> outgoing; WordKind.IGNORE -> ignore; WordKind.BALANCE -> balance }
    fun with(k: WordKind, v: List<String>) = when (k) {
        WordKind.INCOME -> copy(income = v); WordKind.OUTGOING -> copy(outgoing = v)
        WordKind.IGNORE -> copy(ignore = v); WordKind.BALANCE -> copy(balance = v)
    }

    companion object {
        val DEF_INCOME = listOf("přišl", "připsán", "příchozí", "přijat", "\"příjem\"", "vklad", "vrácen", "refund", "received",
            "incoming", "credited", "top up", "top-up", "topped up", "money added")
        val DEF_OUTGOING = listOf("odchozí", "výdaj", "platba kartou", "výběr", "zaplac", "odepsán", "stržen", "paid", "spent",
            "sent", "debited", "withdraw")
        val DEF_IGNORE = listOf("zamítnut", "odmítnut", "neprovedl", "nebyla provedena", "neproběhl", "nezdař", "nedostatek",
            "nedostatečn", "ověřen", "ověřit", "ověřte", "přihlášen", "\"kód\"", "heslo", "nabídk", "soutěž", "získej",
            "declined", "failed", "rejected", "verif", "\"code\"")
        val DEF_BALANCE = listOf("zůstatek", "disponibilní", "k dispozici", "limit", "balance", "available")
        val DEFAULT = NoticeWords()
    }
}

/** Nalezené klíčové slovo: [range] v textu „titulek\ntext“. */
data class WordHit(val kind: WordKind, val word: String, val range: IntRange)

/**
 * Podrobný rozbor oznámení (pro náhled v nastavení): co se našlo a proč. Rozsahy jsou v [all] = „titulek\ntext“.
 * [notice] = null → nejde o platbu, důvod v [verdict].
 */
data class NoticeAnalysis(
    val all: String, val titleLength: Int, val notice: BankNotice?, val verdict: String, val direction: String,
    val amount: IntRange?, val merchant: IntRange?, val hits: List<WordHit>, val balanceAmounts: List<IntRange>,
)

/**
 * Rozbor textu oznámení. Znění se liší banka od banky a mění se, proto se hledá tolerantně:
 * první částka s měnou (ne zůstatek), směr podle znaménka a slov ([NoticeWords])
 * a obchodník za „Obchodník:“ / „US:“, za „u“ / „v“ / „od“ / „at“, za částkou („249 CZK, LIDL“) nebo z titulku.
 */
object BankNotices {
    // Velikost písmen přes RegexOption, ne „(?i)“ – to JavaScript neumí.
    private val CUR = mapOf("kč" to "CZK", "kc" to "CZK", "czk" to "CZK", "eur" to "EUR", "€" to "EUR", "usd" to "USD",
        "$" to "USD", "gbp" to "GBP", "£" to "GBP", "pln" to "PLN", "zł" to "PLN", "chf" to "CHF", "huf" to "HUF")
    private const val CURS = """kč|kc|czk|eur|€|usd|\$|gbp|£|pln|zł|chf|huf"""
    private const val NUM = """[-+−]?\d{1,3}(?:[ \u00A0\u202F\u2009.,]\d{3})*(?:[,.]\d{1,2})?|[-+−]?\d+(?:[,.]\d{1,2})?"""
    private const val LETTER = "a-zA-Zá-žÁ-Ž"
    private val AMOUNT = Regex("""($NUM)\s*($CURS)(?![$LETTER])|(?:^|[^$LETTER])($CURS)\s*($NUM)""", RegexOption.IGNORE_CASE)

    private val LABELED = Regex(
        """(?:^|[\s,;])(?:obchodník|obchodnik|místo|misto|příjemce|prijemce|plátce|platce|protistrana|protiúčet|protiucet|us|merchant)\s*:\s*([^,;\n]+)""", RegexOption.IGNORE_CASE,
    )
    private val PREP = Regex(
        """(?:^|\s)(?:u|v|ve|od|na|pro|do|at|from|to)\s+(?!úč|uc|kart|card|váš|vaš|vás|vas|your|kont|hodnot|výši|vysi|\d)([^,;\n]+)""", RegexOption.IGNORE_CASE,
    )
    private val AFTER_AMOUNT = Regex("""^\s*[,:\-–|]\s*([^,;\n]+)""")
    private val NOT_MERCHANT = Regex("""^(zustatek|balance|dostupn|disponib|karta|kartou|card|ucet|uctu|vs|ks|ss)\b""")
    private val GENERIC_TITLE = Regex(
        """air ?bank|platb|transakc|oznameni|pohyb|ucet|uctu|kart|bank|payment|card|george|smart|revolut|fio|csob|prichozi|odchozi|vyber|prijem|vydaj""",
    )

    /** Malá písmena bez diakritiky, znak po znaku (stejná délka → stejné pozice jako v originálu). */
    fun plain(s: String): String = buildString(s.length) {
        for (c in s) append(if (c.code < 128) c.lowercaseChar() else cz.natsu.accountant.text.stripDiacritics(c.toString()).lowercase().firstOrNull() ?: c)
    }

    /** Regex pro slovo: od začátku slova; v uvozovkách celé slovo. Shoda končí na konci slova. */
    private fun wordRegex(w: String): Pair<Regex, Int>? {
        val t = w.trim()
        val whole = t.length > 2 && t.startsWith('"') && t.endsWith('"')
        val core = plain(t.trim('"').trim())
        if (core.isEmpty()) return null
        return Regex("(?:^|[^a-z0-9])" + Regex.escape(core) + if (whole) "(?![a-z0-9])" else "") to core.length
    }

    private fun hits(kind: WordKind, words: List<String>, low: String): List<WordHit> = words.flatMap { w ->
        val (r, len) = wordRegex(w) ?: return@flatMap emptyList()
        r.findAll(low).map { WordHit(kind, w.trim().trim('"'), (it.range.last - len + 1)..it.range.last) }.toList()
    }

    fun parse(title: String, text: String, profile: BankProfile? = null, words: NoticeWords = NoticeWords.DEFAULT): BankNotice? =
        analyze(title, text, profile, words).notice

    fun analyze(title: String, text: String, profile: BankProfile? = null, words: NoticeWords = NoticeWords.DEFAULT): NoticeAnalysis {
        val all = "$title\n$text"
        val low = plain(all)
        val hits = WordKind.entries.flatMap { hits(it, words.of(it), low) }.sortedBy { it.range.first }
        fun result(n: BankNotice?, verdict: String, direction: String = "", amount: IntRange? = null, merchant: IntRange? = null,
                   bal: List<IntRange> = emptyList()) = NoticeAnalysis(all, title.length, n, verdict, direction, amount, merchant, hits, bal)

        val amounts = AMOUNT.findAll(all).toList()
        val balanceHits = hits.filter { it.kind == WordKind.BALANCE }
        fun isBalance(m: MatchResult) = balanceHits.any { h ->
            h.range.last < m.range.first && m.range.first - h.range.last <= 26 && low.substring(h.range.last + 1, m.range.first).none(Char::isDigit)
        }
        fun amountRange(m: MatchResult): IntRange {
            val alt2 = m.groupValues[1].isEmpty()
            val s = if (alt2 && !m.value.startsWith(m.groupValues[3], ignoreCase = true)) m.range.first + 1 else m.range.first
            return s..m.range.last
        }
        val bal = amounts.filter(::isBalance).map(::amountRange)
        hits.firstOrNull { it.kind == WordKind.IGNORE }?.let { return result(null, "Není platba: slovo „${it.word}“", bal = bal) }
        val m = amounts.firstOrNull { !isBalance(it) }
            ?: return result(null, if (amounts.isEmpty()) "Nenašla se částka s měnou" else "Je tu jen zůstatek, ne platba", bal = bal)
        val num = m.groupValues[1].ifEmpty { m.groupValues[4] }
        val cur = CUR[(m.groupValues[2].ifEmpty { m.groupValues[3] }).lowercase()] ?: return result(null, "Neznámá měna", bal = bal)
        val minor = toMinor(num) ?: return result(null, "Částku nejde přečíst", bal = bal)
        if (minor == 0L) return result(null, "Částka je nula", bal = bal)
        val inHit = hits.firstOrNull { it.kind == WordKind.INCOME }
        val outHit = hits.firstOrNull { it.kind == WordKind.OUTGOING }
        val (income, why) = when {
            num.startsWith("-") || num.startsWith("−") -> false to "znaménko −"
            num.startsWith("+") -> true to "znaménko +"
            inHit != null && (outHit == null || inHit.range.first < outHit.range.first) -> true to "slovo „${inHit.word}“"
            outHit != null -> false to "slovo „${outHit.word}“"
            else -> false to "žádné slovo pro příjem"
        }
        val after = if (m.range.first > title.length) all.substring(m.range.last + 1) else ""
        val (name, mRange) = merchant(title, text, after, m.range.last + 1, profile)
        return result(BankNotice(abs(minor), cur, income, name), "Platba", (if (income) "Příjem" else "Výdaj") + " – " + why,
            amountRange(m), mRange, bal)
    }

    private fun clean(raw: String): String? = raw
        // bez částky a zůstatku na konci („ALBERT 0123, zůstatek 1 000 Kč“)
        .let { s -> AMOUNT.find(s)?.let { s.substring(0, it.range.first) } ?: s }
        .replace(Regex("""\s*(dne|v\s+\d|\d{1,2}\.\s?\d{1,2}\.).*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(zůstatek|zustatek|balance|vs|ks|ss)\b.*$""", RegexOption.IGNORE_CASE), "")
        .trim().trimEnd('.', ',')
        // tečka na konci věty ano, u „a.s.“ / „s.r.o.“ ne
        .let { if (Regex("(a\\.s|s\\.r\\.o|spol)$", RegexOption.IGNORE_CASE).containsMatchIn(it)) "$it." else it }
        .let { AirBankPdf.merchant(it) }
        .takeIf { it.any(Char::isLetter) && !NOT_MERCHANT.containsMatchIn(plain(it)) }

    /** Obchodník a jeho pozice v „titulek\ntext“. */
    private fun merchant(title: String, text: String, after: String, afterAt: Int, profile: BankProfile?): Pair<String, IntRange?> {
        val all = "$title\n$text"
        fun at(name: String, from: Int) = all.indexOf(name, from).takeIf { it >= 0 }?.let { it until it + name.length }
        val t = title.trim().trimStart { !it.isLetterOrDigit() }.trim()
        val fromTitle = t.takeIf { it.isNotBlank() && !GENERIC_TITLE.containsMatchIn(plain(it)) && AMOUNT.find(it) == null }
        val titleHit = fromTitle?.let { it to at(it, 0) }
        if (profile?.titleIsMerchant == true && titleHit != null) return titleHit
        fun first(r: Regex) = r.findAll(text).firstNotNullOfOrNull { mm ->
            val v = mm.groupValues[1]
            if (AMOUNT.find(v)?.range?.first == 0) null else clean(v)?.let { it to at(it, title.length + 1 + mm.range.first) }
        }
        return first(LABELED) ?: first(PREP)
            ?: AFTER_AMOUNT.find(after)?.let { a -> clean(a.groupValues[1])?.let { it to at(it, afterAt) } }
            ?: titleHit ?: ("" to null)
    }

    private fun toMinor(s: String): Long? {
        var t = s.replace("−", "-").replace("+", "").replace(Regex("[\\s\u00A0\u202F\u2009]"), "")
        val neg = t.startsWith("-")
        t = t.trimStart('-')
        // „1.234,50“ / „1 234,50“ / „1,234.50“ / „12.50“: poslední oddělovač s 1–2 číslicemi za ním je desetinný
        val dec = Regex("""[,.](\d{1,2})$""").find(t)
        val whole = (if (dec != null) t.substring(0, dec.range.first) else t).replace(".", "").replace(",", "")
        val frac = dec?.groupValues?.get(1)?.padEnd(2, '0') ?: "00"
        val v = (whole.ifEmpty { "0" }.toLongOrNull() ?: return null) * 100 + frac.toLong()
        return if (neg) -v else v
    }

    /**
     * Index pravidla (účet, text, banka) pro oznámení z banky [bank] (id profilu): banka prázdná = jakákoli,
     * text prázdný = vše z té banky; pravidla s textem mají přednost. Text se hledá bez ohledu na velikost
     * písmen a diakritiku. -1 = žádné.
     */
    fun ruleFor(bank: String, text: String, rules: List<Triple<Long, String, String>>): Int {
        val t = plain(text)
        return rules.indices.sortedBy { rules[it].second.isBlank() }.firstOrNull { i ->
            val (_, m, b) = rules[i]
            (b.isEmpty() || b == bank) && if (m.isBlank()) b.isNotEmpty() else plain(m.trim()) in t
        } ?: -1
    }

    /** Účet pro oznámení: podle pravidla ([ruleFor]), jinak [default]; 0 = nezpracovat. */
    fun accountFor(bank: String, text: String, rules: List<Triple<Long, String, String>>, default: Long): Long =
        ruleFor(bank, text, rules).let { if (it >= 0) rules[it].first else default }

    /**
     * Nepotvrzený termín plánu, kterému platba odpovídá: stejný účet a směr, ±3 dny od termínu (nebo v rozmezí)
     * a stejná částka (u částky podle kurzu ±5 %).
     */
    fun matchOccurrence(n: BankNotice, accountId: Long, day: LocalDate, occ: List<Occurrence>): Occurrence? =
        occ.filter { o ->
            val p = o.planned
            o.confirmedTx == null && !o.skipped && o.amount != null && p.accountId == accountId && !p.isTransfer &&
                (p.kind == TxKind.INCOME) == n.income &&
                day.toEpochDay() in o.date.toEpochDay() - 3..o.windowEnd.toEpochDay() + 3 &&
                (if (p.followsRate || p.useFormula) abs(o.amount!! - n.amount) * 20 <= o.amount!! else o.amount == n.amount)
        }.minByOrNull { abs(it.date.toEpochDay() - day.toEpochDay()) }

    private const val HOUR = 3_600_000L

    /** Sedí platba k pohybu? Stejná původní nebo zaplacená částka, u odhadu podle ČNB i částka o pár procent jiná (kurz banky). */
    private fun sameMoney(n: BankNotice, currency: String, t: Transaction): Boolean {
        val f = ForeignPay.of(t)
        return when {
            f != null && f.currency == n.currency -> f.amount == n.amount
            n.currency != currency -> false
            t.foreignEstimate -> abs(t.amount - n.amount) * 100 <= t.amount * BankImport.ESTIMATE_PERCENT
            else -> t.amount == n.amount
        }
    }

    /**
     * Už zapsaný pohyb (třeba z nákupní kalkulačky), ke kterému platba z banky [bank] patří: stejný účet a směr, do 12 hodin a sedí částka.
     * Pohyb propojený s jinou bankou se vezme, jen dokud je jeho částka odhad (Google Wallet hlásí 2 500 ¥, banka pak 462 Kč).
     */
    fun matchTransaction(n: BankNotice, bank: String, accountId: Long, currency: String, ts: Long, txs: List<Transaction>): Transaction? =
        txs.filter { t ->
            t.accountId == accountId && t.externalId == null && t.kind == (if (n.income) TxKind.INCOME else TxKind.EXPENSE) && abs(t.timestamp - ts) <= 12 * HOUR &&
                (t.source == null || (t.foreignEstimate && NoticeSource.bank(t.source).let { it != null && it != NoticeSource.bank(NoticeSource.of(bank)) })) && sameMoney(n, currency, t)
        }.minByOrNull { abs(it.timestamp - ts) }

    /**
     * Platby (nejbližší první), které z oznámení banky aplikace zapsala dřív, než se uložil nákup: do 2 hodin a sedí částka.
     * [cost] = cena nákupu v měně účtu, [shop] = částka v obchodě, když je v jiné měně.
     */
    fun matchRecorded(cost: Long, shop: cz.natsu.accountant.data.ForeignAmount?, accountId: Long, now: Long, txs: List<Transaction>): List<Transaction> =
        txs.filter { t ->
            val f = ForeignPay.of(t)
            t.accountId == accountId && t.externalId == null && t.plannedId == null && t.kind == TxKind.EXPENSE && NoticeSource.bank(t.source) != null && abs(t.timestamp - now) <= 2 * HOUR &&
                when {
                    f != null -> f == shop
                    shop != null -> abs(t.amount - cost) * 100 <= cost * BankImport.ESTIMATE_PERCENT
                    else -> t.amount == cost
                }
        }.sortedBy { abs(it.timestamp - now) }
}
