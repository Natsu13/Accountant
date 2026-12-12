package cz.natsu.accountant.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import cz.natsu.accountant.calc.LineResult
import cz.natsu.accountant.calc.NoteSyntax
import cz.natsu.accountant.calc.SyntaxKind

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
            for (sp in NoteSyntax.spans(text, decimalComma)) {
                val st = when (sp.kind) {
                    SyntaxKind.NUMBER -> SpanStyle(color = c.number)
                    SyntaxKind.REF -> SpanStyle(color = c.ref, fontWeight = FontWeight.SemiBold)
                    SyntaxKind.CURRENCY -> SpanStyle(color = c.currency)
                    SyntaxKind.OPERATOR -> SpanStyle(color = c.operator)
                    SyntaxKind.ASSIGN -> SpanStyle(color = c.assign, fontWeight = FontWeight.SemiBold)
                    SyntaxKind.FUNCTION -> SpanStyle(color = c.function, fontStyle = FontStyle.Italic)
                    SyntaxKind.VARIABLE -> SpanStyle(color = c.variable)
                    SyntaxKind.KEYWORD -> SpanStyle(color = c.operator, fontStyle = FontStyle.Italic)
                    SyntaxKind.COMMENT -> SpanStyle(color = c.comment, fontStyle = FontStyle.Italic)
                    SyntaxKind.ERROR -> SpanStyle(color = c.error)
                }
                addStyle(st, sp.start, sp.end)
            }
            var offset = 0
            text.split("\n").forEachIndexed { i, line ->
                val base = offset
                offset += line.length + 1
                fun style(s: SpanStyle, from: Int, to: Int) {
                    if (to > from) addStyle(s, base + from, base + minOf(to, line.length))
                }
                val hash = line.indexOf('#')
                val code = if (hash >= 0) line.substring(0, hash) else line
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
