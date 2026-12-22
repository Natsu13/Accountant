package cz.natsu.accountant.data

import cz.natsu.accountant.data.QuickEntry.Parsed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuickEntryTest {
    private fun check(text: String, title: String, amount: String, cur: String? = null, income: Boolean = false) =
        assertEquals(Parsed(title, amount, cur, income), QuickEntry.parse(text), text)

    @Test fun amountAtEnd() {
        check("oběd 150", "Oběd", "150")
        check("  oběd s Petrem  149,90 ", "Oběd s Petrem", "149.90")
        check("oběd 150 Kč", "Oběd", "150", "CZK")
        check("oběd 150kč", "Oběd", "150", "CZK")
        check("oběd 150,-", "Oběd", "150")
        check("notebook 25 000", "Notebook", "25000")
        check("hotel 40 €", "Hotel", "40", "EUR")
        check("hra 19.99 USD", "Hra", "19.99", "USD")
        check("oběd - 150", "Oběd", "150")
        check("oběd -150", "Oběd", "150")
        check("rohlíky 2 ks 15", "Rohlíky 2 ks", "15")
    }

    @Test fun amountAtStart() {
        check("150 oběd", "Oběd", "150")
        check("150 kč oběd", "Oběd", "150", "CZK")
        check("40€ hotel", "Hotel", "40", "EUR")
        check("150", "", "150")
    }

    @Test fun calculationAndIncome() {
        check("káva 2*65", "Káva", "2*65")
        check("nákup 120 + 35,5", "Nákup", "120+35.5")
        check("výplata +25 000", "Výplata", "25000", income = true)
        check("+500 vrácení", "Vrácení", "500", income = true)
    }

    @Test fun noAmount() {
        assertNull(QuickEntry.parse(""))
        assertNull(QuickEntry.parse("oběd"))
        assertNull(QuickEntry.parse("mléko 2 l"))
    }

    private var n = 1L
    private fun tx(title: String, cat: Long?, acc: Long = 1, source: String? = null) = Transaction(id = n, alias = "t$n", kind = TxKind.EXPENSE,
        accountId = acc, amount = 100, categoryId = cat, title = title, timestamp = n++, source = source)
    private fun acc(id: Long, archived: Boolean = false) =
        Account(id = id, alias = "a$id", name = "Účet $id", typeId = 1, currency = "CZK", color = 0, archived = archived)
    private val fin = FinanceState(
        loaded = true, accounts = listOf(acc(1), acc(2), acc(3, archived = true)),
        categories = listOf(Category(id = 1, name = "Jídlo", color = 0), Category(id = 2, name = "Restaurace", parentId = 1, color = 0),
            Category(id = 3, name = "Dárky", color = 0, kind = CategoryKind.INCOME)),
        transactions = listOf(tx("Oběd", 1), tx("oběd", 2, acc = 2), tx("Káva doma", 1), tx("Starý", 1, acc = 3), tx("Billa", null, acc = 2, source = "notice:x")),
    )

    @Test fun category() {
        assertEquals(2, QuickEntry.category(fin, TxKind.EXPENSE, "Oběd"))
        assertEquals(1, QuickEntry.category(fin, TxKind.EXPENSE, "jidlo"))
        assertEquals(1, QuickEntry.category(fin, TxKind.EXPENSE, "Káva venku"))
        assertNull(QuickEntry.category(fin, TxKind.EXPENSE, "Dárky"))
        assertNull(QuickEntry.category(fin, TxKind.EXPENSE, ""))
    }

    @Test fun account() {
        assertEquals(2, QuickEntry.account(fin, TxKind.EXPENSE, "oběd"))
        // naposledy ručně: „Káva doma“ z účtu 1 (archivovaný účet a pohyb z oznámení se nepočítají)
        assertEquals(1, QuickEntry.account(fin, TxKind.EXPENSE, "něco"))
        assertEquals(1, QuickEntry.account(fin, TxKind.INCOME, ""))
    }
}
