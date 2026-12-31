@file:OptIn(ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money

/** Výsledek pole pro částku: [minor] v měně pole, nebo chyba. Prázdné pole = vše null. */
data class AmountEval(val minor: Long?, val text: String?, val error: String?)

fun evaluateAmount(expr: String, currency: String, base: CalcContext): AmountEval {
    if (expr.isBlank()) return AmountEval(null, null, null)
    // Číslo bez měny v poli znamená měnu pole (účtu).
    val ctx = base.copy(defaultCurrency = currency)
    return try {
        val v = Calc.evaluateExpression(expr, ctx) ?: return AmountEval(null, null, null)
        val amount = if (v.currency == null || v.currency == currency) v.amount
        else convert(v.amount, v.currency!!, currency, ctx.rates)
        val minor = Money.toMinor(amount, currency)
        AmountEval(minor, Money.format(minor, currency, ctx.decimalComma), null)
    } catch (e: CalcException) {
        AmountEval(null, null, e.message)
    } catch (e: ArithmeticException) {
        AmountEval(null, null, "Číslo je příliš velké")
    }
}

/**
 * Pole pro částku s kalkulačkou: přijme výraz (120 + 3 * 45), měnu (50 EUR → převod do [currency])
 * i odkaz @id. Výsledek ukazuje pod polem.
 */
@Composable
fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    currency: String,
    label: String,
    modifier: Modifier = Modifier,
    allowNegative: Boolean = false,
    hint: String = "Lze psát výpočet: 120 + 3 * 45, 50 EUR, @ucet",
    /** S [onCurrency] se měna vybírá přímo v poli. */
    currencies: List<String> = emptyList(),
    onCurrency: ((String) -> Unit)? = null,
) {
    val ctx = rememberCalcContext()
    val eval = remember(value, currency, ctx) { evaluateAmount(value, currency, ctx) }
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (tfv.text != value) tfv = TextFieldValue(value, TextRange(value.length))
    }
    var keys by remember { mutableStateOf(false) }
    val negative = !allowNegative && (eval.minor ?: 0) < 0

    fun insert(s: String) {
        val sel = tfv.selection
        val start = minOf(sel.start, sel.end)
        val end = maxOf(sel.start, sel.end)
        val text = tfv.text.replaceRange(start, end, s)
        tfv = TextFieldValue(text, TextRange(start + s.length))
        onValueChange(text)
    }

    Column(modifier) {
        OutlinedTextField(
            value = tfv,
            onValueChange = { tfv = it; onValueChange(it.text) },
            label = { Text(label) },
            singleLine = true,
            isError = eval.error != null || negative,
            supportingText = {
                Text(
                    when {
                        eval.error != null -> eval.error
                        negative -> "Částka musí být kladná"
                        eval.text != null -> "= ${eval.text}"
                        else -> hint
                    }
                )
            },
            suffix = if (onCurrency == null) ({ Text(currency) }) else null,
            trailingIcon = {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick = { keys = !keys }) { Icon(Icons.Default.Calculate, "Kalkulačka") }
                    if (onCurrency != null) CurrencyPick(currency, currencies, onCurrency)
                }
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        if (keys) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val ops = listOf("+", "-", "*", "/", "(", ")", "%")
                val curs = listOf("CZK", "EUR", "USD", "JPY").filter { it != currency }
                ops.forEach { k -> SuggestionChip(onClick = { insert(k) }, label = { Text(k) }) }
                curs.forEach { k -> SuggestionChip(onClick = { insert(" $k") }, label = { Text(k) }) }
                SuggestionChip(onClick = { insert("@") }, label = { Text("@id") })
            }
        }
    }
}

/** Měna na konci pole s částkou. */
@Composable
private fun CurrencyPick(currency: String, options: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.TextButton({ open = true }) {
            Text(currency)
            Icon(androidx.compose.material.icons.Icons.Default.ArrowDropDown, "Změnit měnu")
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            (options + currency).distinct().forEach { c -> androidx.compose.material3.DropdownMenuItem({ Text(c) }, { open = false; onSelect(c) }) }
        }
    }
}
