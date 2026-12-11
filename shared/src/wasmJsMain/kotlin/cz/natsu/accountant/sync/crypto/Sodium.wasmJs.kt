package cz.natsu.accountant.sync.crypto

import kotlinx.coroutines.await
import kotlin.js.Promise

// ---------- převod bajtů (Kotlin ByteArray ↔ JS Uint8Array) ----------

private fun u8New(n: Int): JsAny = js("new Uint8Array(n)")
private fun u8Len(a: JsAny): Int = js("a.length")
private fun u8Get(a: JsAny, i: Int): Byte = js("(a[i] << 24) >> 24")
private fun u8Set(a: JsAny, i: Int, v: Byte): Unit = js("{ a[i] = v & 255; }")

private fun ByteArray.js(): JsAny = u8New(size).also { a -> for (i in indices) u8Set(a, i, this[i]) }
private fun JsAny.bytes(): ByteArray = ByteArray(u8Len(this)) { u8Get(this, it) }

// ---------- volání libsodium.js ----------

private fun ready(s: JsAny): Promise<JsAny?> = js("s.ready")
private fun randombytes(s: JsAny, n: Int): JsAny = js("s.randombytes_buf(n)")
private fun pwhashJs(s: JsAny, len: Int, pw: JsAny, salt: JsAny, ops: Double, mem: Double): JsAny? =
    js("(function(){ try { return s.crypto_pwhash(len, pw, salt, ops, mem, s.crypto_pwhash_ALG_ARGON2ID13); } catch (e) { return null; } })()")
private fun sha256Js(s: JsAny, d: JsAny): JsAny = js("s.crypto_hash_sha256(d)")
private fun kdfJs(s: JsAny, len: Int, id: Int, ctx: String, key: JsAny): JsAny = js("s.crypto_kdf_derive_from_key(len, id, ctx, key)")
private fun aeadEncJs(s: JsAny, m: JsAny, ad: JsAny, n: JsAny, k: JsAny): JsAny =
    js("s.crypto_aead_xchacha20poly1305_ietf_encrypt(m, ad, null, n, k)")
private fun aeadDecJs(s: JsAny, c: JsAny, ad: JsAny, n: JsAny, k: JsAny): JsAny? =
    js("(function(){ try { return s.crypto_aead_xchacha20poly1305_ietf_decrypt(null, c, ad, n, k); } catch (e) { return null; } })()")
private fun ghJs(s: JsAny, len: Int, m: JsAny, k: JsAny?): JsAny = js("s.crypto_generichash(len, m, k)")
private fun ssInitPushJs(s: JsAny, k: JsAny): JsAny = js("s.crypto_secretstream_xchacha20poly1305_init_push(k)")
private fun ssState(r: JsAny): JsAny = js("r.state")
private fun ssHeader(r: JsAny): JsAny = js("r.header")
private fun ssPushJs(s: JsAny, st: JsAny, m: JsAny, ad: JsAny, tag: Int): JsAny =
    js("s.crypto_secretstream_xchacha20poly1305_push(st, m, ad, tag)")
private fun ssInitPullJs(s: JsAny, h: JsAny, k: JsAny): JsAny = js("s.crypto_secretstream_xchacha20poly1305_init_pull(h, k)")
private fun ssPullJs(s: JsAny, st: JsAny, c: JsAny, ad: JsAny): JsAny? =
    js("(function(){ try { var r = s.crypto_secretstream_xchacha20poly1305_pull(st, c, ad); return r ? r : null; } catch (e) { return null; } })()")
private fun ssMessage(r: JsAny): JsAny = js("r.message")
private fun ssTag(r: JsAny): Int = js("r.tag")
private fun nfcJs(t: String): String = js("t.normalize('NFC')")

/** Stav secretstreamu (obal, ať se dá předat jako Kotlin Any). */
private class StreamState(val js: JsAny)

internal actual object Sodium {
    private val s: JsAny get() = sodiumModule

    actual suspend fun init() { ready(s).await<JsAny?>() }

    actual fun randomBytes(n: Int): ByteArray = randombytes(s, n).bytes()

    actual fun pwhash(outLen: Int, password: ByteArray, salt: ByteArray, ops: Long, mem: Int): ByteArray? =
        pwhashJs(s, outLen, password.js(), salt.js(), ops.toDouble(), mem.toDouble())?.bytes()

    actual fun sha256(data: ByteArray): ByteArray = sha256Js(s, data.js()).bytes()

    actual fun kdfDerive(id: Int, len: Int, ctx: String, key: ByteArray): ByteArray = kdfJs(s, len, id, ctx, key.js()).bytes()

    actual fun aeadEncrypt(msg: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray =
        aeadEncJs(s, msg.js(), ad.js(), nonce.js(), key.js()).bytes()

    actual fun aeadDecrypt(ct: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray =
        (aeadDecJs(s, ct.js(), ad.js(), nonce.js(), key.js()) ?: throw CryptoException("decrypt failed")).bytes()

    actual fun genericHash(msg: ByteArray, outLen: Int, key: ByteArray?): ByteArray = ghJs(s, outLen, msg.js(), key?.js()).bytes()

    actual fun streamInitPush(key: ByteArray): Pair<Any, ByteArray> {
        val r = ssInitPushJs(s, key.js())
        return StreamState(ssState(r)) to ssHeader(r).bytes()
    }

    actual fun streamPush(state: Any, msg: ByteArray, ad: ByteArray, tag: Int): ByteArray =
        ssPushJs(s, (state as StreamState).js, msg.js(), ad.js(), tag).bytes()

    actual fun streamInitPull(key: ByteArray, header: ByteArray): Any = StreamState(ssInitPullJs(s, header.js(), key.js()))

    actual fun streamPull(state: Any, c: ByteArray, ad: ByteArray): Pair<ByteArray, Int> {
        val r = ssPullJs(s, (state as StreamState).js, c.js(), ad.js()) ?: throw CryptoException("stream pull failed")
        return ssMessage(r).bytes() to ssTag(r)
    }

    actual fun nfc(s: String): String = nfcJs(s)
}
