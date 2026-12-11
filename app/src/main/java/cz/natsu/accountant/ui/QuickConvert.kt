package cz.natsu.accountant.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter

/** Tlačítko do lišty: rychlý převod měn podle uloženého lístku ČNB. */
@Composable
fun QuickConvertAction() {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Default.CurrencyExchange, "Převod měn") }
    if (open) QuickConvertDialog { open = false }
}

/**
 * Převodník: částka (i výpočet, třeba 3 * 1000), z měny → do měny, prohození.
 * Naposledy použité měny se pamatují.
 */
@Composable
fun QuickConvertDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("quick_convert", Context.MODE_PRIVATE) }
    val s = rememberSettings()
    val table = rememberRates()
    val ctx = rememberCalcContext()
    var amount by remember { mutableStateOf(prefs.getString("amount", "1000") ?: "1000") }
    var from by remember { mutableStateOf(prefs.getString("from", "EUR") ?: "EUR") }
    var to by remember { mutableStateOf(prefs.getString("to", s.defaultCurrency) ?: s.defaultCurrency) }
    fun save() = prefs.edit().putString("amount", amount).putString("from", from).putString("to", to).apply()

    val currencies = (listOf("CZK", s.defaultCurrency) + (table?.rates?.keys?.sorted() ?: Currencies.common)).distinct()
    // Výsledek: číslo bez měny je ve „z měny“, výraz s jinou měnou se přepočte taky
    val result: Pair<BigDecimal?, String?> = runCatching {
        if (amount.isBlank()) return@runCatching null to null
        val v = Calc.evaluateExpression(amount, ctx.copy(defaultCurrency = from)) ?: return@runCatching null to null
        val inFrom = if (v.currency == null || v.currency == from) v.amount else convert(v.amount, v.currency!!, from, ctx.rates)
        convert(inFrom, from, to, ctx.rates) to null
    }.getOrElse { e -> null to ((e as? CalcException)?.message ?: "Nejde spočítat") }
    val unit = runCatching { convert(BigDecimal.ONE, from, to, ctx.rates) }.getOrNull()

    fun fmt(v: BigDecimal, cur: String): String {
        // Malé částky (např. 1 JPY v Kč) s více desetinnými místy
        val scale = if (v.abs() < BigDecimal.ONE && v.signum() != 0) 4 else 2
        return Money.formatAmount(v.setScale(scale, RoundingMode.HALF_UP), cur, s.decimalComma)
    }

    AlertDialog(
        onDismissRequest = { save(); onDismiss() },
        title = { Text("Převod měn") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    amount, { amount = it }, label = { Text("Částka") }, singleLine = true,
                    isError = result.second != null,
                    supportingText = { Text(result.second ?: "Lze psát i výpočet, např. 3 * 1000") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dropdown("Z", currencies, from, { it }, { from = it }, Modifier.weight(1f))
                    IconButton(onClick = { val t = from; from = to; to = t }) { Icon(Icons.Default.SwapVert, "Prohodit měny") }
                    Dropdown("Do", currencies, to, { it }, { to = it }, Modifier.weight(1f))
                }
                result.first?.let {
                    Text(fmt(it, to), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
                unit?.let {
                    val n = Currencies.rateUnit(from, s.ratesPer100)
                    Text("$n $from = ${rateText(it.multiply(BigDecimal(n)), to, s.decimalComma)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    table?.let { "Kurz ČNB ze dne ${it.date.format(DateTimeFormatter.ofPattern("d. M. yyyy"))}" }
                        ?: "Kurzy nejsou stažené – v Kurzech měn klepni na Sync.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { save(); onDismiss() }) { Text("Zavřít") } },
    )
}

/** Kurz s až 4 desetinnými místy (např. 0,1587 Kč nebo 24,335 Kč). */
private fun rateText(v: BigDecimal, cur: String, decimalComma: Boolean): String {
    var r = v.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
    if (r.scale() < 2) r = r.setScale(2)
    val t = r.toPlainString().let { if (decimalComma) it.replace('.', ',') else it }
    return "$t ${Currencies.symbol(cur)}"
}
