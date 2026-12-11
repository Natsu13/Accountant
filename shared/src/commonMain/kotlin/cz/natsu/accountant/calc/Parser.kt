package cz.natsu.accountant.calc

import cz.natsu.accountant.num.Decimal

sealed interface Node
data class Num(val v: Decimal) : Node
data class Var(val name: String, val pos: Int = -1, val end: Int = -1) : Node
data class Ref(val alias: String, val pos: Int = -1, val end: Int = -1) : Node
/** Číslo bez měny dostane měnu, částka v jiné měně se převede. */
data class WithCurrency(val expr: Node, val currency: String) : Node
data class Percent(val expr: Node) : Node
data class Neg(val expr: Node) : Node
data class Bin(val op: String, val l: Node, val r: Node) : Node
data class Call(val name: String, val args: List<Node>, val pos: Int = -1, val end: Int = -1) : Node

data class Statement(val name: String?, val expr: Node)

/**
 * Gramatika:
 *  statement := IDENT '=' expr | expr
 *  expr      := additive (('in'|'to'|'na'|'->') měna)*
 *  additive  := mult (('+'|'-') mult)*
 *  mult      := unary (('*'|'/') unary)*
 *  unary     := ('-'|'+') unary | power
 *  power     := postfix ('^' unary)?
 *  postfix   := primary (měna | '%')*
 *  primary   := číslo | symbol_měny primary | @id | IDENT | IDENT '(' args ')' | '(' expr ')'
 * Příkazy na řádku odděluje ';'. [isVariable] rozhodne, jestli je slovo proměnná, nebo měna.
 */
class Parser(private val tokens: List<Token>, private val isVariable: (String) -> Boolean) {
    private var p = 0

    private fun peek(offset: Int = 0) = tokens[minOf(p + offset, tokens.size - 1)]
    private fun next() = tokens[p].also { if (p < tokens.size - 1) p++ }
    private fun isSym(s: String, offset: Int = 0) = peek(offset).let { it.type == T.SYM && it.text == s }
    fun atEnd() = peek().type == T.EOF

    private fun expect(s: String) {
        if (!isSym(s)) throw unexpected(if (atEnd()) "Chybí '$s'" else null)
        next()
    }

    private fun unexpected(msg: String? = null): CalcException {
        val t = peek()
        return CalcException(msg ?: if (t.type == T.EOF) "Neúplný výraz" else "Nečekané '${t.text}'", t.pos, t.end)
    }

    fun parseStatement(): Statement {
        if (peek().type == T.IDENT && isSym("=", 1)) {
            val name = next().text
            next()
            return Statement(name, parseExpr())
        }
        return Statement(null, parseExpr())
    }

    /** Po příkazu: konec, nebo ';'. Vrací true, když následuje další příkaz. */
    fun endStatement(): Boolean {
        if (atEnd()) return false
        if (isSym(";")) {
            next()
            return !atEnd()
        }
        throw unexpected()
    }

    /** Po chybě přeskočí na další příkaz. */
    fun skipStatement(): Boolean {
        var depth = 0
        while (!atEnd()) {
            val t = next()
            if (t.type == T.SYM) when (t.text) {
                "(" -> depth++
                ")" -> depth--
                ";" -> if (depth <= 0) return !atEnd()
            }
        }
        return false
    }

    fun parseExpr(): Node {
        var e = parseAdditive()
        while (true) {
            val t = peek()
            val isConv = isSym("->") ||
                (t.type == T.IDENT && t.text.lowercase() in CONVERSION_WORDS && !isVariable(t.text))
            if (!isConv) break
            next()
            val cur = currencyHere() ?: throw CalcException("Za převodem čekám měnu", peek().pos, peek().end)
            e = WithCurrency(e, cur)
        }
        return e
    }

    private fun parseAdditive(): Node {
        var e = parseMult()
        while (isSym("+") || isSym("-")) {
            val op = next().text
            e = Bin(op, e, parseMult())
        }
        return e
    }

    private fun parseMult(): Node {
        var e = parseUnary()
        while (isSym("*") || isSym("/")) {
            val op = next().text
            e = Bin(op, e, parseUnary())
        }
        return e
    }

    private fun parseUnary(): Node = when {
        isSym("-") -> { next(); Neg(parseUnary()) }
        isSym("+") -> { next(); parseUnary() }
        else -> parsePower()
    }

    private fun parsePower(): Node {
        val base = parsePostfix()
        if (isSym("^")) {
            next()
            return Bin("^", base, parseUnary())
        }
        return base
    }

    private fun parsePostfix(): Node {
        var e = parsePrimary()
        while (true) {
            if (isSym("%")) {
                next()
                e = Percent(e)
                continue
            }
            val cur = currencyHere() ?: break
            e = WithCurrency(e, cur)
        }
        return e
    }

    /** Je-li na aktuální pozici měna, přečte ji. */
    private fun currencyHere(): String? {
        val t = peek()
        return when {
            t.type == T.CUR -> { next(); t.text }
            t.type == T.IDENT && !isVariable(t.text) && !isSym("(", 1) ->
                Currencies.resolve(t.text)?.also { next() }
            else -> null
        }
    }

    private fun parsePrimary(): Node {
        val t = peek()
        return when {
            t.type == T.NUM -> { next(); Num(t.number!!) }
            t.type == T.CUR -> { next(); WithCurrency(parsePrimary(), t.text) }
            t.type == T.REF -> { next(); Ref(t.text, t.pos, t.end) }
            t.type == T.IDENT -> {
                next()
                if (isSym("(")) {
                    next()
                    val args = mutableListOf<Node>()
                    if (!isSym(")")) {
                        args += parseExpr()
                        while (isSym(";") || isSym(",")) {
                            next()
                            args += parseExpr()
                        }
                    }
                    expect(")")
                    Call(t.text, args, t.pos, t.end)
                } else Var(t.text, t.pos, t.end)
            }
            isSym("(") -> {
                next()
                val e = parseExpr()
                expect(")")
                e
            }
            else -> throw unexpected()
        }
    }

    companion object {
        val CONVERSION_WORDS = setOf("in", "to", "na")
    }
}
