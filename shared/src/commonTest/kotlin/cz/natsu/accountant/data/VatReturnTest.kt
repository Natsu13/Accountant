package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VatReturnTest {
    private fun day(m: Int, d: Int, y: Int = 2026) = localDate(y, m, d).toEpochDay()
    private val payer = InvoiceSupplier(id = 1, name = "Michal Hajn", dic = "CZ7203212676", vatPayer = true, street = "Heydukova 1868/28", city = "Litoměřice", zip = "412 01")
    private val data = TaxReturn.set(TaxReturn.set("", 2026, "fu", "2507"), 2026, "nace", "620100")
    private val today = day(6, 20)

    private fun inv(id: Long, client: Long = 1, d: Long = day(5, 10)) =
        Invoice(id = id, status = InvoiceStatus.ISSUED, supplierId = 1, clientId = client, number = "F$id", issueDate = d, taxDate = d, dueDate = d, vatMode = VatMode.WITHOUT_VAT)
    private fun doc(id: Long, base: Long, kind: Int = 0, dic: String = "CZ12345678", code: String = "", percent: Int = 100, rate: Int = 21, d: Long = day(5, 12)) = ReceivedDoc(id = id, supplierId = 1, kind = kind,
        partner = "D$id", dic = dic, number = "P$id", taxDate = d, base21 = if (rate == 21) base else 0, vat21 = if (rate == 21) base * 21 / 100 else 0,
        base12 = if (rate == 12) base else 0, vat12 = if (rate == 12) base * 12 / 100 else 0, percent = percent, vatCode = code)

    private fun make(sup: InvoiceSupplier, sales: List<Triple<Long, Long, Int>>, docs: List<ReceivedDoc>, data: String = this.data, index: Int = 4, clients: Map<Long, String> = mapOf(1L to "CZ87654321")): VatReturn {
        val prices = sales.associate { (id, base, rate) -> id to (base to rate) }
        val report = TaxReport(sup, sales.map { inv(it.first, it.first) }, { true }, { id -> prices[id]!!.let { (b, r) -> listOf(InvoiceItem(id = id, invoiceId = id, name = "x", unitPrice = b, vatRate = r)) } },
            { InvoiceParty("O", dic = clients[it.clientId] ?: "") }, FinanceState(), { null }, true, docs)
        return VatReturn(sup, report, data, 2026, index)
    }
    private fun full() = make(payer, listOf(Triple(1L, 100_000_00L, 21), Triple(2L, 1_000_00L, 12), Triple(3L, 5_000_00L, 0), Triple(4L, 7_000_00L, 0)), listOf(
        doc(1, 20_000_00), doc(2, 1_000_00, rate = 12), doc(3, 30_000_00, percent = 50),
        doc(4, 2_000_00, ReceivedDocs.FOREIGN, "IE1234567X"), doc(5, 3_000_00, ReceivedDocs.FOREIGN, "DE123456789", ReceivedDocs.GOODS),
        doc(6, 4_000_00, ReceivedDocs.FOREIGN, "", ReceivedDocs.IMPORT), doc(7, 500_00, ReceivedDocs.FOREIGN, ""), doc(8, 6_000_00, ReceivedDocs.REVERSE, code = "4"),
    ), listOf("dph.F3" to "21", "dph.F4" to "25", "dphkod.F4" to "5").fold(data) { d, (k, v) -> TaxReturn.set(d, 2026, k, v) },
        clients = mapOf(1L to "CZ87654321", 3L to "DE123456789", 4L to "CZ11223344"))

    @Test fun returnLines() {
        val f = full()
        assertEquals(emptyList(), f.controlProblems)
        val x = Xml.parse(f.xml(today))
        fun a(v: String, k: String) = x.node("DPHDP3/$v")!!.attrs[k]
        assertEquals("P", a("VetaD", "typ_platce")); assertEquals("5", a("VetaD", "mesic")); assertEquals("20.06.2026", a("VetaD", "d_poddp")); assertEquals("456", a("VetaP", "c_ufo")); assertEquals("7203212676", a("VetaP", "dic"))
        assertEquals("100000", a("Veta1", "obrat23")); assertEquals("120", a("Veta1", "dan5"))
        assertEquals("3000", a("Veta1", "p_zb23")); assertEquals("420", a("Veta1", "dan_psl23_e")); assertEquals("840", a("Veta1", "dan_dzb23"))
        assertEquals("1260", a("Veta1", "dan_rpren23")); assertEquals("105", a("Veta1", "dan_psl23_z"))
        assertEquals("5000", a("Veta2", "pln_sluzby")); assertEquals("7000", a("Veta2", "pln_rez_pren"))
        // 20 000 + polovina z 30 000
        assertEquals("35000", a("Veta4", "pln23")); assertEquals("7350", a("Veta4", "odp_tuz23_nar")); assertEquals("15500", a("Veta4", "nar_zdp23")); assertEquals("3255", a("Veta4", "od_zdp23"))
        assertEquals("10725", a("Veta4", "odp_sum_nar"))
        assertEquals("24375", a("Veta6", "dan_zocelk")); assertEquals("10725", a("Veta6", "odp_zocelk")); assertEquals("13650", a("Veta6", "dano_da")); assertNull(a("Veta6", "dano_no"))
    }

    @Test fun controlStatement() {
        val xml = full().controlXml(today)
        val x = Xml.parse(xml)
        fun a(v: String, k: String) = x.node("DPHKH1/$v")!!.attrs[k]
        assertEquals("5", a("VetaA1", "kod_pred_pl")); assertEquals("11223344", a("VetaA1", "dic_odb"))
        assertEquals("IE", a("VetaA2", "k_stat")); assertEquals("1234567X", a("VetaA2", "vatid_dod")); assertEquals(3, Regex("<VetaA2 ").findAll(xml).count()) // bez dovozu
        assertEquals("100000.00", a("VetaA4", "zakl_dane1")); assertEquals("N", a("VetaA4", "zdph_44")); assertEquals("120.00", a("VetaA5", "dan2"))
        assertEquals("4", a("VetaB1", "kod_pred_pl")); assertEquals(2, Regex("<VetaB2 ").findAll(xml).count()); assertTrue("pomer=\"A\"" in xml); assertEquals("1000.00", a("VetaB3", "zakl_dane2"))
        assertEquals("35000.00", a("VetaC", "pln23")); assertEquals("5500.00", a("VetaC", "celk_zd_a2")); assertEquals("7000.00", a("VetaC", "pln_rez_pren")); assertEquals("6000.00", a("VetaC", "rez_pren23"))
    }

    @Test fun missingChoicesBlockFiles() {
        assertTrue(make(payer, listOf(Triple(3L, 5_000_00L, 0)), emptyList()).problems.single().contains("F3"))
        assertTrue(make(payer, listOf(Triple(3L, 5_000_00L, 0)), emptyList(), TaxReturn.set(data, 2026, "dph.F3", "50")).problems.single().contains("krátit"))
        val b1 = make(payer, emptyList(), listOf(doc(1, 100_00, ReceivedDocs.REVERSE)))
        assertTrue(b1.problems.isEmpty()); assertTrue(b1.controlProblems.single().contains("předmět"))
        assertTrue(make(payer, emptyList(), listOf(doc(1, 100_00, ReceivedDocs.FOREIGN, "", ReceivedDocs.GOODS))).problems.single().contains("DIČ"))
        assertTrue(make(payer.copy(dic = "CZ12345678"), emptyList(), emptyList()).problems.single().contains("DIČ"))
    }

    @Test fun excessDeductionQuarterAndEmptyPeriod() {
        val q = make(payer.copy(vatMonths = 3), emptyList(), listOf(doc(1, 20_000_00)), index = 1)
        assertEquals(-4_200L, q.toPay)
        val x = Xml.parse(q.xml(today))
        assertEquals("2", x.node("DPHDP3/VetaD")!!.attrs["ctvrt"]); assertEquals("4200", x.node("DPHDP3/Veta6")!!.attrs["dano_no"]); assertEquals("dph-priznani-2026-q2.xml", q.fileName)
        val empty = make(payer, emptyList(), emptyList())
        assertFalse(empty.hasControl); assertTrue(empty.needed); assertEquals("N", Xml.parse(empty.xml(today)).node("DPHDP3/VetaD")!!.attrs["trans"])
    }

    @Test fun identifiedPerson() {
        val f = make(payer.copy(vatPayer = false, vatMonths = 3), emptyList(), listOf(doc(1, 1_000_00, ReceivedDocs.FOREIGN, "IE1234567X")))
        val x = Xml.parse(f.xml(today))
        assertEquals("I", x.node("DPHDP3/VetaD")!!.attrs["typ_platce"]); assertEquals("210", x.node("DPHDP3/Veta6")!!.attrs["dano_da"]); assertNull(x.node("DPHDP3/Veta4")); assertFalse(f.hasControl)
    }
}
