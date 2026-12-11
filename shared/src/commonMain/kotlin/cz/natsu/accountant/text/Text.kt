package cz.natsu.accountant.text

/** Unicode NFD (rozložené znaky; diakritika jako samostatné \p{Mn}). */
expect fun nfd(s: String): String

/** Text bez diakritiky („Žluťoučký“ → „Zlutoucky“). */
fun stripDiacritics(s: String): String = nfd(s).replace(Regex("\\p{Mn}+"), "")
