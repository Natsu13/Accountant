package cz.natsu.accountant.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.Lexer
import cz.natsu.accountant.calc.LineResult
import cz.natsu.accountant.calc.Parser
import cz.natsu.accountant.calc.T

/** Barvy zvýraznění poznámky (jako v editoru kódu). */
data class NoteColors(
    val number: Color, val variable: Color, val assign: Color, val function: Color,
    val currency: Color, val ref: Color, val operator: Color, val comment: Color, val error: Color,
)

object NoteHighlighter {
    /**
     * Obarví text poznámky. Délka textu zůstává stejná (jen styly), takže jde použít jako VisualTransformation.
     * [results] = výsledky řádků – podle nich se podtrhne místo chyby.
     */
    fun highlight(text: String, decimalComma: Boolean, results: List<LineResult>, c: NoteColors): AnnotatedString =
        buildAnnotatedString {
            append(text)
            // Proměnné definované kdekoli v poznámce (pro rozlišení proměnná × měna)
            val defined = text.split('\n').mapNotNull { line ->
                Regex("^\\s*([\\p{L}_][\\p{L}\\p{N}_]*)\\s*=").find(line)?.groupValues?.get(1)
            }.toSet()
            var offset = 0
            text.split('\n').forEachIndexed { i, line ->
                val base = offset
                offset += line.length + 1
                fun style(s: SpanStyle, from: Int, to: Int) {
                    if (to > from) addStyle(s, base + from, base + minOf(to, line.length))
                }
                val hash = line.indexOf('#')
                if (hash >= 0) style(SpanStyle(color = c.comment, fontStyle = FontStyle.Italic), hash, line.length)
                val code = if (hash >= 0) line.substring(0, hash) else line
                val tokens = try {
                    Lexer(code, decimalComma).tokens()
                } catch (e: CalcException) {
                    style(SpanStyle(color = c.error), e.pos ?: 0, code.length)
                    return@forEachIndexed
                }
                tokens.forEachIndexed { k, t ->
                    val next = tokens.getOrNull(k + 1)
                    val s = when (t.type) {
                        T.NUM -> SpanStyle(color = c.number)
                        T.REF -> SpanStyle(color = c.ref, fontWeight = FontWeight.SemiBold)
                        T.CUR -> SpanStyle(color = c.currency)
                        T.SYM -> SpanStyle(color = c.operator)
                        T.IDENT -> when {
                            k == 0 && next?.type == T.SYM && next.text == "=" ->
                                SpanStyle(color = c.assign, fontWeight = FontWeight.SemiBold)
                            next?.type == T.SYM && next.text == "(" -> SpanStyle(color = c.function, fontStyle = FontStyle.Italic)
                            t.text in defined -> SpanStyle(color = c.variable)
                            t.text.lowercase() in Parser.CONVERSION_WORDS -> SpanStyle(color = c.operator, fontStyle = FontStyle.Italic)
                            Currencies.resolve(t.text) != null -> SpanStyle(color = c.currency)
                            else -> SpanStyle(color = c.variable)
                        }
                        T.EOF -> null
                    }
                    if (s != null) style(s, t.pos, t.end)
                }
                // Místo chyby: červeně a podtrženě
                results.getOrNull(i)?.statements?.forEach { st ->
                    val p = st.errorPos ?: return@forEach
                    val from = if (p >= code.length) (code.trimEnd().length - 1).coerceAtLeast(0) else p
                    val to = (st.errorEnd ?: (from + 1)).coerceAtLeast(from + 1)
                    style(SpanStyle(color = c.error, textDecoration = TextDecoration.Underline), from, to)
                }
            }
        }
}

/** Barvy zvýraznění podle světlého/tmavého režimu (inspirované editory kódu). */
@androidx.compose.runtime.Composable
fun rememberNoteColors(): NoteColors {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    val dark = isDarkScheme
    return androidx.compose.runtime.remember(cs, dark) {
        NoteColors(
            number = if (dark) Color(0xFFB5CEA8) else Color(0xFF098658),
            variable = if (dark) Color(0xFF9CDCFE) else Color(0xFF001080),
            assign = if (dark) Color(0xFF4FC1FF) else Color(0xFF0070C1),
            function = if (dark) Color(0xFFDCDCAA) else Color(0xFF795E26),
            currency = if (dark) Color(0xFFCE9178) else Color(0xFFA31515),
            ref = if (dark) Color(0xFFC586C0) else Color(0xFFAF00DB),
            operator = cs.onSurfaceVariant,
            comment = if (dark) Color(0xFF6A9955) else Color(0xFF008000),
            error = cs.error,
        )
    }
}
