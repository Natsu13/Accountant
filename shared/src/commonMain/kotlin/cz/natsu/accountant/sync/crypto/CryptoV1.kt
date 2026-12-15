package cz.natsu.accountant.sync.crypto

import kotlin.concurrent.Volatile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CryptoException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

/**
 * Šifrovací formát v1 — přesně podle docs/crypto-format.md, ověřeno vektory docs/crypto-vectors-v1.json.
 * Před prvním použitím zavolat [init].
 */
object CryptoV1 {
    const val VERSION: Byte = 0x01
    const val KIND_RECORD: Byte = 0x01
    const val KIND_WRAP: Byte = 0x02
    const val KIND_FILE: Byte = 0x03
    const val KIND_PUBLIC: Byte = 0x04

    const val NONCE = 24
    const val TAG = 16
    const val HEADER = 2 + NONCE
    const val CHUNK = 65536
    private const val SS_ABYTES = 17
    private const val SS_TAG_MESSAGE = 0
    private const val SS_TAG_FINAL = 3

    private const val KDF_CTX = "acctkey1"
    const val SUBKEY_RECORD = 1
    const val SUBKEY_FILE = 2
    const val SUBKEY_FILE_ID = 3

    const val OPS_DEFAULT = 3L
    const val MEM_DEFAULT = 64 * 1024 * 1024

    private const val CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val RK_PREFIX = "ACCTRK1:"

    private val initLock = Mutex()
    @Volatile private var ready = false

    suspend fun init() {
        if (ready) return
        initLock.withLock {
            if (!ready) { Sodium.init(); ready = true }
        }
    }

    fun randomBytes(n: Int): ByteArray = Sodium.randomBytes(n)

    // ---------- pomocné ----------

    fun pad64(data: ByteArray): ByteArray {
        val len = data.size + 1
        val out = ByteArray(len + (64 - len % 64) % 64)
        data.copyInto(out)
        out[data.size] = 0x80.toByte()
        return out
    }

    fun unpad64(data: ByteArray): ByteArray {
        if (data.isEmpty() || data.size % 64 != 0) throw CryptoException("bad padding")
        var i = data.size - 1
        while (i >= 0 && data[i] == 0.toByte()) i--
        if (i < 0 || data[i] != 0x80.toByte()) throw CryptoException("bad padding")
        return data.copyOf(i)
    }

    // ---------- klíče ----------

    class PasswordKeys(val authKey: ByteArray, val kek: ByteArray)

    /** Argon2id → (authKey, kek). Pomalé (záměrně), volat mimo hlavní vlákno. */
    fun derivePassword(password: String, salt: ByteArray, ops: Long = OPS_DEFAULT, mem: Int = MEM_DEFAULT): PasswordKeys {
        val pw = Sodium.nfc(password).encodeToByteArray()
        val out = Sodium.pwhash(64, pw, salt, ops, mem)
        pw.fill(0)
        if (out == null) throw CryptoException("pwhash failed (out of memory?)")
        return PasswordKeys(out.copyOfRange(0, 32), out.copyOfRange(32, 64))
    }

    fun authHash(authKey: ByteArray): ByteArray = Sodium.sha256(authKey)

    fun subkey(mk: ByteArray, id: Int): ByteArray =
        Sodium.kdfDerive(id, 32, KDF_CTX, mk)

    // ---------- obálky ----------

    private fun seal(kind: Byte, key: ByteArray, plaintext: ByteArray, context: String, nonce: ByteArray?): ByteArray {
        val n = nonce ?: randomBytes(NONCE)
        val head = byteArrayOf(VERSION, kind)
        val ct = Sodium.aeadEncrypt(plaintext, head + context.encodeToByteArray(), n, key)
        return head + n + ct
    }

    private fun open(kind: Byte, key: ByteArray, env: ByteArray, context: String): ByteArray {
        if (env.size < HEADER + TAG || env[0] != VERSION || env[1] != kind) throw CryptoException("bad envelope")
        return try {
            Sodium.aeadDecrypt(
                env.copyOfRange(HEADER, env.size),
                env.copyOfRange(0, 2) + context.encodeToByteArray(),
                env.copyOfRange(2, HEADER), key,
            )
        } catch (e: Exception) {
            throw CryptoException("decrypt failed", e)
        }
    }

    fun recordContext(vault: String, collection: String, uid: String) = "rec:$vault:$collection:$uid"

    fun sealRecord(mk: ByteArray, vault: String, collection: String, uid: String, json: ByteArray, nonce: ByteArray? = null) =
        seal(KIND_RECORD, subkey(mk, SUBKEY_RECORD), pad64(json), recordContext(vault, collection, uid), nonce)

    fun openRecord(mk: ByteArray, vault: String, collection: String, uid: String, env: ByteArray) =
        unpad64(open(KIND_RECORD, subkey(mk, SUBKEY_RECORD), env, recordContext(vault, collection, uid)))

    /** [purpose] = "password" (klíč kek) nebo "recovery" (klíč RK). */
    fun wrapKey(wrappingKey: ByteArray, mk: ByteArray, purpose: String, vault: String, nonce: ByteArray? = null) =
        seal(KIND_WRAP, wrappingKey, mk, "wrap:$purpose:$vault", nonce)

    fun unwrapKey(wrappingKey: ByteArray, env: ByteArray, purpose: String, vault: String): ByteArray =
        open(KIND_WRAP, wrappingKey, env, "wrap:$purpose:$vault").also {
            if (it.size != 32) throw CryptoException("bad key length")
        }

    // ---------- veřejné odkazy ----------

    /** Dokument pro veřejný odkaz (faktura): šifruje se vlastním klíčem, který je jen v odkazu (#klíč), ne klíčem trezoru. */
    fun sealPublic(key: ByteArray, id: String, data: ByteArray, nonce: ByteArray? = null) =
        seal(KIND_PUBLIC, key, pad64(data), "pub:$id", nonce)

    fun openPublic(key: ByteArray, id: String, env: ByteArray) = unpad64(open(KIND_PUBLIC, key, env, "pub:$id"))

    // ---------- soubory ----------

    fun fileId(mk: ByteArray, data: ByteArray): String =
        Sodium.genericHash(data, 32, subkey(mk, SUBKEY_FILE_ID)).toHex()

    fun sealFile(mk: ByteArray, data: ByteArray): Pair<String, ByteArray> {
        val fid = fileId(mk, data)
        val ad = "file:$fid".encodeToByteArray()
        val (state, header) = Sodium.streamInitPush(subkey(mk, SUBKEY_FILE))
        val out = Bytes(data.size + HEADER + (data.size / CHUNK + 2) * SS_ABYTES)
        out.write(byteArrayOf(VERSION, KIND_FILE))
        out.write(header)
        val chunks = (data.indices step CHUNK).map { data.copyOfRange(it, minOf(it + CHUNK, data.size)) }.toMutableList()
        if (chunks.isEmpty() || chunks.last().size == CHUNK) chunks.add(ByteArray(0))
        chunks.forEachIndexed { i, c ->
            val tag = if (i == chunks.lastIndex) SS_TAG_FINAL else SS_TAG_MESSAGE
            out.write(Sodium.streamPush(state, c, ad, tag))
        }
        return fid to out.toByteArray()
    }

    fun openFile(mk: ByteArray, fid: String, blob: ByteArray): ByteArray {
        if (blob.size < HEADER + SS_ABYTES || blob[0] != VERSION || blob[1] != KIND_FILE) throw CryptoException("bad file envelope")
        val ad = "file:$fid".encodeToByteArray()
        val out = Bytes(blob.size)
        try {
            val st = Sodium.streamInitPull(subkey(mk, SUBKEY_FILE), blob.copyOfRange(2, HEADER))
            var pos = HEADER
            var final = false
            while (pos < blob.size) {
                if (final) throw CryptoException("data after final chunk")
                val end = minOf(pos + CHUNK + SS_ABYTES, blob.size)
                val (plain, tag) = Sodium.streamPull(st, blob.copyOfRange(pos, end), ad)
                pos = end
                out.write(plain)
                final = tag == SS_TAG_FINAL
            }
            if (!final) throw CryptoException("truncated file")
        } catch (e: CryptoException) {
            throw e
        } catch (e: Exception) {
            throw CryptoException("decrypt failed", e)
        }
        val data = out.toByteArray()
        if (fileId(mk, data) != fid) throw CryptoException("file id mismatch")
        return data
    }

    // ---------- klíč pro obnovení ----------

    private fun checksum(rk: ByteArray) = Sodium.genericHash(rk, 32, null).copyOf(2)

    /** 55 znaků Crockford Base32 ve skupinách po 5, oddělených pomlčkou. */
    fun recoveryEncode(rk: ByteArray): String {
        if (rk.size != 32) throw CryptoException("bad key length")
        val data = rk + checksum(rk)
        val sb = StringBuilder()
        var acc = 0
        var bits = 0
        for (byte in data) {
            acc = (acc shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                sb.append(CROCKFORD[(acc shr bits) and 31])
            }
            acc = acc and ((1 shl bits) - 1)
        }
        if (bits > 0) sb.append(CROCKFORD[(acc shl (5 - bits)) and 31])
        return sb.chunked(5).joinToString("-")
    }

    /** Důkaz znalosti klíče pro obnovení (docs/crypto-format.md). */
    fun recoveryAuth(rk: ByteArray): ByteArray =
        Sodium.genericHash("acct-recovery-auth".encodeToByteArray(), 32, rk)

    /** Otisk hlavního klíče: stejný na všech zařízeních jednoho účtu, z klíče se z něj nic nezjistí. */
    fun fingerprint(mk: ByteArray): String =
        Sodium.genericHash("acct-key-fingerprint".encodeToByteArray(), 16, mk).toHex()
            .uppercase().chunked(4).joinToString(" ")

    fun recoveryQr(rk: ByteArray) = RK_PREFIX + recoveryEncode(rk).replace("-", "")

    fun recoveryDecode(text: String): ByteArray {
        var s = text.trim().uppercase()
        if (s.startsWith(RK_PREFIX)) s = s.removePrefix(RK_PREFIX)
        s = s.replace("-", "").replace(" ", "").replace('I', '1').replace('L', '1').replace('O', '0')
        if (s.length != 55 || s.any { it !in CROCKFORD }) throw CryptoException("bad recovery key")
        val out = ByteArray(34)
        var acc = 0
        var bits = 0
        var n = 0
        for (ch in s) {
            acc = (acc shl 5) or CROCKFORD.indexOf(ch)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                if (n < 34) out[n++] = (acc shr bits).toByte()
                acc = acc and ((1 shl bits) - 1)
            }
        }
        if (n != 34 || acc != 0) throw CryptoException("bad recovery key")
        val rk = out.copyOf(32)
        if (!checksum(rk).contentEquals(out.copyOfRange(32, 34))) throw CryptoException("bad recovery key checksum")
        return rk
    }

    private const val HEX = "0123456789abcdef"
    fun ByteArray.toHex(): String = buildString(size * 2) {
        for (b in this@toHex) { val v = b.toInt() and 0xff; append(HEX[v shr 4]); append(HEX[v and 15]) }
    }

    /** Jednoduchý rostoucí buffer (ByteArrayOutputStream není na webu). */
    private class Bytes(capacity: Int) {
        private var buf = ByteArray(maxOf(capacity, 16))
        private var size = 0
        fun write(b: ByteArray) {
            if (size + b.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + b.size))
            b.copyInto(buf, size); size += b.size
        }
        fun toByteArray() = buf.copyOf(size)
    }
}
