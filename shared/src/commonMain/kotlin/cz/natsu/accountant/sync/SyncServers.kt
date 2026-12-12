package cz.natsu.accountant.sync

/**
 * Oficiální servery. Seznam je přímo v aplikaci, takže je chráněný jejím podpisem
 * (nikdo ho cestou nepodvrhne). Vlastní server jde zadat vždy.
 */
object SyncServers {
    data class Server(val name: String, val url: String, val note: String)

    val OFFICIAL: List<Server> = listOf(
        Server("Accountant (oficiální)", "https://accountant.natsu.cz", "Server autora aplikace, zdarma. Data jsou šifrovaná, server je nevidí."),
    )

    /** Doplní schéma (https://, v domácí síti http://) a odstraní koncové lomítko. */
    fun normalize(input: String): String {
        val t = input.trim().trimEnd('/')
        if (t.isEmpty() || t.contains("://")) return t
        val host = t.substringBefore('/').substringBefore(':')
        return (if (isLocalHost(host)) "http://" else "https://") + t
    }

    /** Adresa v domácí síti (tam se HTTP toleruje). */
    fun isLocalHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan")) return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 127 || parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31)
    }
}
