package cz.natsu.accountant.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/** Jeden běh synchronizace pro historii na obrazovce stavu. `error` je null, když běh doběhl. */
data class SyncRun(val ts: Long, val durationMs: Long, val error: String?, val report: SyncEngine.Report)

/** Historie posledních běhů v JSON (ukládá se do prefs účtu). */
object SyncHistory {
    const val KEEP = 5

    fun add(json: String?, run: SyncRun, keep: Int = KEEP): String = encode((listOf(run) + decode(json)).take(keep))

    fun encode(runs: List<SyncRun>): String = buildJsonArray {
        for (r in runs) add(buildJsonObject {
            put("ts", r.ts); put("ms", r.durationMs); r.error?.let { put("error", it) }
            with(r.report) {
                put("pulled", pulled); put("pushed", pushed); put("conflicts", conflicts); put("errors", errors); if (merged > 0) put("merged", merged)
                put("filesUp", filesUp); put("filesDown", filesDown)
                put("by", JsonObject(pulledBy.mapValues { JsonPrimitive(it.value) }))
                put("items", buildJsonArray {
                    for (i in pulledItems) add(buildJsonObject { put("c", i.collection); put("u", i.uid); if (i.deleted) put("d", true) })
                })
                if (errorItems.isNotEmpty()) put("errs", buildJsonArray {
                    for (e in errorItems) add(buildJsonObject {
                        put("c", e.collection); put("u", e.uid); put("r", e.reason); e.title?.let { put("t", it) }
                    })
                })
            }
        })
    }.toString()

    fun decode(json: String?): List<SyncRun> = runCatching {
        if (json.isNullOrEmpty()) return emptyList()
        Json.parseToJsonElement(json).jsonArray.map { e ->
            val o = e.jsonObject
            fun i(k: String) = o[k]?.jsonPrimitive?.int ?: 0
            SyncRun(
                o.getValue("ts").jsonPrimitive.long, o["ms"]?.jsonPrimitive?.long ?: 0,
                o["error"]?.jsonPrimitive?.content,
                SyncEngine.Report(
                    pulled = i("pulled"), pushed = i("pushed"), conflicts = i("conflicts"), errors = i("errors"), merged = i("merged"),
                    filesUp = i("filesUp"), filesDown = i("filesDown"),
                    pulledBy = (o["by"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.int } ?: emptyMap(),
                    pulledItems = (o["items"] as? JsonArray)?.map { it.jsonObject }?.map {
                        SyncEngine.SyncItem(it.getValue("c").jsonPrimitive.content, it.getValue("u").jsonPrimitive.content,
                            it["d"]?.jsonPrimitive?.content == "true")
                    } ?: emptyList(),
                    errorItems = (o["errs"] as? JsonArray)?.map { it.jsonObject }?.map {
                        SyncEngine.SyncError(it.getValue("c").jsonPrimitive.content, it.getValue("u").jsonPrimitive.content,
                            it.getValue("r").jsonPrimitive.content, it["t"]?.jsonPrimitive?.content)
                    } ?: emptyList(),
                ),
            )
        }
    }.getOrDefault(emptyList())
}
