package cz.natsu.accountant.data

import cz.natsu.accountant.num.*
import cz.natsu.accountant.text.nfd

/** Chyba ve vzorci nebo šabloně; text je pro uživatele. */
class TaxFormulaError(message: String) : Exception(message)

/** Hodnota ve vzorcích pro daně. */
sealed class TaxValue {
    data class Num(val v: Decimal) : TaxValue()
    data class Txt(val v: String) : TaxValue()
    data class Yes(val v: Boolean) : TaxValue()

    val text: String get() = when (this) { is Num -> v.dStripZeros().dPlain(); is Txt -> v; is Yes -> if (v) "A" else "" }
    val yes: Boolean get() = when (this) { is Num -> v.dSignum() != 0; is Txt -> v.isNotEmpty() && v != "0"; is Yes -> v }
    /** Prázdný text je nula. */
    val num: Decimal get() = when (this) { is Num -> v; is Yes -> decimal(if (v) 1L else 0L); is Txt -> if (v.isBlank()) decimal(0L) else parse(v) ?: throw TaxFormulaError("„$v“ není číslo") }

    companion object {
        fun of(v: Long) = Num(decimal(v))
        /** Haléře jako Kč. */
        fun minor(v: Long) = Num(decimal(v, 2))
        fun of(v: String) = Txt(v)
        fun of(v: Boolean) = Yes(v)
        internal fun parse(s: String): Decimal? = s.trim().replace(',', '.').takeIf { Regex("-?\\d{1,15}(\\.\\d{1,10})?").matches(it) }?.let(::decimal)
    }
}

/**
 * Vzorce pro daně: čísla (35 %, 1 000,50), texty v apostrofech, + - * /, porovnání, „a“, „nebo“, „ne“ a funkce ([FUNCTIONS]) s parametry oddělenými středníkem.
 * Neumí cykly ani volání čehokoli mimo; vzorce chodí ze serveru.
 */
internal sealed class TaxNode {
    class Const(val v: TaxValue) : TaxNode()
    class Name(val name: String) : TaxNode()
    class Call(val name: String, val args: List<TaxNode>) : TaxNode()
    class Op(val op: String, val a: TaxNode, val b: TaxNode) : TaxNode()
}

object TaxFormula {
    /** Název s parametry a popis (nápověda v editoru). */
    val FUNCTIONS = listOf(
        "kdyz(podmínka; ano; ne)" to "podle podmínky vybere hodnotu, podmínek může být víc za sebou",
        "min(a; b)" to "nejmenší z hodnot", "max(a; b)" to "největší z hodnot",
        "nahoru(číslo; krok)" to "zaokrouhlí nahoru, bez kroku na celé číslo", "dolu(číslo; krok)" to "zaokrouhlí dolů", "zaokrouhli(číslo; krok)" to "zaokrouhlí na nejbližší",
        "abs(číslo)" to "bez znaménka", "soucet(seznam; výraz)" to "sečte výraz přes položky seznamu, třeba děti nebo doklady", "pocet(seznam; podmínka)" to "počet položek",
        "prazdne(hodnota)" to "ano, když není vyplněno", "nenula(číslo)" to "místo nuly prázdno, kolonka se pak vynechá",
        "haleri(číslo)" to "vždy dvě desetinná místa: 1234.50", "desetinne(číslo)" to "dvě desetinná místa, jen když jsou potřeba",
        "zkrat(text; délka)" to "ořízne text na nejvyšší délku", "cislice(text)" to "nechá jen číslice", "spoj(text; text)" to "spojí texty za sebe")
    private val ARGS = mapOf("kdyz" to 2..40, "min" to 1..20, "max" to 1..20, "nahoru" to 1..2, "dolu" to 1..2, "zaokrouhli" to 1..2, "abs" to 1..1, "soucet" to 2..2, "pocet" to 1..2,
        "prazdne" to 1..1, "nenula" to 1..1, "haleri" to 1..1, "desetinne" to 1..1, "zkrat" to 2..2, "cislice" to 1..1, "spoj" to 1..20)

    // Neměnná mapa: vzorce se můžou počítat z víc vláken
    private var cache: Map<String, TaxNode> = emptyMap()
    internal fun parse(s: String): TaxNode = cache[s] ?: Parser(s).all().also { cache = (if (cache.size > 2_000) emptyMap() else cache) + (s to it) }

    internal fun fold(s: String) = nfd(s).filter { it.code < 0x300 || it.code > 0x36F }

    private class Parser(val s: String) {
        var i = 0
        var depth = 0
        fun fail(m: String): Nothing = throw TaxFormulaError("$m (${i + 1}. znak)")
        fun ws() { while (i < s.length && (s[i].isWhitespace() || s[i] == '\u00A0')) i++ }
        fun eat(t: String): Boolean { ws(); if (!s.startsWith(t, i)) return false; i += t.length; return true }
        fun word(w: String): Boolean {
            ws()
            if (!s.startsWith(w, i, true) || s.getOrNull(i + w.length)?.let { it.isLetterOrDigit() || it == '_' } == true) return false
            i += w.length; return true
        }
        fun all(): TaxNode {
            if (s.length > 5_000) fail("Vzorec je moc dlouhý")
            ws(); if (i == s.length) fail("Vzorec je prázdný")
            val r = or(); ws()
            if (i < s.length) fail("Nečekané „${s[i]}“")
            return r
        }
        fun or(): TaxNode {
            if (++depth > 60) fail("Vzorec je moc zanořený")
            var a = and(); while (word("nebo")) a = TaxNode.Op("nebo", a, and())
            depth--; return a
        }
        fun and(): TaxNode { var a = not(); while (word("a")) a = TaxNode.Op("a", a, not()); return a }
        fun not(): TaxNode {
            var n = false; while (word("ne")) n = !n
            return cmp().let { if (n) TaxNode.Op("ne", it, it) else it }
        }
        fun cmp(): TaxNode {
            val a = sum()
            val op = listOf("<>", "!=", "<=", ">=", "==", "=", "<", ">").firstOrNull { eat(it) } ?: return a
            return TaxNode.Op(when (op) { "!=" -> "<>"; "==" -> "="; else -> op }, a, sum())
        }
        fun sum(): TaxNode { var a = mul(); while (true) a = if (eat("+")) TaxNode.Op("+", a, mul()) else if (eat("-") || eat("−")) TaxNode.Op("-", a, mul()) else return a }
        fun mul(): TaxNode { var a = unary(); while (true) a = if (eat("*") || eat("×")) TaxNode.Op("*", a, unary()) else if (eat("/")) TaxNode.Op("/", a, unary()) else return a }
        fun unary(): TaxNode {
            var minus = false; while (eat("-") || eat("−")) minus = !minus
            var p = primary()
            while (eat("%")) p = TaxNode.Op("*", p, TaxNode.Const(TaxValue.Num(decimal("0.01"))))
            return if (minus) TaxNode.Op("-", TaxNode.Const(TaxValue.of(0L)), p) else p
        }
        fun primary(): TaxNode {
            ws()
            val c = s.getOrNull(i) ?: fail("Vzorec není celý")
            if (c == '(') { i++; val r = or(); if (!eat(")")) fail("Chybí závorka )"); return r }
            if (c == '\'' || c == '"') {
                val e = s.indexOf(c, i + 1); if (e < 0) fail("Text není ukončený")
                return TaxNode.Const(TaxValue.of(s.substring(i + 1, e))).also { i = e + 1 }
            }
            if (c in '0'..'9') {
                // mezera jen jako oddělovač tisíců
                val m = Regex("\\d{1,3}(?:[ \u00A0]\\d{3})+(?!\\d)(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?").find(s, i)!!
                i = m.range.last + 1
                return TaxNode.Const(TaxValue.Num(TaxValue.parse(m.value.filterNot { it == ' ' || it == '\u00A0' }) ?: fail("Číslo je moc dlouhé")))
            }
            if (!c.isLetter() && c != '_') fail("Nečekané „$c“")
            val from = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
            val name = fold(s.substring(from, i))
            if (!eat("(")) return when (name) { "ano" -> TaxNode.Const(TaxValue.of(true)); else -> TaxNode.Name(name) }
            val f = name.lowercase()
            val n = ARGS[f] ?: fail("Neznámá funkce $name")
            val args = ArrayList<TaxNode>()
            if (!eat(")")) { do args += or() while (eat(";")); if (!eat(")")) fail("Chybí závorka ) nebo středník") }
            if (args.size !in n) fail("Funkce $f má jiný počet parametrů")
            if ((f == "soucet" || f == "pocet") && args[0] !is TaxNode.Name) fail("Funkce $f chce jako první název seznamu")
            return TaxNode.Call(f, args)
        }
    }
}

/** Údaje pro vzorce: hodnoty, seznamy (děti, doklady) a pojmenované vzorce, které se počítají, až když jsou potřeba. */
class TaxScope(private val vars: Map<String, TaxValue>, private val lists: Map<String, List<Map<String, TaxValue>>>, private val formulas: Map<String, String>, private val parent: TaxScope? = null) {
    private val done = HashMap<String, TaxValue>()
    private val running = LinkedHashSet<String>()

    fun list(name: String): List<Map<String, TaxValue>> = lists[name] ?: parent?.list(name) ?: throw TaxFormulaError("Neznámý seznam $name")
    fun item(values: Map<String, TaxValue>, no: Int) = TaxScope(values + ("poradi" to TaxValue.of(no.toLong())), emptyMap(), emptyMap(), this)

    operator fun get(name: String): TaxValue {
        done[name]?.let { return it }
        val f = formulas[name]
        if (f == null) return vars[name] ?: parent?.get(name) ?: throw TaxFormulaError("Neznámý údaj $name")
        if (!running.add(name)) throw TaxFormulaError("Vzorce se odkazují dokola: ${running.joinToString(" → ")} → $name")
        try {
            return eval(f).also { done[name] = it }
        } catch (e: TaxFormulaError) {
            // Název jen u vzorce, kde je chyba, ne u všech, které ho používají
            throw if (e.message!!.startsWith("Vzorec ") || e.message!!.startsWith("Vzorce ")) e else TaxFormulaError("Vzorec $name: ${e.message}")
        } finally { running.remove(name) }
    }

    fun eval(formula: String): TaxValue = eval(TaxFormula.parse(formula))

    private fun cmp(a: TaxValue, b: TaxValue): Int? {
        fun n(v: TaxValue) = when (v) { is TaxValue.Txt -> TaxValue.parse(v.v); else -> v.num }
        if (a is TaxValue.Txt && b is TaxValue.Txt) return a.v.compareTo(b.v)
        return (n(a) ?: return null).dCmp(n(b) ?: return null)
    }

    private fun eval(n: TaxNode): TaxValue = when (n) {
        is TaxNode.Const -> n.v
        is TaxNode.Name -> get(n.name)
        is TaxNode.Op -> when (n.op) {
            "a" -> TaxValue.of(eval(n.a).yes && eval(n.b).yes)
            "nebo" -> TaxValue.of(eval(n.a).yes || eval(n.b).yes)
            "ne" -> TaxValue.of(!eval(n.a).yes)
            "+" -> TaxValue.Num(eval(n.a).num.dPlus(eval(n.b).num))
            "-" -> TaxValue.Num(eval(n.a).num.dMinus(eval(n.b).num))
            "*" -> TaxValue.Num(eval(n.a).num.dTimes64(eval(n.b).num))
            "/" -> eval(n.b).num.let { if (it.dSignum() == 0) throw TaxFormulaError("dělení nulou") else TaxValue.Num(eval(n.a).num.dDiv64(it)) }
            else -> cmp(eval(n.a), eval(n.b)).let { c -> TaxValue.of(when (n.op) {
                "=" -> c == 0; "<>" -> c != 0; "<" -> c != null && c < 0; ">" -> c != null && c > 0; "<=" -> c != null && c <= 0; else -> c != null && c >= 0
            }) }
        }
        is TaxNode.Call -> call(n.name, n.args)
    }

    private fun round(a: List<TaxNode>, mode: Rounding): TaxValue {
        val v = eval(a[0]).num
        val step = a.getOrNull(1)?.let { eval(it).num } ?: return TaxValue.Num(v.dSetScale(0, mode))
        if (step.dSignum() <= 0) throw TaxFormulaError("krok zaokrouhlení musí být větší než nula")
        return TaxValue.Num(v.dDiv64(step).dSetScale(0, mode).dTimes64(step))
    }

    private fun call(f: String, a: List<TaxNode>): TaxValue = when (f) {
        "kdyz" -> {
            var i = 0
            while (i + 1 < a.size && !eval(a[i]).yes) i += 2
            if (i + 1 < a.size) eval(a[i + 1]) else if (i < a.size) eval(a[i]) else TaxValue.of("")
        }
        "min" -> a.map { eval(it).num }.reduce { x, y -> if (x.dCmp(y) <= 0) x else y }.let { TaxValue.Num(it) }
        "max" -> a.map { eval(it).num }.reduce { x, y -> if (x.dCmp(y) >= 0) x else y }.let { TaxValue.Num(it) }
        "nahoru" -> round(a, Rounding.CEILING)
        "dolu" -> round(a, Rounding.FLOOR)
        "zaokrouhli" -> round(a, Rounding.HALF_UP)
        "abs" -> TaxValue.Num(eval(a[0]).num.dAbs())
        "soucet" -> TaxValue.Num(list((a[0] as TaxNode.Name).name).foldIndexed(decimal(0L)) { i, s, v -> s.dPlus(item(v, i + 1).eval(a[1]).num) })
        "pocet" -> TaxValue.of(list((a[0] as TaxNode.Name).name).filterIndexed { i, v -> a.size == 1 || item(v, i + 1).eval(a[1]).yes }.size.toLong())
        "prazdne" -> TaxValue.of(eval(a[0]).text.isBlank())
        "nenula" -> eval(a[0]).let { if (it.text.isBlank() || it.num.dSignum() == 0) TaxValue.of("") else it }
        "haleri" -> eval(a[0]).let { if (it.text.isBlank()) it else TaxValue.of(it.num.dSetScale(2, Rounding.HALF_UP).dPlain()) }
        "desetinne" -> eval(a[0]).num.dSetScale(2, Rounding.HALF_UP).let { d -> d.dSetScale(0, Rounding.FLOOR).let { w -> TaxValue.of(if (w.dCmp(d) == 0) w.dPlain() else d.dPlain()) } }
        "zkrat" -> TaxValue.of(eval(a[0]).text.cut(eval(a[1]).num.dToInt().coerceIn(0, 10_000)))
        "cislice" -> TaxValue.of(TaxReturn.digits(eval(a[0]).text))
        else -> TaxValue.of(a.joinToString("") { eval(it).text })
    }
}

/**
 * Šablona XML souboru: běžné XML, kde {vzorec} vloží údaj. Prázdný údaj vynechá celou kolonku (atribut, nebo prvek, ve kterém nic jiného není), {!vzorec} ji nechá prázdnou.
 * Atribut pokud="{podmínka}" prvek vynechá, pro="seznam" ho zopakuje pro každou položku. Poznámky <!-- --> se do souboru nedostanou.
 */
object TaxTemplate {
    private class Part(val text: String?, val formula: String = "", val keep: Boolean = false)
    private sealed class Node
    private class Text(val parts: List<Part>, val line: Int) : Node()
    private class Raw(val s: String) : Node()
    private object Note : Node()
    private class Element(val name: String, val attrs: List<Pair<String, List<Part>>>, val children: List<Node>?, val line: Int) : Node() {
        fun special(n: String) = attrs.firstOrNull { it.first == n }?.second
    }

    fun render(template: String, scope: TaxScope): String = buildString { nodes(Reader(template.replace("\r\n", "\n")).document(), scope) }

    /** Prvky a jejich atributy pro porovnání se schématem úřadu. */
    fun columns(template: String): Map<String, Set<String>> {
        val out = LinkedHashMap<String, MutableSet<String>>()
        fun walk(l: List<Node>) { l.filterIsInstance<Element>().forEach { e -> out.getOrPut(e.name) { LinkedHashSet() } += e.attrs.map { it.first }.filter { it != "pokud" && it != "pro" }; walk(e.children.orEmpty()) } }
        walk(Reader(template.replace("\r\n", "\n")).document()); return out
    }

    private fun <T> at(line: Int, f: () -> T): T = try { f() } catch (e: TaxFormulaError) { throw if (e.message!!.startsWith("Řádek ")) e else TaxFormulaError("Řádek $line: ${e.message}") }

    /** null = nic k vypsání. */
    private fun fill(p: List<Part>, scope: TaxScope): String? {
        val s = buildString { p.forEach { x -> append(x.text ?: Isdoc.esc(scope.eval(x.formula).text)) } }
        return if (s.isEmpty() && p.any { it.text == null } && p.none { it.keep }) null else s
    }

    private fun StringBuilder.nodes(l: List<Node>, scope: TaxScope) {
        var swallow = false // po vynechaném prvku nezůstane prázdný řádek
        for (n in l) when (n) {
            is Raw -> { append(n.s); swallow = false }
            is Note -> swallow = true
            is Text -> { at(n.line) { (fill(n.parts, scope) ?: "") }.let { append(if (swallow) it.replace(Regex("^[ \\t]*\\n"), "") else it) }; swallow = false }
            is Element -> {
                val list = n.special("pro")?.let { p -> at(n.line) { scope.list(p.joinToString("") { it.text ?: it.formula }.trim()) }.mapIndexed { i, v -> scope.item(v, i + 1) } }
                val made = (list ?: listOf(scope)).mapNotNull { s -> element(n, s) }
                append(made.joinToString("\n")); swallow = made.isEmpty()
            }
        }
    }

    private fun element(e: Element, scope: TaxScope): String? {
        val show = e.special("pokud")?.let { p -> at(e.line) { p.singleOrNull { it.text == null }?.let { scope.eval(it.formula).yes } ?: throw TaxFormulaError("pokud chce podmínku ve složených závorkách") } } ?: true
        if (!show) return null
        val only = (e.children?.singleOrNull() as? Text)?.takeIf { t -> t.parts.all { it.text == null } }
        if (only != null && at(only.line) { fill(only.parts, scope) } == null) return null
        return buildString {
            append("<${e.name}")
            e.attrs.forEach { (k, p) -> if (k != "pokud" && k != "pro") at(e.line) { fill(p, scope) }?.let { append(" $k=\"$it\"") } }
            if (e.children == null) append("/>") else { append(">"); nodes(e.children, scope); append("</${e.name}>") }
        }
    }

    private class Reader(val s: String) {
        var i = 0
        var depth = 0
        fun line(at: Int = i) = s.substring(0, at.coerceAtMost(s.length)).count { it == '\n' } + 1
        fun fail(m: String, at: Int = i): Nothing = throw TaxFormulaError("Řádek ${line(at)}: $m")
        fun document(): List<Node> {
            if (s.length > 300_000) fail("Šablona je moc dlouhá")
            return nodes(null)
        }
        fun nodes(close: String?): List<Node> {
            if (++depth > 50) fail("Prvky jsou moc zanořené")
            val start = i
            val out = ArrayList<Node>()
            while (true) {
                if (i >= s.length) { if (close != null) fail("Prvek <$close> není ukončený", start); break }
                if (s.startsWith("<!--", i)) { val e = s.indexOf("-->", i); if (e < 0) fail("Poznámka není ukončená"); i = e + 3; out += Note }
                else if (s.startsWith("<?", i)) { val e = s.indexOf("?>", i); if (e < 0) fail("Hlavička není ukončená"); out += Raw(s.substring(i, e + 2)); i = e + 2 }
                else if (s.startsWith("</", i)) {
                    val e = s.indexOf('>', i); val n = if (e < 0) "" else s.substring(i + 2, e).trim()
                    if (n != close) fail(if (close == null) "</$n> tu nemá začátek" else "Čekám </$close>, je tu </$n>")
                    i = e + 1; break
                }
                else if (s[i] == '<') out += element()
                else line().let { l -> out += Text(parts { it == '<' }, l) }
            }
            depth--; return out
        }
        /** Text s {vzorci} až po znak [end]; ten se nespotřebuje. Uvnitř závorek může být cokoli. */
        fun parts(end: (Char) -> Boolean): List<Part> {
            val out = ArrayList<Part>(); val b = StringBuilder()
            while (i < s.length && !end(s[i])) {
                if (s[i] != '{') { b.append(s[i++]); continue }
                val from = i++; var q = '\u0000'
                val f = StringBuilder()
                while (true) {
                    val c = s.getOrNull(i) ?: fail("Chybí }", from)
                    if (q != '\u0000') { if (c == q) q = '\u0000' } else if (c == '\'' || c == '"') q = c else if (c == '}') break else if (c == '{') fail("Chybí }", from)
                    f.append(c); i++
                }
                i++
                if (b.isNotEmpty()) { out += Part(b.toString()); b.clear() }
                val src = f.toString().trim().replace("&lt;", "<").replace("&gt;", ">")
                val keep = src.startsWith("!")
                val formula = if (keep) src.drop(1) else src
                try { TaxFormula.parse(formula) } catch (e: TaxFormulaError) { fail("{$src}: ${e.message}", from) }
                out += Part(null, formula, keep)
            }
            if (b.isNotEmpty()) out += Part(b.toString())
            return out
        }
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun name(): String { val f = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "_-.:")) i++; if (f == i) fail("Čekám název prvku nebo kolonky"); return s.substring(f, i) }
        fun element(): Element {
            val from = line(); i++
            val n = name(); val attrs = ArrayList<Pair<String, List<Part>>>()
            while (true) {
                ws()
                if (s.startsWith("/>", i)) { i += 2; return Element(n, attrs, null, from) }
                if (s.getOrNull(i) == '>') { i++; return Element(n, attrs, nodes(n), from) }
                if (i >= s.length) fail("Prvek <$n> není ukončený")
                val a = name(); ws()
                if (s.getOrNull(i) != '=') fail("U kolonky $a chybí =")
                i++; ws()
                val q = s.getOrNull(i); if (q != '"' && q != '\'') fail("Hodnota kolonky $a musí být v uvozovkách")
                i++
                if (attrs.any { it.first == a }) fail("Kolonka $a je tu dvakrát")
                attrs += a to parts { it == q }
                if (i >= s.length) fail("Hodnota kolonky $a není ukončená")
                i++
            }
        }
    }
}
