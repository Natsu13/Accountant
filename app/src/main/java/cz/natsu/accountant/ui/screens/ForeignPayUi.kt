package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.ForeignPay
import cz.natsu.accountant.data.PayRate
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Kurzy ČNB platné v den platby; než se načtou, žádné. */
@Composable
internal fun rememberRatesOn(timestamp: Long): RateProvider {
    val rates = LocalContainer.current.rates
    val day = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    return produceState<RateProvider>(NoRates, day) { value = runCatching { rates.ratesOn(day) }.getOrNull() ?: NoRates }.value
}

/** Původní částka, kurz banky a srovnání s ČNB. */
@Composable
internal fun PayRateLines(r: PayRate, dc: Boolean, modifier: Modifier = Modifier) = Column(modifier) {
    ForeignPay.lines(r, dc).forEachIndexed { i, l ->
        Text(l, style = if (i == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = if (i == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Kolik stál přepočet měn u všech [txs] dohromady; null = žádná platba v cizí měně nebo se kurzy ještě načítají. */
@Composable
internal fun rememberPayRateTotal(txs: List<Transaction>, fin: FinanceState, currency: String, dc: Boolean): String? {
    val repo = LocalContainer.current.rates
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(txs, fin.accounts, currency, dc) {
        val rates = ForeignPay.days(txs, fin).associateWith { runCatching { repo.ratesOn(LocalDate.ofEpochDay(it)) }.getOrNull() ?: NoRates }
        text = ForeignPay.totalText(ForeignPay.total(txs, fin, currency) { rates[it] ?: NoRates }, currency, dc)
    }
    return text
}

/** „Doplnit skutečnou částku“: kolik banka opravdu strhla v měně účtu. */
@Composable
internal fun RealAmountDialog(currency: String, start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var expr by remember { mutableStateOf(start) }
    val eval = evaluateAmount(expr, currency, rememberCalcContext())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Skutečná částka") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Kolik ti banka opravdu strhla nebo připsala? Najdeš to v bankovní aplikaci.")
                AmountField(expr, { expr = it }, currency, "Částka podle banky")
            }
        },
        confirmButton = { TextButton({ onSave(expr) }, enabled = (eval.minor ?: 0) > 0) { Icon(Icons.Default.Check, null, Modifier.padding(end = 6.dp)); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Icon(Icons.Default.Close, null, Modifier.padding(end = 6.dp)); Text("Zrušit") } },
    )
}

@Composable
internal fun RealAmountButton(onClick: () -> Unit) =
    ActionButton(Icons.Default.Edit, "Doplnit skutečnou částku", Modifier.fillMaxWidth(), primary = false, onClick = onClick)
