package cz.natsu.accountant.calc

import cz.natsu.accountant.num.Decimal
import cz.natsu.accountant.num.decimal

enum class T { NUM, IDENT, REF, SYM, CUR, EOF }

data class Token(val type: T, val text: String, val pos: Int, val end: Int, val number: Decimal? = null)

/**
 * Rozdělí řádek na tokeny. `#` začíná komentář do konce řádku.
 * Desetinná tečka platí vždy, desetinná čárka jen když [decimalComma].
 * Číslo smí mít mezery mezi trojicemi (5 000 000).
 */
class Lexer(private val src: String, private val decimalComma: Boolean) {

    private fun isDecimalSep(ch: Char) = ch == '.' || (decimalComma && ch == ',')
    private fun isGroupSpace(ch: Char) = ch == ' ' || ch == ' ' || ch == ' '
    private fun isIdentChar(ch: Char) = ch.isLetterOrDigit() || ch == '_'

    /** Je „$“ na pozici [i] součet účtů (ne symbol dolaru)? */
    private fun isGroupRef(out: List<Token>, i: Int): Boolean {
        val next = src.getOrNull(i + 1)
        if (next != null && (next.isLetter() || next == '_')) return true
        val prev = out.lastOrNull()
        // Za číslem / výrazem je to měna („100 $“)
        if (prev != null && (prev.type == T.NUM || prev.type == T.IDENT || prev.type == T.REF || prev.type == T.CUR ||
                (prev.type == T.SYM && (prev.text == ")" || prev.text == "%")))) return false
        // Před číslem taky („$100“)
        var j = i + 1
        while (j < src.length && src[j] == ' ') j++
        val after = src.getOrNull(j)
        return !(after != null && (after.isDigit() || isDecimalSep(after)))
    }

    fun tokens(): List<Token> {
        val out = mutableListOf<Token>()
        val n = src.length
        var i = 0
        while (i < n) {
            val c = src[i]
            when {
                c == '#' -> break
                c.isWhitespace() -> i++
                c.isDigit() || (isDecimalSep(c) && i + 1 < n && src[i + 1].isDigit()) -> {
                    val start = i
                    val sb = StringBuilder()
                    while (i < n && src[i].isDigit()) sb.append(src[i++])
                    // Oddělovač tisíců: mezera a přesně tři číslice
                    while (sb.isNotEmpty() && i + 3 < n && isGroupSpace(src[i]) &&
                        (1..3).all { k -> src[i + k].isDigit() } &&
                        (i + 4 >= n || !src[i + 4].isDigit())
                    ) {
                        sb.append(src, i + 1, i + 4)
                        i += 4
                    }
                    if (i < n && isDecimalSep(src[i]) && i + 1 < n && src[i + 1].isDigit()) {
                        sb.append('.')
                        i++
                        while (i < n && src[i].isDigit()) sb.append(src[i++])
                    }
                    val text = if (sb.startsWith(".")) "0$sb" else sb.toString()
                    out += Token(T.NUM, src.substring(start, i), start, i, decimal(text))
                }
                c == '@' -> {
                    val start = i++
                    while (i < n && isIdentChar(src[i])) i++
                    if (i == start + 1) throw CalcException("Za @ chybí ID", start, start + 1)
                    out += Token(T.REF, src.substring(start + 1, i), start, i)
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < n && isIdentChar(src[i])) i++
                    out += Token(T.IDENT, src.substring(start, i), start, i)
                }
                // $ / $vse / $eur… = součet účtů; „$100“ a „100 $“ zůstávají dolary
                c == '$' && isGroupRef(out, i) -> {
                    val start = i++
                    while (i < n && isIdentChar(src[i])) i++
                    out += Token(T.REF, src.substring(start, i), start, i)
                }
                c in Currencies.symbols -> {
                    out += Token(T.CUR, Currencies.symbols.getValue(c), i, i + 1)
                    i++
                }
                c == '-' && i + 1 < n && src[i + 1] == '>' -> {
                    out += Token(T.SYM, "->", i, i + 2)
                    i += 2
                }
                else -> {
                    val sym = when (c) {
                        '+', '-', '*', '/', '^', '%', '(', ')', '=', ';', ',' -> c.toString()
                        '×', '·' -> "*"
                        '÷', ':' -> "/"
                        '−', '–' -> "-"
                        else -> throw CalcException("Neznámý znak '$c'", i, i + 1)
                    }
                    out += Token(T.SYM, sym, i, i + 1)
                    i++
                }
            }
        }
        out += Token(T.EOF, "", n, n)
        return out
    }
}
