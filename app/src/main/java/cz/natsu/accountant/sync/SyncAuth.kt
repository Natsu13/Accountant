package cz.natsu.accountant.sync

import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Registrace, přihlášení a obnova účtu. Heslo ani hlavní klíč nikdy neopustí zařízení:
 * serveru jde jen authKey (odvozený z hesla) a zašifrované obaly klíče.
 */
class SyncAuth(private val account: SyncAccount, private val apiFactory: (String) -> SyncApi = { SyncApi(it) }) {

    /** Výsledek registrace: klíč pro obnovení, který musí uživatel uložit (server ho nezná). */
    class Registered(val recoveryKey: ByteArray) {
        val text get() = CryptoV1.recoveryEncode(recoveryKey)
        val qr get() = CryptoV1.recoveryQr(recoveryKey)
    }

    private fun kdfJson(salt: ByteArray, ops: Long, mem: Int) = buildJsonObject {
        put("alg", "argon2id13"); put("ops", ops); put("mem", mem); put("salt", SyncApi.b64(salt))
    }

    suspend fun register(server: String, email: String, password: String, device: String, invite: String? = null): Registered =
        withContext(Dispatchers.Default) {
            CryptoV1.init()
            val api = apiFactory(server)
            val salt = CryptoV1.randomBytes(16)
            val keys = CryptoV1.derivePassword(password, salt)
            val mk = CryptoV1.randomBytes(32)
            val rk = CryptoV1.randomBytes(32)
            val vault = UUID.randomUUID().toString()
            val body = buildJsonObject {
                put("email", email.trim()); put("authKey", SyncApi.b64(keys.authKey))
                put("kdf", kdfJson(salt, CryptoV1.OPS_DEFAULT, CryptoV1.MEM_DEFAULT))
                put("vaultId", vault)
                put("wrapPassword", SyncApi.b64(CryptoV1.wrapKey(keys.kek, mk, "password", vault)))
                put("wrapRecovery", SyncApi.b64(CryptoV1.wrapKey(rk, mk, "recovery", vault)))
                put("recoveryAuth", SyncApi.b64(CryptoV1.recoveryAuth(rk)))
                invite?.takeIf { it.isNotBlank() }?.let { put("invite", it.trim()) }
                put("device", device)
            }
            val res = withContext(Dispatchers.IO) { api.register(body) }
            saveSession(server, email, device, vault, mk, res)
            Registered(rk)
        }

    /** Přihlášení na dalším zařízení. Při zapnutém 2FA bez kódu vyhodí ApiException("totp_required"). */
    suspend fun login(server: String, email: String, password: String, device: String, totp: String? = null) =
        withContext(Dispatchers.Default) {
            CryptoV1.init()
            val api = apiFactory(server)
            val kdf = withContext(Dispatchers.IO) { api.prelogin(email.trim()) }.getValue("kdf").jsonObject
            val keys = CryptoV1.derivePassword(password, SyncApi.unb64(kdf.s("salt")), kdf.s("ops").toLong(), kdf.s("mem").toInt())
            val res = withContext(Dispatchers.IO) { api.login(email.trim(), keys.authKey, totp, device) }
            val v = (res.getValue("vaults") as JsonArray).first().jsonObject
            val vault = v.s("id")
            val mk = CryptoV1.unwrapKey(keys.kek, SyncApi.unb64(v.s("wrapPassword")), "password", vault)
            saveSession(server, email, device, vault, mk, res)
        }

    /**
     * Zapomenuté heslo: klíčem pro obnovení se odemkne hlavní klíč, nastaví se nové heslo
     * a hned se přihlásí. Data na serveru zůstanou, protože hlavní klíč se nemění.
     */
    suspend fun recover(server: String, email: String, recoveryKey: String, newPassword: String, device: String) =
        withContext(Dispatchers.Default) {
            CryptoV1.init()
            val rk = CryptoV1.recoveryDecode(recoveryKey)
            val res = withContext(Dispatchers.IO) { apiFactory(server).recover(email.trim(), CryptoV1.recoveryAuth(rk), device) }
            val token = res.s("accessToken")
            val salt = CryptoV1.randomBytes(16)
            val keys = CryptoV1.derivePassword(newPassword, salt)
            val wraps = buildJsonArray {
                for (v in res.getValue("vaults") as JsonArray) {
                    val o = v.jsonObject
                    val id = o.s("id")
                    val w = o["wrapRecovery"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
                        ?: throw ApiException(400, "no_recovery", "trezor nemá klíč pro obnovení")
                    val mk = CryptoV1.unwrapKey(rk, SyncApi.unb64(w), "recovery", id)
                    add(buildJsonObject { put("vaultId", id); put("wrap", SyncApi.b64(CryptoV1.wrapKey(keys.kek, mk, "password", id))) })
                }
            }
            val body = buildJsonObject {
                put("authKey", SyncApi.b64(keys.authKey))
                put("kdf", kdfJson(salt, CryptoV1.OPS_DEFAULT, CryptoV1.MEM_DEFAULT))
                put("wraps", wraps)
            }
            withContext(Dispatchers.IO) { SyncApi(server.trimEnd('/')) { token }.changePassword(body) }
            login(server, email, newPassword, device)
        }

    private fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content

    private fun saveSession(server: String, email: String, device: String, vault: String, mk: ByteArray, res: JsonObject) {
        account.save(server.trimEnd('/'), email.trim(), vault, device, mk, res.s("accessToken"), res["refreshToken"]?.jsonPrimitive?.content)
        account.setTokens(res.s("accessToken"), null, res.s("expiresIn").toLong())
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val st = account.state()
        if (st != null) runCatching { SyncApi(st.server) { account.accessToken() }.logout() }
        account.clear()
    }
}
