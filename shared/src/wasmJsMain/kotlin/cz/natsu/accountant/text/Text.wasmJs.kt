package cz.natsu.accountant.text

private fun jsNfd(s: String): String = js("s.normalize('NFD')")
actual fun nfd(s: String): String = jsNfd(s)
