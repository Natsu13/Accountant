package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InvoiceFlowTest {
    private val day = localDate(2026, 12, 15).toEpochDay()
    private val sup = InvoiceSupplier(id = 1, name = "Jan Test", ico = "27082440", dueDays = 14, defaultAccountId = 7)
    private val client = InvoiceClient(id = 2, name = "Alza.cz a.s.", ico = "27082440", dueDays = 30)
    private val series = InvoiceSeries(id = 3, supplierId = 1, name = "Faktury", format = "{RRRR}{NNNN}", isDefault = true)

    @Test fun draftDefaults() {
        val d = InvoiceFlow.draft(sup, client, series, day)
        assertEquals(day + 30, d.dueDate)
        assertEquals(VatMode.NONE, d.vatMode)
        assertEquals(7L, d.bankAccountId)
        assertEquals(VatMode.WITHOUT_VAT, InvoiceFlow.draft(sup.copy(vatPayer = true), null, series, day).vatMode)
        assertEquals(day + 14, InvoiceFlow.draft(sup, null, null, day).dueDate)
    }

    @Test fun issueAssignsNumberAndSnapshots() {
        val d = InvoiceFlow.draft(sup, client, series, day)
        val i = InvoiceFlow.issue(d, sup, client, series, listOf("20260004", "20250010"))
        assertEquals(InvoiceStatus.ISSUED, i.status)
        assertEquals("20260005", i.number)
        assertEquals("20260005", i.variableSymbol)
        assertEquals("Alza.cz a.s.", InvoiceFlow.party(i.clientSnapshot)!!.name)
        assertEquals("Jan Test", InvoiceFlow.party(i.supplierSnapshot)!!.name)
        assertEquals("777", InvoiceFlow.issue(d.copy(variableSymbol = "777"), sup, client, series, emptyList()).variableSymbol)
    }

    @Test fun customNumber() {
        val d = InvoiceFlow.draft(sup, client, series, day)
        val existing = listOf("20260004")
        assertEquals("20260005", InvoiceFlow.nextNumber(d, series, existing))
        val items = listOf(InvoiceItem(invoiceId = 0, name = "x", quantity = 1.0, unitPrice = 100))
        val custom = d.copy(number = " FV-77 ")
        assertEquals("FV-77", InvoiceFlow.issue(custom, sup, client, series, existing).number)
        assertEquals("77", InvoiceFlow.issue(custom, sup, client, series, existing).variableSymbol)
        assertTrue(InvoiceFlow.problems(d.copy(number = "20260004"), items, client, series, existing).any { "už v řadě" in it })
        assertTrue(InvoiceFlow.problems(custom, items, client, series, existing).isEmpty())
        assertEquals("", InvoiceFlow.duplicate(custom.copy(label = "web"), items, day).first.number)
        assertEquals("web", InvoiceFlow.duplicate(custom.copy(label = "web"), items, day).first.label)
    }

    @Test fun states() {
        val i = InvoiceFlow.issue(InvoiceFlow.draft(sup, client, series, day), sup, client, series, emptyList())
        assertEquals(InvoiceState.UNPAID, InvoiceFlow.state(i, day + 30))
        assertEquals(InvoiceState.OVERDUE, InvoiceFlow.state(i, day + 31))
        assertEquals(InvoiceState.PAID, InvoiceFlow.state(i.copy(paidDate = day + 40), day + 41))
        assertEquals(InvoiceState.CANCELLED, InvoiceFlow.state(i.copy(status = InvoiceStatus.CANCELLED), day))
    }

    @Test fun problemsAndCreditNote() {
        val d = InvoiceFlow.draft(sup, null, null, day)
        assertEquals(3, InvoiceFlow.problems(d, emptyList(), null, null).size)
        val items = listOf(InvoiceItem(invoiceId = 9, name = "Práce", quantity = 2.0, unitPrice = 500_00))
        assertTrue(InvoiceFlow.problems(d, items, client, series).isEmpty())
        val (cn, cnItems) = InvoiceFlow.creditNote(d.copy(id = 9, number = "20260001", status = InvoiceStatus.ISSUED), items, null, day + 3)
        assertEquals(InvoiceKind.CREDIT_NOTE, cn.kind)
        assertEquals(9L, cn.relatedInvoiceId)
        assertEquals(-1000_00, InvoiceMath.totals(cnItems, cn.vatMode).total)
        assertTrue(InvoiceFlow.problems(cn, cnItems, client, series).isEmpty())
    }

    @Test fun spayd() {
        assertEquals(
            "SPD*1.0*ACC:CZ6508000000192000145399+GIBACZPX*AM:1234.50*CC:CZK*X-VS:2026001*DT:20261229*MSG:Faktura 2026001*RN:Jan Test",
            Spayd.build("CZ65 0800 0000 1920 0014 5399", "gibaczpx", 1234_50, "CZK", "2026001", day + 14, "Faktura 2026*001", "Jan Test"),
        )
        assertEquals("SPD*1.0*ACC:CZ6508000000192000145399*CC:EUR", Spayd.build("CZ6508000000192000145399", amountMinor = 0, currency = "EUR"))
    }

    @Test fun spaydParse() {
        val p = Spayd.parse("SPD*1.0*ACC:CZ6508000000192000145399+GIBACZPX*AM:1234.50*CC:CZK*X-VS:2026001*DT:20261229*MSG:Faktura*RN:Jan")!!
        assertEquals(listOf(
            "Účet" to "CZ65 0800 0000 1920 0014 5399 (GIBACZPX)", "Částka" to "1234.50", "Měna" to "CZK",
            "Variabilní symbol" to "2026001", "Splatnost" to "29. 12. 2026", "Zpráva" to "Faktura", "Příjemce" to "Jan",
        ), p)
        assertEquals(null, Spayd.parse("https://example.com"))
    }

    @Test fun spaydWithoutDiacritics() {
        val s = Spayd.build("CZ6508000000192000145399", amountMinor = 100, currency = "CZK", message = "Účtenka č. 5", recipient = "Jiří Řehoř s.r.o.")
        assertTrue(s.endsWith("*MSG:Uctenka c. 5*RN:Jiri Rehor s.r.o."), s)
        assertTrue(s.all { it.code in 32..126 })
    }
}
