package cz.natsu.accountant.ui

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.data.refOptions
import cz.natsu.accountant.ui.screens.RefPickerDialog
import cz.natsu.accountant.ui.screens.lineResultText
import kotlin.math.roundToInt

/**
 * Plovoucí tlačítko kalkulačky přes celou aplikaci (zapíná se v Nastavení).
 * Dá se přetáhnout; poloha se pamatuje.
 */
@Composable
fun FloatingCalculator(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("calculator", Context.MODE_PRIVATE) }
    var open by remember { mutableStateOf(false) }
    // poloha jako podíl šířky/výšky, ať sedí i po otočení
    var fx by remember { mutableFloatStateOf(prefs.getFloat("x", 0.04f)) }
    var fy by remember { mutableFloatStateOf(prefs.getFloat("y", 0.80f)) }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val btn = with(density) { 56.dp.toPx() }
        val w = (constraints.maxWidth - btn).coerceAtLeast(1f)
        val h = (constraints.maxHeight - btn).coerceAtLeast(1f)
        androidx.compose.material3.FloatingActionButton(
            onClick = { open = true },
            modifier = Modifier
                .offset { IntOffset((fx * w).roundToInt(), (fy * h).roundToInt()) }
                .size(56.dp)
                .pointerInput(w, h) {
                    detectDragGestures(
                        onDragEnd = { prefs.edit().putFloat("x", fx).putFloat("y", fy).apply() },
                    ) { change, drag ->
                        change.consume()
                        fx = (fx + drag.x / w).coerceIn(0f, 1f)
                        fy = (fy + drag.y / h).coerceIn(0f, 1f)
                    }
                },
        ) { Icon(Icons.Default.Calculate, "Kalkulačka") }
    }
    if (open) CalculatorDialog { open = false }
}

/**
 * Kalkulačka se stejnými možnostmi jako pole částky a poznámky: výrazy, měny (50 EUR),
 * @id (účet, pohyb, plán…), $součty účtů, proměnné (a = 5) a víc řádků. Text se pamatuje.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalculatorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("calculator", Context.MODE_PRIVATE) }
    val fin = rememberFinance()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val clipboard = LocalClipboardManager.current
    val container = LocalContainer.current
    var text by remember {
        val t = prefs.getString("text", "") ?: ""
        mutableStateOf(TextFieldValue(t, TextRange(t.length)))
    }
    var refPicker by remember { mutableStateOf<String?>(null) }
    fun save() = prefs.edit().putString("text", text.text).apply()
    fun insert(t: String) {
        val sel = text.selection
        val start = minOf(sel.start, sel.end)
        val end = maxOf(sel.start, sel.end)
        text = TextFieldValue(text.text.replaceRange(start, end, t), TextRange(start + t.length))
    }

    val results = remember(text.text, ctx) { runCatching { Calc.evaluateDocument(text.text, ctx) }.getOrDefault(emptyList()) }
    val lines = text.text.split('\n')
    // poslední řádek s výsledkem = hlavní výsledek
    val last = results.indices.reversed().firstNotNullOfOrNull { i ->
        results[i].takeIf { r -> r.statements.any { it.value != null } }
            ?.let { r -> r.statements.last { it.value != null }.value }
    }

    AlertDialog(
        onDismissRequest = { save(); onDismiss() },
        title = { Text("Kalkulačka") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    placeholder = { Text("120 + 3 * 45\n50 EUR\n@ucet - 2000\n\$vse", fontFamily = FontFamily.Monospace) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    minLines = 3, maxLines = 8, modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("+", "-", "*", "/", "(", ")", "%", "=", "@", "$", "Kč", "EUR", "USD").forEach { k ->
                        SuggestionChip(onClick = {
                            when (k) {
                                "@", "$" -> refPicker = k
                                "Kč", "EUR", "USD" -> insert(" $k")
                                "+", "-", "*", "/", "=" -> insert(" $k ")
                                else -> insert(k)
                            }
                        }, label = { Text(k) })
                    }
                }
                // výsledky jednotlivých řádků (u víc řádků)
                if (lines.size > 1) Column(Modifier.heightIn(max = 160.dp)) {
                    results.forEachIndexed { i, r ->
                        val res = lineResultText(r, s.decimalComma) ?: return@forEachIndexed
                        Row {
                            Text(lines.getOrElse(i) { "" }.trim(), Modifier.weight(1f).padding(end = 8.dp),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                            Text(res.first, style = MaterialTheme.typography.bodySmall,
                                color = if (res.second) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                val err = results.lastOrNull { r -> r.statements.isNotEmpty() }?.statements?.firstOrNull { it.error != null }?.error
                if (last != null) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    val shown = cz.natsu.accountant.money.Money.formatAmount(
                        last.amount.setScale(2, java.math.RoundingMode.HALF_UP), last.currency, s.decimalComma)
                    Text("= $shown", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(last.amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                            .let { if (s.decimalComma) it.replace('.', ',') else it }))
                    }) { Icon(Icons.Default.ContentCopy, "Kopírovat výsledek") }
                }
                if (err != null) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { save(); onDismiss() }) { Text("Zavřít") } },
        dismissButton = {
            Row {
                // vypne plovoucí tlačítko (zpátky jde zapnout v Nastavení)
                if (s.floatingCalc) TextButton(onClick = {
                    save(); onDismiss()
                    container.settings.update { it.copy(floatingCalc = false) }
                }) { Text("Skrýt") }
                TextButton(onClick = { text = TextFieldValue("") }) { Text("Vymazat") }
            }
        },
    )

    refPicker?.let { start ->
        RefPickerDialog(fin.refOptions(), sumsOnly = start == "$", onDismiss = { refPicker = null }) { token ->
            refPicker = null
            insert(token)
        }
    }
}
