package cz.natsu.accountant.sync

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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64

/** Chyba ze serveru: [code] je strojový kód (`bad_credentials`, `totp_required`, `quota_exceeded`, …). */
class ApiException(val status: Int, val code: String, message: String) : IOException("$status $code: $message")

/** HTTP klient API v1 (server/README.md). Bez závislostí, jen HttpURLConnection. */
class SyncApi(baseUrl: String, private val tokens: () -> String? = { null }) {
    val baseUrl = baseUrl.trimEnd('/')

    init {
        require(isAllowedUrl(this.baseUrl)) { "Server musí používat HTTPS (výjimka jen pro localhost a domácí síť)" }
    }

    companion object {
        private val b64e = Base64.getUrlEncoder().withoutPadding()
        private val b64d = Base64.getUrlDecoder()
        fun b64(data: ByteArray): String = b64e.encodeToString(data)
        fun unb64(text: String): ByteArray = b64d.decode(text)

        /** HTTPS vždy; HTTP jen pro localhost, emulátor (10.0.2.2) a privátní adresy domácí sítě. */
        fun isAllowedUrl(url: String): Boolean {
            val u = runCatching { URI(url) }.getOrNull() ?: return false
            if (u.scheme == "https") return true
            if (u.scheme != "http") return false
            return isLocalHost(u.host ?: return false)
        }

        fun isLocalHost(host: String): Boolean = SyncServers.isLocalHost(host)
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun open(method: String, path: String, auth: Boolean): HttpURLConnection {
        val c = URL(baseUrl + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("Accept", "application/json")
        if (auth) tokens()?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        return c
    }

    private fun read(c: HttpURLConnection): ByteArray {
        val code = c.responseCode
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        if (code >= 400) {
            val o = runCatching { json.parseToJsonElement(body.decodeToString()).jsonObject }.getOrNull()
            throw ApiException(code, o?.get("error")?.jsonPrimitive?.content ?: "http_$code",
                o?.get("message")?.jsonPrimitive?.content ?: "")
        }
        return body
    }

    fun call(method: String, path: String, body: JsonElement? = null, auth: Boolean = true): JsonObject {
        val c = open(method, path, auth)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            }
            val bytes = read(c)
            return if (bytes.isEmpty()) JsonObject(emptyMap()) else json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } finally {
            c.disconnect()
        }
    }

    // ---------- server ----------

    fun info(): JsonObject = call("GET", "/.well-known/accountant", auth = false)

    // ---------- účet ----------

    fun prelogin(email: String) = call("POST", "/v1/auth/prelogin", buildJsonObject { put("email", email) }, auth = false)

    fun register(body: JsonObject) = call("POST", "/v1/auth/register", body, auth = false)

    fun login(email: String, authKey: ByteArray, totp: String?, device: String) = call("POST", "/v1/auth/login", buildJsonObject {
        put("email", email); put("authKey", b64(authKey)); totp?.let { put("totp", it) }; put("device", device)
    }, auth = false)

    fun refresh(refreshToken: String) = call("POST", "/v1/auth/refresh", buildJsonObject { put("refreshToken", refreshToken) }, auth = false)

    fun recover(email: String, recoveryAuth: ByteArray, device: String) = call("POST", "/v1/auth/recover", buildJsonObject {
        put("email", email); put("recoveryAuth", b64(recoveryAuth)); put("device", device)
    }, auth = false)

    fun logout() = call("POST", "/v1/auth/logout")
    fun account() = call("GET", "/v1/account")
    fun sessions() = call("GET", "/v1/account/sessions")
    fun revokeSession(id: Long) = call("DELETE", "/v1/account/sessions/$id")
    fun changePassword(body: JsonObject) = call("PUT", "/v1/account/password", body)
    fun changeRecovery(body: JsonObject) = call("PUT", "/v1/account/recovery", body)
    fun totpSetup() = call("POST", "/v1/account/totp/setup")
    fun totpEnable(code: String) = call("POST", "/v1/account/totp/enable", buildJsonObject { put("code", code) })
    fun totpDisable(code: String) = call("POST", "/v1/account/totp/disable", buildJsonObject { put("code", code) })
    fun deleteAccount(authKey: ByteArray) = call("POST", "/v1/account/delete", buildJsonObject { put("authKey", b64(authKey)) })

    // ---------- synchronizace ----------

    class Change(val collection: String, val uid: String, val seq: Long, val deleted: Boolean, val data: ByteArray?)
    class Changes(val reset: Boolean, val seq: Long, val hasMore: Boolean, val records: List<Change>)
    class PushItem(val collection: String, val uid: String, val baseSeq: Long, val deleted: Boolean, val data: ByteArray?)
    class PushResult(val seq: Long, val accepted: Map<String, Long>, val conflicts: List<Change>)

    private fun change(o: JsonObject) = Change(
        o.getValue("collection").jsonPrimitive.content, o.getValue("uid").jsonPrimitive.content,
        o.getValue("seq").jsonPrimitive.content.toLong(), o["deleted"]?.jsonPrimitive?.content == "true",
        o["data"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.let(::unb64),
    )

    fun changes(vault: String, since: Long, limit: Int = 500): Changes {
        val o = call("GET", "/v1/vaults/$vault/changes?since=$since&limit=$limit")
        return Changes(o["reset"]?.jsonPrimitive?.content == "true", o.getValue("seq").jsonPrimitive.content.toLong(),
            o["hasMore"]?.jsonPrimitive?.content == "true",
            (o["records"] as? JsonArray).orEmpty().map { change(it.jsonObject) })
    }

    fun push(vault: String, items: List<PushItem>): PushResult {
        val body = JsonObject(mapOf("records" to JsonArray(items.map {
            JsonObject(buildMap {
                put("collection", JsonPrimitive(it.collection)); put("uid", JsonPrimitive(it.uid))
                put("baseSeq", JsonPrimitive(it.baseSeq)); put("deleted", JsonPrimitive(it.deleted))
                put("data", it.data?.let { d -> JsonPrimitive(b64(d)) } ?: JsonNull)
            })
        })))
        val o = call("POST", "/v1/vaults/$vault/push", body)
        return PushResult(o.getValue("seq").jsonPrimitive.content.toLong(),
            (o["accepted"] as? JsonArray).orEmpty().associate {
                val a = it.jsonObject
                key(a.getValue("collection").jsonPrimitive.content, a.getValue("uid").jsonPrimitive.content) to
                    a.getValue("seq").jsonPrimitive.content.toLong()
            },
            (o["conflicts"] as? JsonArray).orEmpty().map { change(it.jsonObject) })
    }

    fun key(collection: String, uid: String) = "$collection/$uid"

    // ---------- soubory ----------

    fun listBlobs(vault: String): Set<String> =
        (call("GET", "/v1/vaults/$vault/blobs")["blobs"] as? JsonArray).orEmpty()
            .map { it.jsonObject.getValue("id").jsonPrimitive.content }.toSet()

    fun putBlob(vault: String, id: String, data: ByteArray) {
        val c = open("PUT", "/v1/vaults/$vault/blobs/$id", auth = true)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(data.size)
            c.outputStream.use { it.write(data) }
            read(c)
        } finally {
            c.disconnect()
        }
    }

    fun getBlob(vault: String, id: String): ByteArray {
        val c = open("GET", "/v1/vaults/$vault/blobs/$id", auth = true)
        try { return read(c) } finally { c.disconnect() }
    }

    fun deleteBlob(vault: String, id: String) = call("DELETE", "/v1/vaults/$vault/blobs/$id")

    /** Šifrovaný dokument pro veřejný odkaz; [expires] = unixový čas konce platnosti, null = bez omezení. */
    fun putPublic(vault: String, id: String, data: ByteArray, expires: Long?) {
        val c = open("PUT", "/v1/vaults/$vault/public/$id" + (expires?.let { "?expires=$it" } ?: ""), auth = true)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(data.size)
            c.outputStream.use { it.write(data) }
            read(c)
        } finally {
            c.disconnect()
        }
    }

    fun deletePublic(vault: String, id: String) = call("DELETE", "/v1/vaults/$vault/public/$id")
}
