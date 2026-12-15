package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InvoicesTest {
    private fun item(price: Long, qty: Double = 1.0, rate: Int = 0, order: Int = 0) =
        InvoiceItem(invoiceId = 1, name = "x", quantity = qty, unitPrice = price, vatRate = rate, sortOrder = order)

    @Test fun nonPayerSumsLines() {
        val t = InvoiceMath.totals(listOf(item(150_00, 2.0), item(99_90, 0.5)), VatMode.NONE)
        assertEquals(300_00 + 49_95, t.total)
        assertEquals(0, t.vat)
        assertTrue(t.vatRows.isEmpty())
    }

    @Test fun quantityRoundsHalfUp() {
        assertEquals(1, InvoiceMath.lineAmount(item(1, 0.5)))
        assertEquals(-1, InvoiceMath.lineAmount(item(-1, 0.5)))
        assertEquals(93_10, InvoiceMath.lineAmount(item(100_00, 0.931)))
    }

    @Test fun pricesWithoutVat() {
        val t = InvoiceMath.totals(listOf(item(1000_00, rate = 21), item(333_33, rate = 21), item(100_00, rate = 12)), VatMode.WITHOUT_VAT)
        assertEquals(listOf(21, 12), t.vatRows.map { it.rate })
        val r21 = t.vatRows[0]
        assertEquals(1333_33, r21.base)
        assertEquals(280_00, r21.vat) // 1333,33 × 0,21 = 279,9993
        assertEquals(12_00, t.vatRows[1].vat)
        assertEquals(1433_33 + 292_00, t.total)
    }

    @Test fun pricesWithVat() {
        val t = InvoiceMath.totals(listOf(item(1210_00, rate = 21)), VatMode.WITH_VAT)
        assertEquals(210_00, t.vat)
        assertEquals(1000_00, t.base)
        assertEquals(1210_00, t.total)
    }

    @Test fun numberingPerYear() {
        val f = "{RRRR}{NNNN}"
        assertEquals("20260001", InvoiceNumbering.next(f, emptyList(), 2026, 3))
        assertEquals("20260008", InvoiceNumbering.next(f, listOf("20260007", "20260002", "20250099", "Z20260050"), 2026, 3))
        assertEquals("20270001", InvoiceNumbering.next(f, listOf("20260007"), 2027, 1))
        assertEquals("FV-26-05-003", InvoiceNumbering.next("FV-{RR}-{MM}-{NNN}", listOf("FV-26-05-002", "FV-26-04-009"), 2026, 5))
        assertEquals("20261000", InvoiceNumbering.next("{RRRR}{NNN}", listOf("2026999"), 2026, 1))
        assertNull(InvoiceNumbering.sequenceOf("{RRRR}", "2026", 2026, 1))
        assertEquals("2026001", InvoiceNumbering.variableSymbol("FV-2026/001"))
    }

    @Test fun ico() {
        assertTrue(Ico.isValid("27082440")) // Alza.cz
        assertTrue(Ico.isValid("00006947")) // Ministerstvo financí
        assertTrue(Ico.isValid("6947"))
        assertFalse(Ico.isValid("27082441"))
        assertFalse(Ico.isValid("2708244A"))
    }

    @Test fun paymentAccounts() {
        val type = AccountType(id = 1, name = "Banka", fields = listOf(
            FieldDef("cislo_uctu", "Číslo účtu", FieldKind.ACCOUNT_NUMBER), FieldDef("iban", "IBAN", FieldKind.ACCOUNT_NUMBER),
            FieldDef("bic", "SWIFT / BIC"),
        ))
        fun acc(id: Long, values: Map<String, String>, archived: Boolean = false) =
            Account(id = id, alias = "a$id", name = "A$id", typeId = 1, currency = "CZK", color = 0, fieldValues = values, archived = archived)
        val list = PaymentAccounts.list(listOf(
            acc(1, mapOf("cislo_uctu" to "19-2000145399/0800", "bic" to "gibaczpx")),
            acc(2, mapOf("iban" to "SK31 1200 0000 1987 4263 7541")),
            acc(3, emptyMap()),
            acc(4, mapOf("cislo_uctu" to "19-2000145399/0800"), archived = true),
        ), listOf(type))
        assertEquals(listOf(1L, 2L), list.map { it.first.id })
        assertEquals(PaymentAccounts.Info("19-2000145399/0800", "CZ6508000000192000145399", "GIBACZPX"), list[0].second)
        assertEquals("SK3112000000198742637541", list[1].second.iban)
    }

    @Test fun invoiceFieldsForType() {
        val cash = AccountType(id = 2, name = "Hotovost", icon = "cash")
        val bank = AccountType(id = 3, name = "Moje banka", icon = "other", fields = listOf(FieldDef("cislo_uctu", "Poznámka")))
        assertFalse(PaymentAccounts.looksLikeBank(cash))
        assertTrue(PaymentAccounts.looksLikeBank(bank))
        val b2 = PaymentAccounts.withInvoiceFields(bank, swift = true)
        assertEquals(listOf("cislo_uctu", "cislo_uctu2", "swift"), b2.fields.map { it.key })
        assertTrue(PaymentAccounts.hasAccountField(b2) && PaymentAccounts.hasSwiftField(b2))
        assertEquals(b2, PaymentAccounts.withInvoiceFields(b2, swift = true))
        assertEquals(1, PaymentAccounts.withInvoiceFields(cash, swift = false).fields.size)
    }

    @Test fun czechIban() {
        assertEquals("CZ6508000000192000145399", CzechIban.fromAccount("19-2000145399/0800"))
        assertEquals("CZ6508000000192000145399", CzechIban.fromAccount("19 - 2000145399 / 0800".replace(" ", "")))
        assertNull(CzechIban.fromAccount("19-2000145398/0800"))
        assertNull(CzechIban.fromAccount("abc"))
        assertTrue(CzechIban.isValidIban("CZ65 0800 0000 1920 0014 5399"))
        assertFalse(CzechIban.isValidIban("CZ66 0800 0000 1920 0014 5399"))
    }
}
