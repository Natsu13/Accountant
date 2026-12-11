package cz.natsu.accountant.text

actual fun nfd(s: String): String = s.asDynamic().normalize("NFD") as String
