package cz.natsu.accountant.data

/** Malý čtecí XML parser pro faktury (společný pro Android i web). Jmenné prostory se zahodí, DTD ani vlastní entity nepodporuje. */
class XmlNode(val name: String, val attrs: Map<String, String>) {
    val children = ArrayList<XmlNode>()
    internal val content = StringBuilder()
    val text: String get() = content.toString().trim()

    /** Jméno bez oddělovačů a velikosti písmen: „client-name“, „client_name“ i „ClientName“ jsou stejné. */
    val key: String = norm(name)

    fun child(name: String): XmlNode? = norm(name).let { k -> children.firstOrNull { it.key == k } }
    fun all(name: String): List<XmlNode> = norm(name).let { k -> children.filter { it.key == k } }
    /** Text na cestě „A/B/C“; prázdné, když něco chybí. */
    fun at(path: String): String = node(path)?.text.orEmpty()
    fun node(path: String): XmlNode? = path.split('/').fold(this as XmlNode?) { n, p -> n?.child(p) }

    companion object {
        fun norm(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()
    }
}

object Xml {
    private const val MAX_DEPTH = 100

    fun parse(src: String): XmlNode {
        var i = 0
        val stack = ArrayList<XmlNode>()
        var root: XmlNode? = null
        fun fail(): Nothing = throw IllegalArgumentException("Soubor není platné XML")
        fun skipTo(end: String) { val e = src.indexOf(end, i); if (e < 0) fail(); i = e + end.length }
        while (i < src.length) {
            val lt = src.indexOf('<', i)
            if (lt < 0) break
            stack.lastOrNull()?.content?.append(unescape(src.substring(i, lt)))
            i = lt
            when {
                src.startsWith("<!--", i) -> skipTo("-->")
                src.startsWith("<![CDATA[", i) -> { val from = i + 9; skipTo("]]>"); stack.lastOrNull()?.content?.append(src, from, i - 3) }
                src.startsWith("<?", i) -> skipTo("?>")
                src.startsWith("<!", i) -> skipTo(">")
                src.startsWith("</", i) -> {
                    val from = i + 2; skipTo(">")
                    val n = stack.removeLastOrNull() ?: fail()
                    if (n.name != local(src.substring(from, i - 1).trim())) fail()
                }
                else -> {
                    // konec značky mimo uvozovky
                    var e = i + 1; var q = ' '
                    while (e < src.length && (q != ' ' || src[e] != '>')) {
                        val c = src[e]
                        if (q == ' ') { if (c == '"' || c == '\'') q = c } else if (c == q) q = ' '
                        e++
                    }
                    if (e >= src.length) fail()
                    val closed = src[e - 1] == '/'
                    val body = src.substring(i + 1, if (closed) e - 1 else e)
                    val nameEnd = body.indexOfFirst { it.isWhitespace() }.let { if (it < 0) body.length else it }
                    if (nameEnd == 0) fail()
                    val attrs = ATTR.findAll(body.substring(nameEnd)).associate { m -> m.groupValues[1] to unescape(m.groupValues[2].drop(1).dropLast(1)) }
                    val node = XmlNode(local(body.substring(0, nameEnd)), attrs)
                    if (stack.isEmpty()) { if (root != null) fail(); root = node } else stack.last().children += node
                    if (!closed) { stack += node; if (stack.size > MAX_DEPTH) fail() }
                    i = e + 1
                }
            }
        }
        if (stack.isNotEmpty()) fail()
        return root ?: fail()
    }

    private val ATTR = Regex("([^\\s=]+)\\s*=\\s*(\"[^\"]*\"|'[^']*')")
    private val ENTITY = Regex("&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|amp|lt|gt|quot|apos);")
    private fun local(s: String) = s.substringAfter(':')

    private fun unescape(s: String): String = if ('&' !in s) s else ENTITY.replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> {
                val c = if (e[1] == 'x') e.drop(2).toInt(16) else e.drop(1).toInt()
                when {
                    c < 0x10000 -> c.toChar().toString()
                    c <= 0x10FFFF -> charArrayOf(((c - 0x10000 shr 10) + 0xD800).toChar(), ((c - 0x10000 and 0x3FF) + 0xDC00).toChar()).concatToString()
                    else -> ""
                }
            }
        }
    }
}
