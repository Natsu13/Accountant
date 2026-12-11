package cz.natsu.accountant.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64

class ApiException(val status: Int, val code: String, message: String) : Exception(message.ifBlank { code })

val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

/** Klient API serveru (stejné API jako aplikace, viz app/.../sync/SyncApi.kt). */
class WebApi(val baseUrl: String, private val tokens: Tokens?) {
    /** Přístupové tokeny; při 401 se jednou obnoví přes refresh. */
    class Tokens(var access: String, var refresh: String, val onChange: (Tokens) -> Unit)

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun call(method: String, path: String, body: JsonElement? = null, auth: Boolean = true): JsonObject {
        val r = raw(method, path, body?.toString(), null, auth)
        return if (r.body.isEmpty()) JsonObject(emptyMap()) else json.parseToJsonElement(r.body.decodeToString()).jsonObject
    }

    private suspend fun raw(method: String, path: String, text: String?, bytes: ByteArray?, auth: Boolean, retry: Boolean = true): HttpResponse {
        val h = HashMap<String, String>()
        h["Accept"] = "application/json"
        if (text != null) h["Content-Type"] = "application/json"
        if (bytes != null) h["Content-Type"] = "application/octet-stream"
        if (auth) tokens?.let { h["Authorization"] = "Bearer ${it.access}" }
        val r = httpRequest(baseUrl + path, method, h, text, bytes)
        if (r.status == 401 && auth && retry && tokens != null && refresh()) return raw(method, path, text, bytes, auth, retry = false)
        if (r.status >= 400) {
            val o = runCatching { json.parseToJsonElement(r.body.decodeToString()).jsonObject }.getOrNull()
            throw ApiException(r.status, o?.get("error")?.jsonPrimitive?.content ?: "http_${r.status}",
                o?.get("message")?.jsonPrimitive?.content ?: "")
        }
        return r
    }

    private suspend fun refresh(): Boolean {
        val t = tokens ?: return false
        return try {
            val o = call("POST", "/v1/auth/refresh", buildJsonObject { put("refreshToken", t.refresh) }, auth = false)
            t.access = o.s("accessToken")
            o["refreshToken"]?.jsonPrimitive?.content?.let { t.refresh = it }
            t.onChange(t)
            true
        } catch (e: ApiException) {
            false
        }
    }

    suspend fun info() = call("GET", "/.well-known/accountant", auth = false)
    suspend fun prelogin(email: String) = call("POST", "/v1/auth/prelogin", buildJsonObject { put("email", email) }, auth = false)
    suspend fun login(email: String, authKey: ByteArray, totp: String?, device: String) = call("POST", "/v1/auth/login", buildJsonObject {
        put("email", email); put("authKey", b64.encode(authKey)); totp?.let { put("totp", it) }; put("device", device)
    }, auth = false)
    suspend fun logout() = call("POST", "/v1/auth/logout")

    class Change(val collection: String, val uid: String, val seq: Long, val deleted: Boolean, val data: ByteArray?)
    class Changes(val reset: Boolean, val seq: Long, val hasMore: Boolean, val records: List<Change>)
    class PushItem(val collection: String, val uid: String, val baseSeq: Long, val deleted: Boolean, val data: ByteArray?)
    class PushResult(val accepted: Map<String, Long>, val conflicts: List<Change>)

    private fun change(o: JsonObject) = Change(
        o.s("collection"), o.s("uid"), o.s("seq").toLong(), o["deleted"]?.jsonPrimitive?.content == "true",
        o["data"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.let { b64.decode(it) },
    )

    suspend fun changes(vault: String, since: Long, limit: Int = 500): Changes {
        val o = call("GET", "/v1/vaults/$vault/changes?since=$since&limit=$limit")
        return Changes(o["reset"]?.jsonPrimitive?.content == "true", o.s("seq").toLong(),
            o["hasMore"]?.jsonPrimitive?.content == "true", (o["records"] as? JsonArray).orEmpty().map { change(it.jsonObject) })
    }

    suspend fun push(vault: String, items: List<PushItem>): PushResult {
        val body = JsonObject(mapOf("records" to JsonArray(items.map {
            JsonObject(mapOf(
                "collection" to JsonPrimitive(it.collection), "uid" to JsonPrimitive(it.uid),
                "baseSeq" to JsonPrimitive(it.baseSeq), "deleted" to JsonPrimitive(it.deleted),
                "data" to (it.data?.let { d -> JsonPrimitive(b64.encode(d)) } ?: JsonNull),
            ))
        })))
        val o = call("POST", "/v1/vaults/$vault/push", body)
        return PushResult(
            (o["accepted"] as? JsonArray).orEmpty().associate { val a = it.jsonObject; key(a.s("collection"), a.s("uid")) to a.s("seq").toLong() },
            (o["conflicts"] as? JsonArray).orEmpty().map { change(it.jsonObject) },
        )
    }

    suspend fun putBlob(vault: String, id: String, data: ByteArray) { raw("PUT", "/v1/vaults/$vault/blobs/$id", null, data, true) }

    suspend fun getBlob(vault: String, id: String): ByteArray = raw("GET", "/v1/vaults/$vault/blobs/$id", null, null, true).body

    companion object {
        fun key(collection: String, uid: String) = "$collection/$uid"
    }
}

fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
