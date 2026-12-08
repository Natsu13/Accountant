package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.FlowGraph
import cz.natsu.accountant.data.FlowMode
import cz.natsu.accountant.data.MoneyFlow
import cz.natsu.accountant.data.MonthlyReport
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import java.time.LocalDate
import java.time.YearMonth

/** Graf toku peněz (Sankey) za měsíc rozpočtu: odkud peníze přišly a kam odešly. */
@Composable
fun FlowScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val today = remember { LocalDate.now() }
    val current = remember(s.budgetStartDay) { Budgets.monthOf(today, s.budgetStartDay) }
    var monthText by rememberSaveable { mutableStateOf(current.toString()) }
    var modeName by rememberSaveable { mutableStateOf(FlowMode.ACCOUNTS.name) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val month = YearMonth.parse(monthText)
    val mode = FlowMode.valueOf(modeName)
    val cur = s.defaultCurrency
    val dc = s.decimalComma
    fun money(v: Long) = Money.format(v, cur, dc)

    AppScaffold(title = "Tok peněz", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val range = Budgets.period(month, s.budgetStartDay)
        val g = remember(fin, rates, month, mode, cur, s.budgetStartDay) { MoneyFlow.build(fin, range, rates, cur, mode) }
        val sel = selected?.takeIf { id -> g.nodes.any { it.id == id } }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { monthText = month.minusMonths(1).toString(); selected = null }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí měsíc")
                    }
                    Text(MonthlyReport.monthName(month).replaceFirstChar { it.uppercase() }, Modifier.weight(1f),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    IconButton(enabled = month < current, onClick = { monthText = month.plusMonths(1).toString(); selected = null }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další měsíc")
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    FlowMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(selected = mode == m, onClick = { modeName = m.name; selected = null },
                            shape = SegmentedButtonDefaults.itemShape(i, FlowMode.entries.size)) { Text(m.label) }
                    }
                }
                Text("Příjmy ${money(g.income)} · výdaje ${money(g.expense)} · " +
                    (if (g.net >= 0) "uspořeno ${money(g.net)}" else "z úspor ${money(-g.net)}"),
                    Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
            if (g.nodes.isEmpty()) item {
                Text("V tomhle měsíci nejsou žádné příjmy ani výdaje na účtech v přehledu.", Modifier.padding(16.dp))
            } else {
                item {
                    SankeyChart(g, sel, { selected = if (it == selected) null else it }, ::money)
                    Text("Klepni na uzel pro podrobnosti, dvěma prsty nebo dvojklepem přiblížíš." +
                        if (mode == FlowMode.ACCOUNTS) " Vlevo účet, kam peníze přišly, vpravo účet, ze kterého se platilo." else "",
                        Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val shown = sel?.let { id -> g.node(id) }
                if (shown != null) {
                    item { SectionTitle("${shown.label}: ${money(shown.value)}") }
                    val ins = g.links.filter { it.to == shown.id }.sortedByDescending { it.value }
                    val outs = g.links.filter { it.from == shown.id }.sortedByDescending { it.value }
                    if (ins.isNotEmpty()) item { Text("Přišlo z", Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.labelLarge) }
                    items(ins, key = { "i" + it.from }) { l -> FlowRow(g.node(l.from).label, g.node(l.from).color, money(l.value), l.value, shown.value) }
                    if (outs.isNotEmpty()) item { Text("Odešlo do", Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.labelLarge) }
                    items(outs, key = { "o" + it.to }) { l -> FlowRow(g.node(l.to).label, g.node(l.to).color, money(l.value), l.value, shown.value) }
                } else {
                    item { SectionTitle("Největší výdaje") }
                    val last = g.columns - 1
                    items(g.nodes.filter { it.column == last && it.id != "rest" }, key = { it.id }) { n ->
                        FlowRow(n.label, n.color, money(n.value), n.value, g.expense)
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowRow(label: String, color: Int, amount: String, value: Long, of: Long) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ColorDot(color)
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (of > 0) Text("${value * 100 / of} %", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(amount, fontWeight = FontWeight.Medium)
    }
}

/** Sankey: uzly ve sloupcích, pruhy mezi sousedními sloupci (šířka = částka). */
@Composable
private fun SankeyChart(g: FlowGraph, selected: String?, onSelect: (String) -> Unit, money: (Long) -> String) {
    val measurer = rememberTextMeasurer()
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val perCol = g.nodes.groupBy { it.column }.values.maxOf { it.size }
    val height = (perCol * 44 + 40).coerceAtLeast(320).dp
    var hit by remember { mutableStateOf<List<Pair<Rect, String>>>(emptyList()) }
    // přiblížení: zoom 1–5×, posun v rámci grafu (levý horní roh = 0,0)
    var zoom by remember(g) { mutableStateOf(1f) }
    var offset by remember(g) { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    fun clamp(o: Offset, z: Float) = Offset(
        o.x.coerceIn(box.width * (1 - z), 0f), o.y.coerceIn(box.height * (1 - z), 0f))
    Box(Modifier.fillMaxWidth().height(height).clipToBounds().onSizeChanged { box = it }.pointerInput(g) {
        // dva prsty = přiblížení a posun; jeden prst posouvá jen přiblížený graf (jinak roluje stránka)
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val ev = awaitPointerEvent()
                val fingers = ev.changes.count { it.pressed }
                if (fingers >= 2 || zoom > 1f) {
                    val z = ev.calculateZoom()
                    val pan = ev.calculatePan()
                    val c = ev.calculateCentroid(useCurrent = true)
                    val nz = (zoom * z).coerceIn(1f, 5f)
                    if (c != Offset.Unspecified) offset = clamp(c - (c - offset) * (nz / zoom) + pan, nz)
                    zoom = nz
                    if (zoom == 1f) offset = Offset.Zero
                    ev.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (ev.changes.any { it.pressed })
        }
    }) {
            Canvas(Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y
            }.padding(horizontal = 12.dp, vertical = 8.dp).pointerInput(g) {
                detectTapGestures(
                    onDoubleTap = { p ->
                        // dvojklep: přiblížit 2,5× na místo klepnutí, podruhé zpět
                        if (zoom > 1f) { zoom = 1f; offset = Offset.Zero } else {
                            val inBox = p + Offset(12.dp.toPx(), 8.dp.toPx())
                            offset = clamp(inBox - inBox * 2.5f, 2.5f); zoom = 2.5f
                        }
                    },
                    onTap = { p -> hit.firstOrNull { it.first.inflate(8f).contains(p) }?.let { onSelect(it.second) } },
                )
            }) {
                val gap = 10.dp.toPx()
                val lay = MoneyFlow.layout(g, size.width, size.height, 10.dp.toPx(), gap)
                val labelW = lay.labelW - 4.dp.toPx()
                val rects = lay.boxes.mapValues { (_, b) -> Rect(Offset(b.x, b.y), Size(b.w, b.h)) }
                val related = selected?.let { s -> g.links.filter { it.from == s || it.to == s }.toSet() }
                val bands = mutableListOf<Pair<Rect, String>>()
                val labelBottom = HashMap<Int, Float>()
                for (b in lay.bands) {
                    val mx = (b.x0 + b.x1) / 2
                    val path = Path().apply {
                        moveTo(b.x0, b.y0); cubicTo(mx, b.y0, mx, b.y1, b.x1, b.y1)
                        lineTo(b.x1, b.y1 + b.w); cubicTo(mx, b.y1 + b.w, mx, b.y0 + b.w, b.x0, b.y0 + b.w); close()
                    }
                    val alpha = when { related == null -> 0.35f; b.link in related -> 0.6f; else -> 0.08f }
                    drawPath(path, Color(b.link.color).copy(alpha = alpha))
                }
                for (n in g.nodes) {
                    val r = rects[n.id]!!
                    val dim = selected != null && selected != n.id && related?.none { it.from == n.id || it.to == n.id } == true
                    drawRect(Color(n.color).copy(alpha = if (dim) 0.3f else 1f), r.topLeft, r.size)
                    bands += r.copy(right = r.right + labelW) to n.id
                    val text = "${n.label}\n${money(n.value)}"
                    val style = TextStyle(fontSize = 11.sp, color = if (dim) muted else onSurface, lineHeight = 13.sp)
                    val layout = measurer.measure(text, style, overflow = TextOverflow.Ellipsis, maxLines = 2,
                        constraints = Constraints(maxWidth = labelW.toInt().coerceAtLeast(1)))
                    // popisky se nesmí překrývat: posunout pod předchozí, jinak vynechat (jsou v seznamu pod grafem)
                    val ty = maxOf(r.center.y - layout.size.height / 2f, labelBottom[n.column] ?: 0f, 0f)
                    if (ty + layout.size.height <= size.height + 4f) {
                        drawText(layout, topLeft = Offset(r.right + 4.dp.toPx(), ty))
                        labelBottom[n.column] = ty + layout.size.height + 2f
                    }
                }
                hit = bands
            }
        if (zoom > 1f) androidx.compose.material3.FilledTonalButton(
            onClick = { zoom = 1f; offset = Offset.Zero },
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) { Text("${"%.1f".format(zoom).replace('.', ',')}× · zpět") }
    }
}
