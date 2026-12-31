@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Calc
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val PREFS = "shopping"

/** Limit na nákup spočítaný v měně nákupu. */
private data class LimitInfo(val amount: Long, val now: LimitState, val next: LimitState, val left: Long)

/** Cena za kus z rozepsaného výrazu; [error] se ukáže, jen když výraz opravdu nejde spočítat (ne u nedopsaného „50 +“). */
private data class DraftPrice(val minor: Long?, val currency: String, val error: String?)

private fun draftPrice(expr: String, currency: String, base: CalcContext): DraftPrice {
    val e = expr.trim().trimEnd('+', '−', '-', '×', '*', '÷', '/', '(', ' ')
    if (e.isBlank()) return DraftPrice(null, currency, null)
    // „(50 + 20“ během psaní: závorky se dopočítají
    val closed = e + ")".repeat((e.count { it == '(' } - e.count { it == ')' }).coerceAtLeast(0))
    return try {
        val v = Calc.evaluateExpression(closed, base.copy(defaultCurrency = currency, relativePercent = true)) ?: return DraftPrice(null, currency, null)
        val cur = v.currency ?: currency
        DraftPrice(Money.toMinor(v.amount, cur), cur, null)
    } catch (x: CalcException) {
        DraftPrice(null, currency, x.message)
    } catch (x: ArithmeticException) {
        DraftPrice(null, currency, "Číslo je příliš velké")
    }
}

internal fun moneyIn(minor: Long, from: String, to: String, rates: RateProvider): Long? =
    if (from == to) minor else runCatching { Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to) }.getOrNull()

private enum class ShopSheet { ACCOUNT, CURRENCY, ITEM_CURRENCY, VAT, PEOPLE, QUANTITY, DISCOUNT, CART_DISCOUNT, VOUCHER, LIMIT, LIST }

/** Živá nákupní kalkulačka: účet a zůstatek nahoře, účtenka uprostřed, zadávání položky dole. */
@Composable
fun ShoppingScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates: RateProvider = rememberRates() ?: NoRates
    val context = LocalContext.current
    if (!fin.loaded) { AppScaffold(title = "Nákup", onBack = { nav.popBackStack() }) { Loading() }; return }
    val accounts = fin.accounts.filter { !it.archived }
    if (accounts.isEmpty()) {
        AppScaffold(title = "Nákup", onBack = { nav.popBackStack() }) { p ->
            Column(Modifier.padding(p).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nejdřív si založ účet, ze kterého budeš platit.")
                ActionButton(Icons.Default.Add, "Nový účet") { nav.navigate(Routes.accountEdit()) }
            }
        }
        return
    }
    val vat = rememberVat()
    val store = LocalContainer.current.shopping
    val data = store.data.collectAsStateWithLifecycle().value
    val vouchers = rememberVouchers().orEmpty()
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var state by remember {
        val saved = ShoppingCart.parse(prefs.getString("cart", null))
        mutableStateOf(when {
            saved == null -> ShoppingCart(accountId = accounts.first().id).withCurrency(accounts.first().currency, vat)
            accounts.none { it.id == saved.accountId } -> saved.copy(accountId = accounts.first().id)
            else -> saved
        })
    }
    val cart = state
    fun up(f: (ShoppingCart) -> ShoppingCart) {
        state = f(state)
        prefs.edit().putString("cart", ShoppingCart.encode(state)).apply()
    }
    val account = accounts.firstOrNull { it.id == cart.accountId } ?: accounts.first()
    val totals = remember(cart.items, cart.currency, cart.people, cart.discount, rates) { Shopping.totals(cart, rates) }
    val uses = remember(totals.total, cart.currency, cart.vouchers, vouchers, rates) {
        Shopping.useVouchers(totals.total, cart.currency, cart.vouchers.mapNotNull { id -> vouchers.firstOrNull { it.id == id && Vouchers.active(it, today()) } }, rates)
    }
    val pay = totals.total - uses.sumOf { it.amount }
    var finish by rememberSaveable { mutableStateOf(false) }

    if (finish && cart.items.isNotEmpty()) {
        BackHandler { finish = false }
        ShoppingSummary(cart, totals, vouchers, uses, account, ::up, onBack = { finish = false }) {
            up { it.cleared(vat) }
            Toast.makeText(context, "Nákup zapsán na účet ${account.name}", Toast.LENGTH_SHORT).show()
            nav.popBackStack()
        }
        return
    }

    val dc = s.decimalComma
    val ctx = rememberCalcContext()
    val focus = LocalFocusManager.current
    var keys by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<ShopSheet?>(null) }
    var codeDialog by remember { mutableStateOf(false) }
    var priceDialog by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val draft = cart.draft
    val price = remember(draft.expression, draft.currency, ctx) { draftPrice(draft.expression, draft.currency, ctx) }
    fun draft(f: (CartItem) -> CartItem) = up { it.copy(draft = f(it.draft)) }
    val draftLine = price.minor?.let { Shopping.line(draft.copy(price = it, currency = price.currency), cart.currency, rates) }
    val list = rememberLazyListState()
    // po přidání je nová položka vidět nahoře a součet pod ní
    LaunchedEffect(cart.items.size) { if (cart.items.isNotEmpty()) list.animateScrollToItem(cart.items.size) }
    // klávesy účtenku zmenší: vidět má zůstat upravovaná, jinak poslední položka
    val watched by rememberUpdatedState(cart.items.indexOfFirst { it.id == draft.id }.let { if (it >= 0) it + 1 else cart.items.size })
    LaunchedEffect(list) {
        var last = 0
        snapshotFlow { list.layoutInfo.viewportSize.height }.collect { h -> if (h < last && watched > 0) list.scrollToItem(watched); last = h }
    }
    // posouvání účtenky schová klávesnici, ať je vidět víc; vrátí ji klepnutí na částku
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) { focus.clearFocus(); keys = false } }
    if (draft.id > 0) BackHandler { up { it.cancelEdit(vat) } }

    val goals = rememberGoals()
    val daily = if (data.limit.kind != LimitKind.DAILY && sheet != ShopSheet.LIMIT) null else remember(fin, goals, s, ctx) { dailyLimit(fin, goals, s, ctx, today()) }
    fun limitOf(l: ShopLimit) = l.amount(cart.currency, fin.balance(account.id), account.currency, daily?.left, daily?.currency ?: s.defaultCurrency, rates)
    val limit = limitOf(data.limit)?.let { max ->
        val next = if (draft.id > 0) pay else pay + (draftLine?.gross ?: 0)
        LimitInfo(max, data.limit.state(max, pay), data.limit.state(max, next), max - pay)
    }
    // zavibruje, jen když se stav zhorší, ne při otevření
    val haptic = LocalHapticFeedback.current
    val level = limit?.now ?: LimitState.OK
    var lastLevel by remember { mutableStateOf(level) }
    LaunchedEffect(level) { if (level > lastLevel) haptic.performHapticFeedback(HapticFeedbackType.LongPress); lastLevel = level }
    val known = remember(data.products, draft.code, draft.name) { data.byCode(draft.code) ?: data.byName(draft.name) }
    var menu by remember { mutableStateOf(false) }
    var unsaved by remember { mutableStateOf(false) }
    fun commit() {
        val m = price.minor ?: return
        val item = draft.copy(price = m, currency = price.currency, name = draft.name.trim())
        store.update { it.remember(item, today().toEpochDay()).bought(item) }
        up { it.commitDraft(m, price.currency, vat) }
    }
    // rozepsaná cena (nebo změna upravované položky), která ještě není v účtence
    val ready = (price.minor ?: 0) > 0 && draftLine?.gross != null && !draftLine.over && cart.items.none { it == draft }

    AppScaffold(
        title = "Nákup", onBack = { nav.popBackStack() },
        actions = {
            IconButton({ focus.clearFocus(); sheet = ShopSheet.LIST }) {
                val open = data.list.count { !it.done }
                BadgedBox({ if (open > 0) Badge { Text("$open") } }) { Icon(Icons.Default.Checklist, "Nákupní seznam") }
            }
            if (cart.items.isNotEmpty()) {
                ActionButton(Icons.Default.Check, "Dokončit") { focus.clearFocus(); if (ready) unsaved = true else finish = true }
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Další možnosti") }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun entry(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) =
                        DropdownMenuItem({ Text(label) }, { menu = false; focus.clearFocus(); onClick() }, leadingIcon = { Icon(icon, null) }, enabled = enabled)
                    entry("Limit na nákup", Icons.Default.Speed) { sheet = ShopSheet.LIMIT }
                    entry("Sleva na celý nákup", Icons.Default.Sell) { sheet = ShopSheet.CART_DISCOUNT }
                    entry("Zaplatit poukazem", Icons.Default.CardGiftcard) { sheet = ShopSheet.VOUCHER }
                    entry("Sazby DPH", Icons.Default.Percent) { nav.navigate(Routes.VAT) }
                    if (cart.items.isNotEmpty()) entry("Vymazat nákup", Icons.Default.DeleteSweep) { clear = true }
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).consumeWindowInsets(padding)) {
            val compact = maxHeight < 700.dp
            Column(Modifier.fillMaxSize().imePadding()) {
                Header(cart, account, fin, totals, pay, limit, draftLine, rates, s.defaultCurrency, dc, compact, { sheet = it }) { up { it.copy(showDefault = !it.showDefault) } }
                Receipt(cart, totals, uses, rates, s.defaultCurrency, dc, list, Modifier.weight(1f), { sheet = it }) { id ->
                    focus.clearFocus(); keys = true
                    up { if (it.draft.id == id) it.cancelEdit(vat) else it.edit(id) }
                }
                EntryPanel(
                    cart, price, draftLine, vat, known, dc, keys, compact,
                    onDraft = ::draft, onSheet = { focus.clearFocus(); sheet = it }, onCode = { codeDialog = true }, onOtherPrice = { priceDialog = true },
                    onKeys = { focus.clearFocus(); keys = it }, onNameFocus = { keys = false },
                    onDelete = { store.update { it.unbought(draft) }; up { it.remove(draft.id, vat) } }, onCancel = { up { it.cancelEdit(vat) } },
                    onKnown = { p -> draft { data.fill(it, p, dc, price = true) } },
                    onCommit = { commit(); focus.clearFocus(); keys = true },
                )
            }
        }
    }

    when (sheet) {
        ShopSheet.ACCOUNT -> AccountSheet(accounts, account.id, fin, dc, { sheet = null }) { a -> up { it.withCurrency(a.currency, vat).copy(accountId = a.id) } }
        ShopSheet.CURRENCY -> CurrencySheet("Měna nákupu", cart.currency, vat, { sheet = null }) { c -> up { it.withCurrency(c, vat) } }
        ShopSheet.ITEM_CURRENCY -> CurrencySheet("Měna téhle ceny", draft.currency, vat, { sheet = null }) { c -> draft { it.copy(currency = c) } }
        ShopSheet.VAT -> VatSheet(cart, vat, dc, ::up, { sheet = null; nav.navigate(Routes.VAT) }) { sheet = null }
        ShopSheet.PEOPLE -> PeopleSheet(cart, draftLine, fin, dc, ::up) { sheet = null }
        ShopSheet.QUANTITY -> QuantityDialog(draft, dc, { sheet = null }) { d -> draft { d } }
        ShopSheet.DISCOUNT -> DiscountDialog("Sleva na položku", draft.discount, price.currency, price.minor?.let { Shopping.line(draft.copy(price = it, currency = price.currency, discount = null, withVat = true), price.currency, rates).gross },
            draft.quantity.takeIf { draft.unit == CartUnit.KS } , dc, { sheet = null }) { d -> draft { it.copy(discount = d) } }
        ShopSheet.CART_DISCOUNT -> DiscountDialog("Sleva na celý nákup", cart.discount, cart.currency, totals.subtotal.takeIf { it > 0 }, null, dc, { sheet = null }) { d -> up { it.copy(discount = d) } }
        ShopSheet.VOUCHER -> VoucherSheet(vouchers, cart.vouchers, uses, cart.currency, rates, dc, { sheet = null }) { l -> up { it.copy(vouchers = l) } }
        ShopSheet.LIMIT -> LimitDialog(data.limit, cart.currency, dc, ::limitOf, { sheet = null }) { l -> store.update { it.copy(limit = l) } }
        ShopSheet.LIST -> ListSheet(data, cart.currency, rates, dc, store::update, { sheet = null }) { e ->
            up { c -> c.copy(draft = data.start(e, if (c.draft.id > 0) c.cancelEdit(vat).draft else c.nextDraft(), dc)) }
            keys = true
        }
        null -> {}
    }
    if (codeDialog) CodeDialog(draft.code, { codeDialog = false }) { c ->
        // známé zboží: doplní název a poslední cenu
        draft { d -> d.copy(code = c).let { x -> data.byCode(c)?.let { data.fill(x, it, dc) } ?: x } }
    }
    if (priceDialog) OtherPriceDialog(draft, price.currency, vat.of(cart.country)?.rates.orEmpty(), dc, { priceDialog = false }) { rate, expr ->
        draft { it.copy(rate = rate, expression = expr ?: it.expression) }
    }
    if (unsaved) AlertDialog({ unsaved = false }, title = { Text(if (draft.id > 0) "Uložit rozepsanou změnu?" else "Přidat i rozepsanou položku?") },
        text = { Text("${draft.name.ifBlank { "Položka" }} za ${Money.format(draftLine?.gross ?: 0, cart.currency, dc)} ještě není v účtence.") },
        confirmButton = { TextButton({ commit(); unsaved = false; finish = true }) { BtnIcon(Icons.Default.Check); Text(if (draft.id > 0) "Uložit" else "Přidat") } },
        dismissButton = { TextButton({ unsaved = false; finish = true }) { Text("Vynechat") } })
    if (clear) ConfirmDialog("Vymazat nákup?", "Smaže se všech ${cart.items.size} položek. Na účet se nic nezapíše.", "Vymazat", { cart.items.forEach { i -> store.update { it.unbought(i) } }; up { it.cleared(vat) } }, { clear = false })
}

// ---------- nahoře: účet, částka, zůstatek ----------

@Composable
private fun Pill(text: String, icon: ImageVector? = null, selected: Boolean = false, arrow: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(modifier.clip(CircleShape).background(bg).clickable(onClick = onClick).heightIn(min = 36.dp).padding(start = 12.dp, end = if (arrow) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(6.dp)) }
        Text(text, Modifier.weight(1f, fill = false), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (arrow) Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp), tint = fg)
    }
}

@Composable
private fun Header(
    cart: ShoppingCart, account: Account, fin: FinanceState, t: CartTotals, pay: Long, limit: LimitInfo?, draft: CartLine?, rates: RateProvider, home: String, dc: Boolean, compact: Boolean,
    onSheet: (ShopSheet) -> Unit, onToggleDefault: () -> Unit,
) {
    val balance = fin.balance(account.id)
    val cost = moneyIn(pay, cart.currency, account.currency, rates)
    val left = cost?.let { balance - it }
    val percent = cost?.let { Shopping.percent(it, balance) }
    val over = left != null && left < 0
    val foreign = cart.currency != home || account.currency != home
    fun alt(minor: Long, cur: String) = if (!cart.showDefault || cur == home) null else moneyIn(minor, cur, home, rates)?.let { "≈ " + Money.format(it, home, dc) }
    val on = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer)
            .animateContentSize().padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Pill(account.name, accountIcon(account, fin)) { onSheet(ShopSheet.ACCOUNT) } }
            if (foreign) Pill("≈ ${Currencies.symbol(home)}", selected = cart.showDefault, arrow = false) { onToggleDefault() }
            Pill(cart.currency) { onSheet(ShopSheet.CURRENCY) }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(if (pay != t.total) "Zaplatíš po poukazu" else "Nákup stojí", style = MaterialTheme.typography.labelMedium, color = on.copy(alpha = 0.75f))
                Text(Money.format(pay, cart.currency, dc), style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, color = on, maxLines = 1, overflow = TextOverflow.Ellipsis)
                alt(pay, cart.currency)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = on.copy(alpha = 0.8f)) }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (over) "Chybí" else "Na účtu zbude", style = MaterialTheme.typography.labelMedium, color = on.copy(alpha = 0.75f))
                Text(left?.let { Money.format(if (over) -it else it, account.currency, dc) } ?: "chybí kurz", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    color = if (over || left == null) MaterialTheme.colorScheme.error else on, maxLines = 1)
                left?.let { alt(kotlin.math.abs(it), account.currency) }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = on.copy(alpha = 0.8f)) }
            }
        }
        // plná část = v seznamu, světlejší = právě psaná položka
        val part by animateFloatAsState(((percent ?: if ((cost ?: 0) > 0) 100.0 else 0.0) / 100).toFloat().coerceIn(0f, 1f), label = "part")
        val next = if (cart.draft.id > 0) null else draft?.gross?.let { moneyIn(it, cart.currency, account.currency, rates) }?.let { Shopping.percent(it, balance) }
        val nextPart by animateFloatAsState(((next ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), label = "next")
        val color = when { over -> MaterialTheme.colorScheme.error; (percent ?: 0.0) > 75 -> Color(0xFFEF8E00); else -> MaterialTheme.colorScheme.primary }
        Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
            drawRect(on.copy(alpha = 0.14f))
            drawRect(color.copy(alpha = 0.4f), size = size.copy(width = size.width * (part + nextPart).coerceAtMost(1f)))
            drawRect(color, size = size.copy(width = size.width * part))
        }
        // na malém displeji má limit přednost, ať zbyde místo na účtenku
        if (!compact || limit == null) Row {
            Text("Teď ${Money.format(balance, account.currency, dc)}" + (alt(balance, account.currency)?.let { " ($it)" } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = on.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (percent == null) (if (balance <= 0) "na účtu nic není" else "") else percentText(percent, dc) + " z účtu", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = on)
        }
        if (limit != null) {
            val state = maxOf(limit.now, limit.next)
            val c = when (state) { LimitState.OK -> on.copy(alpha = 0.8f); LimitState.NEAR -> if (isDarkScheme) Color(0xFFFFB74D) else Color(0xFFA35200); LimitState.OVER -> MaterialTheme.colorScheme.error }
            fun m(v: Long) = Money.format(v, cart.currency, dc)
            Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { onSheet(ShopSheet.LIMIT) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (state == LimitState.OK) Icons.Default.Speed else Icons.Default.Warning, null, Modifier.size(18.dp), tint = c)
                Text(when {
                    limit.now == LimitState.OVER -> "Limit ${m(limit.amount)} překročen o ${m(-limit.left)}"
                    limit.next == LimitState.OVER -> "S touhle položkou překročíš limit ${m(limit.amount)}"
                    limit.now == LimitState.NEAR -> "Blížíš se limitu, zbývá ${m(limit.left)}"
                    else -> "Do limitu ${m(limit.amount)} zbývá ${m(limit.left)}"
                }, style = MaterialTheme.typography.labelLarge, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (t.missing.isNotEmpty()) Text("Nezapočteno, chybí kurz: ${t.missing.joinToString()}. Stáhni ho v Kurzech měn.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

private fun percentText(p: Double, dc: Boolean): String =
    if (p > 0 && p < 0.1) "méně než 0${if (dc) "," else "."}1 %" else kotlin.math.round(p * 10).toLong().let { "${it / 10}${if (dc) "," else "."}${it % 10} %" }

// ---------- účtenka ----------

@Composable
private fun PaperEdge(color: Color, top: Boolean) = Canvas(Modifier.fillMaxWidth().height(7.dp)) {
    val n = (size.width / 12.dp.toPx()).toInt().coerceAtLeast(1)
    val w = size.width / n
    val base = if (top) size.height else 0f
    val tip = if (top) 0f else size.height
    drawPath(Path().apply {
        moveTo(0f, base)
        for (i in 0 until n) { lineTo(w * (i + 0.5f), tip); lineTo(w * (i + 1), base) }
        close()
    }, color)
}

@Composable
private fun Dashes() {
    val c = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp)) {
        drawLine(c, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    }
}

@Composable
private fun Receipt(
    cart: ShoppingCart, t: CartTotals, uses: List<VoucherUse>, rates: RateProvider, home: String, dc: Boolean, state: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier,
    onSheet: (ShopSheet) -> Unit, onItem: (Int) -> Unit,
) {
    val paper = MaterialTheme.colorScheme.surfaceContainerLowest.let { if (isDarkScheme) MaterialTheme.colorScheme.surfaceContainerHigh else it }
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val small = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun m(v: Long, cur: String = cart.currency) = Money.format(v, cur, dc)
    fun alt(v: Long) = if (cart.showDefault && cart.currency != home) moneyIn(v, cart.currency, home, rates)?.let { "≈ " + m(it, home) } else null
    if (cart.items.isEmpty()) {
        Column(modifier.fillMaxWidth().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, Modifier.size(40.dp), tint = muted)
            Text("Účtenka je prázdná. Napiš dole cenu a přidej ji.", color = muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    var bigCode by remember { mutableStateOf<Pair<String, String>?>(null) }
    bigCode?.let { (n, c) -> ShowCodeDialog(n, c) { bigCode = null } }
    LazyColumn(modifier.fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
        item { PaperEdge(paper, true) }
        itemsIndexed(t.lines, key = { _, l -> l.item.id }) { i, l ->
            val it = l.item
            val selected = cart.draft.id == it.id
            Column(Modifier.animateItem().fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.secondaryContainer else paper).clickable { onItem(it.id) }.padding(horizontal = 14.dp, vertical = 7.dp)) {
                Row {
                    Text(it.name.ifBlank { "Položka ${i + 1}" }, Modifier.weight(1f).padding(end = 8.dp), style = mono, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(l.gross?.let(::m) ?: "chybí kurz", style = mono, fontWeight = FontWeight.SemiBold, color = if (l.gross == null) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
                Row {
                    val many = it.quantity > 1 || it.unit != CartUnit.KS
                    val each = (if (many) "${Shopping.quantityText(it, dc)} × " else "") + (if (many || it.discount != null || it.currency != cart.currency || !it.withVat) m(it.price, it.currency) + (when (it.unit) { CartUnit.KS -> ""; CartUnit.G100 -> "/100 g"; else -> "/" + it.unit.big }) + (if (it.withVat) "" else " bez DPH") + " · " else "")
                    Text(each + "DPH ${Shopping.rateText(it.rate, dc)}", Modifier.weight(1f), style = small, color = muted)
                    l.gross?.let(::alt)?.let { a -> Text(a, style = small, color = muted) }
                }
                it.discount?.let { d -> Text("Sleva ${d.text(dc).removePrefix("−")}" + if (l.discount > 0) " · ušetříš ${m(l.discount)}" else "", style = small, color = MaterialTheme.colorScheme.tertiary) }
                if (l.over) Text("Podíly jsou vyšší než cena", style = small, color = MaterialTheme.colorScheme.error)
                if (it.split) Text(Shopping.ratio(it, dc) + " → " + l.shares.entries.joinToString(" · ") { (k, v) -> "${cart.personName(k)} ${m(v)}" }, style = small, color = MaterialTheme.colorScheme.primary)
                if (it.code.isNotBlank()) Row(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Zvětšit kód") { bigCode = it.name.ifBlank { "Položka ${i + 1}" } to it.code }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniCode(it.code, muted)
                    Text(it.code, style = small, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item {
            Column(Modifier.background(paper).padding(horizontal = 14.dp)) {
                Dashes()
                @Composable fun row(a: String, b: String, bold: Boolean = false, open: ShopSheet? = null) = Row(if (open == null) Modifier else Modifier.clickable { onSheet(open) }.padding(vertical = 4.dp)) {
                    val st = if (bold) mono.copy(fontWeight = FontWeight.Bold) else small.copy(color = muted)
                    Text(a, Modifier.weight(1f), style = st); Text(b, style = st)
                }
                cart.discount?.let { d -> row("Mezisoučet", m(t.subtotal)); row("Sleva na nákup" + if (d.kind == DiscountKind.PERCENT) " ${d.text(dc).removePrefix("−")}" else "", m(-t.discount), open = ShopSheet.CART_DISCOUNT) }
                row("Bez DPH", m(t.net))
                t.vat.filter { it.rate > 0 }.forEach { row("DPH ${Shopping.rateText(it.rate, dc)}", m(it.vat)) }
                row("CELKEM", m(t.total), bold = true)
                alt(t.total)?.let { row("", it) }
                if (uses.isNotEmpty()) {
                    uses.forEach { u -> row("Poukaz ${u.voucher.name}", m(-u.amount), open = ShopSheet.VOUCHER) }
                    row("K ÚHRADĚ", m(t.total - uses.sumOf { it.amount }), bold = true)
                }
                if (t.people.keys.any { it != ShoppingCart.ME }) {
                    Dashes()
                    t.people.entries.sortedBy { it.key }.forEach { (k, v) -> row(cart.personName(k), m(v)) }
                }
                Spacer(Modifier.height(4.dp))
            }
            PaperEdge(paper, false)
        }
    }
}

// ---------- dole: zadání položky ----------

@Composable
private fun EntryPanel(
    cart: ShoppingCart, price: DraftPrice, line: CartLine?, vat: VatBook, known: KnownProduct?, dc: Boolean, keys: Boolean, compact: Boolean,
    onDraft: ((CartItem) -> CartItem) -> Unit, onSheet: (ShopSheet) -> Unit, onCode: () -> Unit, onOtherPrice: () -> Unit,
    onKeys: (Boolean) -> Unit, onNameFocus: () -> Unit, onDelete: () -> Unit, onCancel: () -> Unit, onKnown: (KnownProduct) -> Unit, onCommit: () -> Unit,
) {
    val d = cart.draft
    val focus = LocalFocusManager.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val valid = price.minor != null && price.minor > 0 && line?.gross != null && !line.over
    Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
            // s DPH / bez DPH, sazba, dopočet sazby ze dvou cen
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    for ((label, v) in listOf("S DPH" to true, "Bez DPH" to false)) {
                        val sel = d.withVat == v
                        Text(label, Modifier.clip(CircleShape).background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent).clickable { onDraft { it.copy(withVat = v) } }
                            .padding(horizontal = 12.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge, color = if (sel) MaterialTheme.colorScheme.onPrimary else muted)
                    }
                }
                Box(Modifier.weight(1f)) { Pill("${vat.of(cart.country)?.flag ?: ""} ${Shopping.rateText(d.rate, dc)}".trim()) { onSheet(ShopSheet.VAT) } }
                FilledTonalIconButton({ onSheet(ShopSheet.DISCOUNT) }, Modifier.size(38.dp), colors = if (d.discount != null) IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary) else IconButtonDefaults.filledTonalIconButtonColors()) { Icon(Icons.Default.Sell, "Sleva na položku", Modifier.size(18.dp)) }
                FilledTonalIconButton(onOtherPrice, Modifier.size(38.dp)) { Icon(Icons.Default.Percent, "Spočítat DPH ze dvou cen", Modifier.size(18.dp)) }
            }
            // částka
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable { onKeys(true) }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val scroll = rememberScrollState()
                    LaunchedEffect(d.expression, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                    Text(d.expression.ifBlank { "0" }, Modifier.horizontalScroll(scroll).semantics { contentDescription = "Částka ${d.expression}" }, maxLines = 1, softWrap = false,
                        style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
                        color = if (d.expression.isBlank()) muted.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurface)
                    val info = when {
                        price.error != null -> price.error
                        price.minor == null -> "Cena ${d.unit.priceLabel}, jde i 50 − 20 %"
                        line?.over == true -> "Podíly lidí jsou vyšší než cena"
                        price.minor <= 0 -> "Cena musí být větší než nula"
                        else -> {
                            val (g, n) = Shopping.split(price.minor, d.withVat, d.rate)
                            fun f(v: Long) = Money.format(v, price.currency, dc)
                            "= ${f(price.minor)}${if (d.unit == CartUnit.KS) "" else " " + d.unit.priceLabel} · " + if (d.withVat) "bez DPH ${f(n)}" else "s DPH ${f(g)}"
                        }
                    }
                    Text(info, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (price.error != null || (price.minor ?: 1) <= 0 || line?.over == true) MaterialTheme.colorScheme.error else muted)
                }
                IconButton({ onKeys(!keys) }, Modifier.size(38.dp)) {
                    Icon(if (keys) Icons.Default.KeyboardHide else Icons.Default.Keyboard, if (keys) "Schovat klávesnici" else "Ukázat klávesnici", Modifier.size(20.dp))
                }
                Pill(d.currency) { onSheet(ShopSheet.ITEM_CURRENCY) }
            }
            // název, kód, lidé, kusy
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicTextField(
                    d.name, { v -> onDraft { it.copy(name = v) } }, Modifier.weight(1f).onFocusChanged { if (it.isFocused) onNameFocus() }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onKeys(true) }),
                    decorationBox = { inner ->
                        Box(Modifier.height(42.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 12.dp), Alignment.CenterStart) {
                            if (d.name.isEmpty()) Text("Název", color = muted)
                            inner()
                        }
                    },
                )
                val on = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                val off = IconButtonDefaults.filledTonalIconButtonColors()
                FilledTonalIconButton(onCode, Modifier.size(42.dp), colors = if (d.code.isNotBlank()) on else off) { Icon(Icons.Default.QrCodeScanner, "Čárový kód", Modifier.size(20.dp)) }
                FilledTonalIconButton({ onSheet(ShopSheet.PEOPLE) }, Modifier.size(42.dp), colors = if (d.split) on else off) { Icon(Icons.Default.Group, "Rozdělit mezi lidi", Modifier.size(20.dp)) }
                val step = if (d.unit == CartUnit.KS) 1 else d.step
                Stepper(d.quantity, 1, if (d.unit == CartUnit.KS) 999 else 1_000_000, step, Shopping.quantityText(d, dc), { onSheet(ShopSheet.QUANTITY) }) { q -> onDraft { it.copy(quantity = q) } }
            }
            if (d.code.isNotBlank() || d.split || d.discount != null || known != null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                known?.let { p ->
                    val per = when (p.unit) { CartUnit.KS -> ""; CartUnit.G100 -> "/100 g"; else -> "/" + p.unit.big }
                    AssistChip({ onKnown(p) }, { Text("Naposledy ${Money.format(p.price, p.currency, dc)}$per · ${Loans.date(p.day)}", maxLines = 1) }, leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) })
                }
                d.discount?.let { x -> InfoTag(Icons.Default.Sell, "Sleva ${x.text(dc).removePrefix("−")}", "Zrušit slevu") { onDraft { it.copy(discount = null) } } }
                if (d.split) InfoTag(Icons.Default.Group, Shopping.ratio(d, dc) + " · " + (d.shares.keys + d.fixed.keys).sorted().joinToString { cart.personName(it) }, "Zrušit rozdělení") { onDraft { it.copy(shares = emptyMap(), fixed = emptyMap()) } }
                if (d.code.isNotBlank()) InfoTag(Icons.Default.QrCodeScanner, d.code, "Odebrat kód", onCode) { onDraft { it.copy(code = "") } }
            }
            AnimatedVisibility(keys) { Keypad(dc, if (compact) 38.dp else 46.dp) { k -> onDraft { it.copy(expression = typeKey(it.expression, k)) } } }
            val label = line?.gross?.takeIf { valid }?.let { " · " + Money.format(it, cart.currency, dc) }.orEmpty()
            if (d.id == 0) ActionButton(Icons.Default.Add, "Přidat$label", Modifier.fillMaxWidth().height(48.dp), enabled = valid, onClick = onCommit)
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onDelete, Modifier.size(48.dp), colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                    Icon(Icons.Default.Delete, "Smazat položku")
                }
                ActionButton(Icons.Default.Close, "Zrušit", Modifier.weight(1f).height(48.dp), primary = false, onClick = onCancel)
                ActionButton(Icons.Default.Check, "Uložit$label", Modifier.weight(1.7f).height(48.dp), enabled = valid, onClick = onCommit)
            }
        }
    }
}

@Composable
private fun InfoTag(icon: ImageVector, text: String, remove: String, onClick: (() -> Unit)? = null, onRemove: () -> Unit) =
    InputChip(false, onClick ?: onRemove, { Text(text, maxLines = 1) }, leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) }, trailingIcon = { Icon(Icons.Default.Close, remove, Modifier.clip(CircleShape).clickable(onClick = onRemove).size(18.dp)) })

@Composable
internal fun Stepper(value: Int, min: Int, max: Int, step: Int = 1, text: String = "$value", onText: (() -> Unit)? = null, onChange: (Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onChange((value - step).coerceAtLeast(min)) }, Modifier.size(38.dp, 42.dp), enabled = value > min) { Icon(Icons.Default.Remove, "Míň", Modifier.size(18.dp)) }
        Box((if (onText != null) Modifier.clickable(onClickLabel = "Změnit množství", onClick = onText) else Modifier).height(42.dp).widthIn(min = 26.dp), Alignment.Center) {
            Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
        IconButton({ onChange((value + step).coerceAtMost(max)) }, Modifier.size(38.dp, 42.dp), enabled = value < max) { Icon(Icons.Default.Add, "Víc", Modifier.size(18.dp)) }
    }
}

private const val BACK = "⌫"
private const val CLEAR = "C"
private const val OPS = "+−×÷"

/** Stisk klávesy: druhý operátor za sebou nahradí první, výraz nemůže začít násobením. */
internal fun typeKey(expr: String, key: String): String {
    val t = expr.trimEnd()
    return when {
        key == BACK -> t.dropLast(1).trimEnd()
        key == CLEAR -> ""
        key in OPS -> {
            val b = if (t.isNotEmpty() && t.last() in OPS) t.dropLast(1).trimEnd() else t
            if (b.isEmpty() || b.endsWith("(")) (if (key == "−") b + key else b) else "$b $key "
        }
        key == "," || key == "." -> {
            val number = t.takeLastWhile { it.isDigit() || it == ',' || it == '.' }
            when { key in number -> expr; number.isEmpty() -> expr + "0" + key; else -> expr + key }
        }
        key == "%" -> if (t.isNotEmpty() && (t.last().isDigit() || t.last() == ')')) "$t%" else expr
        else -> if (expr.length < 60) expr + key else expr
    }
}

@Composable
private fun Keypad(dc: Boolean, height: Dp, onKey: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val rows = listOf(listOf("7", "8", "9", "÷", BACK), listOf("4", "5", "6", "×", "("), listOf("1", "2", "3", "−", ")"), listOf(CLEAR, "0", if (dc) "," else ".", "+", "%"))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    val digit = k[0].isDigit() || k == "," || k == "."
                    val bg = when { digit -> MaterialTheme.colorScheme.surfaceContainerLowest; k in OPS -> MaterialTheme.colorScheme.secondaryContainer; else -> MaterialTheme.colorScheme.surfaceContainerHighest }
                    Box(
                        Modifier.weight(1f).height(height).clip(RoundedCornerShape(14.dp)).background(bg).combinedClickable(
                            onLongClick = if (k == BACK) ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); onKey(CLEAR) }) else null,
                        ) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(k) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (k == BACK) Icon(Icons.AutoMirrored.Filled.Backspace, "Smazat znak", Modifier.size(20.dp))
                        else Text(k, style = MaterialTheme.typography.titleLarge, fontWeight = if (digit) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

// ---------- výběry ----------

@Composable
internal fun PickerSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(bottom = 12.dp)) {
            Text(title, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.titleLarge)
            content()
        }
    }

@Composable
private fun PickRow(selected: Boolean, onClick: () -> Unit, leading: @Composable () -> Unit, title: String, sub: String?, trailing: String?) =
    CenteredListItem({ Text(title, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable(onClick = onClick),
        leading, sub?.let { { Text(it) } }, trailing?.let { { Text(it, style = MaterialTheme.typography.titleSmall) } })

@Composable
private fun AccountSheet(accounts: List<Account>, selected: Long, fin: FinanceState, dc: Boolean, onDismiss: () -> Unit, onPick: (Account) -> Unit) =
    PickerSheet("Z jakého účtu platíš?", onDismiss) {
        LazyColumn { items(accounts, key = { it.id }) { a ->
            PickRow(a.id == selected, { onPick(a); onDismiss() }, { IconBadge(accountIcon(a, fin), a.color) }, a.name, fin.typeById[a.typeId]?.name, Money.format(fin.balance(a.id), a.currency, dc))
        } }
    }

@Composable
private fun CurrencySheet(title: String, selected: String, vat: VatBook, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val table = rememberRates()
    var q by remember { mutableStateOf("") }
    val all = remember(table) { (Currencies.common + (table?.rates?.keys?.sorted() ?: emptyList()) + selected).distinct() }
    val shown = all.filter { c -> q.isBlank() || c.contains(q.trim(), true) || Currencies.symbol(c).equals(q.trim(), true) || vat.search(q).any { it.currency == c } }
    PickerSheet(title, onDismiss) {
        SearchBox(q, "Hledat měnu nebo zemi") { q = it }
        LazyColumn(Modifier.heightIn(max = 460.dp)) { items(shown, key = { it }) { c ->
            val rate = if (c == "CZK") null else table?.czkPerUnit(c)
            val unit = Currencies.rateUnit(c, true)
            PickRow(c == selected, { onPick(c); onDismiss() }, { Text(vat.forCurrency(c).let { if (c == "EUR") "🇪🇺" else it?.flag } ?: "💱", style = MaterialTheme.typography.titleLarge) },
                c, Currencies.symbol(c).takeIf { it != c },
                if (c == "CZK") null else rate?.let { "$unit $c = " + Money.formatAmount(it.multiply(unit.toBigDecimal()), "CZK") } ?: "bez kurzu")
        } }
    }
}

@Composable
private fun SearchBox(value: String, label: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text(label) }, singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) }, shape = CircleShape)

/** Sazba DPH: sazby země, vlastní sazba a výběr země. U upravované položky mění jen ji. */
@Composable
private fun VatSheet(cart: ShoppingCart, vat: VatBook, dc: Boolean, up: ((ShoppingCart) -> ShoppingCart) -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val editing = cart.draft.id > 0
    var view by remember { mutableStateOf(vat.of(cart.country)) }
    var q by remember { mutableStateOf("") }
    var custom by remember { mutableStateOf("") }
    var recalc by remember { mutableStateOf(false) }
    val bad = custom.isNotBlank() && Shopping.parseRate(custom) == null
    fun rate(r: Int) = up { it.copy(draft = it.draft.copy(rate = r)) }
    PickerSheet(if (editing) "DPH položky" else "DPH", onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            view?.let { v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${v.flag} ${v.name}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    TextButton(onEdit) { BtnIcon(Icons.Default.Edit); Text("Upravit sazby") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    v.rates.forEach { r -> FilterChip(cart.draft.rate == r, { rate(r); onDismiss() }, { Text(Shopping.rateText(r, dc), style = MaterialTheme.typography.titleMedium) }) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(custom, { custom = it }, Modifier.weight(1f), label = { Text("Jiná sazba") }, suffix = { Text("%") }, singleLine = true, isError = bad,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                ActionButton(Icons.Default.Check, "Použít", enabled = custom.isNotBlank() && !bad) { Shopping.parseRate(custom)?.let { rate(it); onDismiss() } }
            }
            if (!editing && cart.items.isNotEmpty()) Row(Modifier.clickable { recalc = !recalc }, verticalAlignment = Alignment.CenterVertically) {
                Text("Při změně země přepočítat i zadané položky se základní sazbou", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(recalc, { recalc = it })
            }
        }
        SearchBox(q, "Hledat zemi") { q = it }
        val found = vat.search(q)
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            // nejdřív země s měnou nákupu
            items(found.sortedByDescending { it.currency == cart.currency }, key = { it.code }) { c ->
                PickRow(c.code == view?.code, {
                    view = c
                    if (editing) rate(c.rates.first()) else up { it.withCountry(c, recalc, vat) }
                }, { Text(c.flag, style = MaterialTheme.typography.headlineSmall) }, c.name, c.currency, ratesText(c.rates, dc))
            }
        }
    }
}

@Composable
private fun PeopleSheet(cart: ShoppingCart, line: CartLine?, fin: FinanceState, dc: Boolean, up: ((ShoppingCart) -> ShoppingCart) -> Unit, onDismiss: () -> Unit) {
    val fixed = cart.draft.fixed
    val shares = cart.draft.shares.ifEmpty { if (ShoppingCart.ME in fixed) emptyMap() else mapOf(ShoppingCart.ME to 1) }
    var name by remember { mutableStateOf("") }
    fun set(m: Map<Int, Int>, f: Map<Int, FixedShare> = emptyMap()) = up { c ->
        val x = m.filterValues { it > 0 }
        c.copy(draft = c.draft.copy(shares = if (x.keys == setOf(ShoppingCart.ME)) emptyMap() else x, fixed = f))
    }
    fun add(n: String, id: Long?) {
        val known = id ?: fin.persons.firstOrNull { !it.archived && it.name.equals(n.trim(), true) }?.id
        val (c, key) = cart.addPerson(n, known)
        up { c.copy(draft = c.draft.copy(shares = shares + (key to 1))) }
        name = ""
    }
    val last = cart.items.lastOrNull { it.id != cart.draft.id && it.split }
    PickerSheet("Kdo se dělí?", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("U každého zvol díly, procenta nebo přesnou částku. Zbytek se rozdělí podle dílů.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip({ set((listOf(ShoppingCart.ME) + cart.people.map { it.key }).associateWith { 1 }) }, { Text("Rovnoměrně") }, leadingIcon = { Icon(Icons.Default.Balance, null, Modifier.size(18.dp)) }, enabled = cart.people.isNotEmpty())
                AssistChip({ set(emptyMap()) }, { Text("Jen já") }, leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) })
                if (last != null) AssistChip({ set(last.shares, last.fixed) }, { Text("Jako minule (${Shopping.ratio(last, dc)})") }, leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(18.dp)) })
            }
            (listOf(CartPerson(ShoppingCart.ME, "Já")) + cart.people).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(p, fin)
                    val part = line?.shares?.get(p.key) ?: 0
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (part == 0L && p.key !in fixed && (shares[p.key] ?: 0) == 0) "neplatí nic" else if (line == null) "" else Money.format(part, cart.currency, dc),
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ShareEditor(shares[p.key] ?: 0, fixed[p.key], part, line?.gross ?: 0, cart.currency, dc,
                            { n -> set(shares + (p.key to n), fixed - p.key) }, { f -> set(shares - p.key, fixed + (p.key to f)) })
                    }
                }
            }
            if (line?.over == true) Text("Procenta a částky dohromady přesahují cenu položky.", color = MaterialTheme.colorScheme.error)
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.weight(1f), label = { Text("Přidat jménem") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) add(name, null) }))
                FilledTonalIconButton({ add(name, null) }, Modifier.size(48.dp), enabled = name.isNotBlank()) { Icon(Icons.Default.PersonAdd, "Přidat osobu") }
            }
            val known = fin.persons.filter { p -> !p.archived && cart.people.none { it.personId == p.id } }
            if (known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                known.forEach { p -> AssistChip({ add(p.name, p.id) }, { Text(p.name) }, leadingIcon = { ColorDot(p.color) }) }
            }
            ActionButton(Icons.Default.Check, "Hotovo", Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}

@Composable
internal fun Avatar(p: CartPerson, fin: FinanceState) {
    val c = p.personId?.let { fin.personById[it]?.color }?.let { Color(it) }
    Box(Modifier.size(40.dp).background(c ?: MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) {
        Text(p.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = if (c != null) Color.White else MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun CodeDialog(start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf(start) }
    AlertDialog(
        onDismiss, title = { Text("Čárový kód") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BigCode(code)
                CardCodeButton { c, _ -> code = c }
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Nebo ho opiš") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = { TextButton({ onSave(code.trim()); onDismiss() }) { BtnIcon(Icons.Default.Check); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}

/** Ze štítku s oběma cenami (s DPH i bez) spočítá sazbu. [onSave] dostane sazbu a cenu do hlavního pole (null = nechat). */
@Composable
private fun OtherPriceDialog(d: CartItem, currency: String, known: List<Int>, dc: Boolean, onDismiss: () -> Unit, onSave: (Int, String?) -> Unit) {
    val ctx = rememberCalcContext().copy(relativePercent = true)
    val start = draftPrice(d.expression, d.currency, ctx).minor?.let { Money.toInput(it, currency, dc) }.orEmpty()
    var gross by remember { mutableStateOf(if (d.withVat) start else "") }
    var net by remember { mutableStateOf(if (d.withVat) "" else start) }
    val g = evaluateAmount(gross, currency, ctx).minor
    val n = evaluateAmount(net, currency, ctx).minor
    val rate = if (g == null || n == null) null else Shopping.rateOf(g, n, known)
    AlertDialog(
        onDismiss, title = { Text("DPH ze dvou cen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Opiš obě ceny ze štítku, sazba se dopočítá sama.")
                AmountField(gross, { gross = it }, currency, "Cena s DPH", hint = "")
                AmountField(net, { net = it }, currency, "Cena bez DPH", hint = "")
                if (rate != null) Text("DPH ${Shopping.rateText(rate, dc)}", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                else if (g != null && n != null) Text("Cena s DPH musí být vyšší než cena bez DPH.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({
            val main = if (d.withVat) gross else net
            onSave(rate!!, main.takeIf { it != start }); onDismiss()
        }, enabled = rate != null && rate <= 10_000) { BtnIcon(Icons.Default.Check); Text("Použít") } },
        dismissButton = { TextButton(onDismiss) { Text("Zrušit") } },
    )
}
