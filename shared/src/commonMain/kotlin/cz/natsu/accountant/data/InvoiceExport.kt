package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*

/** Hromadný export vystavených dokladů: výběr ([Filter]) a obsah souborů. ZIP a PDF skládá až aplikace nebo web. */
object InvoiceExport {
    enum class Format(val label: String, val hint: String) {
        PDF("PDF", "všechny doklady v jednom souboru pro tisk"),
        PDF_ZIP("PDF v ZIPu", "každý doklad zvlášť"),
        XLSX("Excel", "přehled a položky na dvou listech"),
        CSV("CSV", "přehled do libovolné tabulky"),
        ISDOC("ISDOC v ZIPu", "pro většinu účetních programů"),
        POHODA("Pohoda XML", "pro import do Pohody"),
    }

    enum class DateBy(val label: String) { ISSUE("Vystavení"), PAID("Zaplacení"), TAX("Zdan. plnění") }

    val STATES = listOf(InvoiceState.UNPAID, InvoiceState.OVERDUE, InvoiceState.PAID, InvoiceState.CANCELLED)

    /** [from]–[to] včetně; prázdný [clients] = všichni, prázdné [kinds] = všechny druhy. */
    data class Filter(val from: Long, val to: Long, val by: DateBy = DateBy.ISSUE, val states: Set<InvoiceState> = STATES.toSet(),
        val clients: Set<Long> = emptySet(), val kinds: Set<InvoiceKind> = emptySet())

    /** Doklady podle výběru od nejstaršího. Koncepty nikdy; do účetních formátů nepatří ani stornované. */
    fun select(all: List<Invoice>, f: Filter, format: Format, today: Long): List<Invoice> = all.filter { i ->
        val state = InvoiceFlow.state(i, today)
        val day = when (f.by) { DateBy.ISSUE -> i.issueDate; DateBy.TAX -> i.taxDate; DateBy.PAID -> i.paidDate }
        state in f.states && state != InvoiceState.DRAFT && day != null && day in f.from..f.to &&
            (f.clients.isEmpty() || i.clientId in f.clients) && (f.kinds.isEmpty() || i.kind in f.kinds) &&
            !(state == InvoiceState.CANCELLED && (format == Format.ISDOC || format == Format.POHODA))
    }.sortedWith(compareBy({ it.issueDate }, { it.number }))

    fun fileName(format: Format, f: Filter): String {
        val a = dateOfEpochDay(f.from); val b = dateOfEpochDay(f.to)
        val period = when {
            a.year == b.year && a.monthValue == 1 && a.dayOfMonth == 1 && b.monthValue == 12 && b.dayOfMonth == 31 -> "${a.year}"
            a.dayOfMonth == 1 && a.year == b.year && a.monthValue == b.monthValue && b.dayOfMonth == b.lengthOfMonth() -> iso(f.from).take(7)
            else -> "${iso(f.from)}_${iso(f.to)}"
        }
        return "faktury-$period" + when (format) {
            Format.PDF -> ".pdf"; Format.PDF_ZIP -> "-pdf.zip"; Format.XLSX -> ".xlsx"; Format.CSV -> ".csv"; Format.ISDOC -> "-isdoc.zip"; Format.POHODA -> "-pohoda.xml"
        }
    }

    private fun iso(d: Long) = dateOfEpochDay(d).let { "${it.year}-${it.monthValue.toString().padStart(2, '0')}-${it.dayOfMonth.toString().padStart(2, '0')}" }

    // ---------- tabulky ----------

    private sealed interface Cell
    private data class T(val v: String) : Cell
    private data class N(val v: Decimal?, val money: Boolean = true) : Cell
    private data class D(val v: Long?) : Cell

    private val HEAD = listOf("Číslo", "Druh", "Stav", "Odběratel", "IČ", "DIČ", "Ulice", "Město", "PSČ", "Země", "Vystaveno", "Zdan. plnění", "Splatnost", "Uhrazeno",
        "Měna", "Základ", "DPH", "Celkem", "Kurz", "Celkem v Kč", "Variabilní symbol", "Objednávka", "Štítek")
    private val ITEM_HEAD = listOf("Číslo", "Odběratel", "Vystaveno", "Položka", "Množství", "Jednotka", "Cena za jednotku", "Sazba DPH %", "Základ", "DPH", "Celkem", "Měna")

    private fun table(docs: List<InvoiceDocument.Input>, today: Long): List<List<Cell>> = docs.map { d ->
        val i = d.invoice; val t = InvoiceMath.totals(d.items, i.vatMode); val c = d.client
        fun m(v: Long) = N(Money.fromMinor(v, i.currency))
        listOf(T(i.number), T(i.kind.label), T(InvoiceFlow.state(i, today).label), T(c?.name.orEmpty()), T(c?.ico.orEmpty()), T(c?.dic.orEmpty()), T(c?.street.orEmpty()),
            T(c?.city.orEmpty()), T(c?.zip.orEmpty()), T(c?.country.orEmpty()), D(i.issueDate), D(i.taxDate), D(i.dueDate), D(i.paidDate), T(i.currency), m(t.base), m(t.vat), m(t.total),
            N(if (InvoiceFx.applies(i)) decimalOf64(i.exchangeRate!!).dStripZeros() else null, false),
            N(if (i.currency == "CZK") Money.fromMinor(t.total, "CZK") else if (InvoiceFx.applies(i)) Money.fromMinor(InvoiceFx.czk(t.total, i), "CZK") else null),
            T(i.variableSymbol), T(i.orderNumber), T(i.label))
    }

    private fun itemTable(docs: List<InvoiceDocument.Input>): List<List<Cell>> = docs.flatMap { d ->
        val i = d.invoice
        fun m(v: Long) = N(Money.fromMinor(v, i.currency))
        InvoiceMath.totals(d.items, i.vatMode).lines.map { l ->
            listOf(T(i.number), T(d.client?.name.orEmpty()), D(i.issueDate), T(l.item.name), N(decimalOf64(l.item.quantity).dStripZeros(), false), T(l.item.unit),
                m(l.item.unitPrice), N(decimal(l.item.vatRate.toLong()), false), m(l.base), m(l.vat), m(l.total), T(i.currency))
        }
    }

    /** CSV se středníkem, desetinnou čárkou a BOM, aby ho Excel otevřel správně česky. */
    fun csv(docs: List<InvoiceDocument.Input>, today: Long): String {
        fun q(s: String) = if (s.any { it in ";\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        return "\uFEFF" + (listOf(HEAD.map(::T)) + table(docs, today)).joinToString("") { row ->
            row.joinToString(";") { c -> when (c) { is T -> q(c.v); is N -> c.v?.dPlain()?.replace('.', ',').orEmpty(); is D -> c.v?.let(InvoiceDocument::day).orEmpty() } } + "\r\n"
        }
    }

    /** Soubory uvnitř XLSX (cesta → XML); stačí je zabalit do ZIPu. */
    fun xlsx(docs: List<InvoiceDocument.Input>, today: Long): List<Pair<String, String>> {
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pkg = "http://schemas.openxmlformats.org/package/2006"
        fun col(n: Int): String = if (n < 26) "${'A' + n}" else col(n / 26 - 1) + ('A' + n % 26)
        fun sheet(titles: List<String>, rows: List<List<Cell>>): String = buildString {
            append(head).append("<worksheet xmlns=\"$main\"><sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
            append("<cols>")
            titles.forEachIndexed { i, t ->
                val w = maxOf(t.length + 2, rows.maxOfOrNull { r -> (r[i] as? T)?.v?.length ?: 11 } ?: 0).coerceIn(8, 45)
                append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>")
            }
            append("</cols><sheetData>")
            (listOf(titles.map(::T)) + rows).forEachIndexed { r, row ->
                append("<row r=\"${r + 1}\">")
                row.forEachIndexed { c, v ->
                    val ref = "r=\"${col(c)}${r + 1}\""
                    when (v) {
                        is T -> if (v.v.isNotEmpty()) append("<c $ref${if (r == 0) " s=\"1\"" else ""} t=\"inlineStr\"><is><t xml:space=\"preserve\">${Isdoc.esc(v.v)}</t></is></c>")
                        is N -> if (v.v != null) append("<c $ref${if (v.money) " s=\"2\"" else ""}><v>${v.v.dPlain()}</v></c>")
                        is D -> if (v.v != null) append("<c $ref s=\"3\"><v>${v.v + 25569}</v></c>") // Excel počítá dny od 30. 12. 1899
                    }
                }
                append("</row>")
            }
            append("</sheetData>")
            append("<autoFilter ref=\"A1:${col(titles.size - 1)}${rows.size + 1}\"/></worksheet>")
        }
        return listOf(
            "[Content_Types].xml" to "$head<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/></Types>",
            "_rels/.rels" to "$head<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to "$head<workbook xmlns=\"$main\" xmlns:r=\"$rel\"><sheets><sheet name=\"Faktury\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"Položky\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "$head<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet2.xml\"/><Relationship Id=\"rId3\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>",
            "xl/styles.xml" to "$head<styleSheet xmlns=\"$main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
                "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
                "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"4\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
                "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"4\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
                "<xf numFmtId=\"14\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>",
            "xl/worksheets/sheet1.xml" to sheet(HEAD, table(docs, today)),
            "xl/worksheets/sheet2.xml" to sheet(ITEM_HEAD, itemTable(docs)),
        )
    }

    // ---------- účetní programy ----------

    /** Jeden ISDOC na doklad (název → XML). [original] = opravovaná faktura k dobropisu. */
    fun isdoc(docs: List<InvoiceDocument.Input>, original: (Invoice) -> Invoice?): List<Pair<String, String>> =
        unique(docs.map { Isdoc.fileName(it.invoice) to Isdoc.xml(it, original(it.invoice)) })

    /** Stejné názvy v ZIPu rozliší pořadím („faktura-1 (2).isdoc“). */
    fun <V> unique(files: List<Pair<String, V>>): List<Pair<String, V>> {
        val used = HashSet<String>()
        return files.map { (n, v) ->
            val dot = n.lastIndexOf('.').let { if (it < 0) n.length else it }
            generateSequence(1) { it + 1 }.map { if (it == 1) n else "${n.take(dot)} ($it)${n.drop(dot)}" }.first { used.add(it) } to v
        }
    }

    /**
     * Pohoda XML (Stormware, schéma version_2): dataPack s vydanými fakturami. Předkontaci, středisko ani řadu neposílá,
     * doplní je Pohoda. Import vyžaduje IČ shodné s účetní jednotkou v Pohodě.
     */
    fun pohoda(docs: List<InvoiceDocument.Input>, id: String): String {
        val base = "http://www.stormware.cz/schema/version_2"
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        fun el(name: String, v: String, max: Int = 240) { if (v.isNotBlank()) sb.append("<$name>").append(Isdoc.esc(v.trim().take(max))).append("</$name>") }
        fun box(name: String, attrs: String = "", body: () -> Unit) { sb.append("<$name$attrs>"); body(); sb.append("</$name>\n") }
        box("dat:dataPack", " id=\"${Isdoc.esc(id)}\" ico=\"${Isdoc.esc(docs.firstOrNull()?.supplier?.ico.orEmpty())}\" application=\"Accountant\" version=\"2.0\" note=\"Faktury\"" +
            " xmlns:dat=\"$base/data.xsd\" xmlns:inv=\"$base/invoice.xsd\" xmlns:typ=\"$base/type.xsd\"") {
            docs.forEach { d ->
                val i = d.invoice; val foreign = i.currency != "CZK"; val vat = i.vatMode != VatMode.NONE; val c = d.client
                val totals = InvoiceMath.totals(d.items, i.vatMode)
                box("dat:dataPackItem", " id=\"${Isdoc.esc(i.kind.name + "-" + i.number)}\" version=\"2.0\"") {
                    box("inv:invoice", " version=\"2.0\"") {
                        box("inv:invoiceHeader") {
                            el("inv:invoiceType", when (i.kind) { InvoiceKind.INVOICE -> "issuedInvoice"; InvoiceKind.CREDIT_NOTE -> "issuedCreditNotice"; InvoiceKind.PROFORMA -> "issuedAdvanceInvoice" })
                            box("inv:number") { el("typ:numberRequested", i.number, 32) }
                            el("inv:symVar", i.variableSymbol.ifBlank { InvoiceNumbering.variableSymbol(i.number) }, 20)
                            el("inv:date", iso(i.issueDate))
                            if (vat) el("inv:dateTax", iso(i.taxDate))
                            el("inv:dateAccounting", iso(i.taxDate)); el("inv:dateDue", iso(i.dueDate))
                            box("inv:classificationVAT") { el("typ:classificationVATType", if (vat) "inland" else "nonSubsume") }
                            el("inv:text", i.introText.ifBlank { d.items.firstOrNull()?.name.orEmpty() }.replace('\n', ' '))
                            if (c != null) box("inv:partnerIdentity") {
                                box("typ:address") {
                                    el("typ:company", c.name, 96); el("typ:city", c.city, 45); el("typ:street", c.street, 64); el("typ:zip", c.zip, 15)
                                    el("typ:ico", c.ico, 15); el("typ:dic", c.dic, 18)
                                    if (c.country.isNotBlank() && c.country != "CZ") box("typ:country") { el("typ:ids", c.country) }
                                    el("typ:phone", c.phone, 40); el("typ:email", c.email, 64)
                                }
                            }
                            el("inv:numberOrder", i.orderNumber, 32)
                            box("inv:paymentType") { el("typ:paymentType", when (i.paymentMethod) { PaymentMethod.CASH -> "cash"; PaymentMethod.CARD -> "creditcard"; else -> "draft" }) }
                            d.payment?.accountNumber?.takeIf { '/' in it }?.let { a ->
                                box("inv:account") { el("typ:accountNo", a.substringBefore('/')); el("typ:bankCode", a.substringAfter('/')) }
                            }
                            el("inv:note", i.note)
                        }
                        box("inv:invoiceDetail") {
                            totals.lines.forEach { l ->
                                box("inv:invoiceItem") {
                                    el("inv:text", l.item.name, 90)
                                    el("inv:quantity", InvoiceDocument.quantity(l.item.quantity, false)); el("inv:unit", l.item.unit, 10)
                                    el("inv:payVAT", (i.vatMode == VatMode.WITH_VAT).toString())
                                    val rate = if (vat) l.item.vatRate else 0
                                    el("inv:rateVAT", when (rate) { 0 -> "none"; 21 -> "high"; 12 -> "low"; else -> if (rate > 15) "historyHigh" else "historyLow" })
                                    if (rate !in setOf(0, 12, 21)) el("inv:percentVAT", rate.toString())
                                    box(if (foreign) "inv:foreignCurrency" else "inv:homeCurrency") {
                                        fun m(v: Long) = Money.fromMinor(v, i.currency).dPlain()
                                        el("typ:unitPrice", m(l.item.unitPrice)); el("typ:price", m(l.base)); el("typ:priceVAT", m(l.vat)); el("typ:priceSum", m(l.total))
                                    }
                                }
                            }
                        }
                        box("inv:invoiceSummary") {
                            el("inv:roundingDocument", "none")
                            if (foreign) box("inv:foreignCurrency") {
                                box("typ:currency") { el("typ:ids", i.currency) }
                                i.exchangeRate?.takeIf { it > 0 }?.let { el("typ:rate", decimalOf64(it).dStripZeros().dPlain()); el("typ:amount", "1") }
                            }
                        }
                    }
                }
            }
        }
        return sb.toString()
    }
}
