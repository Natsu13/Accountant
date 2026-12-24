package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaxReturnTest {
    /** Vymyšlená osoba; rodné číslo je z veřejné ukázky ČSSZ. */
    private val person = mapOf("jmeno" to "Michal", "prijmeni" to "Hajn", "rc" to "720321/2676", "ulice" to "Heydukova", "cp" to "1868", "co" to "28", "psc" to "412 01",
        "obec" to "Litoměřice", "tel" to "777 777 777", "fu" to "2507", "nace" to "620100", "ossz" to "555", "vs" to "5557446701")

    private fun make(incomeKc: Long, vararg v: Pair<String, String>, expenses: Int = 60): TaxReturn {
        val sup = InvoiceSupplier(id = 1, name = "Já", taxExpenses = expenses)
        val inc = TaxReport(sup, emptyList(), { true }, { emptyList() }, { null }, FinanceState(), { null }, true).income(2026)
        val data = (person + v + ("prijmyRucne" to "$incomeKc")).entries.fold("") { d, (k, x) -> TaxReturn.set(d, 2026, k, x) }
        return TaxReturn(sup, inc, data)
    }
    private fun TaxReturn.d(k: String) = Xml.parse(taxXml()).node("DPFDP7/VetaD")!!.attrs[k]
    private fun TaxReturn.s(path: String) = Xml.parse(socialXml("2027-01-10")).at("prehledosvc/$path")

    /** Ukázka od ČSSZ: hlavní činnost celý rok, základ 600 000 Kč, zálohy 72 000 Kč. */
    @Test fun socialMatchesOfficialSample() {
        val t = make(1_500_000, "zalohySoc" to "72 000")
        assertEquals(600_000L, t.profit)
        assertEquals("330000", t.s("pvv/mvz")); assertEquals("50000", t.s("pvv/mesp")); assertEquals("96360", t.s("pvv/poj"))
        assertEquals(24_360L, t.socialToPay); assertEquals(8_030L, t.nextAdvance)
        val zal = Xml.parse(t.socialXml("2027-01-10")).node("prehledosvc/zal")!!.attrs
        assertEquals("27500", zal["vz"]); assertEquals("743", zal["np"])
        assertEquals("A", t.s("client/hlavc/m13")); assertEquals("", t.s("client/hlavc/m1"))
    }

    @Test fun socialMinimumAndSideActivity() {
        assertEquals("205668", make(100_000).s("pvv/uvz"))
        assertEquals("146904", make(100_000, "zacatek" to "1").s("pvv/uvz"))
        // vedlejší: pod rozhodnou částkou nic, od ní aspoň minimum
        val low = make(293_800, "cinnost" to "V", "zam" to "1") // zisk 117 520
        assertEquals(0L, low.socialToPay); assertEquals(0L, low.nextAdvance)
        val high = make(293_803, "cinnost" to "V", "zam" to "1") // výdaje 176 282, zisk 117 521
        assertEquals(117_521L, high.profit); assertEquals("64644", high.s("pvv/uvz")); assertEquals(18_877L, high.socialToPay)
        assertEquals(18_877L, make(100_000, "cinnost" to "V", "zam" to "1", "prihlaska" to "1").socialToPay)
        assertTrue(make(100_000, "cinnost" to "V").socialProblems.any { "vedlejší" in it })
    }

    @Test fun socialMixedMonths() {
        val months = (1..12).map { "m$it" to if (it <= 6) "V" else "H" }.toTypedArray()
        val t = make(1_500_000, "cinnost" to "M", "zam" to "1", *months)
        assertEquals(6, t.main); assertEquals(6, t.side)
        assertEquals("330000", t.s("pvv/uvz")); assertEquals("S", t.s("client/druc")); assertEquals("A", t.s("client/vedc/m1")); assertEquals("", t.s("client/hlavc/m1"))
        // půl roku nepodnikal: minimum jen za 6 měsíců
        val half = make(100_000, "cinnost" to "M", *(7..12).map { "m$it" to "H" }.toTypedArray())
        assertEquals("102834", half.s("pvv/uvz"))
    }

    @Test fun socialCeilingWithJob() {
        val t = make(10_000_000, "vydajeRucne" to "1000000", "zamVz" to "2000000", "zamPrijem" to "2000000")
        assertEquals("2350416", t.s("pvv/uvz")); assertEquals("350416", t.s("pvv/vzsvc"))
        assertEquals("0", make(1_500_000, "zamVz" to "3000000", "zamPrijem" to "3000000").s("pvv/vzsvc"))
    }

    @Test fun incomeTax() {
        // základ 600 000: 15 % = 90 000, po slevě 59 160
        val t = make(1_500_000, "zalohyDan" to "60000")
        assertEquals("90000", t.d("da_celod13")); assertEquals("59160", t.d("kc_dan_celk")); assertEquals(-840L, t.taxToPay); assertEquals("-840", t.d("kc_zbyvpred"))
        // nad 1 762 812 Kč je sazba 23 %
        val high = make(3_000_000, "vydajeRucne" to "1000000")
        assertEquals("318975.04", high.d("da_slezap")); assertEquals("318976", high.d("da_celod13")) // 264 421,80 + 54 553,24
    }

    @Test fun incomeTaxChildrenAndBonus() {
        val kids = arrayOf("d1jmeno" to "Jan", "d1prijmeni" to "Hajn", "d1rc" to "720321/2676", "d1mesice" to "12",
            "d2jmeno" to "Eva", "d2prijmeni" to "Hajnová", "d2rc" to "720321/2676", "d2mesice" to "12")
        val t = make(700_000, *kids) // základ 280 000, daň 42 000, po slevě 11 160, děti 37 524
        assertEquals("37524", t.d("kc_dazvyhod")); assertEquals("11160", t.d("kc_slevy35c")); assertEquals("26364", t.d("kc_danbonus")); assertEquals(-26_364L, t.taxToPay)
        assertEquals("12", t.d("m_deti")); assertEquals("12", t.d("m_deti2"))
        // pod šestinásobkem minimální mzdy bonus není
        assertEquals(0L, make(134_399, *kids).taxToPay)
        assertEquals(-37_524L, make(134_400, *kids).taxToPay)
    }

    @Test fun incomeTaxDeductionsJobAndSpouse() {
        val t = make(1_000_000, "zamPrijem" to "300000", "zamZalohy" to "20000", "penzijni" to "24000", "dary" to "2050", "manzel" to "6", "manzelJmeno" to "Eva",
            "manzelPrijmeni" to "Hajnová", "manzelRc" to "720321/2676")
        // 300 000 + 400 000 − 26 050 = 673 950 → 673 900 × 15 % = 101 085 − 30 840 − 12 420 = 57 825 − 20 000
        assertEquals(37_825L, t.taxToPay); assertEquals("6", t.d("m_vyzmanzl")); assertEquals("12420", t.d("kc_op15_1c")); assertNull(t.d("m_manz"))
        assertTrue(make(1_000_000, "penzijni" to "48001").taxProblems.isNotEmpty())
        assertTrue(make(1_000_000, "uroky" to "100000", "urokyMesice" to "6").taxProblems.isNotEmpty())
        assertTrue(make(1_000_000, "uroky" to "100000", "urokyMesice" to "6", "urokyStare" to "1").taxProblems.isEmpty())
        // ztráta z podnikání nesnižuje příjem ze zaměstnání
        val loss = make(100_000, "vydajeRucne" to "150000", "zamPrijem" to "300000")
        assertEquals("50000", loss.d("kc_dztrata")); assertEquals("45000", loss.d("da_celod13"))
    }

    @Test fun expenseCap() {
        assertEquals(1_200_000L, make(3_000_000).expenses); assertEquals(1_600_000L, make(3_000_000, expenses = 80).expenses)
    }

    @Test fun validation() {
        assertEquals("1972-03-21", TaxReturn.birth("720321/2676")); assertNull(TaxReturn.birth("720321/2677")); assertNull(TaxReturn.birth("721321/2676")); assertNull(TaxReturn.birth(""))
        assertEquals(12_501L, TaxReturn.amount("12 500,50 Kč")); assertNull(TaxReturn.amount("abc")); assertNull(TaxReturn.amount(""))
        assertTrue(make(100_000, "dary" to "abc").taxProblems.any { "Dary" in it })
        assertTrue(make(100_000, "rc" to "1").taxProblems.isNotEmpty())
        assertTrue(make(100_000, expenses = TaxExpenses.FLAT_TAX).taxProblems.any { "paušální" in it })
        assertEquals("456", TaxOffices.taxAuthority("2507"))
    }

    @Test fun yearlyDataAreSeparate() {
        val d = TaxReturn.set(TaxReturn.set("", 2026, "dary", "5"), 2026, "obec", "Praha")
        assertEquals("""{"2026.dary":"5","obec":"Praha"}""", d)
    }

    @Test fun healthInsurance() {
        // zisk 600 000: základ 300 000, pojistné 40 500, nová záloha 3 375 je pod minimem 3 488
        val t = make(1_500_000, "zp" to "111", "zalohyZp" to "39 672")
        assertEquals(40_500L, t.healthInsurance); assertEquals(828L, t.healthToPay); assertEquals(3_488L, t.healthAdvance); assertTrue(t.healthProblems.isEmpty())
        assertTrue("40\u00A0500" in t.healthText())
        // minimum 12 × 24 483,50 Kč
        assertEquals(39_664L, make(100_000).healthInsurance)
        // stát platí 5 měsíců: minimum jen za 7
        assertEquals(23_137L, make(100_000, "zpMinimum" to "7").healthInsurance)
        // vedlejší činnost: jen ze zisku a bez záloh
        val side = make(100_000, "cinnost" to "V", "zam" to "1")
        assertEquals(2_700L, side.healthInsurance); assertEquals(0L, side.healthAdvance)
        assertEquals(10_125L, make(3_000_000).healthAdvance) // výdaje procentem jen ze 2 mil.
        // změna pojišťovny v půlce roku
        assertEquals(20_250L, make(1_500_000, "zpMesice" to "6").healthInsurance)
        assertTrue(make(100_000).healthProblems.any { "pojišťovnu" in it }); assertTrue(make(100_000, "zp" to "111", "zpMinimum" to "13").healthProblems.any { "0 až 12" in it })
    }
}
