package cz.natsu.accountant.sync.crypto

import kotlinx.coroutines.await
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array
import kotlin.js.Promise

@JsModule("libsodium-wrappers-sumo")
@JsNonModule
private external val sodiumModule: dynamic

private val S: dynamic get() = sodiumModule.default ?: sodiumModule

private fun ByteArray.u8(): Uint8Array { val i = unsafeCast<Int8Array>(); return Uint8Array(i.buffer, i.byteOffset, i.length) }
private fun bytes(x: dynamic): ByteArray { val u = x.unsafeCast<Uint8Array>(); return Int8Array(u.buffer, u.byteOffset, u.length).unsafeCast<ByteArray>().copyOf() }

/** libsodium.js (stejná knihovna jako webová verze); výsledky ověřují testovací vektory. */
internal actual object Sodium {
    actual suspend fun init() { (S.ready as Promise<Any?>).await() }
    actual fun randomBytes(n: Int): ByteArray = bytes(S.randombytes_buf(n))
    actual fun pwhash(outLen: Int, password: ByteArray, salt: ByteArray, ops: Long, mem: Int): ByteArray? = try {
        bytes(S.crypto_pwhash(outLen, password.u8(), salt.u8(), ops.toDouble(), mem, S.crypto_pwhash_ALG_ARGON2ID13))
    } catch (e: Throwable) { null }
    actual fun sha256(data: ByteArray): ByteArray = bytes(S.crypto_hash_sha256(data.u8()))
    actual fun kdfDerive(id: Int, len: Int, ctx: String, key: ByteArray): ByteArray = bytes(S.crypto_kdf_derive_from_key(len, id, ctx, key.u8()))
    actual fun aeadEncrypt(msg: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray =
        bytes(S.crypto_aead_xchacha20poly1305_ietf_encrypt(msg.u8(), ad.u8(), null, nonce.u8(), key.u8()))
    actual fun aeadDecrypt(ct: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray = try {
        bytes(S.crypto_aead_xchacha20poly1305_ietf_decrypt(null, ct.u8(), ad.u8(), nonce.u8(), key.u8()))
    } catch (e: Throwable) { throw CryptoException("decrypt failed") }
    actual fun genericHash(msg: ByteArray, outLen: Int, key: ByteArray?): ByteArray = bytes(S.crypto_generichash(outLen, msg.u8(), key?.u8()))
    actual fun streamInitPush(key: ByteArray): Pair<Any, ByteArray> {
        val r = S.crypto_secretstream_xchacha20poly1305_init_push(key.u8())
        return (r.state as Any) to bytes(r.header)
    }
    actual fun streamPush(state: Any, msg: ByteArray, ad: ByteArray, tag: Int): ByteArray =
        bytes(S.crypto_secretstream_xchacha20poly1305_push(state, msg.u8(), ad.u8(), tag))
    actual fun streamInitPull(key: ByteArray, header: ByteArray): Any = try {
        S.crypto_secretstream_xchacha20poly1305_init_pull(header.u8(), key.u8()) as Any
    } catch (e: Throwable) { throw CryptoException("decrypt failed") }
    actual fun streamPull(state: Any, c: ByteArray, ad: ByteArray): Pair<ByteArray, Int> {
        val r = try { S.crypto_secretstream_xchacha20poly1305_pull(state, c.u8(), ad.u8()) } catch (e: Throwable) { false }
        if (r == false || r == null) throw CryptoException("decrypt failed")
        return bytes(r.message) to (r.tag as Int)
    }
    actual fun nfc(s: String): String = s.asDynamic().normalize("NFC") as String
}
