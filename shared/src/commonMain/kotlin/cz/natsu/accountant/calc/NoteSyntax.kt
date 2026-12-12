package cz.natsu.accountant.calc

/** Druh úseku textu poznámky pro obarvení (aplikace i web). */
enum class SyntaxKind { NUMBER, VARIABLE, ASSIGN, FUNCTION, CURRENCY, REF, OPERATOR, KEYWORD, COMMENT, ERROR }

/** Úsek [start, end) v celém textu poznámky. */
data class SyntaxSpan(val start: Int, val end: Int, val kind: SyntaxKind)

object NoteSyntax {
    /** Funkce kalkulačky (Evaluator) pro napovídání. */
    val FUNCTIONS = listOf("round", "zaokrouhli", "floor", "ceil", "abs", "min", "max", "pracovni_dny", "dny_v_mesici", "den", "mesic", "rok")

    /** Proměnné definované v poznámce („název = …“ na začátku řádku). */
    fun defined(text: String): List<String> = text.split('\n').mapNotNull { line ->
        Regex("""^\s*([\p{L}_][\p{L}\p{N}_]*)\s*=""").find(line)?.groupValues?.get(1)
    }.distinct()

    /** Obarvení celé poznámky. Chyba lexeru označí zbytek řádku; chyby výpočtu (podtržení) přidává volající podle výsledků. */
    fun spans(text: String, decimalComma: Boolean): List<SyntaxSpan> {
        val out = mutableListOf<SyntaxSpan>()
        val defined = defined(text).toSet()
        var offset = 0
        for (line in text.split('\n')) {
            val base = offset
            offset += line.length + 1
            fun add(kind: SyntaxKind, from: Int, to: Int) { if (to > from) out += SyntaxSpan(base + from, base + minOf(to, line.length), kind) }
            val hash = line.indexOf('#')
            if (hash >= 0) add(SyntaxKind.COMMENT, hash, line.length)
            val code = if (hash >= 0) line.substring(0, hash) else line
            val tokens = try { Lexer(code, decimalComma).tokens() } catch (e: CalcException) {
                add(SyntaxKind.ERROR, e.pos ?: 0, code.length)
                continue
            }
            tokens.forEachIndexed { k, t ->
                val next = tokens.getOrNull(k + 1)
                val kind = when (t.type) {
                    T.NUM -> SyntaxKind.NUMBER
                    T.REF -> SyntaxKind.REF
                    T.CUR -> SyntaxKind.CURRENCY
                    T.SYM -> SyntaxKind.OPERATOR
                    T.IDENT -> when {
                        k == 0 && next?.type == T.SYM && next.text == "=" -> SyntaxKind.ASSIGN
                        next?.type == T.SYM && next.text == "(" -> SyntaxKind.FUNCTION
                        t.text in defined -> SyntaxKind.VARIABLE
                        t.text.lowercase() in Parser.CONVERSION_WORDS -> SyntaxKind.KEYWORD
                        Currencies.resolve(t.text) != null -> SyntaxKind.CURRENCY
                        else -> SyntaxKind.VARIABLE
                    }
                    T.EOF -> null
                }
                if (kind != null) add(kind, t.pos, t.end)
            }
        }
        return out
    }
}
