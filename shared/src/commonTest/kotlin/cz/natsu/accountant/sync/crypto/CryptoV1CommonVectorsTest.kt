package cz.natsu.accountant.sync.crypto

import cz.natsu.accountant.sync.crypto.CryptoV1.toHex
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Sdílená implementace musí přesně odpovídat referenční (docs/crypto-vectors-v1.json z Pythonu).
 * Běží na webu (wasmJs, node); na Androidu stejné vektory ověřuje instrumentovaný test v aplikaci.
 */
class CryptoV1CommonVectorsTest {
    private val v: JsonObject = Json.parseToJsonElement(VECTORS_JSON).jsonObject

    private fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
    private fun JsonObject.o(k: String) = getValue(k).jsonObject
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private val mk get() = hex(v.s("mk"))
    private val vault get() = v.s("vault")

    @Test fun password() = runTest {
        CryptoV1.init()
        val p = v.o("password")
        val k = CryptoV1.derivePassword(p.s("password"), hex(p.s("salt")), p.getValue("ops").jsonPrimitive.long, p.getValue("mem").jsonPrimitive.int)
        assertEquals(p.s("authKey"), k.authKey.toHex())
        assertEquals(p.s("kek"), k.kek.toHex())
        assertEquals(p.s("authHash"), CryptoV1.authHash(k.authKey).toHex())
    }

    @Test fun subkeys() = runTest {
        CryptoV1.init()
        val s = v.o("subkeys")
        assertEquals(s.s("record"), CryptoV1.subkey(mk, 1).toHex())
        assertEquals(s.s("file"), CryptoV1.subkey(mk, 2).toHex())
        assertEquals(s.s("fileId"), CryptoV1.subkey(mk, 3).toHex())
    }

    @Test fun wraps() = runTest {
        CryptoV1.init()
        val kek = hex(v.o("password").s("kek"))
        val w = v.o("wrapPassword")
        val env = CryptoV1.wrapKey(kek, mk, "password", vault, hex(w.s("nonce")))
        assertEquals(w.s("envelope"), env.toHex())
        assertContentEquals(mk, CryptoV1.unwrapKey(kek, env, "password", vault))
        assertFailsWith<CryptoException> { CryptoV1.unwrapKey(kek, env, "recovery", vault) }
        val r = v.o("wrapRecovery")
        assertContentEquals(mk, CryptoV1.unwrapKey(hex(r.s("rk")), hex(r.s("envelope")), "recovery", vault))
    }

    /** Vektor z Python serveru (crypto.seal_public), stejný ověřuje i web. */
    @Test fun publicDoc() = runTest {
        CryptoV1.init()
        val key = ByteArray(32) { 1 }
        val env = CryptoV1.sealPublic(key, "AbCdEfGhIjKlMnOpQrStUv", "{\"a\":1}".encodeToByteArray(), ByteArray(24) { 2 })
        assertEquals("0104020202020202020202020202020202020202020202020202b74457cd904681cda06161917250799ecdd5f1a835e62b174067bc6e71d1ff989078c5d166044d0d5b6197e88fba383843cf614c2d2713fbcb912e784f956381c5f53eb1f1bc7e61d6b002d79477470f", env.toHex())
        assertEquals("{\"a\":1}", CryptoV1.openPublic(key, "AbCdEfGhIjKlMnOpQrStUv", env).decodeToString())
        assertFailsWith<CryptoException> { CryptoV1.openPublic(key, "jine-id-xxxxxxxxxxxx", env) }
    }

    @Test fun record() = runTest {
        CryptoV1.init()
        val r = v.o("record")
        val env = CryptoV1.sealRecord(mk, vault, r.s("collection"), r.s("uid"), r.s("json").encodeToByteArray(), hex(r.s("nonce")))
        assertEquals(r.s("envelope"), env.toHex())
        assertEquals(r.s("json"), CryptoV1.openRecord(mk, vault, r.s("collection"), r.s("uid"), env).decodeToString())
        assertFailsWith<CryptoException> { CryptoV1.openRecord(mk, vault, r.s("collection"), "jine-uid", env) }
        val bad = env.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFailsWith<CryptoException> { CryptoV1.openRecord(mk, vault, r.s("collection"), r.s("uid"), bad) }
    }

    @Test fun pad64() = runTest {
        CryptoV1.init()
        for (p in v.getValue("pad64").jsonArray.map { it.jsonObject }) {
            assertEquals(p.s("out"), CryptoV1.pad64(hex(p.s("in"))).toHex())
            assertEquals(p.s("in"), CryptoV1.unpad64(hex(p.s("out"))).toHex())
        }
    }

    @Test fun files() = runTest {
        CryptoV1.init()
        val files = v.getValue("files").jsonArray.map { it.jsonObject }
        val f = files[0]
        val blob = hex(f.s("blob"))
        assertEquals(f.s("plaintext"), CryptoV1.openFile(mk, f.s("fileId"), blob).toHex())
        assertFailsWith<CryptoException> { CryptoV1.openFile(mk, f.s("fileId"), blob.copyOf(blob.size - 17)) }
        val big = ByteArray(files[1].getValue("length").jsonPrimitive.int) { (it % 251).toByte() }
        val (fid, sealed) = CryptoV1.sealFile(mk, big)
        assertEquals(files[1].s("fileId"), fid)
        assertContentEquals(big, CryptoV1.openFile(mk, fid, sealed))
        val (eid, empty) = CryptoV1.sealFile(mk, ByteArray(0))
        assertEquals(0, CryptoV1.openFile(mk, eid, empty).size)
        // obálka z Kotlinu má stejný tvar jako z Pythonu: stejná délka velkého souboru
        assertEquals(HEADER_LEN + big.size + 3 * 17, sealed.size)
    }

    @Test fun recoveryKey() = runTest {
        CryptoV1.init()
        val r = v.o("recoveryKey")
        val rk = hex(r.s("rk"))
        assertEquals(r.s("text"), CryptoV1.recoveryEncode(rk))
        assertEquals(r.s("qr"), CryptoV1.recoveryQr(rk))
        assertContentEquals(rk, CryptoV1.recoveryDecode(r.s("text").lowercase().replace('1', 'l').replace('0', 'o')))
        assertContentEquals(rk, CryptoV1.recoveryDecode(r.s("qr")))
        assertEquals(r.s("recoveryAuth"), CryptoV1.recoveryAuth(rk).toHex())
        val wrong = r.s("text").let { (if (it[0] == 'Z') "Y" else "Z") + it.drop(1) }
        assertFailsWith<CryptoException> { CryptoV1.recoveryDecode(wrong) }
    }

    private val HEADER_LEN = CryptoV1.HEADER
}
