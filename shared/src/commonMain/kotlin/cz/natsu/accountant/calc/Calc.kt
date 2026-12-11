package cz.natsu.accountant.calc

data class StatementResult(
    val name: String?, val value: Value?, val error: String?,
    /** Místo chyby v řádku (pokud jde určit). */
    val errorPos: Int? = null, val errorEnd: Int? = null,
)

data class LineResult(val statements: List<StatementResult>)

object Calc {
    /** Vyhodnotí poznámku řádek po řádku; proměnné platí pro následující řádky. */
    fun evaluateDocument(text: String, ctx: CalcContext): List<LineResult> {
        val ev = Evaluator(ctx)
        return text.split('\n').map { evaluateLine(it, ev, ctx) }
    }

    private fun evaluateLine(line: String, ev: Evaluator, ctx: CalcContext): LineResult {
        val tokens = try {
            Lexer(line, ctx.decimalComma).tokens()
        } catch (e: CalcException) {
            return LineResult(listOf(StatementResult(null, null, e.message, e.pos, e.end)))
        }
        if (tokens.size == 1) return LineResult(emptyList())
        val parser = Parser(tokens) { ev.vars.containsKey(it) }
        val results = mutableListOf<StatementResult>()
        while (true) {
            try {
                val st = parser.parseStatement()
                val more = parser.endStatement()
                val v = ev.eval(st.expr)
                if (st.name != null) ev.vars[st.name] = v
                results += StatementResult(st.name, v, null)
                if (!more) break
            } catch (e: CalcException) {
                results += StatementResult(null, null, e.message, e.pos, e.end)
                if (!parser.skipStatement()) break
            }
        }
        return LineResult(results)
    }

    /** Jeden výraz (pole pro částku). Prázdný text = null. Chyba = CalcException. */
    fun evaluateExpression(text: String, ctx: CalcContext): Value? {
        val tokens = Lexer(text, ctx.decimalComma).tokens()
        if (tokens.size == 1) return null
        val parser = Parser(tokens) { false }
        val expr = parser.parseExpr()
        if (!parser.atEnd()) throw CalcException("Výraz má navíc text")
        return Evaluator(ctx).eval(expr)
    }
}
