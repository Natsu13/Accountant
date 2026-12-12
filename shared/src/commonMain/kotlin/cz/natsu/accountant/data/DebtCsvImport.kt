package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.Decimal
import cz.natsu.accountant.num.dAbs
import cz.natsu.accountant.num.dNeg
import cz.natsu.accountant.num.dSignum
import cz.natsu.accountant.num.decimal
import cz.natsu.accountant.time.LocalDate
import cz.natsu.accountant.time.lengthOfMonth
import cz.natsu.accountant.time.localDate

/**
 * Import dluhů z CSV (třeba export z tabulky): řádky → položky dluhu jedné osoby.
 * Které pole je ve kterém sloupci a jak číst datum a znaménko určí [DebtCsvMapping].
 */
object DebtCsvImport {

    enum class Encoding(val label: String) { AUTO("Automaticky"), UTF8("UTF-8"), CP1250("Windows-1250") }

    enum class Delimiter(val label: String, val char: Char?) {
        AUTO("Automaticky", null), COMMA("Čárka ,", ','), SEMICOLON("Středník ;", ';'), TAB("Tabulátor", '\t'),
    }

    enum class DateFormat(val label: String, val patterns: List<String>) {
        AUTO("Automaticky", listOf("d.M.uuuu", "d. M. uuuu", "d.M.uu", "uuuu-M-d", "d/M/uuuu", "d-M-uuuu")),
        DMY("31.12.2024", listOf("d.M.uuuu", "d. M. uuuu", "d.M.uu")),
        ISO("2024-12-31", listOf("uuuu-M-d")),
        DMY_SLASH("31/12/2024", listOf("d/M/uuuu", "d/M/uu")),
        MDY_SLASH("12/31/2024", listOf("M/d/uuuu", "M/d/uu")),
    }

    /** Co znamená znaménko částky. */
    enum class SignMode(val label: String) {
        PLUS_DEBT("+ dluh, − splátka"),
        MINUS_DEBT("− dluh, + splátka"),
        ALL_DEBT("Vše jsou dluhy (znaménko se ignoruje)"),
    }

    enum class Status(val label: String) { OK("OK"), ERROR("Chyba"), DUPLICATE("Duplicita"), EMPTY("Prázdný") }

    /** Jeden řádek souboru po kontrole. [line] = číslo řádku v souboru (od 1). */
    data class Row(
        val line: Int,
        val cells: List<String>,
        val status: Status,
        val errors: List<String> = emptyList(),
        val date: LocalDate? = null,
        /** Kladná = dluh, záporná = splátka (jako [DebtItem.amount]). */
        val amount: Long? = null,
        val currency: String = "CZK",
        val title: String = "",
        val note: String = "",
        val paid: Boolean = false,
    )

    // Dekódování bajtů (UTF-8 / Windows-1250) je v aplikaci (DebtCsvDecode.kt) a na webu (TextDecoder).

    /** Oddělovač, který dává v prvních řádcích nejstálejší počet sloupců. */
    fun detectDelimiter(text: String): Char {
        val lines = text.lineSequence().filter { it.isNotBlank() }.take(20).toList()
        return listOf(';', '\t', ',').maxByOrNull { d ->
            val counts = lines.map { l -> splitLine(l, d).size }
            if (counts.isEmpty() || counts.min() < 2) 0 else counts.count { it == counts.max() } * 10 + counts.max()
        } ?: ','
    }

    /** CSV podle RFC 4180: uvozovky, zdvojené uvozovky, zalomení řádku uvnitř uvozovek. */
    fun parse(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isBlank()) -> { if (!quoted) cell.clear(); quoted = !quoted }
                !quoted && c == delimiter -> { row += cell.toString(); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += cell.toString(); cell.clear()
                    rows += row; row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    private fun splitLine(line: String, d: Char) = parse(line, d).firstOrNull().orEmpty()

    /**
     * Částka i s měnou: „-4 000,00 Kč“, „+200,00 Kč“, „1.234,50 €“, „-12.5 EUR“, „(300)“.
     * Vrací (částka se znaménkem, měna nebo null), nebo null, když to číslo není.
     */
    fun parseAmount(raw: String): Pair<Decimal, String?>? {
        var s = raw.trim().replace('−', '-').replace(' ', ' ').replace(' ', ' ')
        if (s.isEmpty()) return null
        var negative = false
        if (s.startsWith("(") && s.endsWith(")")) { negative = true; s = s.substring(1, s.length - 1) }
        // Měna: symbol nebo slovo (Kč, CZK, €, EUR…)
        var currency: String? = null
        Regex("""\p{L}+\.?|[€$£¥]""").findAll(s).forEach { m ->
            val w = m.value.trimEnd('.')
            val c = if (w.length == 1 && !w[0].isLetter()) Currencies.symbols[w[0]] else Currencies.resolve(w) ?: Currencies.resolve(w.uppercase())
            if (c != null) currency = c else return null // jiné slovo → není to částka
        }
        s = s.replace(Regex("""\p{L}+\.?|[€$£¥]"""), "").replace(" ", "").replace("'", "")
        if (s.startsWith("+")) s = s.substring(1)
        else if (s.startsWith("-")) { negative = !negative; s = s.substring(1) }
        if (s.endsWith("-")) { negative = !negative; s = s.dropLast(1) }
        if (s.isEmpty() || !s.all { it.isDigit() || it == ',' || it == '.' }) return null
        val lastComma = s.lastIndexOf(','); val lastDot = s.lastIndexOf('.')
        val normalized = when {
            lastComma >= 0 && lastDot >= 0 -> {
                val dec = maxOf(lastComma, lastDot)
                s.substring(0, dec).replace(",", "").replace(".", "") + "." + s.substring(dec + 1)
            }
            lastComma >= 0 || lastDot >= 0 -> {
                val sep = if (lastComma >= 0) ',' else '.'
                val parts = s.split(sep)
                // „1,500,000“ / „1.500“ = tisíce; „12,5“ / „200,00“ / „1,500“ = desetinná část
                if (parts.size > 2 || (sep == '.' && parts[1].length == 3 && parts[0].isNotEmpty())) parts.joinToString("")
                else s.replace(sep, '.')
            }
            else -> s
        }
        val v = runCatching { decimal(normalized) }.getOrNull() ?: return null
        return (if (negative) v.dNeg() else v) to currency
    }

    fun parseDate(raw: String, format: DateFormat): LocalDate? {
        val full = raw.trim().trimEnd('.')
        // „18.10.2022 14:30“ → bez času
        val candidates = listOf(full, full.substringBefore(' ').trimEnd('.'), full.substringBefore('T')).distinct()
        for (p in format.patterns) for (c in candidates) strict(c, p)?.let { return it }
        return null
    }

    /** Přesné čtení data podle vzoru (d, M, uuuu, uu; ostatní znaky doslova) – jako DateTimeFormatter STRICT. */
    private fun strict(text: String, pattern: String): LocalDate? {
        var re = "^"
        val order = mutableListOf<Char>()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            var n = 1
            while (i + n < pattern.length && pattern[i + n] == c) n++
            when (c) {
                'd', 'M' -> { re += if (n == 1) """(\d{1,2})""" else """(\d{2})"""; order += c }
                'u' -> { re += if (n == 2) """(\d{2})""" else """(\d{4})"""; order += if (n == 2) 'y' else 'u' }
                else -> re += Regex.escape(c.toString().repeat(n))
            }
            i += n
        }
        val m = Regex("$re$").find(text) ?: return null
        var d = 0; var mo = 0; var y = 0
        order.forEachIndexed { k, c ->
            val v = m.groupValues[k + 1].toInt()
            when (c) { 'd' -> d = v; 'M' -> mo = v; 'u' -> y = v; 'y' -> y = 2000 + v }
        }
        if (mo !in 1..12 || d < 1) return null
        val first = localDate(y, mo, 1)
        return if (d > first.lengthOfMonth()) null else localDate(y, mo, d)
    }

    private val PAID_WORDS = setOf("ano", "yes", "x", "1", "true", "zaplaceno", "zaplaceno.", "✓", "ok", "a")

    /**
     * Zkontroluje a převede řádky. [existing] = klíče položek, které už osoba má
     * (viz [key]) – shodné řádky se označí jako duplicita.
     */
    fun evaluate(table: List<List<String>>, m: DebtCsvMapping, existing: Set<String> = emptySet()): List<Row> =
        table.mapIndexedNotNull { idx, cells ->
            if (idx < m.skipRows) return@mapIndexedNotNull null
            val line = idx + 1
            fun cell(col: Int) = if (col < 0) "" else cells.getOrNull(col)?.trim().orEmpty()
            val mapped = listOf(m.dateCol, m.amountCol, m.titleCol, m.noteCol).map(::cell)
            if (mapped.all { it.isBlank() }) return@mapIndexedNotNull Row(line, cells, Status.EMPTY)

            val errors = mutableListOf<String>()
            val dateText = cell(m.dateCol)
            val date = if (dateText.isBlank()) null.also { errors += "chybí datum" }
            else parseDate(dateText, m.dateFormat).also { if (it == null) errors += "neplatné datum „$dateText“" }

            val amountText = cell(m.amountCol)
            val parsed = if (amountText.isBlank()) null.also { errors += "chybí částka" }
            else parseAmount(amountText).also { if (it == null) errors += "neplatná částka „$amountText“" }
            val currency = cell(m.currencyCol).takeIf { it.isNotBlank() }?.let { Currencies.resolve(it.uppercase()) ?: Currencies.resolve(it) }
                ?: parsed?.second ?: m.defaultCurrency
            if (m.currencyCol >= 0 && cell(m.currencyCol).isNotBlank() && Currencies.resolve(cell(m.currencyCol).uppercase()) == null &&
                Currencies.resolve(cell(m.currencyCol)) == null) errors += "neznámá měna „${cell(m.currencyCol)}“"
            var amount: Long? = null
            if (parsed != null) {
                val v = parsed.first
                if (v.dSignum() == 0) errors += "nulová částka"
                else {
                    val abs = runCatching { Money.toMinor(v.dAbs(), currency) }.getOrNull()
                    if (abs == null) errors += "částku nejde převést"
                    else amount = when (m.signMode) {
                        SignMode.PLUS_DEBT -> if (v.dSignum() > 0) abs else -abs
                        SignMode.MINUS_DEBT -> if (v.dSignum() < 0) abs else -abs
                        SignMode.ALL_DEBT -> abs
                    }
                }
            }
            val title = cell(m.titleCol).ifBlank { if ((amount ?: 0) < 0) "Splátka" else "Dluh" }
            val noteParts = listOfNotNull(cell(m.noteCol).takeIf { it.isNotBlank() }, m.extraNote.takeIf { it.isNotBlank() })
            val paid = m.paidCol >= 0 && cell(m.paidCol).lowercase() in PAID_WORDS

            val row = Row(line, cells, if (errors.isEmpty()) Status.OK else Status.ERROR, errors, date, amount, currency,
                title, noteParts.joinToString("\n"), paid)
            if (row.status == Status.OK && key(date!!, amount!!, currency, title) in existing) row.copy(status = Status.DUPLICATE) else row
        }

    /** Klíč pro hledání duplicit: datum, částka, měna a název. */
    fun key(date: LocalDate, amount: Long, currency: String, title: String) =
        "$date|$amount|$currency|${title.trim().lowercase()}"

    /** Odhad: první řádek je záhlaví, když v něm není ani datum, ani částka (a v druhém ano). */
    fun looksLikeHeader(table: List<List<String>>): Boolean {
        val first = table.firstOrNull() ?: return false
        val second = table.getOrNull(1) ?: return false
        fun hasData(r: List<String>) = r.any { c -> c.isNotBlank() && (parseDate(c, DateFormat.AUTO) != null || parseAmount(c) != null) }
        return !hasData(first) && hasData(second)
    }

    /** Odhad sloupců podle obsahu: první se datem, první s částkou, první s textem. */
    fun guessMapping(table: List<List<String>>, base: DebtCsvMapping): DebtCsvMapping {
        val sample = table.drop(base.skipRows).filter { r -> r.any { it.isNotBlank() } }.take(30)
        if (sample.isEmpty()) return base
        val cols = sample.maxOf { it.size }
        fun share(col: Int, test: (String) -> Boolean) =
            sample.count { r -> r.getOrNull(col)?.trim()?.let { it.isNotEmpty() && test(it) } == true }.toDouble() / sample.size
        val date = (0 until cols).firstOrNull { share(it) { s -> parseDate(s, DateFormat.AUTO) != null } > 0.6 } ?: base.dateCol
        val amount = (0 until cols).firstOrNull { it != date && share(it) { s -> parseAmount(s) != null } > 0.6 } ?: base.amountCol
        val title = (0 until cols).firstOrNull { it != date && it != amount && share(it) { s -> s.any(Char::isLetter) } > 0.4 } ?: base.titleCol
        return base.copy(dateCol = date, amountCol = amount, titleCol = title)
    }
}

/** Nastavení importu: index sloupce (od 0), −1 = nepoužít. */
data class DebtCsvMapping(
    val dateCol: Int = 0,
    val amountCol: Int = 1,
    val titleCol: Int = 2,
    val noteCol: Int = -1,
    val currencyCol: Int = -1,
    val paidCol: Int = -1,
    val skipRows: Int = 0,
    val dateFormat: DebtCsvImport.DateFormat = DebtCsvImport.DateFormat.AUTO,
    val signMode: DebtCsvImport.SignMode = DebtCsvImport.SignMode.PLUS_DEBT,
    val defaultCurrency: String = "CZK",
    /** Text připsaný do poznámky každé položky (třeba „Import z dluhy.csv“). */
    val extraNote: String = "",
)
