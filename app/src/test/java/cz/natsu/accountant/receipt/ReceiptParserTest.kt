package cz.natsu.accountant.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class ReceiptParserTest {
    private var y = 0
    /** Řádek účtenky: název vlevo a cena vpravo jako dva OCR řádky ve stejné výšce. */
    private fun row(left: String, right: String? = null): List<OcrLine> {
        y += 40
        return listOfNotNull(
            OcrLine(left, Box(10, y, 300, y + 30)),
            right?.let { OcrLine(it, Box(400, y + 2, 500, y + 31)) },
        )
    }

    @Test fun parsesTypicalCzechReceipt() {
        val lines = row("ALBERT Supermarket") + row("IČO: 12345678") +
            row("Rohlík tukový", "2,90 A") +
            row("Mléko polotučné 1l", "24,90 A") +
            row("Banány") + row("1,234 kg x 29,90", "36,90 A") +
            row("Pivo Plzen 0,5l", "32,90") +
            row("CELKEM", "64,70 Kč") +
            row("Platba kartou", "64,70") + row("Děkujeme za nákup")
        val r = ReceiptParser.parse(lines)
        assertEquals("ALBERT Supermarket", r.shop)
        assertEquals(listOf("Rohlík tukový", "Mléko polotučné 1l", "Banány", "Pivo Plzen 0,5l"), r.items.map { it.name })
        assertEquals(listOf("2.90", "24.90", "36.90", "32.90"), r.items.map { it.amount!!.toPlainString() })
        assertEquals("1.234", r.items[2].qty?.toPlainString()); assertEquals("kg", r.items[2].unit)
        assertEquals(0, BigDecimal("64.70").compareTo(r.total))
        assertEquals(10, r.shopBox!!.l)
        assertEquals(r.rows.first { it.text.startsWith("CELKEM") }.box, r.totalBox)
        assertEquals("Pivo Plzen 0,5l", ReceiptParser.label("Pivo Plzen 0,5l  32,90"))
    }

    @Test fun price() {
        assertEquals(0, BigDecimal("1234.50").compareTo(ReceiptParser.price("Televize 1 234,50")))
        assertEquals(0, BigDecimal("-5.00").compareTo(ReceiptParser.price("Sleva -5,00")))
        assertNull(ReceiptParser.price("Bez ceny"))
    }

    private fun amounts(r: ParsedReceipt) = r.items.map { it.amount!!.toPlainString() }

    /** Kaufland: množství pod názvem, slevy, „Součet“ velkým písmem. */
    @Test fun kauflandMultiLine() {
        val lines = row("Kaufland česká republika v.o.s.") + row("Prodejna: Ostrava-Vítkovická") +
            row("Ostrava, Vítkovická 3278/3") + row("******") + row("Cena CZK") +
            row("Vepřová pečeně s kostí") + row("0,931 kg * 84,90", "79,04 F") +
            row("Da.koc.krm.hov415g") + row("2 * 11,90", "23,80 F") +
            row("K.Dušená šunka200g", "39,20 F") +
            row("Kuřecí křídla chl.") + row("0,601 kg * 71,90", "43,21 F") +
            row("Crazy Wolf 1l", "13,90 C") +
            row("Lays pečené brambory") + row("2 * 29,90", "59,80 F") + row("Kaufland XTRA", "-6,00 F") +
            row("Mini kobl.tmavý 25g", "8,90 F") +
            row("Součet", "663,15") + row("Platba kartou", "663,15") + row("C=21,00% 48,80 40,33", "8,47")
        val r = ReceiptParser.parse(lines)
        assertEquals("Kaufland česká republika v.o.s", r.shop)
        assertEquals(listOf("Vepřová pečeně s kostí", "Da.koc.krm.hov415g", "K.Dušená šunka200g", "Kuřecí křídla chl",
            "Crazy Wolf 1l", "Lays pečené brambory", "Mini kobl.tmavý 25g"), r.items.map { it.name })
        // Sleva „Kaufland XTRA -6,00“ se odečte od položky nad ní
        assertEquals(listOf("79.04", "23.80", "39.20", "43.21", "13.90", "53.80", "8.90"), amounts(r))
        assertEquals(0, BigDecimal("663.15").compareTo(r.total))
        // Množství z řádku pod názvem
        assertEquals(listOf("0.931 kg", "2 null", "null null", "0.601 kg", "null null", "2 null", "null null"),
            r.items.map { "${it.qty?.toPlainString()} ${it.unit}" })
    }

    /** Kaufland, když OCR nepřečte cenu vpravo – spočítá se z množství a ceny za kus. */
    @Test fun quantityWithoutLineTotal() {
        val r = ReceiptParser.parse(row("Kaufland") + row("Vepřová pečeně s kostí") + row("0,931 kg * 84,90") + row("Součet", "79,04"))
        assertEquals(listOf("79.04"), amounts(r))
    }

    /** Penny: řádek s množstvím je NAD názvem, mezisoučet a zaokrouhlení nejsou položky. */
    @Test fun pennyQuantityAbove() {
        val lines = row("PENNY.") + row("PENNY MARKET S.R.O.") + row("POČERNICKÁ 257, 25073 RADONICE") +
            row("IČO: 64945880") + row("MĚST.SOUD PRAHA C/42812") + row("Datum: 02.12.2026 Čas: 15:24:22") + row("Kč") +
            row("1.000 ks x 21.90 Kč /ks") + row("Křup.směs pro koč.Louisa C", "21.90") +
            row("1.000 ks x 27.90 Kč /ks") + row("Pandawai sour 160g Haribo C", "27.90") +
            row("1.000 ks x 12.90 Kč /ks") + row("Korunní Etera Bros.1,51 D", "12.90") +
            row("Mezisoučet", "Kč 228.30") + row("Zaokrouhlení", "Kč -0.30") + row("Celkem", "Kč 228.00") +
            row("PŘIJATO v hotovosti", "300.00")
        val r = ReceiptParser.parse(lines)
        assertEquals(listOf("Křup.směs pro koč.Louisa", "Pandawai sour 160g Haribo", "Korunní Etera Bros.1,51"), r.items.map { it.name })
        assertEquals(listOf("21.90", "27.90", "12.90"), amounts(r))
        assertEquals(0, BigDecimal("228.00").compareTo(r.total))
    }

    /** Penny, když OCR přilepí cenu k řádku s množstvím a název zůstane bez ceny. */
    @Test fun pennyPriceOnQuantityRow() {
        val r = ReceiptParser.parse(row("PENNY") + row("1.000 ks x 21.90 Kč /ks", "21.90") + row("Křup.směs Louisa C") + row("Celkem", "21.90"))
        assertEquals(listOf("Křup.směs Louisa"), r.items.map { it.name })
        assertEquals(listOf("21.90"), amounts(r))
    }

    /** Celkem velkým písmem na samostatném řádku a ruční výběr řádku bez ceny. */
    @Test fun totalOnNextRow() {
        val r = ReceiptParser.parse(row("Obchod") + row("Rohlík", "2,90") + row("Součet") + row("663,15"))
        assertEquals(0, BigDecimal("663.15").compareTo(r.total))
        val label = r.rows.first { it.text == "Součet" }
        assertEquals(0, BigDecimal("663.15").compareTo(ReceiptParser.totalAt(r.rows, label)!!.first))
        // Klepnutí mezi řádky vybere nejbližší
        assertEquals(label, ReceiptParser.rowAt(r.rows, 50f, label.box.b + 3f))
    }
}
