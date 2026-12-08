package cz.natsu.accountant.receipt

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Co se z účtenky už jednou přečetlo a upravilo – leží vedle fotky jako `<fotka>.json`.
 * Při dalším výběru téže účtenky se načte místo nového rozpoznání (i s ručními úpravami).
 */
@Serializable
data class ReceiptMeta(
    val shop: String = "",
    val shopBox: String? = null,
    val total: String = "",
    val totalBox: String? = null,
    val rows: List<MetaRow> = emptyList(),
    val items: List<MetaItem> = emptyList(),
    val code: ReceiptCode? = null,
)

@Serializable data class MetaRow(val text: String, val box: String)
@Serializable data class MetaItem(
    val name: String, val amount: String, val box: String? = null, val include: Boolean = true,
    /** Název, jak ho přečetlo OCR (před sjednocením / přejmenováním). */
    val raw: String = "",
    val qty: Double? = null,
    val unit: String? = null,
)

/** Čárový / QR kód z účtenky: hodnota, typ a výřez obrázku (`<fotka>_code.png`). */
@Serializable data class ReceiptCode(val value: String, val format: String, val image: String? = null)

object ReceiptMetaFile {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun fileFor(imagePath: String) = File(imagePath.substringBeforeLast('.') + ".json")
    fun codeImageFor(imagePath: String) = File(imagePath.substringBeforeLast('.') + "_code.png")

    fun read(imagePath: String): ReceiptMeta? = runCatching {
        fileFor(imagePath).takeIf { it.isFile }?.readText()?.let { json.decodeFromString<ReceiptMeta>(it) }
    }.getOrNull()

    fun write(imagePath: String, meta: ReceiptMeta) {
        runCatching { fileFor(imagePath).writeText(json.encodeToString(ReceiptMeta.serializer(), meta)) }
    }

    /** Soubory, které patří k fotce (pro zálohu): meta a obrázek kódu. */
    fun companions(imagePath: String): List<File> =
        listOf(fileFor(imagePath), codeImageFor(imagePath)).filter { it.isFile }
}
