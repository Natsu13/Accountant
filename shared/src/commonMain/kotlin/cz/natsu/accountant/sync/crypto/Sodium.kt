package cz.natsu.accountant.sync.crypto

/**
 * Primitiva libsodium, která potřebuje [CryptoV1]. Android: libsodium přes ionspin + JNA, web: libsodium.js.
 * Stav secretstreamu je neprůhledný objekt platformy.
 */
internal expect object Sodium {
    suspend fun init()
    fun randomBytes(n: Int): ByteArray
    /** Argon2id13; null = selhalo (např. málo paměti). */
    fun pwhash(outLen: Int, password: ByteArray, salt: ByteArray, ops: Long, mem: Int): ByteArray?
    fun sha256(data: ByteArray): ByteArray
    fun kdfDerive(id: Int, len: Int, ctx: String, key: ByteArray): ByteArray
    fun aeadEncrypt(msg: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray
    /** Vyhodí výjimku, když ověření selže. */
    fun aeadDecrypt(ct: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray
    fun genericHash(msg: ByteArray, outLen: Int, key: ByteArray?): ByteArray
    fun streamInitPush(key: ByteArray): Pair<Any, ByteArray>
    fun streamPush(state: Any, msg: ByteArray, ad: ByteArray, tag: Int): ByteArray
    fun streamInitPull(key: ByteArray, header: ByteArray): Any
    /** (otevřený text, tag); vyhodí výjimku, když blok nesedí. */
    fun streamPull(state: Any, c: ByteArray, ad: ByteArray): Pair<ByteArray, Int>
    /** Unicode NFC (heslo musí mít na všech platformách stejné bajty). */
    fun nfc(s: String): String
}
