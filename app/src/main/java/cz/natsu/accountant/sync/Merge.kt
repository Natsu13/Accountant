package cz.natsu.accountant.sync

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * Slučování dvou verzí jednoho záznamu (tohle zařízení × server) proti společnému předkovi.
 * Pole změněné jen na jedné straně se převezme; změněné na obou stranách vyhraje novější úprava.
 */
object Merge {
    class Result(val fields: Map<String, JsonElement>, val conflicts: Set<String>)

    fun fields(
        base: Map<String, JsonElement>?,
        local: Map<String, JsonElement>, localTime: Long,
        remote: Map<String, JsonElement>, remoteTime: Long,
    ): Result {
        val remoteWins = remoteTime > localTime
        if (base == null) return Result(if (remoteWins) remote else local, (local.keys + remote.keys).filter {
            local[it] != remote[it]
        }.toSet())
        val out = LinkedHashMap<String, JsonElement>()
        val conflicts = mutableSetOf<String>()
        for (k in (base.keys + local.keys + remote.keys)) {
            val b = base[k] ?: JsonNull
            val l = local[k] ?: JsonNull
            val r = remote[k] ?: JsonNull
            out[k] = when {
                l == r -> l
                l == b -> r
                r == b -> l
                else -> { conflicts += k; if (remoteWins) r else l }
            }
        }
        return Result(out, conflicts)
    }

    /** Co udělat, když jedna strana záznam smazala a druhá ho upravila: vyhraje novější. */
    fun deleteWins(deleteTime: Long, editTime: Long): Boolean = deleteTime >= editTime
}
