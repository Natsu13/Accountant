package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/** Výsledky pravidel roku na jedněch údajích, pro editor na webu: hodnoty vzorců, hotové soubory a chyby. */
class TaxPreview(private val rules: TaxYear, private val tax: TaxReturn, private val vat: VatReturn, private val today: Long) {
    class File(val id: String, val label: String, val text: String, val error: String?)

    /** Název vzorce → výsledek nebo chyba. */
    val values: Map<String, Result<TaxValue>> by lazy { tax.results() + vat.results() }
    val files: List<File> by lazy {
        (TaxRules.FILES + rules.files.map { it.id to it.label }).map { (id, label) ->
            try {
                val text = if (id == "dph" || id == "kh") vat.render(id, today) else tax.render(id, dateOfEpochDay(today).toString())
                File(id, label, text, try { Xml.parse(text); null } catch (e: Exception) { "Výsledek není platné XML: ${e.message}" }.takeIf { text.startsWith("<") })
            } catch (e: TaxFormulaError) { File(id, label, "", e.message) }
        }
    }

    /** Chyby, se kterými rok nejde zveřejnit. */
    val errors: List<String> by lazy {
        (names(rules) + values.values.mapNotNull { it.exceptionOrNull()?.message } + files.mapNotNull { f -> f.error?.let { "${f.label}: $it" } } + rules.checks.mapNotNull { c ->
            try { (if (c.file == "dph" || c.file == "kh") vat.test(c.formula) else tax.test(c.formula)); if (c.text.isEmpty()) "Kontrola „${c.formula}“ nemá text." else null } catch (e: TaxFormulaError) { "Kontrola „${c.text}“: ${e.message}" }
        }).distinct()
    }

    companion object {
        private val RESERVED = setOf("a", "nebo", "ne", "ano", "deti") + TaxRules.VAT_LISTS.map { it.first }

        private fun names(r: TaxYear): List<String> = buildList {
            val used = (TaxRules.INPUTS + TaxRules.VAT_INPUTS).map { it.name }.toSet() + (TaxRules.AMOUNTS + TaxRules.STEPS + TaxRules.VAT_STEPS).map { it.name } + RESERVED
            val own = r.extras.map { it.name } + r.fields.map { it.name }
            own.forEach { n ->
                if (!Regex("[A-Za-z_][A-Za-z0-9_]{0,40}").matches(n)) add("Název „$n“ smí mít jen písmena bez háčků a čárek, číslice a podtržítko.")
                else if (n in used) add("Název „$n“ už aplikace používá, zvol jiný.")
            }
            own.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { add("Název „$it“ je tu dvakrát.") }
            val ids = r.files.map { it.id }
            ids.forEach { if (!Regex("[a-z0-9-]{2,30}").matches(it) || it == "zp" || TaxRules.FILES.any { f -> f.first == it }) add("Označení souboru „$it“ musí být jiné: malá písmena bez háčků, číslice a pomlčka.") }
            ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { add("Soubor „$it“ je tu dvakrát.") }
        }

        /** Vymyšlená osoba a doklady; rodné číslo je z veřejné ukázky ČSSZ. [side] = vedlejší činnost se zaměstnáním. */
        fun example(rules: TaxYear, side: Boolean): TaxPreview {
            val y = rules.year
            val day = localDate(y, 5, 12).toEpochDay()
            val sup = InvoiceSupplier(id = 1, name = "Jan Vzorový", dic = "CZ7203212676", vatPayer = true, street = "Dlouhá 12/3", city = "Praha", zip = "110 00", phone = "777 123 456", email = "jan@example.cz", taxExpenses = 60)
            val values = mapOf("rc" to "720321/2676", "fu" to "2001", "nace" to "620100", "ossz" to "110", "vs" to "5557446701", "zp" to "111", "zalohyDan" to "20000", "zalohySoc" to "60000", "zalohyZp" to "39000", "penzijni" to "12000",
                "d1jmeno" to "Eva", "d1prijmeni" to "Vzorová", "d1rc" to "720321/2676", "d1mesice" to "12", "d2jmeno" to "Adam", "d2prijmeni" to "Vzorový", "d2rc" to "720321/2676", "d2mesice" to "7",
                "dph.F3" to "21", "dph.F4" to "25", "dphkod.F4" to "5") + if (side) mapOf("cinnost" to "V", "zam" to "1", "zamPrijem" to "480000", "zamZalohy" to "40000") else emptyMap()
            val data = values.entries.fold("") { d, (k, v) -> TaxReturn.set(d, y, k, v) }
            fun inv(id: Long) = Invoice(id = id, status = InvoiceStatus.ISSUED, supplierId = 1, clientId = id, number = "F$id", issueDate = day, taxDate = day, dueDate = day, vatMode = VatMode.WITHOUT_VAT)
            val prices = mapOf(1L to (100_000_00L to 21), 2L to (1_000_00L to 12), 3L to (5_000_00L to 0), 4L to (7_000_00L to 0))
            val dics = mapOf(1L to "CZ87654321", 3L to "DE123456789", 4L to "CZ11223344")
            fun doc(id: Long, base: Long, kind: Int, dic: String, code: String = "", percent: Int = 100) = ReceivedDoc(id = id, supplierId = 1, kind = kind, partner = "Dodavatel $id", dic = dic, number = "P$id", taxDate = day,
                base21 = base, vat21 = base * 21 / 100, percent = percent, vatCode = code)
            val report = TaxReport(sup, prices.keys.map(::inv), { true }, { id -> prices.getValue(id).let { (b, r) -> listOf(InvoiceItem(id = id, invoiceId = id, name = "Práce", unitPrice = b, vatRate = r)) } },
                { InvoiceParty("Odběratel", dic = dics[it.clientId] ?: "") }, FinanceState(), { null }, true, listOf(doc(1, 20_000_00, 0, "CZ12345678"), doc(2, 30_000_00, 0, "CZ12345678", percent = 50), doc(3, 1_000_00, 0, "CZ12345678"),
                    doc(4, 2_000_00, ReceivedDocs.FOREIGN, "IE1234567X"), doc(5, 6_000_00, ReceivedDocs.REVERSE, "CZ12345678", "4")))
            val income = TaxReport.Income(if (side) 300_000_00L else 1_500_000_00L, 0, 0, 0, 0, emptySet())
            return TaxPreview(rules, TaxReturn(sup, income, data, y, rules), VatReturn(sup, report, data, y, 4, rules), day)
        }
    }
}
