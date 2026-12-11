@file:OptIn(ExperimentalUnsignedTypes::class)

package cz.natsu.accountant.sync.crypto

import com.ionspin.kotlin.crypto.LibsodiumInitializer
import com.ionspin.kotlin.crypto.aead.AuthenticatedEncryptionWithAssociatedData as Aead
import com.ionspin.kotlin.crypto.generichash.GenericHash
import com.ionspin.kotlin.crypto.kdf.Kdf
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.ionspin.kotlin.crypto.secretstream.SecretStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer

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

    const val NONCE = 24
    const val TAG = 16
    const val HEADER = 2 + NONCE
    const val CHUNK = 65536
    private const val SS_ABYTES = 17
    private const val SS_TAG_MESSAGE: UByte = 0u
    private const val SS_TAG_FINAL: UByte = 3u

    private const val KDF_CTX = "acctkey1"
    const val SUBKEY_RECORD = 1
    const val SUBKEY_FILE = 2
    const val SUBKEY_FILE_ID = 3

    const val OPS_DEFAULT = 3L
    const val MEM_DEFAULT = 64 * 1024 * 1024
    private const val ALG_ARGON2ID13 = 2

    private const val CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val RK_PREFIX = "ACCTRK1:"

    private val random = SecureRandom()
    private val initLock = Mutex()
    @Volatile private var ready = false

    suspend fun init() {
        if (ready) return
        initLock.withLock {
            if (!ready) { LibsodiumInitializer.initialize(); ready = true }
        }
    }

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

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

    private fun ByteArray.u() = asUByteArray()
    private fun UByteArray.b() = asByteArray()

    // ---------- klíče ----------

    class PasswordKeys(val authKey: ByteArray, val kek: ByteArray)

    /** Argon2id → (authKey, kek). Pomalé (záměrně), volat mimo hlavní vlákno. */
    fun derivePassword(password: String, salt: ByteArray, ops: Long = OPS_DEFAULT, mem: Int = MEM_DEFAULT): PasswordKeys {
        val pw = Normalizer.normalize(password, Normalizer.Form.NFC).encodeToByteArray()
        val out = ByteArray(64)
        val rc = RawSodium.lib.crypto_pwhash(out, 64, pw, pw.size.toLong(), salt, ops, NativeLong(mem.toLong()), ALG_ARGON2ID13)
        pw.fill(0)
        if (rc != 0) throw CryptoException("pwhash failed (out of memory?)")
        return PasswordKeys(out.copyOfRange(0, 32), out.copyOfRange(32, 64))
    }

    /**
     * PasswordHash.pwhash z ionspin (0.9.6) předává jako délku hesla počet znaků, ne bajtů UTF-8 →
     * heslo s diakritikou by se ořízlo a nesedělo s ostatními klienty. Proto přímé volání libsodium.
     */
    private interface RawSodium : Library {
        // out, outlen (ull), passwd, passwdlen (ull), salt, opslimit (ull), memlimit (size_t), alg
        fun crypto_pwhash(out: ByteArray, outlen: Long, passwd: ByteArray, passwdlen: Long, salt: ByteArray,
                          opslimit: Long, memlimit: NativeLong, alg: Int): Int

        companion object {
            val lib: RawSodium by lazy { Native.load("sodium", RawSodium::class.java) }
        }
    }

    fun authHash(authKey: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(authKey)

    fun subkey(mk: ByteArray, id: Int): ByteArray =
        Kdf.deriveFromKey(id.toUInt(), 32, KDF_CTX, mk.u()).b()

    // ---------- obálky ----------

    private fun seal(kind: Byte, key: ByteArray, plaintext: ByteArray, context: String, nonce: ByteArray?): ByteArray {
        val n = nonce ?: randomBytes(NONCE)
        val head = byteArrayOf(VERSION, kind)
        val ct = Aead.xChaCha20Poly1305IetfEncrypt(plaintext.u(), (head + context.encodeToByteArray()).u(), n.u(), key.u()).b()
        return head + n + ct
    }

    private fun open(kind: Byte, key: ByteArray, env: ByteArray, context: String): ByteArray {
        if (env.size < HEADER + TAG || env[0] != VERSION || env[1] != kind) throw CryptoException("bad envelope")
        return try {
            Aead.xChaCha20Poly1305IetfDecrypt(
                env.copyOfRange(HEADER, env.size).u(),
                (env.copyOfRange(0, 2) + context.encodeToByteArray()).u(),
                env.copyOfRange(2, HEADER).u(), key.u(),
            ).b()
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

    // ---------- soubory ----------

    fun fileId(mk: ByteArray, data: ByteArray): String =
        GenericHash.genericHash(data.u(), 32, subkey(mk, SUBKEY_FILE_ID).u()).b().toHex()

    fun sealFile(mk: ByteArray, data: ByteArray): Pair<String, ByteArray> {
        val fid = fileId(mk, data)
        val ad = "file:$fid".encodeToByteArray().u()
        val sh = SecretStream.xChaCha20Poly1305InitPush(subkey(mk, SUBKEY_FILE).u())
        val out = ByteArrayOutputStream(data.size + HEADER + (data.size / CHUNK + 2) * SS_ABYTES)
        out.write(byteArrayOf(VERSION, KIND_FILE))
        out.write(sh.header.b())
        val chunks = (data.indices step CHUNK).map { data.copyOfRange(it, minOf(it + CHUNK, data.size)) }.toMutableList()
        if (chunks.isEmpty() || chunks.last().size == CHUNK) chunks.add(ByteArray(0))
        chunks.forEachIndexed { i, c ->
            val tag = if (i == chunks.lastIndex) SS_TAG_FINAL else SS_TAG_MESSAGE
            out.write(SecretStream.xChaCha20Poly1305Push(sh.state, c.u(), ad, tag).b())
        }
        return fid to out.toByteArray()
    }

    fun openFile(mk: ByteArray, fid: String, blob: ByteArray): ByteArray {
        if (blob.size < HEADER + SS_ABYTES || blob[0] != VERSION || blob[1] != KIND_FILE) throw CryptoException("bad file envelope")
        val ad = "file:$fid".encodeToByteArray().u()
        val out = ByteArrayOutputStream(blob.size)
        try {
            val st = SecretStream.xChaCha20Poly1305InitPull(subkey(mk, SUBKEY_FILE).u(), blob.copyOfRange(2, HEADER).u()).state
            var pos = HEADER
            var final = false
            while (pos < blob.size) {
                if (final) throw CryptoException("data after final chunk")
                val end = minOf(pos + CHUNK + SS_ABYTES, blob.size)
                val r = SecretStream.xChaCha20Poly1305Pull(st, blob.copyOfRange(pos, end).u(), ad)
                pos = end
                out.write(r.decryptedData.b())
                final = r.tag == SS_TAG_FINAL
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

    private fun checksum(rk: ByteArray) = GenericHash.genericHash(rk.u(), 32).b().copyOf(2)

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
        GenericHash.genericHash("acct-recovery-auth".encodeToByteArray().u(), 32, rk.u()).b()

    /** Otisk hlavního klíče: stejný na všech zařízeních jednoho účtu, z klíče se z něj nic nezjistí. */
    fun fingerprint(mk: ByteArray): String =
        GenericHash.genericHash("acct-key-fingerprint".encodeToByteArray().u(), 16, mk.u()).b().toHex()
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

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
