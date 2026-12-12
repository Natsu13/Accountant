package cz.natsu.accountant.bank

import cz.natsu.accountant.data.DebtCsvImport
import cz.natsu.accountant.data.DebtCsvImport.DateFormat
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.dAbs
import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.LocalDate
import cz.natsu.accountant.time.compareTo

/** Nastavení CSV výpisu: index sloupce (od 0), −1 = nepoužít. */
data class BankCsvMapping(
    val dateCol: Int = 0,
    val amountCol: Int = 1,
    val titleCol: Int = 2,
    val counterAccountCol: Int = -1,
    val noteCol: Int = -1,
    /** Jednoznačné ID transakce z banky (podle něj se pozná už importovaný pohyb). */
    val codeCol: Int = -1,
    val typeCol: Int = -1,
    val feeCol: Int = -1,
    /** Druhé datum (zaúčtování), když první je datum provedení. */
    val bookedCol: Int = -1,
    val skipRows: Int = 0,
    val dateFormat: DateFormat = DateFormat.AUTO,
    /** Výdaje jsou v souboru kladně (a příjmy záporně). */
    val invertSign: Boolean = false,
)

object BankCsv {
    enum class Status { OK, ERROR, EMPTY }

    data class Row(val line: Int, val cells: List<String>, val status: Status, val errors: List<String> = emptyList(), val bank: BankRow? = null)

    private fun norm(s: String) = stripDiacritics(s).lowercase().trim()

    /** Odhad sloupců podle záhlaví (Air Bank, Fio, KB… mají česká záhlaví), jinak podle obsahu. */
    fun guess(table: List<List<String>>, base: BankCsvMapping): BankCsvMapping {
        val header = table.getOrNull(base.skipRows - 1)?.map(::norm)
        var m = base
        if (header != null) {
            fun col(vararg keys: String, not: List<String> = emptyList()) = header.indexOfFirst { h ->
                keys.any { h.contains(it) } && not.none { h.contains(it) }
            }
            val date = col("datum proveden", "datum", "date")
            val booked = col("datum zauctovani", "zauctovan").takeIf { it != date } ?: -1
            val amount = col("castka v mene uctu", "castka", "objem", "amount", not = listOf("puvodni"))
            m = m.copy(
                dateCol = date.takeIf { it >= 0 } ?: m.dateCol,
                bookedCol = booked,
                amountCol = amount.takeIf { it >= 0 } ?: m.amountCol,
                titleCol = col("nazev protistrany", "obchodnik", "protistrana", "nazev", "popis", "zprava").takeIf { it >= 0 } ?: m.titleCol,
                counterAccountCol = col("cislo uctu protistrany", "protiucet", "cislo protiuctu"),
                noteCol = col("poznamka", "zprava pro prijemce", "zprava"),
                codeCol = col("referencni cislo", "id transakce", "id pohybu", "kod transakce", "id operace"),
                typeCol = col("typ uhrady", "typ"),
                feeCol = col("poplatek"),
            )
            if (date >= 0 && amount >= 0) return m
        }
        val g = DebtCsvImport.guessMapping(table, cz.natsu.accountant.data.DebtCsvMapping(skipRows = base.skipRows))
        return m.copy(dateCol = g.dateCol, amountCol = g.amountCol, titleCol = g.titleCol)
    }

    /** Řádky souboru převedené na pohyby výpisu (v měně [currency]). */
    fun evaluate(table: List<List<String>>, m: BankCsvMapping, currency: String): List<Row> =
        table.mapIndexedNotNull { idx, cells ->
            if (idx < m.skipRows) return@mapIndexedNotNull null
            fun cell(c: Int) = if (c < 0) "" else cells.getOrNull(c)?.trim().orEmpty()
            if (listOf(m.dateCol, m.amountCol, m.titleCol).all { cell(it).isBlank() }) return@mapIndexedNotNull Row(idx + 1, cells, Status.EMPTY)
            val errors = mutableListOf<String>()
            val date = DebtCsvImport.parseDate(cell(m.dateCol), m.dateFormat)
                .also { if (it == null) errors += if (cell(m.dateCol).isBlank()) "chybí datum" else "neplatné datum „${cell(m.dateCol)}“" }
            val booked = cell(m.bookedCol).takeIf { it.isNotBlank() }?.let { DebtCsvImport.parseDate(it, m.dateFormat) } ?: date
            val amt = DebtCsvImport.parseAmount(cell(m.amountCol))
                .also { if (it == null) errors += if (cell(m.amountCol).isBlank()) "chybí částka" else "neplatná částka „${cell(m.amountCol)}“" }
            val fee = DebtCsvImport.parseAmount(cell(m.feeCol))?.first
            if (errors.isNotEmpty()) return@mapIndexedNotNull Row(idx + 1, cells, Status.ERROR, errors)
            var minor = Money.toMinor(amt!!.first, currency)
            if (m.invertSign) minor = -minor
            // Poplatek se v souborech uvádí kladně i záporně – vždy snižuje zůstatek
            val feeMinor = fee?.let { -Money.toMinor(it.dAbs(), currency) } ?: 0L
            val title = cell(m.titleCol)
            val code = cell(m.codeCol).ifBlank { "${date}|$minor|${norm(title)}".hashCode().toUInt().toString() }
            Row(idx + 1, cells, Status.OK, bank = BankRow(
                booked = booked!!, executed = date!!, type = cell(m.typeCol).ifBlank { if (minor < 0) "Výdaj" else "Příjem" },
                code = code, name = title, counterAccount = cell(m.counterAccountCol),
                details = listOf(cell(m.noteCol)).filter { it.isNotBlank() && it != title },
                amount = minor + feeMinor, fee = feeMinor, source = "csv",
            ))
        }

    /** Výpis z vybraných řádků (zůstatek: jen konečný, pokud ho uživatel zadal). */
    fun statement(rows: List<Row>, fileName: String, currency: String, closing: Long?): BankStatement {
        // Stejné ID (bez sloupce s ID: stejné datum, částka a název) → pořadové číslo, ať se dva stejné nákupy nespojí
        val seen = HashMap<String, Int>()
        val ok = rows.mapNotNull { it.bank }.map { b ->
            val n = (seen[b.code] ?: 0) + 1
            seen[b.code] = n
            if (n == 1) b else b.copy(code = "${b.code}#$n")
        }
        val to: LocalDate? = ok.map { it.booked }.maxWithOrNull { a, b -> a.compareTo(b) }
        return BankStatement("CSV $fileName", null, currency, ok.map { it.booked }.minWithOrNull { a, b -> a.compareTo(b) }, to, null, closing, ok)
    }
}
