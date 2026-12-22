package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GlobalSearchTest {
    private fun ts(m: Int, d: Int) = startOfDayMillis(localDate(2026, m, d)) + 12 * 3_600_000L
    private fun tx(id: Long, title: String, amount: Long, m: Int = 11, note: String = "", tags: String = "", cat: Long? = null) =
        Transaction(id = id, alias = "t$id", kind = TxKind.EXPENSE, accountId = 1, amount = amount, categoryId = cat, timestamp = ts(m, 5), title = title, note = note, tags = tags)

    private val day = localDate(2026, 11, 1).toEpochDay()
    private val s = GlobalSearch(
        fin = FinanceState(
            loaded = true,
            accounts = listOf(Account(id = 1, alias = "bezny", name = "Běžný účet", typeId = 1, currency = "CZK", color = 0)),
            categories = listOf(Category(id = 5, name = "Jídlo", color = 0)),
            transactions = listOf(
                tx(1, "Lidl Praha", 129_000, m = 10, cat = 5), tx(2, "LIDL Brno", 8_990, m = 11, tags = "dovolená"),
                tx(3, "Hospoda", 25_000, m = 12, note = "První řádek\nS Petrem po cestě z Lidlu"),
            ),
            persons = listOf(Person(id = 7, alias = "petr", name = "Petr Novák", color = 0)),
            debtItems = listOf(DebtItem(id = 8, personId = 7, direction = DebtDirection.OWED_TO_ME, title = "Oběd", amount = 15_000, currency = "CZK", timestamp = ts(11, 5))),
            planned = listOf(PlannedPayment(id = 9, alias = "netflix", title = "Netflix", kind = TxKind.EXPENSE, accountId = 1, amount = 1000,
                expression = "12 USD", startDate = day)),
        ),
        items = listOf(TransactionItem(id = 20, transactionId = 1, name = "Čokoláda hořká", amount = 4_990)),
        notes = listOf(Note(id = 30, title = "Dovolená", content = "letenky\nubytování v Zadaru = 12000 Kč", updatedAt = ts(11, 5))),
        invoices = listOf(Invoice(id = 40, supplierId = 1, status = InvoiceStatus.ISSUED, clientId = 50, number = "20260012", issueDate = day, taxDate = day, dueDate = day + 14)),
        invoiceItems = listOf(InvoiceItem(id = 41, invoiceId = 40, name = "Vývoj webu", unitPrice = 1_500_000)),
        clients = listOf(InvoiceClient(id = 50, name = "Alza.cz a.s.", ico = "27082440")),
        goals = listOf(Goal(id = 60, name = "Nové auto", target = 100, currency = "CZK", color = 0)),
        today = day,
    )
    private fun ids(q: String) = s.search(q).associate { it.group to it.hits.map { h -> h.id } }

    @Test fun ignoresCaseAccentsAndOrder() {
        assertEquals(mapOf(SearchGroup.ITEM to listOf(1L)), ids("HORKA cokol"))
        assertEquals(listOf(1L), ids("praha lidl")[SearchGroup.TX])
        assertEquals(listOf(9L), ids("flix")[SearchGroup.PLAN]) // uvnitř slova
        assertTrue(ids("li pr").getValue(SearchGroup.TX).contains(1L))
        assertEquals(emptyMap(), ids("lidl olomouc"))
        assertEquals(emptyMap(), ids("  "))
    }

    @Test fun titleMatchesBeforeNoteAndNewestFirst() = assertEquals(listOf(2L, 1L, 3L), ids("lidl")[SearchGroup.TX])

    @Test fun findsAmounts() {
        for (q in listOf("1290", "1 290", "1 290,00")) assertEquals(listOf(1L), ids(q)[SearchGroup.TX], q)
        assertEquals(listOf(2L), ids("89,9")[SearchGroup.TX])
        assertEquals(listOf(2L), ids("lidl 89.90")[SearchGroup.TX])
        assertEquals(null, ids("90")[SearchGroup.TX]) // konec čísla ani haléře ne
    }

    @Test fun findsLinkedText() {
        assertEquals(listOf(2L), ids("dovolena")[SearchGroup.TX]) // štítek
        assertEquals(listOf(1L), ids("jidlo")[SearchGroup.TX]) // kategorie
        assertEquals(listOf(8L), ids("petr obed")[SearchGroup.DEBT])
        assertEquals(mapOf(SearchGroup.INVOICE to listOf(40L), SearchGroup.CLIENT to listOf(50L)), ids("27082440"))
        assertEquals(listOf(40L), ids("0012")[SearchGroup.INVOICE])
        assertEquals(listOf(40L), ids("vyvoj 15000")[SearchGroup.INVOICE])
        assertEquals(listOf(60L), ids("auto")[SearchGroup.GOAL])
    }

    @Test fun snippetShowsWhyItWasFound() {
        fun snip(q: String, g: SearchGroup) = s.search(q).first { it.group == g }.hits.first().snippet
        assertEquals("ubytování v Zadaru = 12000 Kč", snip("zadar", SearchGroup.NOTE))
        assertEquals("S Petrem po cestě z Lidlu", snip("petrem", SearchGroup.TX))
        assertEquals("Vývoj webu", snip("vyvoj", SearchGroup.INVOICE))
        assertEquals("", snip("dovolena", SearchGroup.NOTE))
    }

    @Test fun findsReceipts() {
        val t = tx(1, "Nákup", 12_350).copy(receiptImage = "a.jpg")
        val r = GlobalSearch(FinanceState(loaded = true, transactions = listOf(t)), today = day, receipts = listOf(
            SearchReceipt("a.jpg", "Lidl", "123,50", "9876 5432 10", listOf("Rohlík tukový", "Máslo")), SearchReceipt("b.jpg", total = "neznámo")))
        fun img(q: String) = r.search(q).firstOrNull { it.group == SearchGroup.RECEIPT }?.hits?.map { it.image }
        // celý kód, s číslicí navíc ze čtečky, část, bez mezer i s nimi
        for (q in listOf("9876543210", "98765432101", "765432", "9876 5432 10")) assertEquals(listOf<String?>("a.jpg"), img(q), q)
        assertEquals(null, img("1111111111"))
        assertEquals(listOf<String?>("a.jpg"), img("123,50"))
        val h = r.search("rohlik").single().hits.single()
        assertEquals(listOf("Lidl", "Rohlík tukový", 12_350L), listOf(h.title, h.snippet, h.amount))
        assertEquals(listOf<String?>("b.jpg"), img("uctenka"))
    }

    @Test fun normalizesText() {
        assertEquals("zlutoucky kun 1.5 kc", GlobalSearch.norm("  Žluťoučký\n KŮŇ\u00a01,5  Kč "))
        assertEquals("a, b francais", GlobalSearch.norm("A, B Français")) // znak mimo tabulku
        assertEquals("priserny", GlobalSearch.norm("pr\u030ci\u0301serny\u0301")) // písmeno a háček zvlášť
    }

    @Test fun limitKeepsCount() = s.search("lidl", 1).first().let { assertEquals(3 to listOf(2L), it.count to it.hits.map { h -> h.id }) }

    @Test fun findsPlaces() {
        assertEquals(0, GlobalSearch.placeRank("Desetinný oddělovač", "čárka tečka", "desetin"))
        assertEquals(1, GlobalSearch.placeRank("Desetinný oddělovač", "čárka tečka", "carka"))
        assertEquals(null, GlobalSearch.placeRank("Desetinný oddělovač", "čárka tečka", "rozpočet"))
        assertEquals(null, GlobalSearch.placeRank("Vzhled", "", " "))
    }

    @Test fun plannedAmountOnlyWhenFixed() = assertEquals(null, s.search("netflix").single().hits.single().amount)
}
