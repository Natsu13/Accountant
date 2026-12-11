package cz.natsu.accountant.sync.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.natsu.accountant.sync.crypto.CryptoV1.toHex
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/** Kotlin implementace musí přesně odpovídat referenční (docs/crypto-vectors-v1.json z Pythonu). */
@RunWith(AndroidJUnit4::class)
class CryptoV1VectorsTest {
    companion object {
        lateinit var v: JsonObject

        @BeforeClass @JvmStatic fun load() {
            runBlocking { CryptoV1.init() }
            val text = InstrumentationRegistry.getInstrumentation().context.assets
                .open("crypto-vectors-v1.json").bufferedReader().readText()
            v = Json.parseToJsonElement(text).jsonObject
        }
    }

    private fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
    private fun JsonObject.o(k: String) = getValue(k).jsonObject
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private val mk get() = hex(v.s("mk"))
    private val vault get() = v.s("vault")

    @Test fun password() {
        val p = v.o("password")
        val k = CryptoV1.derivePassword(p.s("password"), hex(p.s("salt")), p.getValue("ops").jsonPrimitive.long, p.getValue("mem").jsonPrimitive.int)
        assertEquals(p.s("authKey"), k.authKey.toHex())
        assertEquals(p.s("kek"), k.kek.toHex())
        assertEquals(p.s("authHash"), CryptoV1.authHash(k.authKey).toHex())
    }

    @Test fun subkeys() {
        val s = v.o("subkeys")
        assertEquals(s.s("record"), CryptoV1.subkey(mk, 1).toHex())
        assertEquals(s.s("file"), CryptoV1.subkey(mk, 2).toHex())
        assertEquals(s.s("fileId"), CryptoV1.subkey(mk, 3).toHex())
    }

    @Test fun wraps() {
        val kek = hex(v.o("password").s("kek"))
        val w = v.o("wrapPassword")
        val env = CryptoV1.wrapKey(kek, mk, "password", vault, hex(w.s("nonce")))
        assertEquals(w.s("envelope"), env.toHex())
        assertArrayEquals(mk, CryptoV1.unwrapKey(kek, env, "password", vault))
        assertThrows(CryptoException::class.java) { CryptoV1.unwrapKey(kek, env, "recovery", vault) }
        val r = v.o("wrapRecovery")
        assertArrayEquals(mk, CryptoV1.unwrapKey(hex(r.s("rk")), hex(r.s("envelope")), "recovery", vault))
    }

    @Test fun record() {
        val r = v.o("record")
        val env = CryptoV1.sealRecord(mk, vault, r.s("collection"), r.s("uid"), r.s("json").encodeToByteArray(), hex(r.s("nonce")))
        assertEquals(r.s("envelope"), env.toHex())
        assertEquals(r.s("json"), CryptoV1.openRecord(mk, vault, r.s("collection"), r.s("uid"), env).decodeToString())
        assertThrows(CryptoException::class.java) { CryptoV1.openRecord(mk, vault, r.s("collection"), "jine-uid", env) }
        val bad = env.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertThrows(CryptoException::class.java) { CryptoV1.openRecord(mk, vault, r.s("collection"), r.s("uid"), bad) }
    }

    @Test fun pad64() {
        for (p in v.getValue("pad64").jsonArray.map { it.jsonObject }) {
            assertEquals(p.s("out"), CryptoV1.pad64(hex(p.s("in"))).toHex())
            assertEquals(p.s("in"), CryptoV1.unpad64(hex(p.s("out"))).toHex())
        }
    }

    @Test fun files() {
        val files = v.getValue("files").jsonArray.map { it.jsonObject }
        val f = files[0]
        val blob = hex(f.s("blob"))
        assertEquals(f.s("plaintext"), CryptoV1.openFile(mk, f.s("fileId"), blob).toHex())
        assertThrows(CryptoException::class.java) { CryptoV1.openFile(mk, f.s("fileId"), blob.copyOf(blob.size - 17)) }
        val big = ByteArray(files[1].getValue("length").jsonPrimitive.int) { (it % 251).toByte() }
        val (fid, sealed) = CryptoV1.sealFile(mk, big)
        assertEquals(files[1].s("fileId"), fid)
        assertArrayEquals(big, CryptoV1.openFile(mk, fid, sealed))
        val (eid, empty) = CryptoV1.sealFile(mk, ByteArray(0))
        assertEquals(0, CryptoV1.openFile(mk, eid, empty).size)
        // obálka z Kotlinu má stejný tvar jako z Pythonu: stejná délka velkého souboru
        assertEquals(HEADER_LEN + big.size + 3 * 17, sealed.size)
    }

    @Test fun recoveryKey() {
        val r = v.o("recoveryKey")
        val rk = hex(r.s("rk"))
        assertEquals(r.s("text"), CryptoV1.recoveryEncode(rk))
        assertEquals(r.s("qr"), CryptoV1.recoveryQr(rk))
        assertArrayEquals(rk, CryptoV1.recoveryDecode(r.s("text").lowercase().replace('1', 'l').replace('0', 'o')))
        assertArrayEquals(rk, CryptoV1.recoveryDecode(r.s("qr")))
        assertEquals(r.s("recoveryAuth"), CryptoV1.recoveryAuth(rk).toHex())
        val wrong = r.s("text").let { (if (it[0] == 'Z') "Y" else "Z") + it.drop(1) }
        assertThrows(CryptoException::class.java) { CryptoV1.recoveryDecode(wrong) }
    }

    private val HEADER_LEN = CryptoV1.HEADER
}
