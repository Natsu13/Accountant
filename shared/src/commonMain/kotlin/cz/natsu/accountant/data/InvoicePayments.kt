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
        if (inv.repeatPlannedId != null) return false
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

/**
 * Faktury k plánovanému příjmu: ke každému výskytu plánu (od [Invoice.repeatNext], nepřeskočenému) se [Invoice.repeatDaysBefore]
 * dní předem vystaví kopie zdrojové faktury se splatností v den výskytu. Potvrzením výskytu (pohyb s plánem a dnem) se faktura uhradí.
 */
object InvoicePlanned {
    /** Nové faktury k dnešku a zdroj s posunutým dnem, od kterého se hledají další výskyty. [existing] = (plán, den výskytu) už vystavené. */
    fun generate(
        src: Invoice, items: List<InvoiceItem>, occurrences: List<Occurrence>, existing: Set<Pair<Long, Long>>, today: Long,
    ): Pair<List<Pair<Invoice, List<InvoiceItem>>>, Invoice> {
        val planId = src.repeatPlannedId ?: return emptyList<Pair<Invoice, List<InvoiceItem>>>() to src
        if (src.status != InvoiceStatus.ISSUED) return emptyList<Pair<Invoice, List<InvoiceItem>>>() to src
        var cur = src
        val out = ArrayList<Pair<Invoice, List<InvoiceItem>>>()
        for (o in occurrences.filter { it.planned.id == planId }.sortedBy { it.original.toEpochDay() }) {
            val orig = o.original.toEpochDay()
            val due = o.date.toEpochDay()
            if (orig < (cur.repeatNext ?: Long.MIN_VALUE) || o.skipped) continue
            if (src.repeatUntil != null && due > src.repeatUntil) break
            val issue = due - src.repeatDaysBefore.coerceAtLeast(0)
            if (issue > today) break
            if (planId to orig !in existing) {
                // vystavuje se dnes (i když se má vystavit dřív, třeba když aplikace dlouho neběžela)
                val (inv, its) = InvoiceFlow.duplicate(src, items, today)
                out += inv.copy(dueDate = maxOf(due, inv.issueDate), plannedId = planId, occurrenceDate = orig) to its
            }
            cur = cur.copy(repeatNext = orig + 1)
        }
        return out to cur
    }

    /**
     * Úhrady podle potvrzených výskytů: faktura z plánu se uhradí pohybem s týmž plánem a dnem výskytu;
     * když pohyb zmizí (potvrzení zrušeno), úhrada se zruší. Vrací změněné faktury.
     */
    fun sync(invoices: List<Invoice>, transactions: List<Transaction>): List<Invoice> {
        val byOcc = transactions.filter { it.plannedId != null && it.occurrenceDate != null }.associateBy { it.plannedId!! to it.occurrenceDate!! }
        val txIds = transactions.mapTo(HashSet()) { it.id }
        return invoices.mapNotNull { inv ->
            val key = (inv.plannedId ?: return@mapNotNull null) to (inv.occurrenceDate ?: return@mapNotNull null)
            if (inv.status != InvoiceStatus.ISSUED) return@mapNotNull null
            val tx = byOcc[key]
            when {
                inv.paidDate == null && tx != null -> inv.copy(paidDate = dateOfMillis(tx.timestamp).toEpochDay(), paymentTxId = tx.id)
                inv.paidDate != null && inv.paymentTxId != null && inv.paymentTxId !in txIds && tx == null -> inv.copy(paidDate = null, paymentTxId = null)
                else -> null
            }
        }
    }
}

/**
 * Upomínka neuhrazené faktury: předmět a text e-mailu ze šablony dodavatele (prázdná = výchozí).
 * Proměnné ve složených závorkách; řádek, ve kterém jsou jen prázdné proměnné (např. bez odkazu), se vynechá.
 */
object InvoiceReminder {
    const val DEFAULT_SUBJECT = "Upomínka: faktura {cislo} po splatnosti"
    val DEFAULT_TEXT = """
        Dobrý den,

        dovoluji si připomenout fakturu {cislo} na {castka}, která byla splatná {splatnost}{zpozdeni}.
        Zatím jsem neobdržel(a) platbu. Pokud jste už zaplatili, považujte prosím tuto zprávu za bezpředmětnou.

        Číslo účtu: {ucet}
        Variabilní symbol: {vs}
        Částka: {castka}

        Faktura online: {odkaz}

        Děkuji a přeji hezký den
        {dodavatel}
    """.trimIndent()

    /** Proměnné a jejich popis (nápověda v nastavení). */
    val VARIABLES = listOf(
        "cislo" to "číslo faktury", "castka" to "částka k úhradě", "splatnost" to "datum splatnosti",
        "zpozdeni" to "„ (před 6 dny)“, když je po splatnosti", "dni" to "počet dní po splatnosti",
        "ucet" to "číslo účtu (nebo IBAN)", "vs" to "variabilní symbol", "odkaz" to "odkaz na fakturu na webu",
        "dodavatel" to "tvoje jméno / firma", "odberatel" to "odběratel",
    )

    fun vars(
        inv: Invoice, total: String, supplierName: String, clientName: String, payment: PaymentAccounts.Info?, link: String?, today: Long,
    ): Map<String, String> {
        val late = (today - inv.dueDate).coerceAtLeast(0)
        return mapOf(
            "cislo" to inv.number, "castka" to total, "splatnost" to InvoiceDocument.day(inv.dueDate),
            "zpozdeni" to if (late > 0) " (před $late ${if (late == 1L) "dnem" else "dny"})" else "",
            "dni" to late.toString(),
            "ucet" to (payment?.let { listOf(it.accountNumber, it.iban.chunked(4).joinToString(" ")).firstOrNull(String::isNotBlank) } ?: ""),
            "vs" to InvoicePayments.vs(inv).ifEmpty { inv.number }, "odkaz" to link.orEmpty(),
            "dodavatel" to supplierName, "odberatel" to clientName,
        )
    }

    private val VAR = Regex("\\{([a-z]+)\\}")

    fun render(template: String, vars: Map<String, String>): String =
        template.lines().mapNotNull { line ->
            val names = VAR.findAll(line).map { it.groupValues[1] }.filter { it in vars }.toList()
            val rest = VAR.replace(line, "").trim()
            if (names.isNotEmpty() && names.all { vars[it].isNullOrEmpty() } && (rest.isEmpty() || rest.endsWith(":"))) null
            else VAR.replace(line) { m -> vars[m.groupValues[1]] ?: m.value }
        }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()

    fun subject(inv: Invoice, s: InvoiceSupplier? = null, vars: Map<String, String> = mapOf("cislo" to inv.number)) =
        render(s?.reminderSubject?.ifBlank { null } ?: DEFAULT_SUBJECT, vars)

    fun body(s: InvoiceSupplier?, vars: Map<String, String>) = render(s?.reminderText?.ifBlank { null } ?: DEFAULT_TEXT, vars)
}
