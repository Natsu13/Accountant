@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.heightIn
import cz.natsu.accountant.data.refOptions
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.sp
import cz.natsu.accountant.ui.NoteColors
import cz.natsu.accountant.ui.NoteHighlighter
import cz.natsu.accountant.ui.NoteRender
import cz.natsu.accountant.ui.rememberNoteColors
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.LineResult
import cz.natsu.accountant.data.Note
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------- Seznam poznámek ----------------

@Composable
fun NotesScreen(nav: NavController) {
    val dao = LocalContainer.current.db.notes()
    val notes by remember { dao.observeAll() }.collectAsStateWithLifecycle(emptyList())
    AppScaffold(
        title = "Poznámky",
        onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.note(0)) }) { Icon(Icons.Default.Add, "Nová poznámka") } },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            if (notes.isEmpty()) item {
                Text("Zatím žádné poznámky. V poznámce můžeš počítat: vydaj = 125 Kč, dvojity = vydaj * 2, v_jenech = vydaj JPY.",
                    Modifier.padding(16.dp))
            }
            items(notes, key = { it.id }) { n ->
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.note(n.id)) },
                    leadingContent = if (n.pinned) ({ Icon(Icons.Default.PushPin, "Připnuto") }) else null,
                    headlineContent = { Text(n.title.ifBlank { "Bez názvu" }) },
                    supportingContent = {
                        Text(n.content.lineSequence().filter { it.isNotBlank() }.take(2).joinToString(" · "),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }
}

// ---------------- Editor ----------------

/** Začátky řádků (indexy znaků) v textu. */
fun lineStarts(text: String): List<Int> {
    val out = mutableListOf(0)
    text.forEachIndexed { i, ch -> if (ch == '\n') out += i + 1 }
    return out
}

/** Text výsledku řádku: hodnoty všech příkazů oddělené „·“, nebo chyba. */
fun lineResultText(r: LineResult, decimalComma: Boolean): Pair<String, Boolean>? {
    if (r.statements.isEmpty()) return null
    val ok = r.statements.mapNotNull { st -> st.value?.let { Money.formatAmount(it.amount, it.currency, decimalComma) } }
    // Víc výpočtů na řádku: každý výsledek pod sebe (řádek se v textu většinou stejně zalomí).
    if (ok.isNotEmpty()) return ok.joinToString(separator = "\n") to false
    return (r.statements.first().error ?: "chyba") to true
}

@Composable
fun NoteEditScreen(nav: NavController, initialId: Long) {
    val container = LocalContainer.current
    val dao = container.db.notes()
    val scope = rememberCoroutineScope()
    val s = rememberSettings()
    val currentRates = rememberRates()
    val baseCtx = rememberCalcContext()
    val fin = cz.natsu.accountant.ui.rememberFinance()
    // Přepínač „kurz ke dni“ (rychlé volby N dní zpět nebo kalendář): výpočty poznámky s historickým kurzem ČNB
    val todayDay = remember { java.time.LocalDate.now().toEpochDay() }
    var rateDay by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableLongStateOf(todayDay) }
    val daysBack = (todayDay - rateDay).toInt()
    var rateCalendar by remember { mutableStateOf(false) }
    var pastRates by remember { mutableStateOf<cz.natsu.accountant.rates.RateTable?>(null) }
    var pastError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rateDay) {
        pastError = null
        pastRates = if (daysBack == 0) null else runCatching {
            container.rates.ratesOn(java.time.LocalDate.ofEpochDay(rateDay))
        }.getOrNull().also { if (it == null) pastError = "Kurz ke dni není k dispozici (chybí internet?)" }
    }
    val rates = pastRates ?: currentRates
    val ctx = remember(baseCtx, pastRates, fin, s) {
        pastRates?.let { t -> baseCtx.copy(rates = t, refs = { fin.resolveRef(it, t, s.defaultCurrency) }) } ?: baseCtx
    }

    var id by remember { mutableLongStateOf(initialId) }
    var loaded by remember { mutableStateOf(initialId == 0L) }
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf(TextFieldValue("")) }
    var pinned by remember { mutableStateOf(false) }
    var createdAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dirty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var refPicker by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialId) {
        if (initialId != 0L) dao.get(initialId)?.let {
            title = it.title; content = TextFieldValue(it.content); pinned = it.pinned; createdAt = it.createdAt
        }
        loaded = true
    }

    suspend fun save() {
        if (!dirty) return
        if (id == 0L && title.isBlank() && content.text.isBlank()) return
        val n = Note(id = id, title = title.trim(), content = content.text, pinned = pinned, createdAt = createdAt,
            updatedAt = System.currentTimeMillis())
        if (id == 0L) id = dao.insert(n) else dao.update(n)
        dirty = false
    }
    // Ukládá se samo chvíli po poslední změně.
    LaunchedEffect(title, content.text, pinned) {
        if (!loaded) return@LaunchedEffect
        delay(600)
        save()
    }

    // Systémové Zpět: nejdřív uložit.
    BackHandler { scope.launch { save(); nav.popBackStack() } }

    val results = remember(content.text, ctx) { Calc.evaluateDocument(content.text, ctx) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface,
        fontSize = 13.sp, lineHeight = 20.sp,
    )
    val cs = MaterialTheme.colorScheme
    val colors = rememberNoteColors()
    var showPreview by remember { mutableStateOf(false) }
    val highlight = remember(results, colors, s.decimalComma) {
        VisualTransformation { t ->
            TransformedText(NoteHighlighter.highlight(t.text, s.decimalComma, results, colors), OffsetMapping.Identity)
        }
    }
    // Řádek, kde je kurzor, a jeho případná chyba (zobrazí se pod editorem)
    val cursorLine = content.text.substring(0, content.selection.start.coerceIn(0, content.text.length)).count { it == '\n' }
    val cursorError = results.getOrNull(cursorLine)?.statements?.firstOrNull { it.error != null }?.error
    val errorLines = results.mapIndexedNotNull { i, r -> i.takeIf { r.statements.any { st -> st.error != null } } }
    val errorBg = cs.errorContainer.copy(alpha = 0.45f)

    fun insert(t: String) {
        val sel = content.selection
        val start = minOf(sel.start, sel.end)
        val end = maxOf(sel.start, sel.end)
        content = TextFieldValue(content.text.replaceRange(start, end, t), TextRange(start + t.length))
        dirty = true
    }

    AppScaffold(
        title = if (title.isBlank()) "Poznámka" else title,
        onBack = { scope.launch { save(); nav.popBackStack() } },
        actions = {
            IconButton(onClick = { pinned = !pinned; dirty = true }) {
                Icon(if (pinned) Icons.Default.PushPin else Icons.Outlined.PushPin, if (pinned) "Odepnout" else "Připnout")
            }
            if (id != 0L) DeleteAction { confirmDelete = true }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(title, { title = it; dirty = true }, label = { Text("Název") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("=", "+", "-", "*", "/", "(", ")", "%", "@", "$", "#", "Kč", "EUR", "JPY").forEach { k ->
                    SuggestionChip(onClick = {
                        when (k) {
                            // @ a $ nabídnou seznam ID / součtů účtů
                            "@", "$" -> refPicker = k
                            else -> insert(when (k) { "Kč", "EUR", "JPY" -> " $k"; "=", "+", "-", "*", "/" -> " $k "; else -> k })
                        }
                    }, label = { Text(k) })
                }
            }
            HorizontalDivider()
            val density = LocalDensity.current
            val padPx = with(density) { 8.dp.toPx() }
            Box(
                Modifier.fillMaxWidth().drawBehind {
                    // Podbarvení řádků s chybou přes celou šířku
                    val l = layout ?: return@drawBehind
                    val starts = lineStarts(content.text)
                    for (i in errorLines) {
                        val from = starts.getOrNull(i) ?: continue
                        val to = (starts.getOrNull(i + 1)?.minus(1) ?: content.text.length).coerceAtMost(l.layoutInput.text.length)
                        val top = l.getLineTop(l.getLineForOffset(from.coerceAtMost(l.layoutInput.text.length)))
                        val bottom = l.getLineBottom(l.getLineForOffset(to))
                        drawRect(errorBg, Offset(0f, top + padPx), Size(size.width, bottom - top))
                    }
                },
            ) {
                BasicTextField(
                    value = content,
                    onValueChange = { if (it.text != content.text) dirty = true; content = it },
                    textStyle = textStyle,
                    visualTransformation = highlight,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    onTextLayout = { layout = it },
                    decorationBox = { inner ->
                        Box {
                            if (content.text.isEmpty()) Text(
                                "vydaj = 125 Kč\ndvojity = vydaj * 2  # komentář\nv_jenech = vydaj JPY\nzbyde = @ucet - vydaj",
                                style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)),
                            )
                            inner()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(0.6f).padding(vertical = 8.dp),
                )
                // Výsledky vedle řádků, zarovnané podle skutečné pozice řádku v textu.
                val l = layout
                if (l != null) {
                    lineStarts(content.text).forEachIndexed { i, start ->
                        val r = results.getOrNull(i)?.let { lineResultText(it, s.decimalComma) }
                        if (r != null && start <= l.layoutInput.text.length) {
                            val top = l.getLineTop(l.getLineForOffset(start.coerceAtMost(l.layoutInput.text.length)))
                            val mod = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.38f)
                                .offset { IntOffset(0, top.toInt() + padPx.toInt()) }
                            if (r.second) {
                                // Chyba: podržením se ukáže celá zpráva
                                val tip = rememberTooltipState(isPersistent = true)
                                Box(mod, contentAlignment = Alignment.TopEnd) {
                                    TooltipBox(
                                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                                        tooltip = { PlainTooltip { Text("Řádek ${i + 1}: ${r.first}") } },
                                        state = tip,
                                    ) {
                                        Text(
                                            "⚠ ${r.first}", style = textStyle.copy(fontSize = 11.sp), color = cs.error,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    r.first, style = textStyle.copy(fontWeight = FontWeight.SemiBold), color = cs.primary,
                                    maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = mod,
                                )
                            }
                        }
                    }
                }
            }
            if (cursorError != null) Text(
                "Řádek ${cursorLine + 1}: $cursorError",
                style = MaterialTheme.typography.bodySmall, color = cs.onErrorContainer,
                modifier = Modifier.fillMaxWidth().background(cs.errorContainer, RoundedCornerShape(6.dp)).padding(8.dp),
            )
            HorizontalDivider()
            Text(
                rates?.let { "Kurzy ČNB ze dne ${it.date.dayOfMonth}. ${it.date.monthValue}. ${it.date.year}" +
                    if (daysBack > 0) " (kurz ke dni ${java.time.LocalDate.ofEpochDay(rateDay).let { d -> "${d.dayOfMonth}. ${d.monthValue}." }}, " +
                        "před $daysBack ${if (daysBack == 1) "dnem" else "dny"})" else "" }
                    ?: "Kurzy nejsou stažené – převody měn nepůjdou (Více → Kurzy měn).",
                style = MaterialTheme.typography.bodySmall,
                color = if (daysBack > 0) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                IconButton(onClick = { rateCalendar = true }) {
                    Icon(Icons.Default.DateRange, "Kurz ke dni – kalendář", tint = MaterialTheme.colorScheme.primary)
                }
                listOf(0, 1, 2, 3, 7, 14, 30).forEach { d ->
                    androidx.compose.material3.FilterChip(
                        selected = daysBack == d, onClick = { rateDay = todayDay - d },
                        label = { Text(if (d == 0) "Kurz dnes" else "−$d d") },
                    )
                }
            }
            if (rateCalendar) {
                // Měny použité v poznámce (bez Kč), jinak EUR
                val used = remember(content.text) {
                    Regex("""\p{L}+|[€${'$'}¥£]""").findAll(content.text).mapNotNull { m ->
                        if (m.value.length == 1 && !m.value[0].isLetter()) cz.natsu.accountant.calc.Currencies.symbols[m.value[0]] else cz.natsu.accountant.calc.Currencies.resolve(m.value)
                    }.filter { it != "CZK" }.distinct().toList()
                }
                cz.natsu.accountant.ui.RateCalendarDialog(used.ifEmpty { listOf("EUR") }, java.time.LocalDate.ofEpochDay(rateDay),
                    onDismiss = { rateCalendar = false }) { d -> rateDay = d.toEpochDay(); rateCalendar = false }
            }
            pastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row {
                TextButton(onClick = { showPreview = !showPreview }) {
                    Text(if (showPreview) "Skrýt náhled s čísly" else "Náhled s čísly")
                }
                TextButton(onClick = { showHelp = !showHelp }) { Text(if (showHelp) "Skrýt nápovědu" else "Nápověda") }
            }
            if (showPreview) Card(Modifier.fillMaxWidth()) {
                Text(
                    remember(content.text, results, ctx, colors) { NoteRender.render(content.text, results, ctx, colors) },
                    style = textStyle, modifier = Modifier.padding(12.dp),
                )
            }
            if (showHelp) Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Text(
                    """
                    název = výraz        proměnná pro další řádky
                    a = 5; b = a * 2     víc výpočtů na řádku
                    # text               komentář do konce řádku
                    125 Kč, 10 EUR, ¥500 částka v měně
                    vydaj JPY            převod (také „in JPY“, „-> JPY“)
                    250 + 1 EUR          číslo bez měny = výchozí měna
                    @fio, @petr, @najem  zůstatek účtu, dluh osoby, plán
                                         (velikost písmen nevadí; @ nabídne seznam)
                    $                    součet účtů v přehledu
                    ${'$'}vse                 všechny aktivní účty
                    ${'$'}eur                 účty v EUR (výsledek v EUR)
                    ${'$'}sporeni             skupina nebo typ účtu
                    ${'$'}prijmy, ${'$'}vydaje     tento měsíc (účty v přehledu)
                    21 %                 = 0,21
                    round(x; 2), min, max, abs, floor, ceil
                    pracovni_dny()       pracovní dny tohoto měsíce
                    pracovni_dny(1)      minulého měsíce (n měsíců zpět)
                    dny_v_mesici(), den(), mesic(), rok()
                    """.trimIndent(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }

    refPicker?.let { start ->
        RefPickerDialog(fin.refOptions(), sumsOnly = start == "$", onDismiss = { refPicker = null }) { token ->
            refPicker = null
            insert(token)
        }
    }

    if (confirmDelete) {
        ConfirmDialog("Smazat poznámku?", "„${title.ifBlank { "Bez názvu" }}“ se smaže. Nejde to vrátit.", "Smazat", {
            scope.launch {
                dao.get(id)?.let { dao.delete(it) }
                dirty = false
                nav.popBackStack()
            }
        }, { confirmDelete = false })
    }
}

/** Výběr @ID nebo $součtu do poznámky: hledání, seznam po skupinách, u každého i aktuální hodnota. */
@Composable
private fun RefPickerDialog(options: List<cz.natsu.accountant.data.RefOption>, sumsOnly: Boolean, onDismiss: () -> Unit,
                            onPick: (String) -> Unit) {
    val ctx = rememberCalcContext()
    val s = rememberSettings()
    var q by remember { mutableStateOf("") }
    val list = options.filter { !sumsOnly || it.token.startsWith("$") }
        .filter { cz.natsu.accountant.ui.matchesQuery(q, it.token, it.label) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (sumsOnly) "Součet účtů" else "Vložit ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Hledat…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    list.groupBy { it.section }.forEach { (section, items) ->
                        item(key = "h$section") {
                            Text(section, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        }
                        items.forEach { o ->
                            item(key = o.token) {
                                val v = remember(o.token, ctx) { runCatching { ctx.refs(o.token.removePrefix("@")) }.getOrNull() }
                                Row(Modifier.fillMaxWidth().clickable { onPick(o.token) }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(o.token, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                        Text(o.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    v?.let { Text(Money.formatAmount(it.amount.setScale(2, java.math.RoundingMode.HALF_UP), it.currency, s.decimalComma),
                                        style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                    if (list.isEmpty()) item { Text("Nic nenalezeno", style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}
