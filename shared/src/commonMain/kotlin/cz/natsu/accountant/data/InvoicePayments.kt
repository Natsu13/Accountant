package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.time.*

/**
 * Párování příjmů na účtech s neuhrazenými fakturami. Jistá shoda = stejná částka a měna a v názvu nebo poznámce
 * pohybu je variabilní symbol faktury (z výpisu banky se ukládá do poznámky, např. „VS20260001“).
 * Možná shoda = stejná částka a v názvu je jméno odběratele.
 */
object InvoicePayments {
    data class Match(val invoice: Invoice, val tx: Transaction, val byVs: Boolean)

    /** Faktura, která čeká na úhradu (vystavená, neuhrazená, kladná částka). */
    fun open(inv: Invoice): Boolean =
        inv.status == InvoiceStatus.ISSUED && inv.paidDate == null && inv.kind != InvoiceKind.CREDIT_NOTE

    fun vs(inv: Invoice): String = (inv.variableSymbol.ifBlank { inv.number }).filter(Char::isDigit).trimStart('0')

    fun hasVs(text: String, vs: String): Boolean =
        vs.isNotEmpty() && Regex("(?<!\\d)0*${Regex.escape(vs)}(?!\\d)").containsMatchIn(text)

    private fun norm(s: String) = Spayd.ascii(s).lowercase()

    /** První slovo jména odběratele (aspoň 3 znaky), podle kterého se hledá v názvu pohybu. */
    private fun clientWord(inv: Invoice, clientName: String?): String? =
        norm(InvoiceFlow.party(inv.clientSnapshot)?.name ?: clientName.orEmpty())
            .split(Regex("[^a-z0-9]+")).firstOrNull { it.length >= 3 }

    /**
     * Návrhy spárování. Každý pohyb a každá faktura nejvýš jednou; jisté shody (VS) mají přednost.
     * [total] = částka faktury, [accountCurrency] = měna účtu pohybu, [linked] = pohyby už navázané na jinou fakturu.
     */
    fun matches(
        invoices: List<Invoice>, transactions: List<Transaction>, total: (Invoice) -> Long,
        accountCurrency: (Long) -> String?, linked: Set<Long>, clientName: (Invoice) -> String? = { null },
    ): List<Match> {
        val open = invoices.filter(::open).map { it to total(it) }.filter { it.second > 0 }
        val income = transactions.filter { it.kind == TxKind.INCOME && it.id !in linked }
        val all = buildList {
            for ((inv, sum) in open) {
                val vs = vs(inv)
                val word = clientWord(inv, clientName(inv))
                for (t in income) {
                    if (t.amount != sum || accountCurrency(t.accountId) != inv.currency) continue
                    if (dateOfMillis(t.timestamp).toEpochDay() < inv.issueDate - 3) continue
                    val text = t.title + " " + t.note
                    when {
                        hasVs(text, vs) -> add(Match(inv, t, true))
                        word != null && word in norm(t.title) -> add(Match(inv, t, false))
                    }
                }
            }
        }
        val usedTx = HashSet<Long>()
        val usedInv = HashSet<Long>()
        return all.sortedWith(compareBy({ !it.byVs }, { kotlin.math.abs(dateOfMillis(it.tx.timestamp).toEpochDay() - it.invoice.dueDate) }))
            .filter { m -> m.tx.id !in usedTx && m.invoice.id !in usedInv && usedTx.add(m.tx.id) && usedInv.add(m.invoice.id) }
    }

    /** Nový příjem za uhrazenou fakturu. */
    fun incomeTx(inv: Invoice, total: Long, accountId: Long, categoryId: Long?, day: Long, clientName: String, alias: String,
                 decimalComma: Boolean): Transaction =
        Transaction(
            alias = alias, kind = TxKind.INCOME, accountId = accountId, amount = total, categoryId = categoryId,
            timestamp = startOfDayMillis(dateOfEpochDay(day)) + 12 * 3_600_000L,
            title = listOf("Faktura ${inv.number}", clientName).filter(String::isNotBlank).joinToString(" – "),
            note = "VS ${vs(inv)}",
            expression = Money.toInput(total, inv.currency, decimalComma),
        )
}

/** Opakované faktury: zdrojová faktura nese interval a den další; další vznikne jako kopie. */
object InvoiceRepeat {
    val INTERVALS = listOf(1 to "každý měsíc", 2 to "každé 2 měsíce", 3 to "čtvrtletně", 6 to "pololetně", 12 to "ročně")

    fun label(months: Int) = INTERVALS.firstOrNull { it.first == months }?.second ?: "každých $months měsíců"

    fun next(day: Long, months: Int): Long = dateOfEpochDay(day).plusMonths(months.toLong()).toEpochDay()

    fun due(inv: Invoice, today: Long): Boolean {
        val n = inv.repeatNext ?: return false
        return inv.repeatMonths > 0 && inv.status == InvoiceStatus.ISSUED && n <= today && (inv.repeatUntil == null || n <= inv.repeatUntil)
    }

    /**
     * Faktury, které je třeba vytvořit k dnešku (i zameškané, nejvýš 12 na jednu zdrojovou), a zdroj s posunutým dnem další.
     * Nové faktury mají datum vystavení podle plánu, splatnost se stejným odstupem jako zdroj.
     */
    fun generate(src: Invoice, items: List<InvoiceItem>, today: Long): Pair<List<Pair<Invoice, List<InvoiceItem>>>, Invoice> {
        var cur = src
        val out = ArrayList<Pair<Invoice, List<InvoiceItem>>>()
        while (due(cur, today) && out.size < 12) {
            out += InvoiceFlow.duplicate(src, items, cur.repeatNext!!)
            cur = cur.copy(repeatNext = next(cur.repeatNext!!, cur.repeatMonths))
        }
        return out to cur
    }
}

/** Upomínka neuhrazené faktury: text e-mailu. */
object InvoiceReminder {
    fun subject(inv: Invoice) = "Upomínka: faktura ${inv.number} po splatnosti"

    fun body(
        inv: Invoice, total: String, supplierName: String, payment: PaymentAccounts.Info?, link: String?, today: Long,
    ): String = buildString {
        val late = (today - inv.dueDate).coerceAtLeast(0)
        appendLine("Dobrý den,")
        appendLine()
        appendLine("dovoluji si připomenout fakturu ${inv.number} na $total, která byla splatná ${InvoiceDocument.day(inv.dueDate)}" +
            (if (late > 0) " (před $late ${if (late == 1L) "dnem" else "dny"})." else "."))
        appendLine("Zatím jsem neobdržel(a) platbu. Pokud jste už zaplatili, považujte prosím tuto zprávu za bezpředmětnou.")
        appendLine()
        val acc = payment?.let { listOf(it.accountNumber, it.iban.chunked(4).joinToString(" ")).firstOrNull(String::isNotBlank) }
        if (acc != null) appendLine("Číslo účtu: $acc")
        appendLine("Variabilní symbol: ${InvoicePayments.vs(inv).ifEmpty { inv.number }}")
        appendLine("Částka: $total")
        if (!link.isNullOrBlank()) { appendLine(); appendLine("Faktura online: $link") }
        appendLine()
        appendLine("Děkuji a přeji hezký den")
        append(supplierName)
    }
}
