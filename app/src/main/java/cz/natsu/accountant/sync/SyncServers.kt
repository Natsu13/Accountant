package cz.natsu.accountant.sync

/**
 * Oficiální servery. Seznam je přímo v aplikaci, takže je chráněný jejím podpisem
 * (nikdo ho cestou nepodvrhne). Vlastní server jde zadat vždy.
 */
object SyncServers {
    data class Server(val name: String, val url: String, val note: String)

    val OFFICIAL: List<Server> = emptyList()

    /** Doplní schéma (https://, v domácí síti http://) a odstraní koncové lomítko. */
    fun normalize(input: String): String {
        val t = input.trim().trimEnd('/')
        if (t.isEmpty() || t.contains("://")) return t
        val host = t.substringBefore('/').substringBefore(':')
        return (if (SyncApi.isLocalHost(host)) "http://" else "https://") + t
    }
}
