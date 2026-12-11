package cz.natsu.accountant.web

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import cz.natsu.accountant.sync.crypto.CryptoV1
import kotlinx.coroutines.await
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Promise

// Účtenky a přílohy: soubory jsou šifrované bloby podle obsahu, ke každému názvu patří záznam v kolekci „files“
// (stejně jako FileSync v aplikaci).

object Files {
    private val cache = HashMap<String, ByteArray>()

    /** uid záznamu souboru = klíčovaný hash názvu (FileSync.uidFor v aplikaci). */
    fun uidFor(mk: ByteArray, name: String): String {
        val h = CryptoV1.fileId(mk, "name:$name".encodeToByteArray()).substring(0, 32).toCharArray()
        h[12] = '4'
        h[16] = "89ab"[h[16].digitToInt(16) and 3]
        val s = h.concatToString()
        return "${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}"
    }

    fun exists(store: VaultStore, name: String) = store.get("files", uidFor(store.session.mk, name)) != null

    suspend fun load(store: VaultStore, name: String): ByteArray? {
        cache[name]?.let { return it }
        val rec = store.get("files", uidFor(store.session.mk, name)) ?: return null
        val fid = rec.fields.str("fid") ?: return null
        val blob = store.session.api.getBlob(store.session.vault, fid)
        return CryptoV1.openFile(store.session.mk, fid, blob).also { cache[name] = it }
    }

    suspend fun upload(store: VaultStore, name: String, data: ByteArray) {
        val (fid, sealed) = CryptoV1.sealFile(store.session.mk, data)
        store.session.api.putBlob(store.session.vault, fid, sealed)
        store.put("files", uidFor(store.session.mk, name),
            mapOf("name" to JsonPrimitive(name), "fid" to JsonPrimitive(fid), "size" to JsonPrimitive(data.size.toLong())))
        cache[name] = data
    }

    fun image(bytes: ByteArray): ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    fun mime(name: String) = when (name.substringAfterLast('.').lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"; "pdf" -> "application/pdf"
        "json" -> "application/json"; "csv" -> "text/csv"; else -> "application/octet-stream"
    }

    /** Otevře soubor v nové kartě prohlížeče (PDF, obrázek v plné velikosti). */
    fun open(name: String, bytes: ByteArray) = openBlob(bytes.toU8(), mime(name))
}

class PickedFile(val name: String, val bytes: ByteArray)

private fun pickJs(accept: String): Promise<JsAny?> = js("""new Promise(function(resolve) {
    var i = document.createElement('input');
    i.type = 'file'; i.accept = accept;
    i.onchange = function() {
        var f = i.files && i.files[0];
        if (!f) { resolve(null); return; }
        f.arrayBuffer().then(function(b) { resolve({ name: f.name, data: new Uint8Array(b) }); });
    };
    i.click();
})""")
private fun pickedName(o: JsAny): String = js("o.name")
private fun pickedData(o: JsAny): JsAny = js("o.data")
private fun openBlob(data: JsAny, mime: String): Unit = js("{ window.open(URL.createObjectURL(new Blob([data], { type: mime })), '_blank'); }")

/** Výběr souboru z počítače; null = zrušeno. */
suspend fun pickFile(accept: String): PickedFile? {
    val o = pickJs(accept).await<JsAny?>() ?: return null
    return PickedFile(pickedName(o), pickedData(o).u8Bytes())
}
