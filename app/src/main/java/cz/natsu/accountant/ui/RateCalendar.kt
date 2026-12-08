package cz.natsu.accountant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.natsu.accountant.calc.Currencies
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Kalendář kurzů ČNB: u každého dne kurz vybrané měny (za 1 jednotku, u JPY apod. podle nastavení za 100).
 * Dny bez vlastního lístku (víkend, svátek) platí podle posledního vyhlášeného – ukazují se šedě.
 * Klepnutím na den se vybere datum kurzu.
 */
@Composable
fun RateCalendarDialog(
    currencies: List<String>, selected: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit,
) {
    val container = LocalContainer.current
    val s = rememberSettings()
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    var code by remember { mutableStateOf(currencies.firstOrNull() ?: "EUR") }
    var points by remember { mutableStateOf<Map<Long, Double>>(emptyMap()) }
    var loading by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    val unit = Currencies.rateUnit(code, s.ratesPer100)

    LaunchedEffect(month, code) {
        loading = true
        // O týden dřív, aby i první dny měsíce měly předchozí lístek
        val from = month.atDay(1).minusDays(7)
        points = container.rates.historySince(code, from).associate { it.date to it.rate }
        if (points.keys.none { it >= month.atDay(1).toEpochDay() } && month.atDay(1) <= today) {
            offline = container.rates.ensureHistory(from).isFailure
            points = container.rates.historySince(code, from).associate { it.date to it.rate }
        }
        loading = false
    }

    fun rateOn(d: LocalDate): Pair<Double, Boolean>? {
        val key = d.toEpochDay()
        points[key]?.let { return it to true }
        return points.filterKeys { it < key }.maxByOrNull { it.key }?.value?.let { it to false }
    }

    fun fmt(v: Double): String {
        val r = BigDecimal(v * unit).setScale(if (v * unit >= 100) 2 else 3, RoundingMode.HALF_UP).toPlainString()
        return if (s.decimalComma) r.replace('.', ',') else r
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kurz ke dni") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (currencies.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    currencies.take(4).forEach { c -> FilterChip(code == c, { code = c }, label = { Text(c) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí měsíc") }
                    Text(
                        month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.forLanguageTag("cs"))
                            .replaceFirstChar { it.uppercase() } + " ${month.year}",
                        Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall,
                    )
                    IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.from(today)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další měsíc")
                    }
                }
                Text("Kč za $unit $code", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row {
                    listOf("Po", "Út", "St", "Čt", "Pá", "So", "Ne").forEach {
                        Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                    }
                }
                val first = month.atDay(1)
                val offset = first.dayOfWeek.value - 1
                val cells = offset + month.lengthOfMonth()
                for (week in 0 until (cells + 6) / 7) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (dow in 0 until 7) {
                        val dayNo = week * 7 + dow - offset + 1
                        Box(Modifier.weight(1f).aspectRatio(0.8f)) {
                            if (dayNo in 1..month.lengthOfMonth()) {
                                val d = month.atDay(dayNo)
                                val future = d > today
                                val r = if (future) null else rateOn(d)
                                val isSel = d == selected
                                val cs = MaterialTheme.colorScheme
                                Column(
                                    Modifier.matchParentSizeCompat()
                                        .background(if (isSel) cs.primaryContainer else Color.Transparent, RoundedCornerShape(6.dp))
                                        .then(if (d == today) Modifier.border(1.dp, cs.primary, RoundedCornerShape(6.dp)) else Modifier)
                                        .clickable(enabled = !future) { onPick(d) }
                                        .padding(1.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                                ) {
                                    Text("$dayNo", style = MaterialTheme.typography.bodySmall,
                                        color = if (future) cs.outline else if (dow >= 5) cs.error else cs.onSurface)
                                    r?.let { (v, own) ->
                                        Text(fmt(v), fontSize = 9.sp, maxLines = 1,
                                            color = if (own) cs.primary else cs.outline)
                                    }
                                }
                            }
                        }
                    }
                }
                if (offline) Text("Bez internetu – jen uložená historie.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(today) }) { Text("Dnes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

private fun Modifier.matchParentSizeCompat() = this.then(Modifier.fillMaxWidth()).then(Modifier.aspectRatio(0.8f))
