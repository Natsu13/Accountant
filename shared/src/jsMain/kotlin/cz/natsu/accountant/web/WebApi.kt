@file:OptIn(ExperimentalJsExport::class)

package cz.natsu.accountant.web

import cz.natsu.accountant.calc.*
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlinx.serialization.json.*

// Rozhraní sdílené logiky pro web v TypeScriptu (webapp/). Desetinná čísla jako text („123.45“),
// částky v nejmenších jednotkách jako number (do 2^53 přesně).

@JsExport
class JsValue(val amount: String, val currency: String?)

@JsExport
class JsAmount(val minor: Double?, val text: String?, val error: String?)

@JsExport
class JsStatement(val name: String?, val value: JsValue?, val error: String?, val errorPos: Int?, val errorEnd: Int?)

/** Okolí výpočtu z webu: kurzy (CZK za 1 jednotku jako text), odkazy @id / $skupina, datum (null = dnes). */
@JsExport
class JsCalcContext(
    val rates: (String) -> String?,
    val decimalComma: Boolean,
    val defaultCurrency: String?,
    val refs: (String) -> JsValue?,
    val refHint: (String) -> String?,
    val year: Int = 0, val month: Int = 0, val day: Int = 0,
)

internal fun JsCalcContext.toCtx() = CalcContext(
    rates = RateProvider { code -> if (code == "CZK") DECIMAL_ONE else rates(code)?.let(::decimal) },
    decimalComma = decimalComma,
    defaultCurrency = defaultCurrency,
    date = if (year > 0) localDate(year, month, day) else null,
    refHint = { refHint(it) },
    refs = { refs(it)?.let { v -> Value(decimal(v.amount), v.currency) } },
)

private fun Value.js() = JsValue(amount.dPlain(), currency)

@JsExport
object Shared {
    /** Shoda sekce nebo nastavení s hledáním: 0 = v názvu, 1 = v dalších slovech, −1 = nic. */
    fun placeRank(label: String, keywords: String, query: String): Int = cz.natsu.accountant.data.GlobalSearch.placeRank(label, keywords, query) ?: -1

    fun receiptCodeMatches(stored: String, query: String): Boolean = cz.natsu.accountant.data.GlobalSearch.receiptCodeMatches(stored, query)

    /** Pole pro částku (evaluateAmount v aplikaci). */
    fun evaluateAmount(expr: String, currency: String, ctx: JsCalcContext): JsAmount {
        if (expr.isBlank()) return JsAmount(null, null, null)
        val c = ctx.toCtx().copy(defaultCurrency = currency)
        return try {
            val v = Calc.evaluateExpression(expr, c) ?: return JsAmount(null, null, null)
            val amount = if (v.currency == null || v.currency == currency) v.amount else convert(v.amount, v.currency, currency, c.rates)
            val minor = Money.toMinor(amount, currency)
            JsAmount(minor.toDouble(), Money.format(minor, currency, c.decimalComma), null)
        } catch (e: CalcException) {
            JsAmount(null, null, e.message)
        } catch (e: ArithmeticException) {
            JsAmount(null, null, "Číslo je příliš velké")
        }
    }

    /** Výraz → hodnota; chyba se vrátí jako error. */
    fun evaluateExpression(expr: String, ctx: JsCalcContext): JsStatement = try {
        JsStatement(null, Calc.evaluateExpression(expr, ctx.toCtx())?.js(), null, null, null)
    } catch (e: CalcException) {
        JsStatement(null, null, e.message, e.pos, e.end)
    }

    /** Poznámka s výpočty: řádky → příkazy. */
    fun evaluateDocument(text: String, ctx: JsCalcContext): Array<Array<JsStatement>> =
        Calc.evaluateDocument(text, ctx.toCtx()).map { l ->
            l.statements.map { JsStatement(it.name, it.value?.js(), it.error, it.errorPos, it.errorEnd) }.toTypedArray()
        }.toTypedArray()

    /** Obarvení poznámky: trojice [začátek, konec, druh (pořadí SyntaxKind)]. */
    fun noteSyntax(text: String, decimalComma: Boolean): IntArray =
        NoteSyntax.spans(text, decimalComma).flatMap { listOf(it.start, it.end, it.kind.ordinal) }.toIntArray()
    fun noteSyntaxKinds(): Array<String> = SyntaxKind.entries.map { it.name }.toTypedArray()
    fun noteVariables(text: String): Array<String> = NoteSyntax.defined(text).toTypedArray()
    fun noteFunctions(): Array<String> = NoteSyntax.FUNCTIONS.toTypedArray()

    /** CSV → tabulka JSON (oddělovač null = odhadnout). */
    fun csvParse(text: String, delimiter: String?): String {
        val d = delimiter?.firstOrNull() ?: DebtCsvImport.detectDelimiter(text)
        return kotlinx.serialization.json.buildJsonArray {
            DebtCsvImport.parse(text.removePrefix("\uFEFF"), d).forEach { r -> add(kotlinx.serialization.json.buildJsonArray { r.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }) }
        }.toString()
    }
    fun csvDelimiter(text: String): String = DebtCsvImport.detectDelimiter(text).toString()
    fun debtCsvLooksLikeHeader(tableJson: String): Boolean = DebtCsvImport.looksLikeHeader(table(tableJson))
    fun debtCsvGuess(tableJson: String, mappingJson: String): String = DebtCsvImport.guessMapping(table(tableJson), debtMapping(mappingJson)).json()

    /** Převod částky (text) kurzy; null = chybí kurz. */
    fun convert(amount: String, from: String, to: String, rates: (String) -> String?): String? = try {
        convert(decimal(amount), from, to, RateProvider { c -> if (c == "CZK") DECIMAL_ONE else rates(c)?.let(::decimal) }).dPlain()
    } catch (e: CalcException) { null }

    fun add(a: String, b: String): String = decimal(a).dPlus(decimal(b)).dPlain()
    fun sub(a: String, b: String): String = decimal(a).dMinus(decimal(b)).dPlain()
    fun toMinor(amount: String, currency: String): Double = Money.toMinor(decimal(amount), currency).toDouble()
    fun fromMinor(minor: Double, currency: String): String = Money.fromMinor(minor.toLong(), currency).dPlain()
    fun formatAmount(amount: String, currency: String?, decimalComma: Boolean): String = Money.formatAmount(decimal(amount), currency, decimalComma)
    fun formatMoney(minor: Double, currency: String, decimalComma: Boolean): String = Money.format(minor.toLong(), currency, decimalComma)
    fun toInput(minor: Double, currency: String, decimalComma: Boolean): String = Money.toInput(minor.toLong(), currency, decimalComma)
    fun fractionDigits(currency: String): Int = Currencies.fractionDigits(currency)
    fun currencySymbol(currency: String): String = Currencies.symbol(currency)
    fun resolveCurrency(word: String): String? = Currencies.resolve(word)
    fun isKnownCurrency(code: String): Boolean = Currencies.isKnownCode(code)
    fun mentionsForeign(text: String): Boolean = Currencies.mentionsForeign(text)
    fun commonCurrencies(): Array<String> = Currencies.common.toTypedArray()
    fun allCurrencies(): Array<String> = CurrencyData.codes.sorted().toTypedArray()
    fun rateUnit(code: String, conventional: Boolean): Int = Currencies.rateUnit(code, conventional)

    fun holidayName(year: Int, month: Int, day: Int): String? = CzechHolidays.name(localDate(year, month, day))
    fun workingDays(year: Int, month: Int): Int = CzechHolidays.workingDays(year, month)
}

/** Sazby DPH a nákupní seznam pro web. Úpravy a pole seznamu jsou JSON texty ve stejném tvaru, jaký ukládá aplikace. */
@JsExport
object ShoppingWeb {
    private fun VatCountry.json(changed: Boolean) = buildJsonObject {
        put("code", code); put("name", name); put("currency", currency); put("own", own); put("changed", changed); put("rates", JsonArray(rates.map(::JsonPrimitive)))
    }
    private fun country(json: String) = Json.parseToJsonElement(json).jsonObject.let { o ->
        fun s(k: String) = o.getValue(k).jsonPrimitive.content
        VatCountry(s("code"), s("name"), s("currency"), o.getValue("rates").jsonArray.map { it.jsonPrimitive.int })
    }

    fun vatCountries(edits: String, query: String): String {
        val e = VatEdits.parse(edits)
        return JsonArray(e.book().search(query).map { it.json(it.code in e.rates) }).toString()
    }
    /** Den posledního načtení (epoch day), null = nikdy. */
    fun vatLoadedAt(edits: String): Int? = VatEdits.parse(edits).loadedAt?.toInt()
    /** Uloží zemi; prázdný kód = nová vlastní. */
    fun vatSave(edits: String, country: String): String {
        val e = VatEdits.parse(edits); val c = country(country)
        return e.with(if (c.code.isEmpty()) c.copy(code = e.newCode()) else c).encode()
    }
    /** Smaže vlastní zemi nebo vrátí výchozí sazby. */
    fun vatReset(edits: String, code: String): String = VatEdits.parse(edits).without(code).encode()
    fun vatSourceUrl(): String = VatSource.URL
    fun vatSourceName(): String = VatSource.NAME
    /** Rozdíly staženého seznamu proti současným sazbám: [{země…, old}]; poškozený seznam vyhodí chybu. */
    fun vatChanges(edits: String, text: String, today: Int): String =
        JsonArray(VatSource.changes(VatEdits.parse(edits).book(), VatSource.parse(text, dateOfEpochDay(today.toLong()))).map { (c, n) ->
            JsonObject(c.copy(rates = n).json(false) + ("old" to JsonArray(c.rates.map(::JsonPrimitive))))
        }).toString()
    fun vatLoaded(edits: String, today: Int): String = VatEdits.parse(edits).copy(loadedAt = today.toLong()).encode()
    fun parseRate(text: String): Int? = Shopping.parseRate(text)
    fun rateText(rate: Int, decimalComma: Boolean): String = Shopping.rateText(rate, decimalComma)

    internal fun list(fields: String) = ShoppingData().withListFields(Json.parseToJsonElement(fields).jsonObject.mapNotNull { (k, v) -> v.takeIf { it !is JsonNull }?.let { k to it.jsonPrimitive.content } }.toMap())
    internal fun ShoppingData.out() = JsonObject(listFields().mapValues { JsonPrimitive(it.value) }).toString()
    fun shoppingList(fields: String, decimalComma: Boolean): String = JsonArray(list(fields).list.map { e ->
        val q = Shopping.quantityText(CartItem(quantity = e.quantity, unit = e.unit), decimalComma)
        buildJsonObject {
            put("id", e.id); put("name", e.name); put("done", e.done)
            put("quantity", if (e.unit == CartUnit.KS) "$q ks" else q)
            put("text", if (e.unit == CartUnit.KS && e.quantity == 1) e.name else "${e.name} $q")
        }
    }).toString()
    fun shoppingAdd(fields: String, text: String): String = list(fields).addToList(text).out()
    fun shoppingCheck(fields: String, id: Int, done: Boolean): String = list(fields).check(id, done).out()
    fun shoppingEdit(fields: String, id: Int, text: String): String = list(fields).edit(id, text).out()
    fun shoppingRemove(fields: String, id: Int): String = list(fields).removed(id).out()
    fun shoppingClearDone(fields: String): String = list(fields).withoutDone().out()
}
