package cz.natsu.accountant.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TaxYearTest {
    private val scope = TaxScope(mapOf("x" to TaxValue.of(10L), "nic" to TaxValue.of(""), "jmeno" to TaxValue.of("Jan \"& <b>")), mapOf("deti" to listOf(mapOf("m" to TaxValue.of(12L)), mapOf("m" to TaxValue.of(5L)))),
        mapOf("y" to "x*2", "kruhA" to "kruhB+1", "kruhB" to "kruhA+1", "spatny" to "neznam+1", "pres" to "spatny+1"))
    private fun e(f: String) = scope.eval(f).text
    private fun year(json: String, y: Int = 2027) = TaxYear.of(y, Json.parseToJsonElement(json).jsonObject)

    @Test fun formulas() {
        assertEquals("14", e("2+3*4")); assertEquals("20", e("(2+3)*4")); assertEquals("-3", e("-x+7")); assertEquals("0.292", e("29,2%")); assertEquals("30850", e("30 840 + x"))
        assertEquals("17139", e("nahoru(48967*35%)")); assertEquals("1200", e("dolu(1299; 100)")); assertEquals("0.34", e("nahoru(1/3; 0,01)")); assertEquals("3", e("zaokrouhli(2,5)"))
        assertEquals("ano", e("když(x>=10 a ne x=11; 'ano'; 'ne')")); assertEquals("b", e("kdyz(x=1; 'a'; x=10; 'b'; 'c')")); assertEquals("20", e("y")); assertEquals("10", e("nic+x"))
        assertEquals("17", e("soucet(deti; m)")); assertEquals("1", e("pocet(deti; m>6)")); assertEquals("22", e("soucet(deti; m+poradi*2-kdyz(m=12;1;0))"))
        assertEquals("", e("nenula(0)")); assertEquals("5.00", e("haleri(5)")); assertEquals("5", e("desetinne(5)")); assertEquals("5.50", e("desetinne(5,5)")); assertEquals("A", e("prazdne(nic) nebo 1/0>1"))
    }

    @Test fun formulaErrors() {
        for (f in listOf("", "1+", "(1", "neznam", "foo(1)", "min()", "'a", "1/0", "x y", "'abc'+1", "soucet(x; 1)")) assertFailsWith<TaxFormulaError>(f) { e(f) }
        assertTrue("dokola" in assertFailsWith<TaxFormulaError> { e("kruhA") }.message!!)
        assertTrue(assertFailsWith<TaxFormulaError> { e("pres") }.message!!.startsWith("Vzorec spatny"))
    }

    @Test fun templates() {
        fun t(s: String) = TaxTemplate.render(s, scope)
        assertEquals("""<a b="10" d="Jan &quot;&amp; &lt;b&gt;" e=""/>""", t("""<a b="{x}" c="{nic}" d="{jmeno}" e="{!nic}"/>"""))
        assertEquals("<r>\n<d m=\"12\" n=\"1\"/>\n<d m=\"5\" n=\"2\"/>\n<k></k>\n</r>", t("<r>\n<!-- {poznámka} -->\n<d pro=\"deti\" m=\"{m}\" n=\"{poradi}\"/>\n<p pokud=\"{x<5}\">A</p>\n<q>{nic}</q>\n<k>{!nic}</k>\n</r>"))
        assertTrue(assertFailsWith<TaxFormulaError> { t("<a>\n<b c=\"{x+}\"/></a>") }.message!!.startsWith("Řádek 2"))
        for (bad in listOf("<a>", "<a></b>", "<a b=1/>", "<a b=\"{x\"/>", "<a b=\"1\" b=\"2\"/>", "<a pro=\"neni\"/>")) assertFailsWith<TaxFormulaError>(bad) { t(bad) }
        assertEquals(mapOf("a" to setOf("b"), "c" to emptySet()), TaxTemplate.columns("<a b=\"1\" pokud=\"{x}\"><c/></a>"))
    }

    /** Zabudovaná pravidla fungují celá a dávají částky vyhlášené pro roky 2026 a 2027. */
    @Test fun builtIn() {
        for (side in listOf(false, true)) assertEquals(emptyList(), TaxPreview.example(TaxYear(2026), side).errors)
        val v = TaxPreview.example(TaxYear(2026), false).values.mapValues { it.value.getOrThrow().text }
        assertEquals(listOf("1762812", "134400", "17139", "12242", "5387", "117521", "9794", "2350416", "18083", "12916", "5683", "206652", "3488", "5289"),
            listOf("hraniceDane", "bonusPrijem", "minHlavni", "minNovy", "minVedlejsi", "rozhodna", "rozhodnaMesic", "maxSoc", "minHlavniPristi", "minNovyPristi", "minVedlejsiPristi", "maxZaklad", "minZalohaZp", "nemocMax").map { v[it] })
        // Všechny nabízené údaje opravdu existují
        val p = TaxYear(2026, extras = TaxRules.INPUTS.filter { it.list.isEmpty() }.mapIndexed { i, x -> TaxYear.Extra("t$i", "", "prazdne(${x.name})", "", false) } +
            TaxRules.VAT_INPUTS.filter { it.list.isEmpty() }.mapIndexed { i, x -> TaxYear.Extra("v$i", "", "prazdne(${x.name})", "", true) } +
            TaxRules.VAT_INPUTS.filter { it.list.isNotEmpty() }.mapIndexed { i, x -> TaxYear.Extra("w$i", "", "pocet(${x.list}; prazdne(${x.name}))", "", true) })
        assertEquals(emptyList(), TaxPreview.example(p, false).errors)
    }

    @Test fun yearFromServer() {
        val y = year("""{"formulas":{"mzda":"51663","mzdaPristi":"60000","sazbaSoc":"30%"},"note":"Zkouška","closed":["cssz"],
            "fields":[{"name":"novaSleva","label":"Nová sleva","type":"MONEY"}],
            "extras":[{"name":"slevaNavic","label":"Sleva navíc","formula":"min(novaSleva; 5000)","show":"dpf"}],
            "checks":[{"file":"dpf","formula":"novaSleva>9000","text":"Sleva je moc vysoká."}],
            "templates":{"dpf":"<X rok=\"{rok}\" nova=\"{slevaNavic}\" dan=\"{dan}\"/>"},
            "files":[{"id":"zp-xml","label":"Pojišťovna","fileName":"zp-{rok}.xml","template":"<ZP p=\"{pojistneZp}\"/>"}]}""")
        assertEquals(emptyList(), TaxPreview.example(y, false).errors)
        val sup = InvoiceSupplier(id = 1, name = "Jan Vzorový", taxExpenses = 60, street = "Dlouhá 12", city = "Praha", zip = "11000")
        fun make(sleva: String) = TaxReturn(sup, TaxReport.Income(1_500_000_00, 0, 0, 0, 0, emptySet()), listOf("rc" to "720321/2676", "fu" to "2001", "nace" to "620100", "novaSleva" to sleva).fold("") { d, (k, v) -> TaxReturn.set(d, 2027, k, v) }, 2027, y)
        val t = make("7000")
        assertEquals("<X rok=\"2027\" nova=\"5000\" dan=\"90000\"/>", t.taxXml())
        assertEquals(99_000L, t.socialToPay); assertTrue(t.socialProblems.any { "není připravený" in it }); assertTrue(t.taxNotes.first() == "Zkouška")
        assertTrue(t.taxSection().rows.any { it.label == "Sleva navíc" }); assertTrue(t.form().last().fields.single().key == "novaSleva")
        assertEquals("zp-2027.xml", t.extraName(t.extraFiles[0])); assertEquals("<ZP p=\"41848\"/>", t.extraText(t.extraFiles[0], ""))
        assertEquals("Sleva je moc vysoká.", make("9500").taxProblems.single())
    }

    /** Rozbitá pravidla nesmí shodit obrazovku, jen zastavit soubor. */
    @Test fun brokenRules() {
        val y = year("""{"formulas":{"dan":"neznam*2","mzda":"abc("},"extras":[{"name":"dan","formula":"1"},{"name":"má mezeru","formula":"1"}],"templates":{"kh":"<a>"}}""")
        val p = TaxPreview.example(y, false)
        assertTrue(p.errors.any { "neznam" in it }); assertTrue(p.errors.any { "už aplikace používá" in it }); assertTrue(p.errors.any { "háčků" in it }); assertTrue(p.errors.any { it.startsWith("Kontrolní hlášení: Řádek 1") })
        val t = TaxReturn(InvoiceSupplier(id = 1, name = "Jan"), TaxReport.Income(100, 0, 0, 0, 0, emptySet()), "", 2027, y)
        t.form(); t.taxSection(); t.socialSection(); t.healthSection()
        assertTrue(t.taxProblems.any { "Chyba v pravidlech" in it })
        assertEquals(listOf(2026), TaxYears("nesmysl").years); assertEquals(listOf(2026), TaxYears("""{"years":[{"year":2027,"data":5},7]}""").years)
    }

    @Test fun choosingYears() {
        val l = TaxYears("""{"years":[{"year":2027,"data":{"note":"n","formulas":[]}}]}""")
        assertEquals(listOf(2027, 2026), l.years); assertEquals(2026, l.current(2026)); assertEquals(2026, l.current(2027)); assertEquals(2027, l.current(2028)); assertEquals(2027, l.current(2030))
        assertEquals("n", l.of(2028).note); assertEquals("", l.of(2024).note); assertFalse(2025 in l.years)
    }
}
