package cz.natsu.accountant.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Přihlášení k serveru na tomto zařízení. Hlavní klíč trezoru a tokeny jsou zašifrované klíčem
 * z Android Keystore (nedá se z telefonu vytáhnout ani přenést zálohou). Soubor `sync_account`
 * je vyloučený ze záloh (res/xml/backup_rules.xml); kdyby se přesto obnovil jinde, nepůjde dešifrovat
 * a aplikace se bude tvářit jako odhlášená.
 */
class SyncAccount(context: Context, prefsName: String = PREFS) {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    companion object {
        const val PREFS = "sync_account"
        private const val KEY_ALIAS = "accountant_sync_v1"
    }

    data class State(
        val server: String,
        val email: String,
        val vault: String,
        val device: String,
        val cursor: Long,
        val lastSync: Long,
        val lastError: String?,
    )

    val isLoggedIn: Boolean get() = prefs.contains("vault") && masterKey() != null

    fun state(): State? {
        if (!prefs.contains("vault")) return null
        return State(
            prefs.getString("server", "")!!, prefs.getString("email", "")!!, prefs.getString("vault", "")!!,
            prefs.getString("device", "")!!, prefs.getLong("cursor", 0), prefs.getLong("lastSync", 0),
            prefs.getString("lastError", null),
        )
    }

    fun save(server: String, email: String, vault: String, device: String, mk: ByteArray, access: String, refresh: String?) {
        prefs.edit()
            .putString("server", server).putString("email", email).putString("vault", vault).putString("device", device)
            .putLong("cursor", 0).putLong("lastSync", 0).remove("lastError")
            .putString("mk", seal(mk)).putString("access", seal(access.encodeToByteArray()))
            .putString("refresh", refresh?.let { seal(it.encodeToByteArray()) })
            .putLong("accessExp", 0)
            .apply()
    }

    fun masterKey(): ByteArray? = prefs.getString("mk", null)?.let(::open)
    fun accessToken(): String? = prefs.getString("access", null)?.let(::open)?.decodeToString()
    fun refreshToken(): String? = prefs.getString("refresh", null)?.let(::open)?.decodeToString()
    fun accessExpires(): Long = prefs.getLong("accessExp", 0)

    fun setTokens(access: String, refresh: String?, expiresInS: Long) {
        prefs.edit().putString("access", seal(access.encodeToByteArray()))
            .apply { if (refresh != null) putString("refresh", seal(refresh.encodeToByteArray())) }
            .putLong("accessExp", System.currentTimeMillis() + (expiresInS - 60) * 1000).apply()
    }

    fun setCursor(seq: Long) = prefs.edit().putLong("cursor", seq).apply()

    fun markSynced(error: String?) {
        prefs.edit().apply {
            if (error == null) putLong("lastSync", System.currentTimeMillis()).remove("lastError") else putString("lastError", error)
        }.apply()
    }

    /** Posledních [SyncHistory.KEEP] běhů synchronizace, nejnovější první. */
    fun history(): List<SyncRun> = SyncHistory.decode(prefs.getString("history", null))

    fun addHistory(run: SyncRun) = prefs.edit().putString("history", SyncHistory.add(prefs.getString("history", null), run)).apply()

    /** Odhlášení: smaže klíče a tokeny, server a e-mail zůstanou pro příští přihlášení. */
    fun clear() {
        val server = lastServer; val email = lastEmail; val synced = syncedVault
        prefs.edit().clear().putString("server", server).putString("email", email).putString("syncedVault", synced).apply()
    }

    /** Trezor, se kterým jsou srovnaná sync metadata v databázi (přežije odhlášení). */
    /** Sloupce tabulek při poslední synchronizaci („tabulka:sloupec“) – podle nich se poznají ty, které přidala aktualizace. */
    var syncedColumns: Set<String>?
        get() = prefs.getString("syncedColumns", null)?.split(',')?.toSet()
        set(v) { prefs.edit().putString("syncedColumns", v?.sorted()?.joinToString(",")).apply() }

    var syncedVault: String?
        get() = prefs.getString("syncedVault", null)
        set(v) { prefs.edit().putString("syncedVault", v).apply() }

    /**
     * Synchronizované tabulky, se kterými se naposledy stahovalo. Starší verze aplikace záznamy neznámých tabulek
     * přeskočí, ale kurzor posune dál; když nová verze tabulky přidá, musí si je jednou stáhnout od začátku.
     */
    var syncedTables: String?
        get() = prefs.getString("syncedTables", null)
        set(v) { prefs.edit().putString("syncedTables", v).apply() }

    /** Jednorázový úklid zdvojených výchozích dat (chyba při připojení čisté instalace) už proběhl. */
    var seedDuplicatesCleaned: Boolean
        get() = prefs.getBoolean("seedDuplicatesCleaned", false)
        set(v) { prefs.edit().putBoolean("seedDuplicatesCleaned", v).apply() }

    val lastServer: String? get() = prefs.getString("server", null)?.takeIf { it.isNotEmpty() }
    val lastEmail: String? get() = prefs.getString("email", null)?.takeIf { it.isNotEmpty() }

    // ---------- Keystore ----------

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun seal(data: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return SyncApi.b64(c.iv + c.doFinal(data))
    }

    private fun open(text: String): ByteArray? = runCatching {
        val raw = SyncApi.unb64(text)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        c.doFinal(raw, 12, raw.size - 12)
    }.getOrNull()
}
