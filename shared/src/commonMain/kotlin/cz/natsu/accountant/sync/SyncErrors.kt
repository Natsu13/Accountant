package cz.natsu.accountant.sync

/** Srozumitelný důvod, proč se záznam při synchronizaci nepodařilo zapsat. */
object SyncErrors {
    /** Sloupce z hlášky SQLite („UNIQUE constraint failed: t.a, t.b (code 2067)“) → „a, b“. */
    private fun columns(msg: String): String =
        msg.substringAfter("failed:", "").substringBefore("(").split(',')
            .map { it.trim().substringAfter('.') }.filter { it.isNotEmpty() }.map { NAMES[it] ?: it }.joinToString(", ")

    private val NAMES = mapOf(
        "plannedId" to "plán", "occurrenceDate" to "termín", "alias" to "ID pro výpočty", "title" to "název",
        "name" to "název", "accountId" to "účet", "transactionId" to "pohyb", "personId" to "osoba",
        "categoryId" to "kategorie", "number" to "číslo", "amount" to "částka", "kind" to "typ",
    )

    fun reason(message: String?, type: String? = null): String {
        val m = message.orEmpty()
        return when {
            m.contains("UNIQUE constraint failed") ->
                "záznam se stejným klíčem už v telefonu je" + columns(m).let { if (it.isEmpty()) "" else " ($it)" }
            m.contains("FOREIGN KEY constraint failed") -> "chybí nadřazený záznam (asi smazaný na jiném zařízení)"
            m.contains("NOT NULL constraint failed") -> "chybí povinný údaj" + columns(m).let { if (it.isEmpty()) "" else " ($it)" }
            m.contains("CHECK constraint failed") -> "neplatná hodnota" + columns(m).let { if (it.isEmpty()) "" else " ($it)" }
            type?.contains("Sodium") == true || type?.contains("Crypto") == true || m.contains("decrypt", ignoreCase = true) ||
                m.contains("authentication", ignoreCase = true) -> "nejde rozšifrovat (jiný klíč nebo poškozená data)"
            type?.contains("Serialization") == true || type?.contains("Json") == true -> "neznámý formát dat (novější verze aplikace?)"
            m.isNotBlank() -> m.take(200)
            else -> type ?: "neznámá chyba"
        }
    }
}
