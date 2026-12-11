package cz.natsu.accountant.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.data.ItemNameMatcher
import cz.natsu.accountant.receipt.ItemAliases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cz.natsu.accountant.receipt.Box
import cz.natsu.accountant.receipt.ReceiptParser
import cz.natsu.accountant.receipt.ReceiptRow
import cz.natsu.accountant.receipt.MetaItem
import cz.natsu.accountant.receipt.MetaRow
import cz.natsu.accountant.receipt.ReceiptCode
import cz.natsu.accountant.receipt.ReceiptMeta
import cz.natsu.accountant.receipt.ReceiptMetaFile
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** Vybraná položka z účtenky. */
data class ReceiptPick(val name: String, val amount: Long?, val box: Box?, val qty: Double? = null, val unit: String? = null)

/** [allIncluded] = vybrané jsou všechny položky účtenky (pak dává smysl celková částka). */
data class ReceiptResult(
    val imagePath: String, val shop: String?, val items: List<ReceiptPick>, val total: Long?, val allIncluded: Boolean = false,
    /** Původní PDF, když účtenka přišla jako PDF. */
    val pdfPath: String? = null,
)

private enum class PickMode { NONE, SHOP, TOTAL }

/** Zvýraznění na fotce: obdélník, barva, plné/obrys. */
data class Highlight(val box: Box, val color: Color, val strong: Boolean = true)

/**
 * Fotka účtenky se zvýrazněnými oblastmi. Dvěma prsty se přibližuje a posouvá,
 * klepnutí vrací souřadnice v pixelech obrázku.
 */
@Composable
fun ReceiptImage(
    bitmap: Bitmap, highlights: List<Highlight>, modifier: Modifier = Modifier,
    interactive: Boolean = true,
    /** Oblast, kterou vycentrovat (změna [focusTick] vycentruje znovu, i když je oblast stejná). */
    focus: Box? = null,
    focusTick: Int = 0,
    onTapImage: ((Float, Float) -> Unit)? = null,
) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    LaunchedEffect(focus, focusTick, viewport) {
        val f = focus ?: return@LaunchedEffect
        if (viewport.width == 0) return@LaunchedEffect
        val target = centerOffset(f, bitmap, viewport.width.toFloat(), viewport.height.toFloat(), scale)
        val start = offset
        androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(250)) { v, _ ->
            offset = start + (target - start) * v
        }
    }
    Box(
        modifier.clipToBounds().background(Color.Black.copy(alpha = 0.04f))
            .onSizeChanged { viewport = it }
            .pointerInput(bitmap, interactive) {
                // Jedním prstem posun, dvěma přiblížení
                if (interactive) detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset += pan
                }
            }
            .pointerInput(bitmap, interactive, onTapImage) {
                // Dvojklep přiblíží / vrátí (jen když klepnutí nevybírá řádky)
                if (interactive && onTapImage == null) detectTapGestures(onDoubleTap = { p ->
                    if (scale > 1.5f) { scale = 1f; offset = Offset.Zero }
                    else {
                        // Přiblížit kolem místa klepnutí (graphicsLayer škáluje kolem středu obrázku)
                        val s = 2.5f
                        val c = Offset(size.width / 2f, size.width * bitmap.height / bitmap.width / 2f)
                        scale = s
                        offset = (p - c) * (1f - s)
                    }
                })
            },
    ) {
        Box(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
                .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                .pointerInput(bitmap, onTapImage) {
                    if (onTapImage != null) detectTapGestures { p ->
                        val k = bitmap.width / size.width.toFloat()
                        onTapImage(p.x * k, p.y * k)
                    }
                },
        ) {
            Image(image, "Účtenka", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize()) {
                val k = size.width / bitmap.width
                for (h in highlights) {
                    val tl = Offset(h.box.l * k - 2, h.box.t * k - 2)
                    val sz = Size((h.box.r - h.box.l) * k + 4, (h.box.b - h.box.t) * k + 4)
                    if (h.strong) drawRoundRect(h.color.copy(alpha = 0.28f), tl, sz, CornerRadius(4f))
                    drawRoundRect(h.color.copy(alpha = if (h.strong) 0.9f else 0.35f), tl, sz, CornerRadius(4f),
                        style = Stroke(width = if (h.strong) 2.dp.toPx() else 1.dp.toPx()))
                }
            }
        }
    }
}

/**
 * Posun obrázku (při přiblížení [scale]), aby střed oblasti [b] byl uprostřed výřezu [vw]×[vh],
 * ale obrázek nevyjel z výřezu víc, než musí. Obrázek je na šířku výřezu, zarovnaný nahoru, škáluje se kolem svého středu.
 */
internal fun centerOffset(b: Box, bitmap: Bitmap, vw: Float, vh: Float, scale: Float): Offset {
    val k = vw / bitmap.width
    val h = bitmap.height * k
    val cx = vw / 2f; val cy = h / 2f
    val px = (b.l + b.r) / 2f * k; val py = (b.t + b.b) / 2f * k
    fun axis(want: Float, c: Float, p: Float, size: Float, view: Float): Float {
        val o = want - c - (p - c) * scale
        val scaled = size * scale
        if (scaled <= view) return c * scale - c // menší než výřez: přilepit k začátku
        val min = view - c - (size - c) * scale // spodní / pravý okraj na kraji výřezu
        val max = c * scale - c // horní / levý okraj na kraji výřezu
        return o.coerceIn(min, max)
    }
    return Offset(axis(vw / 2f, cx, px, vw, vw), axis(vh / 2f, cy, py, h, vh))
}

private class PickRow(
    name: String, amount: String, val box: Box?, include: Boolean,
    /** Název přečtený z účtenky (pro učení přejmenování). */
    val raw: String = name, val qty: Double? = null, val unit: String? = null,
) {
    var name by mutableStateOf(name)
    var amount by mutableStateOf(amount)
    var include by mutableStateOf(include)
}

/**
 * Celoobrazovkový skener: fotka, obrázek nebo PDF → otočení a ořez → rozpoznání → seznam položek vedle fotky.
 * Zaškrtnuté položky se vrátí v [onResult]. Klepnutím na řádek fotky se přidá/vybere položka.
 * Už jednou přečtená účtenka ([initialPath] nebo z nedávných) se otevře i s dřívějšími úpravami.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptScannerDialog(
    currency: String, onDismiss: () -> Unit, initialPath: String? = null, onResult: (ReceiptResult) -> Unit,
) {
    val container = LocalContainer.current
    val store = container.receipts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val ctx = rememberCalcContext()

    // Přežije ukončení aplikace systémem (např. během focení) – fotka se pak načte znovu
    var path by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialPath) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rows by remember { mutableStateOf<List<ReceiptRow>>(emptyList()) }
    var shop by remember { mutableStateOf("") }
    var shopBox by remember { mutableStateOf<Box?>(null) }
    var totalText by remember { mutableStateOf("") }
    var totalBox by remember { mutableStateOf<Box?>(null) }
    var code by remember { mutableStateOf<ReceiptCode?>(null) }
    var pickMode by remember { mutableStateOf(PickMode.NONE) }
    val picks = remember { mutableStateListOf<PickRow>() }
    var focused by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sideBySide by remember { mutableStateOf(false) }
    // Krok před rozpoznáním: otočení a ořez
    var preparing by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf<Box?>(null) }
    var showCode by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Oblast fotky k vycentrování (po klepnutí do pole položky / obchodu / celkem)
    var centerOn by remember { mutableStateOf<Box?>(null) }
    var centerTick by remember { mutableStateOf(0) }
    fun center(b: Box?) { if (b != null) { centerOn = b; centerTick++ } }
    fun select(i: Int) { focused = i; center(picks.getOrNull(i)?.box) }

    fun amountText(v: BigDecimal?) = v?.let { Money.toInput(Money.toMinor(it, currency), currency, s.decimalComma) } ?: ""

    // Sjednocení názvů s už zapsanými položkami (a dřív přejmenovanými)
    var matcher by remember { mutableStateOf<ItemNameMatcher?>(null) }
    suspend fun loadMatcher(): ItemNameMatcher = withContext(Dispatchers.IO) {
        ItemNameMatcher(container.db.transactions().allItemNames(), ItemAliases.load(context))
    }.also { matcher = it }
    LaunchedEffect(Unit) { loadMatcher() }

    fun meta() = ReceiptMeta(
        shop, shopBox?.encode(), totalText, totalBox?.encode(),
        rows.map { MetaRow(it.text, it.box.encode()) },
        picks.map { MetaItem(it.name, it.amount, it.box?.encode(), it.include, it.raw, it.qty, it.unit) }, code,
    )

    fun restore(m: ReceiptMeta) {
        rows = m.rows.mapNotNull { r -> Box.decode(r.box)?.let { ReceiptRow(r.text, it) } }
        shop = m.shop; shopBox = Box.decode(m.shopBox)
        totalText = m.total; totalBox = Box.decode(m.totalBox)
        code = m.code
        picks.clear()
        m.items.forEach { picks += PickRow(it.name, it.amount, Box.decode(it.box), it.include, it.raw.ifBlank { it.name }, it.qty, it.unit) }
    }

    /** Návrh ořezu pro aktuální obrázek (rychlé rozpoznání textu a kódu). */
    suspend fun suggest(bmp: Bitmap) {
        crop = runCatching { store.suggestCrop(bmp, store.recognize(bmp), store.detectCode(bmp)?.second) }.getOrNull()
    }

    fun run(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try { block() } catch (e: Exception) { error = "Nepovedlo se: ${e.message}" }
            busy = false
        }
    }

    /** Ořízne, uloží, rozpozná text a kód. */
    suspend fun analyzeNow() {
        val p = path!!
        val bmp = store.save(p, bitmap!!, crop)
        bitmap = bmp
        preparing = false
        crop = null
        val parsed = ReceiptParser.parse(store.recognize(bmp))
        rows = parsed.rows
        shop = parsed.shop ?: ""
        shopBox = parsed.shopBox
        totalText = amountText(parsed.total)
        totalBox = parsed.totalBox
        pickMode = PickMode.NONE
        picks.clear()
        val names = loadMatcher()
        parsed.items.forEach {
            picks += PickRow(names.match(it.name) ?: it.name, amountText(it.amount), it.box, include = true,
                raw = it.name, qty = it.qty?.toDouble(), unit = it.unit)
        }
        code = store.detectCode(bmp)?.let { (c, box) -> c.copy(image = store.saveCodeImage(p, bmp, box)) }
        if (parsed.rows.isEmpty()) error = "Na fotce se nenašel žádný text."
        ReceiptMetaFile.write(p, meta())
    }

    /** Nová fotka / soubor → krok otočení a ořezu. */
    fun import(uri: android.net.Uri) = run {
        val (p, bmp) = store.import(uri)
        path = p
        bitmap = bmp
        rows = emptyList(); picks.clear(); code = null
        preparing = true
        suggest(bmp)
    }

    /** Už uložená účtenka: s dřívějším čtením a úpravami, jinak se přečte znovu. */
    fun open(existing: String) = run {
        val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.load(existing) }
            ?: error("Fotka se nedá načíst")
        path = existing
        bitmap = bmp
        preparing = false
        crop = null
        val m = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ReceiptMetaFile.read(existing) }
        if (m != null && m.rows.isNotEmpty()) restore(m) else analyzeNow()
    }

    LaunchedEffect(Unit) { path?.let { if (bitmap == null) open(it) } }

    val cameraFile = remember { store.cameraFile() }
    val cameraUri = remember { FileProvider.getUriForFile(context, context.packageName + ".files", cameraFile) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) import(cameraUri) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { import(it) } }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { import(it) } }

    val evals = picks.map { evaluateAmount(it.amount, currency, ctx) }
    val selectedSum = picks.indices.filter { picks[it].include }.sumOf { evals[it].minor ?: 0L }
    val totalEval = if (totalText.isBlank()) null else evaluateAmount(totalText, currency, ctx)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(if (preparing) "Otočit a oříznout" else "Účtenka") },
                        navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
                        actions = {
                            if (bitmap != null && !preparing) {
                                IconButton(onClick = { showHelp = true }) {
                                    Icon(Icons.AutoMirrored.Filled.HelpOutline, "Nápověda k ovládání")
                                }
                                IconButton(onClick = { sideBySide = !sideBySide }) {
                                    Icon(if (sideBySide) Icons.Default.ViewAgenda else Icons.Default.ViewColumn,
                                        if (sideBySide) "Pod sebou" else "Vedle sebe")
                                }
                                IconButton(onClick = { crop = null; run { analyzeNow() } }) {
                                    Icon(Icons.Default.Refresh, "Přečíst znovu")
                                }
                                IconButton(onClick = { bitmap = null; path = null; picks.clear(); rows = emptyList(); code = null }) {
                                    Icon(Icons.Default.PhotoLibrary, "Jiná účtenka")
                                }
                                IconButton(onClick = { takePicture.launch(cameraUri) }) { Icon(Icons.Default.PhotoCamera, "Vyfotit znovu") }
                            }
                        },
                    )
                },
                bottomBar = {
                    val bmp = bitmap
                    if (preparing && bmp != null && !busy) Surface(tonalElevation = 3.dp) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { run { bitmap = store.rotate(bmp, -90); suggest(bitmap!!) } }) {
                                Icon(Icons.AutoMirrored.Filled.RotateLeft, "Otočit doleva")
                            }
                            IconButton(onClick = { run { bitmap = store.rotate(bmp, 90); suggest(bitmap!!) } }) {
                                Icon(Icons.AutoMirrored.Filled.RotateRight, "Otočit doprava")
                            }
                            IconButton(onClick = { crop = if (crop == null) Box(0, 0, bmp.width, bmp.height) else null }) {
                                Icon(if (crop == null) Icons.Default.Crop else Icons.Default.CropFree,
                                    if (crop == null) "Oříznout" else "Bez ořezu")
                            }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { run { analyzeNow() } }) { Text("Přečíst účtenku") }
                        }
                    } else if (picks.isNotEmpty() && !preparing) Surface(tonalElevation = 3.dp) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Vybráno ${picks.count { it.include }} · ${Money.format(selectedSum, currency, s.decimalComma)}",
                                    style = MaterialTheme.typography.titleSmall)
                                totalEval?.minor?.let {
                                    Text("Na účtence celkem ${Money.format(it, currency, s.decimalComma)}" +
                                        if (it != selectedSum) " · rozdíl ${Money.format(it - selectedSum, currency, s.decimalComma)}" else "",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Button(
                                enabled = picks.any { it.include } && picks.indices.filter { picks[it].include }.all { evals[it].minor != null },
                                onClick = {
                                    val p = path!!
                                    ReceiptMetaFile.write(p, meta())
                                    ItemAliases.learn(context, picks.filter { it.include }.map { it.raw to it.name })
                                    onResult(
                                        ReceiptResult(
                                            p, shop.trim().ifBlank { null },
                                            picks.indices.filter { picks[it].include }.map { i ->
                                                ReceiptPick(picks[i].name.trim(), evals[i].minor, picks[i].box, picks[i].qty, picks[i].unit)
                                            },
                                            totalEval?.minor, allIncluded = picks.all { it.include },
                                            pdfPath = store.pdfFor(p)?.absolutePath,
                                        )
                                    )
                                },
                            ) { Text("Použít") }
                        }
                    }
                },
            ) { padding ->
                val bmp = bitmap
                Box(Modifier.padding(padding).imePadding().fillMaxSize()) {
                    when {
                        busy -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Text(if (preparing || bmp == null) "Hledám účtenku…" else "Čtu účtenku…", Modifier.padding(top = 8.dp))
                        }
                        bmp == null -> Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Vyfoť účtenku rovně a celou, nebo vyber fotku či PDF. Text se rozpozná přímo v telefonu.",
                                style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { takePicture.launch(cameraUri) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text("Vyfotit")
                            }
                            OutlinedButton(
                                onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Vybrat z galerie") }
                            OutlinedButton(
                                onClick = { pickFile.launch(arrayOf("application/pdf", "image/*")) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Icon(Icons.Default.Description, null); Spacer(Modifier.width(8.dp)); Text("Soubor (PDF nebo obrázek)") }
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            RecentReceipts { open(it) }
                        }
                        preparing -> Column(Modifier.fillMaxSize()) {
                            Text(
                                if (crop != null) "Táhni rohy nebo rámeček, ať je vidět jen účtenka. Otoč ji, pokud neleží rovně."
                                else "Otoč účtenku, ať se dá číst odshora dolů. Ořez zapneš tlačítkem dole.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                            CropEditor(bmp, crop, { crop = it }, Modifier.weight(1f).fillMaxWidth().padding(16.dp))
                        }
                        else -> {
                            val primary = MaterialTheme.colorScheme.primary
                            val outline = MaterialTheme.colorScheme.outline
                            val shopColor = MaterialTheme.colorScheme.tertiary
                            val totalColor = Color(0xFF2E7D32)
                            val highlights = rows.map { Highlight(it.box, outline, strong = false) } +
                                listOfNotNull(shopBox?.let { Highlight(it, shopColor) }, totalBox?.let { Highlight(it, totalColor) }) +
                                picks.mapIndexedNotNull { i, p ->
                                    p.box?.takeIf { p.include }?.let {
                                        Highlight(it, if (i == focused) Color(0xFFFFB300) else primary)
                                    }
                                }
                            val image: @Composable (Modifier) -> Unit = { m ->
                                ReceiptImage(bmp, highlights, m, focus = centerOn, focusTick = centerTick) { x, y ->
                                    val row = ReceiptParser.rowAt(rows, x, y)
                                    when (pickMode) {
                                        PickMode.SHOP -> row?.let { shop = ReceiptParser.label(it.text).ifBlank { it.text }; shopBox = it.box }
                                        PickMode.TOTAL -> row?.let { r ->
                                            val t = ReceiptParser.totalAt(rows, r)
                                            if (t != null) { totalText = amountText(t.first); totalBox = t.second }
                                            else error = "Na řádku „${r.text.take(30)}“ není částka – klepni přímo na číslo."
                                        }
                                        PickMode.NONE -> Unit
                                    }
                                    if (pickMode != PickMode.NONE) { if (row != null) pickMode = PickMode.NONE; return@ReceiptImage }
                                    // Klepnutí: vybrat existující položku, nebo přidat řádek jako novou
                                    val hit = picks.indexOfFirst { it.box?.contains(x, y) == true }
                                    if (hit >= 0) {
                                        focused = hit
                                        scope.launch { listState.animateScrollToItem(hit + 1) }
                                    } else row?.let { r ->
                                        val raw = ReceiptParser.label(r.text)
                                        picks += PickRow(matcher?.match(raw) ?: raw, amountText(ReceiptParser.price(r.text)), r.box, include = true, raw = raw)
                                        focused = picks.size - 1
                                        scope.launch { listState.animateScrollToItem(picks.size) }
                                    }
                                }
                            }
                            val list: @Composable (Modifier) -> Unit = { m ->
                                LazyColumn(m, state = listState) {
                                    item {
                                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            code?.let { c -> ReceiptCodeChip(path, c) { showCode = true } }
                                            RoleField("Obchod", shop, { shop = it; shopBox = null }, shopColor,
                                                pickMode == PickMode.SHOP, onFocus = { center(shopBox) }) { pickMode = if (pickMode == PickMode.SHOP) PickMode.NONE else PickMode.SHOP }
                                            RoleField("Celkem", totalText, { totalText = it; totalBox = null }, totalColor,
                                                pickMode == PickMode.TOTAL, isError = totalEval?.error != null,
                                                onFocus = { center(totalBox) }) {
                                                error = null
                                                pickMode = if (pickMode == PickMode.TOTAL) PickMode.NONE else PickMode.TOTAL
                                            }
                                            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                                            Text(
                                                when (pickMode) {
                                                    PickMode.SHOP -> "Klepni na fotce na řádek s názvem obchodu."
                                                    PickMode.TOTAL -> "Klepni na fotce na řádek s celkovou částkou."
                                                    PickMode.NONE -> "Zaškrtni, co patří sem. Klepnutím na řádek fotky ho přidáš. Další ovládání pod ?."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (pickMode != PickMode.NONE) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    itemsIndexed(picks) { i, p ->
                                        var rowMenu by remember { mutableStateOf(false) }
                                        val onFocus = Modifier.onFocusChanged { if (it.isFocused) select(i) }
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .background(if (i == focused) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                                .clickable { select(i) }.padding(horizontal = 4.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            // Klepnutí zaškrtne, dlouhé podržení nabídne smazání řádku
                                            Box(
                                                Modifier.size(48.dp).combinedClickable(
                                                    onClick = { p.include = !p.include },
                                                    onLongClick = { rowMenu = true },
                                                    onClickLabel = if (p.include) "Nepoužít" else "Použít",
                                                    onLongClickLabel = "Smazat řádek",
                                                ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Checkbox(p.include, null)
                                                DropdownMenu(rowMenu, { rowMenu = false }) {
                                                    DropdownMenuItem(
                                                        text = { Text("Smazat řádek") },
                                                        leadingIcon = { Icon(Icons.Default.Delete, null) },
                                                        onClick = {
                                                            rowMenu = false
                                                            picks.removeAt(i)
                                                            focused = focused?.let { f -> if (f == i) null else if (f > i) f - 1 else f }
                                                        },
                                                    )
                                                }
                                            }
                                            val note = listOfNotNull(
                                                p.raw.takeIf { cz.natsu.accountant.data.Prices.normalize(it) != cz.natsu.accountant.data.Prices.normalize(p.name) && it.isNotBlank() }
                                                    ?.let { "účtenka: $it" },
                                                p.qty?.let { cz.natsu.accountant.data.ItemNames.formatQty(it, p.unit, s.decimalComma).let { q -> if (p.unit == null) "$q ks" else q } },
                                            ).joinToString(" · ")
                                            OutlinedTextField(p.name, { p.name = it }, singleLine = true, modifier = Modifier.weight(1.4f).then(onFocus),
                                                textStyle = MaterialTheme.typography.bodySmall,
                                                supportingText = if (note.isEmpty()) null else ({ Text(note, maxLines = 1, overflow = TextOverflow.Ellipsis) }))
                                            Spacer(Modifier.width(4.dp))
                                            OutlinedTextField(
                                                p.amount, { p.amount = it }, singleLine = true, modifier = Modifier.weight(1f).then(onFocus),
                                                textStyle = MaterialTheme.typography.bodySmall, isError = evals[i].error != null,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
                                            )
                                        }
                                        HorizontalDivider()
                                    }
                                    item {
                                        OutlinedButton(onClick = { picks += PickRow("", "", null, true) }, modifier = Modifier.padding(8.dp)) {
                                            Text("Přidat položku ručně")
                                        }
                                    }
                                }
                            }
                            if (sideBySide) Row(Modifier.fillMaxSize()) {
                                image(Modifier.weight(1f).fillMaxSize())
                                list(Modifier.weight(1f).fillMaxSize())
                            } else Column(Modifier.fillMaxSize()) {
                                image(Modifier.weight(0.45f).fillMaxWidth())
                                list(Modifier.weight(0.55f).fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
    val c = code
    if (showCode && c != null) ReceiptCodeDialog(path, c) { showCode = false }
    if (showHelp) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text("Ovládání účtenky") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Fotka" to "Klepnutí na řádek přidá položku, nebo vybere tu, která tam už je. Dvěma prsty přiblížíš, jedním posuneš.",
                    "Pole položky" to "Klepnutím do názvu nebo ceny se položka zvýrazní (oranžově) a fotka se na ni posune.",
                    "Zaškrtávátko" to "Klepnutí: položka se použije / nepoužije. Dlouhé podržení: smazat řádek.",
                    "Obchod a Celkem" to "Ikonou ruky vedle pole vybereš řádek na fotce. Klepnutím do pole se fotka posune na vybraný řádek.",
                    "Cena" to "Jde napsat i výpočet, třeba 2*24,90.",
                    "Lišta nahoře" to "Vedle sebe / pod sebou, přečíst znovu, jiná účtenka, vyfotit znovu.",
                    "Dole" to "Součet vybraných položek a rozdíl proti celkové částce z účtenky; Použít je přenese do formuláře.",
                ).forEach { (t, d) ->
                    Text(t, style = MaterialTheme.typography.titleSmall)
                    Text(d, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Rozumím") } },
    )
}

/**
 * Úprava ořezu: obrázek celý na plochu, rámeček s úchyty v rozích. Táhnutím rohu se mění velikost,
 * táhnutím uvnitř se rámeček posouvá. [crop] je v pixelech obrázku, null = bez ořezu.
 */
@Composable
fun CropEditor(bitmap: Bitmap, crop: Box?, onCrop: (Box) -> Unit, modifier: Modifier = Modifier) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val accent = MaterialTheme.colorScheme.primary
    val current by androidx.compose.runtime.rememberUpdatedState(crop)
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height)
                .pointerInput(bitmap) {
                    // Který roh (0–3) nebo celý rámeček (4) se táhne
                    var handle = -1
                    var box = Box(0, 0, 0, 0)
                    detectDragGestures(
                        onDragStart = { p ->
                            val c = current
                            handle = -1
                            if (c != null) {
                                box = c
                                val k = size.width / bitmap.width.toFloat()
                                val corners = listOf(Offset(c.l * k, c.t * k), Offset(c.r * k, c.t * k), Offset(c.l * k, c.b * k), Offset(c.r * k, c.b * k))
                                val near = corners.withIndex().minBy { (it.value - p).getDistance() }
                                handle = when {
                                    (near.value - p).getDistance() < 48.dp.toPx() -> near.index
                                    c.contains(p.x / k, p.y / k) -> 4
                                    else -> -1
                                }
                            }
                        },
                        onDrag = { change, d ->
                            if (handle >= 0) {
                                change.consume()
                                val k = bitmap.width / size.width.toFloat()
                                val dx = (d.x * k).toInt(); val dy = (d.y * k).toInt()
                                val min = (bitmap.width * 0.08f).toInt()
                                val b = box
                                box = when (handle) {
                                    0 -> b.copy(l = (b.l + dx).coerceIn(0, b.r - min), t = (b.t + dy).coerceIn(0, b.b - min))
                                    1 -> b.copy(r = (b.r + dx).coerceIn(b.l + min, bitmap.width), t = (b.t + dy).coerceIn(0, b.b - min))
                                    2 -> b.copy(l = (b.l + dx).coerceIn(0, b.r - min), b = (b.b + dy).coerceIn(b.t + min, bitmap.height))
                                    3 -> b.copy(r = (b.r + dx).coerceIn(b.l + min, bitmap.width), b = (b.b + dy).coerceIn(b.t + min, bitmap.height))
                                    else -> {
                                        val mx = dx.coerceIn(-b.l, bitmap.width - b.r); val my = dy.coerceIn(-b.t, bitmap.height - b.b)
                                        Box(b.l + mx, b.t + my, b.r + mx, b.b + my)
                                    }
                                }
                                onCrop(box)
                            }
                        },
                    )
                },
        ) {
            Image(image, "Účtenka", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (crop != null) Canvas(Modifier.fillMaxSize()) {
                val k = size.width / bitmap.width
                val l = crop.l * k; val t = crop.t * k; val r = crop.r * k; val b = crop.b * k
                val shade = Color.Black.copy(alpha = 0.55f)
                drawRect(shade, Offset.Zero, Size(size.width, t))
                drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                drawRect(shade, Offset(0f, t), Size(l, b - t))
                drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                drawRect(accent, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                val hr = 9.dp.toPx()
                listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach {
                    drawCircle(Color.White, hr + 2.dp.toPx(), it)
                    drawCircle(accent, hr, it)
                }
            }
        }
    }
}

/** Načte výřez kódu z účtenky. */
@Composable
private fun rememberCodeImage(imagePath: String?, code: ReceiptCode): Bitmap? {
    var bmp by remember(imagePath, code) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(imagePath, code) {
        val name = code.image
        val dir = imagePath?.let { java.io.File(it).parentFile }
        if (name != null && dir != null) bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { android.graphics.BitmapFactory.decodeFile(java.io.File(dir, name).absolutePath) }.getOrNull()
        }
    }
    return bmp
}

/** Kód z účtenky: výřez + hodnota, klepnutím přes celou obrazovku. */
@Composable
fun ReceiptCodeChip(imagePath: String?, code: ReceiptCode, onOpen: () -> Unit) {
    val img = rememberCodeImage(imagePath, code)
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (img != null) Image(img.asImageBitmap(), null,
                Modifier.size(96.dp, 40.dp).background(Color.White), contentScale = ContentScale.Fit)
            else Icon(Icons.Default.QrCode2, null)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("${code.format} z účtenky", style = MaterialTheme.typography.labelMedium)
                Text(code.value, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ZoomIn, "Zvětšit")
        }
    }
}

/** Kód přes celou obrazovku na bílém pozadí a s plným jasem (např. pro čtečku na pokladně při reklamaci). */
@Composable
fun ReceiptCodeDialog(imagePath: String?, code: ReceiptCode, onDismiss: () -> Unit) {
    val img = rememberCodeImage(imagePath, code)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        androidx.compose.runtime.DisposableEffect(window) {
            window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
            onDispose { }
        }
        Column(
            Modifier.fillMaxSize().background(Color.White).clickable(onClick = onDismiss).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            if (img != null) Image(img.asImageBitmap(), "Kód", Modifier.fillMaxWidth().aspectRatio(img.width.toFloat() / img.height),
                contentScale = ContentScale.Fit)
            Spacer(Modifier.size(16.dp))
            Text(code.value, color = Color.Black, style = MaterialTheme.typography.titleMedium)
            Text(code.format, color = Color.DarkGray, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.size(24.dp))
            Text("Klepnutím zavřeš", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Posledních 10 nahraných účtenek – klepnutím se použije znovu (bez nového focení). */
@Composable
private fun RecentReceipts(onPick: (String) -> Unit) {
    val store = LocalContainer.current.receipts
    var thumbs by remember { mutableStateOf<List<Pair<String, Bitmap>>>(emptyList()) }
    LaunchedEffect(Unit) {
        thumbs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            store.recent(10).mapNotNull { f -> store.thumbnail(f.absolutePath)?.let { f.absolutePath to it } }
        }
    }
    if (thumbs.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Nedávné účtenky", style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(thumbs.size) { i ->
                val (path, bmp) = thumbs[i]
                val date = java.text.SimpleDateFormat("d. M. H:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(java.io.File(path).lastModified()))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        bmp.asImageBitmap(), "Účtenka $date",
                        Modifier.size(96.dp, 128.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onPick(path) },
                        contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    )
                    Text(date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Pole „Obchod“ / „Celkem“ s barevnou značkou a tlačítkem pro výběr řádku na fotce. */
@Composable
private fun RoleField(
    label: String, value: String, onChange: (String) -> Unit, color: Color, picking: Boolean,
    isError: Boolean = false, onFocus: () -> Unit = {}, onPick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, androidx.compose.foundation.shape.CircleShape))
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, isError = isError,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) onFocus() })
        IconButton(onClick = onPick) {
            Icon(Icons.Default.TouchApp, "Vybrat na fotce",
                tint = if (picking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Sdílení fotky účtenky (uložit do souborů, poslat…). */
fun shareReceipt(context: android.content.Context, path: String) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", java.io.File(path))
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        clipData = android.content.ClipData.newRawUri("Účtenka", uri) // náhled v nabídce sdílení
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(send, "Účtenka"))
}

/** Účtenka přes celou obrazovku: přiblížení prsty nebo dvojklepem, sdílení. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptViewerDialog(path: String, bitmap: Bitmap, highlights: List<Highlight>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(topBar = {
                TopAppBar(
                    title = { Text("Účtenka") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
                    actions = { IconButton(onClick = { shareReceipt(context, path) }) { Icon(Icons.Default.Share, "Sdílet / uložit") } },
                )
            }) { padding ->
                ReceiptImage(bitmap, highlights, Modifier.padding(padding).fillMaxSize())
            }
        }
    }
}

/** Název přílohy pro zobrazení (bez předpony `<id>__`). */
fun attachmentName(path: String): String = java.io.File(path).name.let {
    // PDF účtenky ze skeneru se jmenuje jen podle id
    if ("__" in it) it.substringAfter("__") else if (it.endsWith(".pdf", true)) "Účtenka (PDF)" else it
}

/** Otevře přílohu v jiné aplikaci (prohlížeč PDF, galerie…). */
fun openAttachment(context: android.content.Context, path: String) {
    val f = java.io.File(path)
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(android.content.Intent.createChooser(view, attachmentName(path))) }
}

/** Seznam příloh platby s přidáním a odebráním. */
@Composable
fun AttachmentsSection(list: MutableList<String>, modifier: Modifier = Modifier) {
    val store = LocalContainer.current.receipts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { list += store.addAttachment(uri); error = null } catch (e: Exception) { error = "Soubor nejde přidat: ${e.message}" }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Přílohy", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf", "image/*", "*/*")) }) {
                Icon(Icons.Default.AttachFile, null); Text(" Přidat přílohu")
            }
        }
        list.forEachIndexed { i, path ->
            Row(
                Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .clickable { openAttachment(context, path) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (path.endsWith(".pdf", true)) Icons.Default.PictureAsPdf else Icons.Default.Description, null,
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(attachmentName(path), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (java.io.File(path).isFile) Color.Unspecified else MaterialTheme.colorScheme.error)
                IconButton(onClick = { list.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat přílohu") }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Fotka účtenky v detailu: zvýrazněné položky a vedle nich jejich text, nad ní kód z účtenky. Klepnutím se zvětší. */
@Composable
fun ReceiptPreview(path: String, items: List<Triple<String, String, Box?>>, color: Color, modifier: Modifier = Modifier) {
    val container = LocalContainer.current
    val store = container.receipts
    var bmp by remember(path) { mutableStateOf<Bitmap?>(null) }
    var code by remember(path) { mutableStateOf<ReceiptCode?>(null) }
    var downloading by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // účtenka z jiného zařízení se stahuje až při otevření (šetří data a místo)
            if (!java.io.File(path).isFile && container.syncAccount.isLoggedIn) {
                downloading = true
                if (container.sync.fetchFile(path)) {
                    container.sync.fetchFile(ReceiptMetaFile.fileFor(path).path)
                    container.sync.fetchFile(ReceiptMetaFile.codeImageFor(path).path)
                }
                downloading = false
            }
            bmp = store.load(path)
            code = ReceiptMetaFile.read(path)?.code
        }
    }
    if (downloading) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("  Stahuji účtenku ze serveru…", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val b = bmp ?: return
    var full by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(false) }
    val highlights = items.mapNotNull { it.third?.let { box -> Highlight(box, color) } }
    if (full) ReceiptViewerDialog(path, b, highlights) { full = false }
    code?.let { c ->
        ReceiptCodeChip(path, c) { showCode = true }
        if (showCode) ReceiptCodeDialog(path, c) { showCode = false }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            ReceiptImage(b, highlights, Modifier.fillMaxWidth().clickable { full = true }, interactive = false)
            Icon(Icons.Default.ZoomIn, "Zvětšit", Modifier.align(Alignment.TopEnd).padding(4.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), androidx.compose.foundation.shape.CircleShape).padding(4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEach { (name, amount, box) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (box != null) color else Color.Transparent))
                    Spacer(Modifier.width(6.dp))
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(amount, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
