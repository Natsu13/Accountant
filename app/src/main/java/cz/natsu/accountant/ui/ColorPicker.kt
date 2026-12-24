@file:OptIn(ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.data.Vouchers

private val HUES = List(7) { Color.hsv(it * 60f % 360f, 1f, 1f) }
private fun hex(argb: Int) = "%06X".format(argb and 0xFFFFFF)
private fun onColor(argb: Int) = if (Vouchers.darkText(argb)) Color.Black else Color.White

/** Pár hotových barev a poslední kolečko pro namíchání vlastní. */
@Composable
fun ColorPicker(selected: Int, colors: List<Int> = Palette.quick, onSelect: (Int) -> Unit) {
    var mixing by remember { mutableStateOf(false) }
    val ring = MaterialTheme.colorScheme.onSurface
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { c ->
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color(c)).then(if (c == selected) Modifier.border(3.dp, ring, CircleShape) else Modifier)
                    .clickable { onSelect(c) }.semantics { contentDescription = "Barva #${hex(c)}" },
                contentAlignment = Alignment.Center,
            ) { if (c == selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = onColor(c)) }
        }
        val custom = selected !in colors
        Box(Modifier.size(32.dp).clip(CircleShape).background(Brush.sweepGradient(HUES)).clickable { mixing = true }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(24.dp).background(if (custom) Color(selected) else MaterialTheme.colorScheme.surface, CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (custom) Icons.Default.Check else Icons.Default.Colorize, "Vlastní barva", Modifier.size(16.dp), tint = if (custom) onColor(selected) else ring)
            }
        }
    }
    if (mixing) ColorMixDialog(selected, { mixing = false }) { mixing = false; onSelect(it) }
}

/** Tažení i klepnutí; vrací polohu 0..1 v obou osách. */
private fun Modifier.track(onMove: (Float, Float) -> Unit) = pointerInput(Unit) {
    fun at(o: Offset) = onMove((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
    awaitEachGesture {
        val d = awaitFirstDown(); d.consume(); at(d.position)
        drag(d.id) { it.consume(); at(it.position) }
    }
}

private fun DrawScope.knob(center: Offset, fill: Color) {
    drawCircle(fill, 11.dp.toPx(), center)
    drawCircle(Color.White, 11.dp.toPx(), center, style = Stroke(3.dp.toPx()))
    drawCircle(Color.Black.copy(alpha = 0.5f), 12.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
}

@Composable
private fun ColorMixDialog(start: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    var text by remember { mutableStateOf(hex(start)) }
    var argb by remember { mutableIntStateOf(start or 0xFF000000.toInt()) }
    fun mixed() { argb = Color.hsv(h, s, v).toArgb(); text = hex(argb) }
    val valid = Regex("[0-9a-fA-F]{6}").matches(text)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Vlastní barva") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = "Sytost a jas" }.track { x, y -> s = x; v = 1f - y; mixed() }) {
                    val r = CornerRadius(12.dp.toPx())
                    drawRoundRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(h, 1f, 1f))), cornerRadius = r)
                    drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = r)
                    knob(Offset(s * size.width, (1f - v) * size.height), Color(argb))
                }
                Canvas(Modifier.fillMaxWidth().height(28.dp).semantics { contentDescription = "Odstín" }.track { x, _ -> h = (x * 360f).coerceAtMost(359.9f); mixed() }) {
                    val bar = 14.dp.toPx()
                    drawRoundRect(Brush.horizontalGradient(HUES), Offset(0f, (size.height - bar) / 2), Size(size.width, bar), CornerRadius(bar / 2))
                    knob(Offset(h / 360f * size.width, size.height / 2), Color.hsv(h, 1f, 1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).background(Color(argb), RoundedCornerShape(12.dp)))
                    OutlinedTextField(text, { t ->
                        text = t.trim().removePrefix("#").take(6).uppercase()
                        text.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { c ->
                            argb = c or 0xFF000000.toInt()
                            android.graphics.Color.colorToHSV(argb, hsv); h = hsv[0]; s = hsv[1]; v = hsv[2]
                        }
                    }, Modifier.weight(1f), label = { Text("Kód barvy") }, prefix = { Text("#") }, singleLine = true, isError = !valid)
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onPick(argb) }) { Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}
