package cz.natsu.accountant.data

/**
 * Malý Mustache renderer pro šablony faktur (bez závislostí, běží v aplikaci i na webu).
 * Umí: `{{x}}` (escapované), `{{{x}}}` a `{{& x}}` (bez escapování), sekce `{{#x}}…{{/x}}`
 * (seznam = opakování, mapa = nový kontext, pravda = jednou), invertované `{{^x}}…{{/x}}`,
 * komentáře `{{! …}}`, tečkové názvy `a.b.c` a `{{.}}`. Partials a změna oddělovačů nejsou.
 */
object Mustache {
    class TemplateError(message: String) : Exception(message)

    private sealed interface Node
    private class Text(val s: String) : Node
    private class Var(val name: String, val escape: Boolean) : Node
    private class Section(val name: String, val inverted: Boolean, val children: List<Node>) : Node

    fun render(template: String, data: Any?): String {
        val sb = StringBuilder()
        renderNodes(parse(template), listOf(data), sb)
        return sb.toString()
    }

    /** Zkontroluje syntaxi šablony; vrací popis chyby, nebo null. */
    fun validate(template: String): String? = try { parse(template); null } catch (e: TemplateError) { e.message }

    private fun parse(t: String): List<Node> {
        val stack = ArrayList<Pair<String?, MutableList<Node>>>().apply { add(null to ArrayList()) }
        val inverted = ArrayList<Boolean>()
        var i = 0
        while (i < t.length) {
            val open = t.indexOf("{{", i)
            if (open < 0) { stack.last().second += Text(t.substring(i)); break }
            if (open > i) stack.last().second += Text(t.substring(i, open))
            val triple = t.startsWith("{{{", open)
            val close = t.indexOf(if (triple) "}}}" else "}}", open + 2)
            if (close < 0) throw TemplateError("Neuzavřená značka na pozici $open")
            val raw = t.substring(open + (if (triple) 3 else 2), close).trim()
            i = close + if (triple) 3 else 2
            if (triple) { stack.last().second += Var(raw, false); continue }
            val sigil = raw.firstOrNull()
            val name = raw.drop(1).trim()
            when (sigil) {
                '!' -> {}
                '&' -> stack.last().second += Var(name, false)
                '#', '^' -> { stack += name to ArrayList(); inverted += sigil == '^' }
                '/' -> {
                    val (openName, children) = stack.removeLastOrNull()?.takeIf { stack.isNotEmpty() && it.first != null }
                        ?: throw TemplateError("Nečekané {{/$name}}")
                    if (openName != name) throw TemplateError("Sekce {{#$openName}} končí {{/$name}}")
                    stack.last().second += Section(name, inverted.removeAt(inverted.lastIndex), children)
                }
                null -> throw TemplateError("Prázdná značka {{}}")
                else -> stack.last().second += Var(raw, true)
            }
        }
        if (stack.size > 1) throw TemplateError("Neuzavřená sekce {{#${stack.last().first}}}")
        return stack.single().second
    }

    private fun lookup(name: String, ctx: List<Any?>): Any? {
        if (name == ".") return ctx.last()
        val parts = name.split('.')
        for (frame in ctx.asReversed()) {
            if (frame is Map<*, *> && frame.containsKey(parts[0])) {
                var v: Any? = frame[parts[0]]
                for (p in parts.drop(1)) v = (v as? Map<*, *>)?.get(p)
                return v
            }
        }
        return null
    }

    private fun truthy(v: Any?): Boolean = when (v) {
        null, false -> false
        is String -> v.isNotEmpty()
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> true
        is Number -> v.toDouble() != 0.0
        else -> true
    }

    private fun renderNodes(nodes: List<Node>, ctx: List<Any?>, sb: StringBuilder) {
        for (n in nodes) when (n) {
            is Text -> sb.append(n.s)
            is Var -> lookup(n.name, ctx)?.let { v -> val s = v.toString(); sb.append(if (n.escape) escape(s) else s) }
            is Section -> {
                val v = lookup(n.name, ctx)
                if (n.inverted) { if (!truthy(v)) renderNodes(n.children, ctx, sb) }
                else if (truthy(v)) when (v) {
                    is Collection<*> -> v.forEach { renderNodes(n.children, ctx + listOf(it), sb) }
                    is Map<*, *> -> renderNodes(n.children, ctx + listOf(v), sb)
                    else -> renderNodes(n.children, ctx, sb)
                }
            }
        }
    }

    fun escape(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&#39;")
            else -> append(c)
        }
    }
}
