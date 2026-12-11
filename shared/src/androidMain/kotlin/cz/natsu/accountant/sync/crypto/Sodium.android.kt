@file:OptIn(ExperimentalUnsignedTypes::class)

package cz.natsu.accountant.sync.crypto

import com.ionspin.kotlin.crypto.LibsodiumInitializer
import com.ionspin.kotlin.crypto.aead.AuthenticatedEncryptionWithAssociatedData as Aead
import com.ionspin.kotlin.crypto.generichash.GenericHash
import com.ionspin.kotlin.crypto.kdf.Kdf
import com.ionspin.kotlin.crypto.secretstream.SecretStream
import com.ionspin.kotlin.crypto.secretstream.SecretStreamState
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer

internal actual object Sodium {
    private val random = SecureRandom()
    private const val ALG_ARGON2ID13 = 2

    private fun ByteArray.u() = asUByteArray()
    private fun UByteArray.b() = asByteArray()

    actual suspend fun init() = LibsodiumInitializer.initialize()

    actual fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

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

    actual fun pwhash(outLen: Int, password: ByteArray, salt: ByteArray, ops: Long, mem: Int): ByteArray? {
        val out = ByteArray(outLen)
        val rc = RawSodium.lib.crypto_pwhash(out, outLen.toLong(), password, password.size.toLong(), salt, ops,
            NativeLong(mem.toLong()), ALG_ARGON2ID13)
        return if (rc == 0) out else null
    }

    actual fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    actual fun kdfDerive(id: Int, len: Int, ctx: String, key: ByteArray): ByteArray =
        Kdf.deriveFromKey(id.toUInt(), len, ctx, key.u()).b()

    actual fun aeadEncrypt(msg: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray =
        Aead.xChaCha20Poly1305IetfEncrypt(msg.u(), ad.u(), nonce.u(), key.u()).b()

    actual fun aeadDecrypt(ct: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray =
        Aead.xChaCha20Poly1305IetfDecrypt(ct.u(), ad.u(), nonce.u(), key.u()).b()

    actual fun genericHash(msg: ByteArray, outLen: Int, key: ByteArray?): ByteArray =
        GenericHash.genericHash(msg.u(), outLen, key?.u()).b()

    actual fun streamInitPush(key: ByteArray): Pair<Any, ByteArray> =
        SecretStream.xChaCha20Poly1305InitPush(key.u()).let { it.state to it.header.b() }

    actual fun streamPush(state: Any, msg: ByteArray, ad: ByteArray, tag: Int): ByteArray =
        SecretStream.xChaCha20Poly1305Push(state as SecretStreamState, msg.u(), ad.u(), tag.toUByte()).b()

    actual fun streamInitPull(key: ByteArray, header: ByteArray): Any =
        SecretStream.xChaCha20Poly1305InitPull(key.u(), header.u()).state

    actual fun streamPull(state: Any, c: ByteArray, ad: ByteArray): Pair<ByteArray, Int> =
        SecretStream.xChaCha20Poly1305Pull(state as SecretStreamState, c.u(), ad.u()).let { it.decryptedData.b() to it.tag.toInt() }

    actual fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)
}
