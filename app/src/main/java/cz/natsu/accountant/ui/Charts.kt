package cz.natsu.accountant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

data class Slice(val label: String, val value: Double, val color: Int, val valueText: String)

/** Víc než [max] výsečí → zbytek do „Ostatní“ (šedá), aby se barvy nedaly splést. */
fun foldSlices(slices: List<Slice>, max: Int, otherText: (Double) -> String): List<Slice> {
    val sorted = slices.filter { it.value > 0 }.sortedByDescending { it.value }
    if (sorted.size <= max) return sorted
    val rest = sorted.drop(max - 1)
    val sum = rest.sumOf { it.value }
    return sorted.take(max - 1) + Slice("Ostatní (${rest.size})", sum, 0xFF9E9E9E.toInt(), otherText(sum))
}

/**
 * Prstencový graf s legendou. Tenký prstenec, mezery mezi výsečemi, legenda vždy (od 2 položek),
 * hodnoty v barvě textu – barvu nese jen tečka/výseč. Klepnutím na výseč nebo legendu se vybere.
 */
@Composable
fun DonutChart(slices: List<Slice>, centerTitle: String, centerValue: String, wide: Boolean, modifier: Modifier = Modifier) {
    var selected by remember(slices) { mutableStateOf<Int?>(null) }
    val total = slices.sumOf { it.value }
    if (slices.isEmpty() || total <= 0) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Za období nic", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val surface = MaterialTheme.colorScheme.surfaceContainerHighest
    val sel = selected?.let { slices.getOrNull(it) }

    val chart: @Composable (Modifier) -> Unit = { m ->
        Box(m, contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(slices) {
                    detectTapGestures { p ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = min(size.width, size.height) / 2f
                        val d = hypot(p.x - c.x, p.y - c.y)
                        if (d < r * 0.55f || d > r) { selected = null; return@detectTapGestures }
                        var ang = Math.toDegrees(atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())) + 90
                        if (ang < 0) ang += 360
                        var acc = 0.0
                        selected = slices.indexOfFirst { s -> acc += s.value / total * 360; ang <= acc }.takeIf { it >= 0 }
                    }
                },
            ) {
                // Kruh o průměru kratší strany, vycentrovaný – nikdy nepřeteče dlaždici
                val dia = min(size.width, size.height)
                val stroke = dia * 0.16f
                val topLeft = Offset((size.width - dia) / 2f + stroke / 2f, (size.height - dia) / 2f + stroke / 2f)
                val arcSize = Size(dia - stroke, dia - stroke)
                val gapDeg = if (slices.size > 1) Math.toDegrees((2.dp.toPx() / (arcSize.width / 2f)).toDouble()).toFloat() else 0f
                var start = -90f
                slices.forEachIndexed { i, s ->
                    val sweep = (s.value / total * 360).toFloat()
                    val dim = selected != null && selected != i
                    drawArc(
                        color = Color(s.color).copy(alpha = if (dim) 0.35f else 1f),
                        startAngle = start + gapDeg / 2, sweepAngle = (sweep - gapDeg).coerceAtLeast(0.5f),
                        useCenter = false, topLeft = topLeft, size = arcSize,
                        style = Stroke(width = if (selected == i) stroke * 1.15f else stroke),
                    )
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(0.6f)) {
                Text(sel?.label ?: centerTitle, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Částka se zmenší, aby se vešla celá do středu
                androidx.compose.foundation.text.BasicText(
                    sel?.valueText ?: centerValue,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                        minFontSize = 8.sp, maxFontSize = 15.sp, stepSize = 0.5.sp,
                    ),
                )
                if (sel != null) Text("%.0f %%".format(sel.value / total * 100), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val legend: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            slices.forEachIndexed { i, s ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().pointerInput(i) { detectTapGestures { selected = if (selected == i) null else i } },
                ) {
                    ColorDot(s.color, 10.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(s.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal)
                    Text(s.valueText, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (wide) {
        Row(modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            chart(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
            legend(Modifier.weight(1f))
        }
    } else {
        Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            chart(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp))
            legend(Modifier.fillMaxWidth())
        }
    }
}

/**
 * Čárový graf jedné řady (název nese titulek dlaždice, legenda není potřeba).
 * Tažením prstu se ukáže hodnota dne (zaměřovač).
 */
@Composable
fun LineChart(
    points: List<Pair<String, Long>>, format: (Long) -> String, lineColor: Color, modifier: Modifier = Modifier,
    /** false = osa y podle rozsahu hodnot (kurzy), true = od nuly (zůstatky). */
    zeroBased: Boolean = true,
    /** Hranice (např. „pod tímhle je málo“) – čárkovaná čára, když je v rozsahu grafu. */
    threshold: Long? = null,
    thresholdColor: Color = Color(0xFFE53935),
    /** Druhá řada na porovnání (stejné body) – šedá čárkovaná čára. */
    compare: List<Long>? = null,
) {
    if (points.size < 2) return
    var hover by remember(points) { mutableStateOf<Int?>(null) }
    val lo = minOf(points.minOf { it.second }, compare?.minOrNull() ?: Long.MAX_VALUE)
    val hi = maxOf(points.maxOf { it.second }, compare?.maxOrNull() ?: Long.MIN_VALUE)
    val pad = if (zeroBased) 0L else maxOf((hi - lo) / 8, 1L)
    val minV = if (zeroBased) min(0L, lo) else lo - pad
    val maxV = (hi + pad).coerceAtLeast(minV + 1)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(modifier) {
        val h = hover
        Text(
            if (h != null) "${points[h].first}: ${format(points[h].second)}"
            else "${points.first().first} → ${points.last().first}: ${format(points.last().second)}",
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)
                .pointerInput(points) {
                    fun pick(x: Float) { hover = ((x / size.width) * (points.size - 1)).toInt().coerceIn(0, points.size - 1) }
                    detectDragGestures(onDragEnd = { hover = null }, onDragCancel = { hover = null }) { c, _ -> pick(c.position.x) }
                }
                .pointerInput(points) { detectTapGestures { p -> hover = ((p.x / size.width) * (points.size - 1)).toInt().coerceIn(0, points.size - 1) } },
        ) {
            fun x(i: Int) = i * size.width / (points.size - 1)
            fun y(v: Long) = size.height - ((v - minV).toFloat() / (maxV - minV)) * size.height
            // Nula jako vodítko (recesivní)
            if (zeroBased) drawLine(grid, Offset(0f, y(0)), Offset(size.width, y(0)), strokeWidth = 1.dp.toPx())
            else drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            if (threshold != null && threshold in minV..maxV) drawLine(
                thresholdColor.copy(alpha = 0.7f), Offset(0f, y(threshold)), Offset(size.width, y(threshold)), strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
            if (compare != null && compare.size == points.size) {
                val other = Path()
                compare.forEachIndexed { i, v -> if (i == 0) other.moveTo(x(i), y(v)) else other.lineTo(x(i), y(v)) }
                drawPath(other, ink.copy(alpha = 0.45f), style = Stroke(width = 1.5.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            }
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p.second)) else path.lineTo(x(i), y(p.second)) }
            drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            hover?.let { i ->
                drawLine(ink.copy(alpha = 0.5f), Offset(x(i), 0f), Offset(x(i), size.height), strokeWidth = 1.dp.toPx())
                drawCircle(surface, radius = 6.dp.toPx(), center = Offset(x(i), y(points[i].second)))
                drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset(x(i), y(points[i].second)))
            }
        }
    }
}

/**
 * Vodorovné sloupce (např. kategorie): popisek, sloupec v barvě položky s kulatým koncem, hodnota.
 * Každý sloupec je přímo popsaný, takže legenda není potřeba.
 */
@Composable
fun HorizontalBars(items: List<Slice>, modifier: Modifier = Modifier) {
    if (items.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Za období nic", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val max = items.maxOf { it.value }.coerceAtLeast(1e-9)
    var selected by remember(items) { mutableStateOf<Int?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { i, s ->
            Column(Modifier.fillMaxWidth().pointerInput(i) { detectTapGestures { selected = if (selected == i) null else i } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal)
                    Text(s.valueText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Canvas(Modifier.fillMaxWidth().padding(top = 2.dp).height(8.dp)) {
                    val w = (s.value / max * size.width).toFloat().coerceAtLeast(2.dp.toPx())
                    val dim = selected != null && selected != i
                    drawRoundRect(
                        Color(s.color).copy(alpha = if (dim) 0.35f else 1f),
                        size = Size(w, size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                    )
                }
            }
        }
    }
}

data class BarSeries(val name: String, val color: Int)
data class BarGroup(val label: String, val values: List<Double>)

/**
 * Svislé seskupené sloupce (např. příjmy × výdaje po měsících). Jedna osa, sloupce od nuly,
 * mezera 2 dp mezi sloupci, legenda od 2 řad. Klepnutím na skupinu se ukážou její hodnoty.
 */
@Composable
fun ColumnChart(groups: List<BarGroup>, series: List<BarSeries>, format: (Double) -> String, modifier: Modifier = Modifier,
                /** Čárkovaná hranice (např. denní limit). */
                limit: Double? = null) {
    if (groups.isEmpty()) return
    var selected by remember(groups) { mutableStateOf<Int?>(null) }
    val max = maxOf(groups.flatMap { it.values }.maxOrNull() ?: 0.0, limit ?: 0.0, 1e-9)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        val sel = selected
        Text(
            if (sel != null) groups[sel].label + ": " + series.indices.joinToString(" · ") { "${series[it].name} ${format(groups[sel].values.getOrElse(it) { 0.0 })}" }
            else if (limit != null) "Limit ${format(limit)} na den" else "Klepni na sloupec pro hodnoty",
            style = MaterialTheme.typography.labelSmall, color = label, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (series.size >= 2) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 2.dp)) {
            series.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(s.color, 8.dp); Spacer(Modifier.width(4.dp))
                    Text(s.name, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp).pointerInput(groups) {
                detectTapGestures { p ->
                    val i = (p.x / (size.width / groups.size)).toInt().coerceIn(0, groups.size - 1)
                    selected = if (selected == i) null else i
                }
            },
        ) {
            val labelH = 14.dp.toPx()
            val chartH = size.height - labelH
            val slot = size.width / groups.size
            val gap = 2.dp.toPx()
            val groupW = slot * 0.7f
            val barW = ((groupW - gap * (series.size - 1)) / series.size).coerceAtLeast(1f)
            drawLine(grid, Offset(0f, chartH), Offset(size.width, chartH), strokeWidth = 1.dp.toPx())
            if (limit != null && limit > 0) (chartH - (limit / max * chartH).toFloat()).let { y ->
                drawLine(label, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            }
            // Při mnoha sloupcích jen každý několikátý popisek, aby se nepřekrývaly
            val labelStep = kotlin.math.ceil(30.dp.toPx() / slot).toInt().coerceAtLeast(1)
            groups.forEachIndexed { gi, g ->
                val x0 = gi * slot + (slot - groupW) / 2
                g.values.forEachIndexed { si, v ->
                    val h = (v / max * chartH).toFloat()
                    if (h <= 0f) return@forEachIndexed
                    val dim = selected != null && selected != gi
                    val c = Color(series[si].color).copy(alpha = if (dim) 0.35f else 1f)
                    val r = minOf(4.dp.toPx(), barW / 2, h)
                    val left = x0 + si * (barW + gap)
                    // Zaoblený jen horní konec, dole sedí na nule
                    drawRoundRect(c, Offset(left, chartH - h), Size(barW, h), androidx.compose.ui.geometry.CornerRadius(r))
                    drawRect(c, Offset(left, chartH - minOf(r, h)), Size(barW, minOf(r, h)))
                }
                if (gi % labelStep == 0) drawContext.canvas.nativeCanvas.drawText(
                    g.label, gi * slot + slot / 2, size.height,
                    android.graphics.Paint().apply {
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = 10.dp.toPx(); isAntiAlias = true
                        color = android.graphics.Color.argb((label.alpha * 255).toInt(), (label.red * 255).toInt(),
                            (label.green * 255).toInt(), (label.blue * 255).toInt())
                    },
                )
            }
        }
    }
}

/**
 * Schodový graf ceny v čase: [steps] = (od dne, cena), osa x podle skutečných dat až do [until].
 * Body na změnách, klepnutím se ukáže cena v daném období. Osa y od nuly, aby nárůst nebyl přehnaný.
 */
@Composable
fun StepChart(
    steps: List<Pair<java.time.LocalDate, Long>>, until: java.time.LocalDate,
    format: (Long) -> String, label: (java.time.LocalDate) -> String, lineColor: Color, modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    var hover by remember(steps) { mutableStateOf<Int?>(null) }
    val start = steps.first().first.toEpochDay()
    val end = maxOf(until.toEpochDay(), steps.last().first.toEpochDay() + 1)
    // Osa y kolem rozsahu cen (s rezervou), aby byla změna vidět; spodek popsaný v textu nad grafem
    val hi = steps.maxOf { it.second }.toFloat()
    val lo = steps.minOf { it.second }.toFloat()
    val pad = maxOf((hi - lo) * 0.6f, hi * 0.05f, 1f)
    val minV = (lo - pad).coerceAtLeast(0f)
    val maxV = hi + pad * 0.5f
    val grid = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surface
    Column(modifier) {
        val h = hover
        Text(
            if (h != null) "od ${label(steps[h].first)}: ${format(steps[h].second)}"
            else "Teď: ${format(steps.last { it.first <= until }.second)}",
            style = MaterialTheme.typography.labelMedium, maxLines = 1,
        )
        Canvas(
            Modifier.fillMaxWidth().height(140.dp).padding(top = 8.dp, bottom = 4.dp).pointerInput(steps) {
                detectTapGestures { p ->
                    val day = start + (p.x / size.width) * (end - start)
                    hover = steps.indexOfLast { it.first.toEpochDay() <= day }.coerceAtLeast(0)
                }
            },
        ) {
            fun x(d: Long) = (d - start).toFloat() / (end - start) * size.width
            fun y(v: Long) = size.height - (v - minV) / (maxV - minV) * size.height
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            val path = Path()
            steps.forEachIndexed { i, (d, v) ->
                val px = x(d.toEpochDay())
                if (i == 0) path.moveTo(px, y(v)) else { path.lineTo(px, y(steps[i - 1].second)); path.lineTo(px, y(v)) }
            }
            path.lineTo(size.width, y(steps.last().second))
            drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            steps.forEachIndexed { i, (d, v) ->
                val c = Offset(x(d.toEpochDay()), y(v))
                drawCircle(surface, radius = (if (i == hover) 7 else 5).dp.toPx(), center = c)
                drawCircle(lineColor, radius = (if (i == hover) 5f else 3.5f).dp.toPx(), center = c)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(label(steps.first().first), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(label(java.time.LocalDate.ofEpochDay(end)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
