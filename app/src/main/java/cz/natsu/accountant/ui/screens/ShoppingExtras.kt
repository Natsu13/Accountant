@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*

/** Sleva v procentech, částkou nebo kusy zdarma. [base] = cena před slevou v [currency] pro náhled. */
@Composable
internal fun DiscountDialog(title: String, start: Discount?, currency: String, base: Long?, pieces: Int?, dc: Boolean, onDismiss: () -> Unit, onSave: (Discount?) -> Unit) {
    val ctx = rememberCalcContext()
    var kind by remember { mutableStateOf(start?.kind?.takeIf { it != DiscountKind.PIECES || pieces != null } ?: DiscountKind.PERCENT) }
    var percent by remember { mutableStateOf(start?.takeIf { it.kind == DiscountKind.PERCENT }?.let { Shopping.rateText(it.value.toInt(), dc).removeSuffix(" %") }.orEmpty()) }
    val cur = start?.takeIf { it.kind == DiscountKind.AMOUNT }?.currency?.ifBlank { null } ?: currency
    var amount by remember { mutableStateOf(start?.takeIf { it.kind == DiscountKind.AMOUNT }?.let { Money.toInput(it.value, cur, dc) }.orEmpty()) }
    var free by remember { mutableStateOf(start?.takeIf { it.kind == DiscountKind.PIECES }?.value?.toInt() ?: 1) }
    val value = when (kind) {
        DiscountKind.PERCENT -> Shopping.parseRate(percent)?.takeIf { it in 1..10_000 }?.let { Discount(kind, it.toLong()) }
        DiscountKind.AMOUNT -> evaluateAmount(amount, cur, ctx).minor?.takeIf { it > 0 }?.let { Discount(kind, it, cur) }
        DiscountKind.PIECES -> Discount(kind, free.toLong())
    }
    AlertDialog(onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOfNotNull(DiscountKind.PERCENT to "Procenta", DiscountKind.AMOUNT to "Částka", if (pieces != null) DiscountKind.PIECES to "Kusy zdarma" else null)
                        .forEach { (k, l) -> FilterChip(kind == k, { kind = k }, { Text(l) }) }
                }
                when (kind) {
                    DiscountKind.PERCENT -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 15, 20, 25, 30, 50).forEach { p -> SuggestionChip({ percent = "$p" }, { Text("$p %") }) }
                        }
                        OutlinedTextField(percent, { percent = it }, Modifier.fillMaxWidth(), label = { Text("Sleva") }, suffix = { Text("%") }, singleLine = true,
                            isError = percent.isNotBlank() && value == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                    DiscountKind.AMOUNT -> AmountField(amount, { amount = it }, cur, if (pieces != null) "Sleva z celé položky" else "Sleva z celého nákupu", hint = "")
                    DiscountKind.PIECES -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Zdarma z ${pieces ?: 1} ks", Modifier.weight(1f)); Stepper(free, 1, (pieces ?: 1).coerceAtLeast(1)) { free = it }
                    }
                }
                val off = if (base == null) null else when {
                    value == null -> null
                    value.kind == DiscountKind.PERCENT -> base * value.value / 10_000
                    value.kind == DiscountKind.PIECES -> base * free / (pieces ?: 1).coerceAtLeast(1)
                    cur == currency -> minOf(value.value, base)
                    else -> null
                }
                if (off != null) Text("Zaplatíš ${Money.format(base!! - off, currency, dc)} místo ${Money.format(base, currency, dc)}", color = MaterialTheme.colorScheme.primary)
                if (start != null) TextButton({ onSave(null); onDismiss() }) { BtnIcon(Icons.Default.Delete); Text("Zrušit slevu") }
            }
        },
        confirmButton = { TextButton({ onSave(value); onDismiss() }, enabled = value != null) { BtnIcon(Icons.Default.Check); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zpět") } })
}

/** Množství: kusy nebo váha/objem, na co je cena a po kolika přidává tlačítko +. */
@Composable
internal fun QuantityDialog(d: CartItem, dc: Boolean, onDismiss: () -> Unit, onSave: (CartItem) -> Unit) {
    var unit by remember { mutableStateOf(d.unit) }
    var text by remember { mutableStateOf(d.quantity.toString()) }
    var step by remember { mutableStateOf(d.step) }
    val q = Shopping.parseQuantity(text, unit)
    AlertDialog(onDismiss, title = { Text("Množství") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CartUnit.entries.forEach { u ->
                        FilterChip(unit == u, {
                            // kusy a váha nejdou převést, začne se rozumnou hodnotou
                            if ((u == CartUnit.KS) != (unit == CartUnit.KS)) text = if (u == CartUnit.KS) "1" else "100"
                            unit = u
                        }, { Text(u.label) })
                    }
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(if (unit == CartUnit.KS) "Počet" else "Kolik") }, suffix = { Text(unit.small) }, singleLine = true,
                    isError = q == null, supportingText = if (unit == CartUnit.KS) null else ({ Text(if (unit == CartUnit.L) "Jde i 1,5 l" else "Jde i 1,25 kg") }),
                    keyboardOptions = KeyboardOptions(keyboardType = if (unit == CartUnit.KS) KeyboardType.Number else KeyboardType.Text))
                if (unit != CartUnit.KS) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(100, 250, 500, 1000).forEach { n -> SuggestionChip({ text = "$n" }, { Text(Shopping.quantityText(d.copy(quantity = n, unit = unit), dc)) }) }
                    }
                    Text("Tlačítka + a − mění o", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 10, 50, 100).forEach { n -> FilterChip(step == n, { step = n }, { Text("$n ${unit.small}") }) }
                    }
                }
            }
        },
        confirmButton = { TextButton({
            onSave(d.copy(quantity = q!!, unit = unit, step = step, discount = d.discount?.takeIf { it.kind != DiscountKind.PIECES || unit == CartUnit.KS })); onDismiss()
        }, enabled = q != null) { BtnIcon(Icons.Default.Check); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } })
}

/** Limit na nákup a od kdy upozornit. [amountOf] spočítá limit v měně nákupu pro náhled. */
@Composable
internal fun LimitDialog(start: ShopLimit, currency: String, dc: Boolean, amountOf: (ShopLimit) -> Long?, onDismiss: () -> Unit, onSave: (ShopLimit) -> Unit) {
    val ctx = rememberCalcContext()
    var kind by remember { mutableStateOf(start.kind) }
    val cur = if (start.kind == LimitKind.AMOUNT) start.currency else currency
    var amount by remember { mutableStateOf(if (start.kind == LimitKind.AMOUNT) Money.toInput(start.value, cur, dc) else "") }
    var percent by remember { mutableStateOf(if (start.kind == LimitKind.PERCENT) Shopping.rateText(start.value.toInt(), dc).removeSuffix(" %") else "10") }
    var warn by remember { mutableStateOf(start.warn) }
    val value = when (kind) {
        LimitKind.NONE -> ShopLimit(warn = warn)
        LimitKind.DAILY -> ShopLimit(kind, warn = warn)
        LimitKind.AMOUNT -> evaluateAmount(amount, cur, ctx).minor?.takeIf { it > 0 }?.let { ShopLimit(kind, it, cur, warn) }
        LimitKind.PERCENT -> Shopping.parseRate(percent)?.takeIf { it in 1..10_000 }?.let { ShopLimit(kind, it.toLong(), warn = warn) }
    }
    AlertDialog(onDismiss, title = { Text("Limit na nákup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LimitKind.entries.forEach { k ->
                    Row(Modifier.fillMaxWidth().clickable { kind = k }, verticalAlignment = Alignment.CenterVertically) { RadioButton(kind == k, { kind = k }); Text(k.label) }
                }
                if (kind == LimitKind.AMOUNT) AmountField(amount, { amount = it }, cur, "Nejvýš utratit", hint = "")
                if (kind == LimitKind.PERCENT) OutlinedTextField(percent, { percent = it }, Modifier.fillMaxWidth(), label = { Text("Z peněz na účtu") }, suffix = { Text("%") }, singleLine = true,
                    isError = value == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (kind != LimitKind.NONE) {
                    if (value != null) Text(amountOf(value)?.let { "Limit teď vychází na ${Money.format(it, currency, dc)}." } ?: "Limit nejde spočítat, chybí kurz.", color = MaterialTheme.colorScheme.primary)
                    Text("Upozornit od", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(50, 70, 80, 90).forEach { p -> FilterChip(warn == p, { warn = p }, { Text("$p %") }) } }
                }
            }
        },
        confirmButton = { TextButton({ onSave(value!!); onDismiss() }, enabled = value != null) { BtnIcon(Icons.Default.Check); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } })
}

/** Nákupní seznam: klepnutí na věc ji připraví k zadání, zaškrtnutí jen odškrtne. */
@Composable
internal fun ListSheet(data: ShoppingData, currency: String, rates: RateProvider, dc: Boolean, update: ((ShoppingData) -> ShoppingData) -> Unit, onDismiss: () -> Unit, onPick: (ListEntry) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun add() { if (text.isNotBlank()) { val t = text; update { it.addToList(t) }; text = "" } }
    PickerSheet("Nákupní seznam", onDismiss) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("Co koupit") }, placeholder = { Text("mléko 2, jablka 500 g") }, maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
            FilledTonalIconButton({ add() }, Modifier.size(48.dp), enabled = text.isNotBlank()) { Icon(Icons.Default.Add, "Přidat na seznam") }
        }
        if (data.list.isEmpty()) Text("Seznam je prázdný. Víc věcí odděl čárkou.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(data.list.sortedBy { it.done }, key = { it.id }) { e ->
                val q = Shopping.quantityText(CartItem(quantity = e.quantity, unit = e.unit), dc).let { if (e.unit == CartUnit.KS) "$it ks" else it }
                val price = remember(data.products, e, rates) { data.price(e, currency, rates) }
                CenteredListItem({ Text(e.name, textDecoration = if (e.done) TextDecoration.LineThrough else null) },
                    Modifier.animateItem().clickable(enabled = !e.done) { onPick(e); onDismiss() },
                    { Checkbox(e.done, { v -> update { it.check(e.id, v) } }) },
                    { Text(q + (price?.let { " · naposledy ${Money.format(it, currency, dc)}" } ?: "")) },
                    { IconButton({ update { d -> d.copy(list = d.list.filterNot { it.id == e.id }) } }) { Icon(Icons.Default.Close, "Smazat ${e.name}", Modifier.size(20.dp)) } })
            }
        }
        val open = data.list.count { !it.done }
        val (sum, unknown) = remember(data, currency, rates) { data.estimate(currency, rates) }
        if (sum > 0) Text("Odhad zbytku ${Money.format(sum, currency, dc)}" + if (unknown > 0) ", bez ceny: $unknown z $open" else "",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
        if (data.list.any { it.done }) TextButton({ update { it.withoutDone() } }, Modifier.padding(horizontal = 12.dp)) { BtnIcon(Icons.Default.DeleteSweep); Text("Vyhodit odškrtnuté") }
    }
}

/** Kterými poukazy se platí; použijí se v pořadí výběru. */
@Composable
internal fun VoucherSheet(all: List<Voucher>, picked: List<Long>, uses: List<VoucherUse>, currency: String, rates: RateProvider, dc: Boolean, onDismiss: () -> Unit, onChange: (List<Long>) -> Unit) =
    PickerSheet("Platba poukazem", onDismiss) {
        val l = all.filter { Vouchers.active(it, today()) && it.remaining != null }
        if (l.isEmpty()) Text("Nemáš žádný platný poukaz s hodnotou. Přidáš ho v části Poukazy a karty.", Modifier.padding(20.dp))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(l, key = { it.id }) { v ->
                val on = v.id in picked
                val rate = moneyIn(100, v.currency, currency, rates) != null
                val use = uses.firstOrNull { it.voucher.id == v.id }
                CenteredListItem({ Text(v.name) }, Modifier.clickable(enabled = rate || on) { onChange(if (on) picked - v.id else picked + v.id) },
                    { Checkbox(on, null) },
                    { Text(when { !rate -> "Chybí kurz pro ${v.currency}"; use != null -> "Použije se ${Money.format(use.own, v.currency, dc)}"; on -> "Není potřeba"; else -> Vouchers.validity(v, today()) ?: "Bez omezení platnosti" }) },
                    { Text(Money.format(v.remaining!!, v.currency, dc), style = MaterialTheme.typography.titleSmall) })
            }
        }
        ActionButton(Icons.Default.Check, "Hotovo", Modifier.fillMaxWidth().padding(horizontal = 20.dp), onClick = onDismiss)
    }

/** Způsob podílu jednoho člověka: díly, procenta nebo přesná částka. */
@Composable
internal fun ShareEditor(share: Int, fixed: FixedShare?, now: Long, total: Long, currency: String, dc: Boolean, onShare: (Int) -> Unit, onFixed: (FixedShare) -> Unit) {
    val ctx = rememberCalcContext()
    val mode = when { fixed == null -> 0; fixed.percent != null -> 1; else -> 2 }
    val cur = fixed?.currency?.ifBlank { null } ?: currency
    fun shown() = when (mode) { 1 -> Shopping.rateText(fixed!!.percent!!, dc).removeSuffix(" %"); 2 -> Money.toInput(fixed!!.amount ?: 0, cur, dc); else -> "" }
    var text by remember(mode) { mutableStateOf(shown()) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(mode == 0, { if (mode != 0) onShare(1) }, { Text("díly") })
            FilterChip(mode == 1, { if (mode != 1) onFixed(FixedShare(percent = if (total > 0) ((now * 100 + total / 2) / total).toInt() * 100 else 0)) }, { Text("%") })
            FilterChip(mode == 2, { if (mode != 2) onFixed(FixedShare(amount = now, currency = currency)) }, { Text(Currencies.symbol(currency)) })
        }
        if (mode == 0) Stepper(share, 0, 20, onChange = onShare)
        else {
            val p = if (mode == 1) Shopping.parseRate(text)?.takeIf { it in 0..10_000 } else null
            val a = if (mode == 2) evaluateAmount(text, cur, ctx).minor?.takeIf { it >= 0 } else null
            CompactField(text, if (mode == 1) "%" else Currencies.symbol(cur), error = p == null && a == null) { t ->
                text = t
                if (mode == 1) Shopping.parseRate(t)?.takeIf { it in 0..10_000 }?.let { onFixed(FixedShare(percent = it)) }
                else evaluateAmount(t, cur, ctx).minor?.takeIf { it >= 0 }?.let { onFixed(FixedShare(amount = it, currency = cur)) }
            }
        }
    }
}

/** Číselné pole stejně vysoké jako [Stepper], aby přepnutí nezvětšilo řádek. */
@Composable
private fun CompactField(value: String, suffix: String, error: Boolean, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val border = when { error -> MaterialTheme.colorScheme.error; focused -> MaterialTheme.colorScheme.primary; else -> Color.Transparent }
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(value, onChange, Modifier.width(110.dp).onFocusChanged { focused = it.isFocused }, singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        decorationBox = { inner ->
            Row(Modifier.height(42.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, shape).border(2.dp, border, shape).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f), Alignment.CenterEnd) { inner() }
                Text(suffix, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        })
}

/** Malý čárový kód do účtenky v barvě písma; kódy, které proužky nemají, dostanou ikonu QR. */
@Composable
internal fun MiniCode(code: String, color: Color) {
    val bars = remember(code) { Barcodes.bars(Barcodes.guess(code), code.trim()) }
    if (bars == null) Icon(Icons.Default.QrCode2, null, Modifier.size(16.dp), tint = color)
    else Canvas(Modifier.size(56.dp, 14.dp)) {
        val w = size.width / bars.length
        bars.forEachIndexed { i, c -> if (c == '1') drawRect(color, Offset(i * w, 0f), Size(w, size.height)) }
    }
}

/** Velký kód na bílém podkladu, aby šel přečíst čtečkou i v tmavém režimu. */
@Composable
internal fun BigCode(code: String) {
    val c = code.trim()
    val image = remember(c) { if (c.isEmpty()) null else CardCodes.bitmap(Barcodes.guess(c), c) } ?: return
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(image.asImageBitmap(), "Čárový kód $c", if (image.height == 1) Modifier.fillMaxWidth().height(90.dp) else Modifier.fillMaxWidth(0.7f).aspectRatio(image.width.toFloat() / image.height),
            contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
        Text(c, Modifier.padding(top = 6.dp), color = Color.Black, style = MaterialTheme.typography.titleMedium)
    }
}

/** Kód položky zvětšený po klepnutí v účtence. */
@Composable
internal fun ShowCodeDialog(title: String, code: String, onDismiss: () -> Unit) =
    AlertDialog(onDismiss, title = { Text(title) }, text = { BigCode(code) }, confirmButton = { TextButton(onDismiss) { Text("Zavřít") } })
