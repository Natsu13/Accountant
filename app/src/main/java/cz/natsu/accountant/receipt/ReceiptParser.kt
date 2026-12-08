package cz.natsu.accountant.receipt

import java.math.BigDecimal

/** Obdélník v pixelech obrázku účtenky. Ukládá se jako „l,t,r,b“. */
data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    val cy get() = (t + b) / 2
    val h get() = b - t
    fun union(o: Box) = Box(minOf(l, o.l), minOf(t, o.t), maxOf(r, o.r), maxOf(b, o.b))
    fun contains(x: Float, y: Float) = x >= l && x <= r && y >= t && y <= b
    fun encode() = "$l,$t,$r,$b"

    companion object {
        fun decode(s: String?): Box? = s?.split(',')?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 4 }?.let { Box(it[0], it[1], it[2], it[3]) }
    }
}

/** Řádek textu z OCR (ML Kit „Line“). */
data class OcrLine(val text: String, val box: Box)

/** Řádek účtenky poskládaný z OCR řádků se stejnou výškou (název vlevo, cena vpravo). */
data class ReceiptRow(val text: String, val box: Box)

/** [qty] a [unit] z řádku s množstvím („2 ks x 11,90“, „0,931 kg * 84,90“); null = jeden kus. */
data class ParsedItem(val name: String, val amount: BigDecimal?, val box: Box, val qty: BigDecimal? = null, val unit: String? = null)

data class ParsedReceipt(
    val shop: String?, val items: List<ParsedItem>, val total: BigDecimal?, val rows: List<ReceiptRow>,
    val shopBox: Box? = null, val totalBox: Box? = null,
)

object ReceiptParser {
    private val PRICE = Regex("""(-?)\s*(\d{1,3}(?:[  ]\d{3})+|\d+)[.,] ?(\d{2})(?!\d)""") // OCR někdy vloží mezeru za čárku („12, 90“)
    private val TOTAL = Regex("""(CELKEM|K\s*[UÚ]HRAD|SUMA|TOTAL|CELKOV|(?:K\s*)?PLATB(?![Aa])\p{L}|(?<!MEZI)SOU.ET)""", RegexOption.IGNORE_CASE)
    /** Sleva pod položkou („Lidl Plus sleva -35,97“, „Kaufland XTRA -6,00“) se odečte od položky nad ní. */
    private val DISCOUNT = Regex("""(SLEVA|XTRA|ZDARMA|KUP[OÓ]N|BONUS|AKCE)""", RegexOption.IGNORE_CASE)
    /** Za položkami: platba, rozpis DPH → konec položek, i když se celková částka nenašla. */
    private val STOP = Regex("""(^\s*KART[AY]?\b|PLATBA|KARTOU|HOTOV|P[RŘ]IJATO|DPH|DA[NŇ]\s|BRUTTO|NETTO)""", RegexOption.IGNORE_CASE)
    /** Cena bez desetinné čárky, jak ji OCR občas přečte: „29 90 F“ (jen se sazbou DPH na konci). */
    private val SPACED = Regex("""(-?)\s*(\d{1,4})\s(\d{2})(?=\s*[A-FR8]\s*$)""")
    /** Sazba DPH na konci názvu, jak ji OCR přečte („119.90c“, „29 90 8“, „25 90 R“). */
    private val TRAILING_TAX = Regex("""\s[A-Fa-fR8]\s*$""")
    private val SKIP = Regex(
        """(DPH|SAZBA|MEZISOU|CENA PO SLEV|OPIS|VYPLAT|Z[AÁ]KLAD|HOTOV|KARTA|KARTOU|PLATEB|VR[AÁ]CENO|ZAOKR|EET|BKP|FIK|DI[CČ]|I[CČ]O?:|TEL|WWW|D[EĚ]KUJEME|[UÚ]CTENKA|POKLADN|DATUM|[CČ]AS:|PRODEJ|TERMIN[AÁ]L|AUTOR)""",
        RegexOption.IGNORE_CASE,
    )
    private val QTY = Regex("""\d+(?:[.,]\d+)?\s*(?:k[sş]|kg|x|×|\*)\s*""", RegexOption.IGNORE_CASE)
    /** Zbytek řádku s množstvím uprostřed slepeného řádku: „x 12.90 Kč /ks“. */
    private val QTY_FRAGMENT = Regex("""(?:[x×*]\s*|(?=\d+[.,]\d{2}\s*K\S{0,2}\s*/))\d+[.,]\d{2}\s*(?:K[čcČCeE]?)?\s*/?\s*(?:k[sş]?)?(?!\p{L})""", RegexOption.IGNORE_CASE)
    /** Jednotky a značky z řádku s množstvím, jak je OCR čte (Kč, Kc, KE, ks, kş, x, /). */
    private val UNIT_TOKENS = Regex("""(?<!\p{L})(?:K[čcČCeEt]?|k[sş]|x|×)(?!\p{L})|/""", RegexOption.IGNORE_CASE)
    /** Značka množství, i když OCR pokazí začátek řádku („Fo nks X 12.90“). */
    private val QTY_HINT = Regex("""k[sş]\s*[x×*](?!\p{L})""", RegexOption.IGNORE_CASE)
    /** Řádek s množstvím: „0,931 kg * 84,90  79,04“, „2 * 11,90  23,80“, „1.000 ks x 21.90 Kč /ks“. */
    private val QTY_LINE = Regex("""^\s*(?:[A-Z]\s+)?[.,]?(\d+(?:[.,]\d+)?)\s*(k[sş]|kg|g|l)?\s*[x×*]\s*""", RegexOption.IGNORE_CASE)

    /** Seskupí OCR řádky do řádků účtenky podle svislé polohy. */
    fun rows(lines: List<OcrLine>): List<ReceiptRow> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedBy { it.box.cy }
        val avgH = sorted.map { it.box.h }.average().coerceAtLeast(1.0)
        val groups = mutableListOf<MutableList<OcrLine>>()
        for (l in sorted) {
            val g = groups.lastOrNull()
            val gcy = g?.map { it.box.cy }?.average()
            if (g != null && gcy != null && kotlin.math.abs(l.box.cy - gcy) < avgH * 0.55) g += l else groups += mutableListOf(l)
        }
        return groups.map { g ->
            val byX = g.sortedBy { it.box.l }
            ReceiptRow(byX.joinToString("  ") { it.text.trim() }, byX.map { it.box }.reduce(Box::union))
        }
    }

    /** Poslední cena v textu (12,90 / 1 234.50 / -5,00). */
    fun price(text: String): BigDecimal? {
        val m = lastPrice(text) ?: return null
        val (sign, whole, dec) = m.destructured
        return BigDecimal(whole.replace(" ", "").replace(" ", "") + "." + dec).let { if (sign == "-") it.negate() else it }
    }

    private fun lastPrice(text: String) = PRICE.findAll(text).lastOrNull() ?: SPACED.find(text)

    /** Text řádku bez ceny – pro název obchodu vybraný ručně. */
    fun label(text: String): String = nameOf(text)

    /** Název = text bez poslední ceny (cena položky), množství a značek sazby DPH. */
    private fun nameOf(text: String): String =
        (lastPrice(text)?.let { text.replaceRange(it.range, " ") } ?: text).replace(QTY_FRAGMENT, " ").replace(QTY, " ").replace(Regex("""(?<!\p{L})(Kč|CZK|[A-F])(?!\p{L})"""), " ")
            .replace(TRAILING_TAX, "").replace(Regex("""\s+"""), " ").trim(' ', '.', ',', '-', '*', ':')

    /** Řádek s množstvím: množství, cena za kus (je hned za „x“) a cena za řádek (vpravo). */
    private class Qty(val qty: BigDecimal, val unit: BigDecimal?, val total: BigDecimal?, val measure: String? = null) {
        val amount: BigDecimal? get() = total ?: unit?.let { (qty * it).setScale(2, java.math.RoundingMode.HALF_UP) }
    }

    /** Doplní množství k položce (jeden kus bez jednotky se neukládá). */
    private fun ParsedItem.withQty(q: Qty?): ParsedItem =
        if (q == null || (q.qty.compareTo(BigDecimal.ONE) == 0 && q.measure == null)) this
        else copy(qty = q.qty.stripTrailingZeros(), unit = q.measure)

    /** null = není to řádek s množstvím. */
    private fun qtyLine(text: String): Qty? {
        val m = QTY_LINE.find(text) ?: return null
        // „000 ks“ = OCR nepřečetlo „1.“
        val qty = m.groupValues[1].replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: BigDecimal.ONE
        val measure = m.groupValues[2].lowercase().takeIf { it == "kg" || it == "g" || it == "l" }
        val after = text.substring(m.range.last + 1)
        val prices = PRICE.findAll(after).toList()
        if (prices.isEmpty()) return null
        // Zbytek řádku nesmí obsahovat název (jen měnu, „/ks“, sazbu DPH)
        // OCR píše jednotky různě (Kc, KČ, Ke, kş…), název má ale aspoň jedno delší slovo
        val rest = after.replace(PRICE, " ")
        if (rest.split(Regex("""\P{L}+""")).any { it.length >= 3 && !it.equals("CZK", true) }) return null
        val values = prices.map { price(it.value)!! }
        // První cena těsně za „x“ je cena za kus; jinak OCR cenu za kus nepřečetlo a zbyla jen cena řádku
        val unitFirst = after.substring(0, prices[0].range.first).isBlank()
        return when {
            unitFirst && values.size >= 2 -> Qty(qty, values[0], values.last(), measure)
            unitFirst -> Qty(qty, values[0], null, measure)
            else -> Qty(qty, null, values.last(), measure)
        }
    }

    private fun hasName(text: String) = nameOf(text).count { it.isLetter() } >= 2

    fun parse(lines: List<OcrLine>): ParsedReceipt = parseRows(rows(lines))

    /** Rozbor už seskupených řádků (uložených u účtenky nebo z [rows]). */
    fun parseRows(rows: List<ReceiptRow>): ParsedReceipt {
        val items = mutableListOf<ParsedItem>()
        var total: BigDecimal? = null
        var shop: String? = null
        var shopBox: Box? = null
        var totalBox: Box? = null
        var pending: Pair<BigDecimal, Box>? = null
        var pendingQty: Qty? = null
        // Celková částka bývá větším písmem
        val medianH = rows.map { it.box.h }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
        for ((idx, row) in rows.withIndex()) {
            val text = row.text
            val hasItems = items.any { it.amount != null }
            if (hasItems && STOP.containsMatchIn(text)) {
                // Celková částka může být až pod platbou („Celková zaplacená částka“)
                if (total == null) rows.drop(idx).firstOrNull { TOTAL.containsMatchIn(it.text) && price(it.text) != null }
                    ?.let { total = price(it.text); totalBox = it.box }
                break
            }
            if (TOTAL.containsMatchIn(text)) {
                if (total == null) (price(text)?.let { p -> p to row.box } ?: priceBelow(rows, idx))?.let { total = it.first; totalBox = row.box.union(it.second) }
                if (items.any { it.amount != null }) break
                continue
            }
            if (SKIP.containsMatchIn(text)) continue
            val q = qtyLine(text)
            if (q != null) {
                // Víceřádková položka: množství je pod názvem (Kaufland) nebo nad ním (Penny)
                val last = items.lastOrNull()
                val amount = q.amount
                val next = rows.getOrNull(idx + 1)?.text
                val nextIsItem = next != null && qtyLine(next) == null && !TOTAL.containsMatchIn(next) && hasName(next) && price(next) != null
                // Název bez ceny je hned na předchozím řádku
                val nameAbove = last != null && last.amount == null && rows.getOrNull(idx - 1)?.box == last.box
                when {
                    amount == null -> Unit
                    // „Dalamánek XXL 27,60“ + „4 ks x 6,90 Kč/ks“ → jen rozpis položky nad
                    q.total == null && last?.amount?.compareTo(amount) == 0 -> items[items.size - 1] = last.withQty(q)
                    nameAbove || (last != null && last.amount == null && q.total != null) ->
                        items[items.size - 1] = last!!.copy(amount = amount, box = last.box.union(row.box)).withQty(q)
                    // Množství nad položkou s cenou → jen popis, cena je u názvu
                    nextIsItem -> pendingQty = q
                    last != null && last.amount == null -> items[items.size - 1] = last.copy(amount = amount, box = last.box.union(row.box)).withQty(q)
                    // Název pod řádkem s množstvím nemá cenu → cena je tady
                    q.total != null && next != null && hasName(next) && price(next) == null -> { pending = amount to row.box; pendingQty = q }
                }
                continue
            }
            // Pokažený řádek s množstvím nad položkou s cenou
            // („1.000 ks X Maribo 7.90“ – kus vedlejšího řádku přilepený z pokrčené účtenky)
            if (rows.getOrNull(idx + 1)?.text?.let {
                    qtyLine(it) == null && !TOTAL.containsMatchIn(it) && hasName(it) && price(it) != null } == true &&
                (QTY_LINE.containsMatchIn(text) ||
                    QTY_HINT.containsMatchIn(text) && nameOf(text).split(Regex("""\P{L}+""")).none { it.length >= 4 })
            ) continue
            val pend = pending.also { pending = null }
            val pendQ = pendingQty.also { pendingQty = null }
            val p = price(text)
            val name = nameOf(text)
            // Zbytek ceny za kus („21. 90 KE /K“) nemá název
            val letters = name.replace(UNIT_TOKENS, " ").count { it.isLetter() }
            when {
                // Řádek jen s cenou → cena patří předchozí položce bez ceny
                letters < 2 && p != null -> {
                    val last = items.lastOrNull()
                    if (last != null && last.amount == null) items[items.size - 1] = last.copy(amount = p, box = last.box.union(row.box))
                }
                // Sleva hned pod položkou → cena po slevě
                letters >= 2 && p != null && p.signum() < 0 && DISCOUNT.containsMatchIn(text) &&
                    items.lastOrNull()?.amount?.let { it.signum() > 0 } == true -> {
                    val last = items.last()
                    items[items.size - 1] = last.copy(amount = last.amount!! + p, box = last.box.union(row.box))
                }
                letters >= 2 && p != null -> items += ParsedItem(name, p, row.box).withQty(pendQ)
                letters >= 2 && pend != null -> items += ParsedItem(name, pend.first, row.box.union(pend.second)).withQty(pendQ)
                letters >= 2 && items.isEmpty() && shop == null -> {
                    shop = name.replace(Regex("""(?i)\b(provozovna|prodejna)\b"""), "").trim(' ', ':', ',')
                    shopBox = row.box
                }
                letters >= 2 -> items += ParsedItem(name, null, row.box)
            }
        }
        // Celková částka se nenašla podle slova → řádek s cenou psaný výrazně větším písmem
        if (total == null) rows.filter { it.box.h >= medianH * 1.6 && price(it.text) != null && !SKIP.containsMatchIn(it.text) }
            .maxByOrNull { it.box.h }?.let { r ->
                total = price(r.text); totalBox = r.box
                items.removeAll { it.box == r.box }
            }
        // Řádky bez ceny (adresa, hlavička, patička) nejsou položky
        return ParsedReceipt(shop, items.filter { it.amount != null }, total, rows, shopBox, totalBox)
    }

    /** Cena na řádku hned pod (velké písmo celkové částky bývá posunuté). */
    private fun priceBelow(rows: List<ReceiptRow>, idx: Int): Pair<BigDecimal, Box>? {
        val next = rows.getOrNull(idx + 1) ?: return null
        if (nameOf(next.text).count { it.isLetter() } >= 2) return null
        return price(next.text)?.let { it to next.box }
    }

    /** Celková částka z ručně vybraného řádku: jeho cena, jinak nejbližší cena těsně pod/nad ním. */
    fun totalAt(rows: List<ReceiptRow>, row: ReceiptRow): Pair<BigDecimal, Box>? {
        price(row.text)?.let { return it to row.box }
        val i = rows.indexOf(row)
        return listOfNotNull(rows.getOrNull(i + 1), rows.getOrNull(i - 1))
            .filter { kotlin.math.abs(it.box.cy - row.box.cy) < row.box.h * 2.5 }
            .firstNotNullOfOrNull { r -> price(r.text)?.let { it to r.box.union(row.box) } }
    }

    /** Řádek pod bodem klepnutí; mezi řádky ten nejbližší (do výšky řádku). */
    fun rowAt(rows: List<ReceiptRow>, x: Float, y: Float): ReceiptRow? =
        rows.firstOrNull { it.box.contains(x, y) }
            ?: rows.filter { y >= it.box.t - it.box.h && y <= it.box.b + it.box.h }
                .minByOrNull { kotlin.math.abs(it.box.cy - y) }
}
