package cz.natsu.accountant.bank

import cz.natsu.accountant.time.LocalDate
import cz.natsu.accountant.time.localDate

/** Jeden pohyb z výpisu. [amount] je se znaménkem a už včetně poplatku, v nejmenší jednotce měny účtu. */
data class BankRow(
    val booked: LocalDate,
    val executed: LocalDate,
    val type: String,
    val code: String,
    val name: String,
    /** Číslo protiúčtu („1640856047 / 3030“) nebo maskovaná karta. */
    val counterAccount: String,
    val details: List<String>,
    val amount: Long,
    val fee: Long,
    /** Původní částka v cizí měně („20,00 USD kurz: 22,462 CZK/USD“). */
    val foreign: String? = null,
    /** Odkud řádek je („airbank“ = PDF Air Bank, „csv“) – předpona [BankImport.externalId]. */
    val source: String = "airbank",
) {
    val isCard: Boolean get() = counterAccount.contains('*')
}

data class BankStatement(
    val bank: String,
    val accountNumber: String?,
    val currency: String,
    val from: LocalDate?,
    val to: LocalDate?,
    val openingBalance: Long?,
    val closingBalance: Long?,
    val rows: List<BankRow>,
    /** Majitel účtu (první řádek výpisu) – jeho jméno se v názvech pohybů vynechá. */
    val owner: String? = null,
)

class StatementFormatException(message: String) : Exception(message)

/** Čtení PDF výpisu z běžného účtu Air Bank (z textu PDF v pořadí, jak je v souboru). */
object AirBankPdf {
    private const val AMOUNT = """-?\d{1,3}(?: \d{3})*,\d{2}"""
    private val DATE = Regex("""^(\d{2})\.(\d{2})\.(\d{4})$""")
    private val DATE_PREFIX = Regex("""^(\d{2}\.\d{2}\.\d{4})\s+(.+)$""")
    private val CODE = Regex("""^(\d{9,})(?:\s+(.+))?$""")
    private val SYMBOLS = Regex("""(^|\s+)[VSK]S\d+.*$""")
    private val TYPE_CODE = Regex("""^(\D.*?)\s+(\d{9,})$""")
    private val TWO_AMOUNTS = Regex("""^(.*?)\s*($AMOUNT)\s+($AMOUNT)$""")
    private val ONE_AMOUNT = Regex("""^$AMOUNT$""")
    private val ENDS_WITH_AMOUNT = Regex("""(^|\s)$AMOUNT$""")
    private val ACCOUNT = Regex("""^(?:\d{1,6}-)?\d{2,10}\s*/\s*\d{4}$|^\d{4,6}\*+\d{4}$|^[A-Z]{2}\d{2}[ \dA-Z]{10,30}$""")
    private val FOREIGN = Regex("""$AMOUNT\s+[A-Z]{3}\s+kurz:.*""")
    private val BOILERPLATE = listOf(
        Regex("""^Pokračování na straně.*"""), Regex("""^\d+/\d+/\d+$"""), Regex("""^\d+/\d+$"""),
        Regex("""^Air Bank a\.s\. /.*"""), Regex("""^Společnost zapsaná.*"""), Regex("""^(Zaúčtování|Provedení|Typ|Kód transakce|Název)$"""),
        Regex("""^Číslo účtu / debetní karty.*"""), Regex("""^Vklad na tomto účtu podléhá.*"""), Regex("""^o systému pojištění.*"""),
        Regex("""^Informační přehled najdete.*"""),
    )

    fun looksLike(text: String) = text.contains("Air Bank") && text.contains("Zaúčtování")

    fun parse(text: String): BankStatement {
        val clean = text.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
        if (!looksLike(clean)) throw StatementFormatException("Tohle nevypadá jako výpis z účtu Air Bank.")
        val header = clean.substringBefore("Zaúčtování")
        val account = Regex("""Číslo účtu:\s*((?:\d+-)?\d+\s*/\s*\d{4})""").find(header)?.groupValues?.get(1)?.replace(" ", "")
        val currency = Regex("""Měna:\s*([A-Z]{3})""").find(header)?.groupValues?.get(1) ?: "CZK"
        val period = Regex("""Období výpisu:\s*(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4})\s*-\s*(\d{1,2})\.\s*(\d{1,2})\.\s*(\d{4})""").find(header)
        val from = period?.let { localDate(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        val to = period?.let { localDate(it.groupValues[6].toInt(), it.groupValues[5].toInt(), it.groupValues[4].toInt()) }
        val opening = Regex("""Počáteční zůstatek:\s*($AMOUNT)""").find(header)?.groupValues?.get(1)?.let(::minor)
        val closing = Regex("""Konečný zůstatek:\s*($AMOUNT)""").find(header)?.groupValues?.get(1)?.let(::minor)

        val lines = normalize(clean.substringAfter("Zaúčtování").lines())
        val rows = mutableListOf<BankRow>()
        var i = 0
        while (i < lines.size) {
            val d1 = date(lines[i])
            val d2 = lines.getOrNull(i + 1)?.let(::date)
            if (d1 == null || d2 == null) { i++; continue }
            var j = i + 2
            var type = lines.getOrNull(j) ?: break
            val code: String
            val body = mutableListOf<String>()
            val tc = TYPE_CODE.find(type)
            if (tc != null) { type = tc.groupValues[1]; code = tc.groupValues[2]; j++ }
            else {
                val cm = lines.getOrNull(j + 1)?.let { CODE.find(it) } ?: run { i++; continue }
                code = cm.groupValues[1]
                // Kód a číslo účtu bývají na jednom řádku („173851396362 76788295 / 2010“)
                cm.groupValues[2].takeIf { it.isNotBlank() }?.let { body += it }
                j += 2
            }
            // Tělo až po řádek s částkou a poplatkem
            var amounts: MatchResult? = null
            while (j < lines.size) {
                val l = lines[j]
                if (date(l) != null && lines.getOrNull(j + 1)?.let(::date) != null) break // další pohyb bez částky
                val m = TWO_AMOUNTS.find(l)
                j++
                if (m != null) {
                    amounts = m
                    m.groupValues[1].takeIf { it.isNotBlank() }?.let { body += it.trim() }
                    break
                }
                body += l
            }
            if (amounts == null) { i = j; continue }
            val name = body.firstOrNull { !ACCOUNT.matches(it) } ?: ""
            val counter = body.firstOrNull { ACCOUNT.matches(it) } ?: ""
            val rest = body.toMutableList().apply { remove(name); remove(counter) }
            val foreign = rest.firstOrNull { FOREIGN.containsMatchIn(it) }
            val amount = minor(amounts.groupValues[2])
            val fee = minor(amounts.groupValues[3])
            rows += BankRow(
                booked = d1, executed = d2, type = type, code = code, name = name, counterAccount = counter,
                details = rest.filter { it != foreign }, amount = amount + fee, fee = fee, foreign = foreign,
            )
            i = j
        }
        if (rows.isEmpty()) throw StatementFormatException("Ve výpisu jsem nenašel žádné pohyby.")
        val owner = header.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
        return BankStatement("Air Bank", account, currency, from, to, opening, closing, rows, owner)
    }

    /** Odstraní hlavičky a patičky stránek, rozdělí „datum text“ a spojí částku s poplatkem rozdělené na dva řádky. */
    private fun normalize(raw: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (r in raw) {
            val l = r.trim().replace(Regex("""\s+"""), " ")
            if (l.isEmpty() || BOILERPLATE.any { it.matches(l) }) continue
            val dp = DATE_PREFIX.find(l)
            if (dp != null && date(dp.groupValues[1]) != null) { out += dp.groupValues[1]; out += dp.groupValues[2]; continue }
            val prev = out.lastOrNull()
            if (prev != null && ONE_AMOUNT.matches(l) && ENDS_WITH_AMOUNT.containsMatchIn(prev) && !TWO_AMOUNTS.matches(prev)) {
                out[out.size - 1] = "$prev $l"
                continue
            }
            out += l
        }
        // „datum“ rozdělené výše může vytvořit dvojici „datum“ + „datum“ i z „01.11.2026 01.11.2026“
        return out.flatMap { l -> DATE_PREFIX.find(l)?.let { listOf(it.groupValues[1], it.groupValues[2]) } ?: listOf(l) }
    }

    private fun date(s: String): LocalDate? = DATE.find(s)?.let {
        runCatching { localDate(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull()
    }

    /** „-2 133,03“ → -213303 */
    internal fun minor(s: String): Long {
        val t = s.replace(" ", "")
        val neg = t.startsWith("-")
        val (whole, frac) = t.removePrefix("-").split(",")
        val v = whole.toLong() * 100 + frac.padEnd(2, '0').take(2).toLong()
        return if (neg) -v else v
    }

    /** Krátký název pohybu: obchodník u karty, jinak protistrana a zpráva. */
    fun title(r: BankRow, owner: String? = null): String {
        val firstDetail = r.details.firstOrNull()?.trim().orEmpty()
        if (r.isCard) return merchant(firstDetail).ifBlank { r.type }
        val who = r.name.replace(SYMBOLS, "").trim().takeIf { it.isNotBlank() && it != owner }
        val detail = r.details.firstOrNull { d -> d.isNotBlank() && !SYMBOLS.matches(" $d") && !d.startsWith("(") }?.trim()
        return listOfNotNull(who, detail).joinToString(" – ")
            .ifBlank { r.type }
    }

    /** „KAUFLAND CZ 1010 Vitkovicka 3278/3,“ → „KAUFLAND CZ“: text do prvního slova s číslicí. */
    fun merchant(details: String): String {
        val words = details.trim().trimEnd(',').split(' ')
        val out = mutableListOf<String>()
        for (w in words) {
            if (out.isNotEmpty() && w.any(Char::isDigit)) break
            out += w
            if (w.endsWith(",")) break
        }
        return out.joinToString(" ").trimEnd(',', ' ').take(40)
    }
}
