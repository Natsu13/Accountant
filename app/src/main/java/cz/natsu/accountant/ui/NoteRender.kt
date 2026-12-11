package cz.natsu.accountant.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.Lexer
import cz.natsu.accountant.calc.LineResult
import cz.natsu.accountant.calc.T
import cz.natsu.accountant.calc.Token
import cz.natsu.accountant.calc.Value
import cz.natsu.accountant.money.Money

/**
 * Poznámka s dosazenými čísly: proměnné a @id se nahradí hodnotami a za výpočet se doplní výsledek.
 * „dvojity = vydaj * 2“ → „dvojity = 125,00 Kč * 2 = 250,00 Kč“.
 */
object NoteRender {
    fun render(text: String, results: List<LineResult>, ctx: CalcContext, c: NoteColors): AnnotatedString {
        val vals = HashMap<String, Value>()
        fun fmt(v: Value) = Money.formatAmount(v.amount, v.currency, ctx.decimalComma)
        val valueStyle = SpanStyle(color = c.number, fontWeight = FontWeight.SemiBold)
        val resultStyle = SpanStyle(color = c.assign, fontWeight = FontWeight.Bold)

        return buildAnnotatedString {
            text.split('\n').forEachIndexed { i, line ->
                if (i > 0) append('\n')
                val hash = line.indexOf('#')
                val code = if (hash >= 0) line.substring(0, hash) else line
                val comment = if (hash >= 0) line.substring(hash) else ""
                val r = results.getOrNull(i)
                val tokens = try {
                    Lexer(code, ctx.decimalComma).tokens()
                } catch (e: CalcException) {
                    append(line)
                    return@forEachIndexed
                }
                // Rozdělení na příkazy podle ';' mimo závorky
                val statements = mutableListOf<MutableList<Token>>(mutableListOf())
                var depth = 0
                for (t in tokens) {
                    if (t.type == T.EOF) break
                    if (t.type == T.SYM && t.text == "(") depth++
                    if (t.type == T.SYM && t.text == ")") depth--
                    if (t.type == T.SYM && t.text == ";" && depth <= 0) statements += mutableListOf<Token>() else statements.last() += t
                }
                var last = 0
                statements.forEachIndexed { si, st ->
                    if (st.isEmpty()) return@forEachIndexed
                    val res = r?.statements?.getOrNull(si)
                    val isAssign = st.size >= 2 && st[0].type == T.IDENT && st[1].type == T.SYM && st[1].text == "="
                    st.forEachIndexed { k, t ->
                        append(code.substring(last, t.pos))
                        val next = st.getOrNull(k + 1)
                        val original = code.substring(t.pos, t.end)
                        when {
                            isAssign && k == 0 -> withStyle(SpanStyle(color = c.assign, fontWeight = FontWeight.SemiBold)) { append(original) }
                            t.type == T.IDENT && t.text in vals && !(next?.type == T.SYM && next.text == "(") ->
                                withStyle(valueStyle) { append(fmt(vals.getValue(t.text))) }
                            t.type == T.REF -> {
                                val v = try { ctx.refs(t.text) } catch (e: CalcException) { null }
                                if (v != null) withStyle(valueStyle) { append(fmt(v)) }
                                else withStyle(SpanStyle(color = c.error)) { append(original) }
                            }
                            t.type == T.NUM -> withStyle(SpanStyle(color = c.number)) { append(original) }
                            t.type == T.SYM -> withStyle(SpanStyle(color = c.operator)) { append(original) }
                            else -> append(original)
                        }
                        last = t.end
                    }
                    // Výsledek za výpočet (ne za prosté číslo s měnou)
                    val expr = if (isAssign) st.drop(2) else st
                    val trivial = expr.isNotEmpty() && expr[0].type == T.NUM && expr.drop(1).all { it.type == T.CUR || it.type == T.IDENT }
                    when {
                        res?.value != null && !trivial -> withStyle(resultStyle) { append(" = " + fmt(res.value!!)) }
                        res?.error != null -> withStyle(SpanStyle(color = c.error)) { append("  ⚠ ${res.error}") }
                    }
                    if (isAssign && res?.value != null) vals[st[0].text] = res.value!!
                }
                append(code.substring(last.coerceAtMost(code.length)))
                if (comment.isNotEmpty()) withStyle(SpanStyle(color = c.comment, fontStyle = FontStyle.Italic)) { append(comment) }
            }
        }
    }
}
