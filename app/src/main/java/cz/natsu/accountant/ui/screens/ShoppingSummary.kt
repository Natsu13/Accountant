package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.AppContainer
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private val NONE = Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt())

/** Přehled před zápisem: kolik to stálo, kdo má kolik zaplatit (dluh, QR platba) a zapsání na účet. */
@Composable
internal fun ShoppingSummary(
    cart: ShoppingCart, t: CartTotals, vouchers: List<Voucher>, uses: List<VoucherUse>, account: Account, up: ((ShoppingCart) -> ShoppingCart) -> Unit, onBack: () -> Unit, onSaved: () -> Unit,
) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val c = LocalContainer.current
    val dc = s.decimalComma
    val rates: RateProvider = rememberRates() ?: NoRates
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(-1L) }
    // u lidí z aplikace se dluh nabídne rovnou, u pouhého jména až na přání (založí se osoba)
    var debts by rememberSaveable { mutableStateOf(cart.people.filter { it.personId != null }.map { it.key }) }
    var qr by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discount by remember { mutableStateOf(false) }
    var voucher by remember { mutableStateOf(false) }
    val pay = t.total - uses.sumOf { it.amount }
    val full = moneyIn(t.total, cart.currency, account.currency, rates)
    val cost = moneyIn(pay, cart.currency, account.currency, rates)
    val people = cart.people.filter { (t.people[it.key] ?: 0) > 0 }
    val name = title.trim().ifBlank { "Nákup" }
    // banka může být rychlejší: platba už je zapsaná z oznámení, nákup se s ní spojí
    val foreign = cart.currency != account.currency
    var linkBank by rememberSaveable { mutableStateOf(true) }
    val candidates = remember(fin.transactions, cost, pay, account.id) {
        cost?.takeIf { it > 0 }?.let { cz.natsu.accountant.bank.BankNotices.matchRecorded(it, if (foreign) cz.natsu.accountant.data.ForeignAmount(pay, cart.currency) else null, account.id, System.currentTimeMillis(), fin.transactions) }.orEmpty()
    }
    // platba, která už má svoje položky, patří k jinému nákupu
    val paid by produceState<Transaction?>(null, candidates) { value = candidates.firstOrNull { c.finance.items(it.id).isEmpty() } }

    val bank = paid?.takeIf { linkBank }

    AppScaffold(title = "Přehled nákupu", onBack = { if (!busy) onBack() }) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val on = MaterialTheme.colorScheme.onPrimaryContainer
                    Text(if (uses.isEmpty()) "Celkem" else "K úhradě", color = on, style = MaterialTheme.typography.labelLarge)
                    Text(Money.format(pay, cart.currency, dc), color = on, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    if (cost != null && foreign) Text(if (bank != null && !bank.foreignEstimate) "Z účtu banka strhla ${Money.format(bank.amount, account.currency, dc)}" else "≈ ${Money.format(cost, account.currency, dc)} z účtu", color = on)
                    uses.forEach { Text("Poukaz ${it.voucher.name}: ${Money.format(-it.amount, cart.currency, dc)}", color = on, style = MaterialTheme.typography.bodyMedium) }
                    val saved = t.discount + t.lines.sumOf { it.discount }
                    if (saved > 0) Text("Slevy ušetřily ${Money.format(saved, cart.currency, dc)}", color = on, style = MaterialTheme.typography.bodyMedium)
                    Text("Bez DPH ${Money.format(t.net, cart.currency, dc)} · DPH ${Money.format(t.total - t.net, cart.currency, dc)}", color = on, style = MaterialTheme.typography.bodySmall)
                    cost?.let { Text("Na účtu ${account.name} zbude ${Money.format(fin.balance(account.id) - (if (bank != null) 0 else it), account.currency, dc)}", color = on, style = MaterialTheme.typography.bodySmall) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(Icons.Default.Sell, cart.discount?.let { "Sleva ${it.text(dc)}" } ?: "Sleva", Modifier.weight(1f), primary = false) { discount = true }
                    ActionButton(Icons.Default.CardGiftcard, if (uses.isEmpty()) "Poukaz" else "Poukaz ✓", Modifier.weight(1f), primary = false) { voucher = true }
                }
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Obchod nebo název") }, placeholder = { Text("Nákup") }, singleLine = true)
                Dropdown("Kategorie", listOf(NONE) + categoryTree(fin, CategoryKind.EXPENSE), fin.categoryById[categoryId] ?: NONE, { categoryLabel(it, fin) }, { categoryId = it.id },
                    Modifier.fillMaxWidth(), leading = { LeadSlot(it.color) }, itemLabel = { it.name }, itemLeading = { LeadSlot(it.color, indent = it.parentId != null) })
                paid?.let { p ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { linkBank = !linkBank }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Propojit s platbou z banky", style = MaterialTheme.typography.titleMedium)
                            Text("${p.title} · ${Money.format(p.amount, account.currency, dc)}. Z účtu se odečte jen jednou.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(linkBank, { linkBank = it })
                    }
                }
                if (people.isNotEmpty()) {
                    Text("Rozdělení", style = MaterialTheme.typography.titleMedium)
                    Text("Tvoje část: ${Money.format(t.people[ShoppingCart.ME] ?: 0, cart.currency, dc)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    people.forEach { p ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Avatar(p, fin)
                                Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Text(Money.format(t.people[p.key]!!, cart.currency, dc), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Switch(p.key in debts, { on -> debts = if (on) debts + p.key else debts - p.key })
                                Text(if (p.personId == null && p.key in debts) "Založit osobu a zapsat dluh" else "Zapsat dluh", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                ActionButton(Icons.Default.QrCode2, "QR", primary = false) { qr = p.key }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val problem = when {
                    t.missing.isNotEmpty() -> "Chybí kurz pro ${t.missing.joinToString()}. Stáhni ho v Kurzech měn."
                    cost == null -> "Chybí kurz mezi ${cart.currency} a ${account.currency}. Stáhni ho v Kurzech měn."
                    else -> error
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                ActionButton(Icons.Default.Check, "Hotovo, zapsat na účet", Modifier.fillMaxWidth().height(52.dp), enabled = !busy && full != null && cost != null && (cost > 0 || uses.isNotEmpty()) && t.missing.isEmpty()) {
                    busy = true; error = null
                    scope.launch {
                        try {
                            save(c, cart, t, uses, account, full!!, cost!!, name, categoryId.takeIf { it >= 0 }, debts.toSet(), dc, bank, up)
                            onSaved()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                            error = "Osobu se nepovedlo založit, zkus to znovu."; busy = false
                        } catch (e: Exception) {
                            error = "Nepovedlo se zapsat: ${e.message}"; busy = false
                        }
                    }
                }
            }
        }
    }
    if (discount) DiscountDialog("Sleva na celý nákup", cart.discount, cart.currency, t.subtotal, null, dc, { discount = false }) { d -> up { it.copy(discount = d) } }
    if (voucher) VoucherSheet(vouchers, cart.vouchers, uses, cart.currency, rates, dc, { voucher = false }) { l -> up { it.copy(vouchers = l) } }
    people.firstOrNull { it.key == qr }?.let { p -> ShareQrDialog(t.people[p.key]!!, cart.currency, account, "$name - ${p.name}", fin, rates, dc) { qr = null } }
}

private suspend fun save(
    c: AppContainer, cart: ShoppingCart, t: CartTotals, uses: List<VoucherUse>, account: Account, full: Long, cost: Long, title: String, categoryId: Long?, debts: Set<Int>, dc: Boolean, paid: Transaction?, up: ((ShoppingCart) -> ShoppingCart) -> Unit,
) {
    val repo = c.finance
    val debtors = LinkedHashMap<Int, Long>()
    for (p in cart.people) {
        if (p.key !in debts || (t.people[p.key] ?: 0) <= 0) continue
        val known = p.personId?.takeIf { repo.state.value.personById[it] != null }
        debtors[p.key] = known ?: repo.savePerson(Person(alias = repo.suggestAlias(p.name), name = p.name, color = Palette.colors[(repo.state.value.persons.size * 7) % Palette.colors.size])).also { id ->
            // kdyby další krok selhal, nezaloží se osoba podruhé
            up { x -> x.copy(people = x.people.map { if (it.key == p.key) it.copy(personId = id) else it }) }
        }
    }
    // dluh se zapisuje jen osobám, které už aplikace vidí
    withTimeout(5000) { repo.state.first { st -> debtors.values.all { it in st.personById } } }
    val note = buildList {
        val others = cart.people.filter { it.key !in debtors && (t.people[it.key] ?: 0) > 0 }
        if (others.isNotEmpty()) add("Rozdělení bez dluhu: " + others.joinToString { "${it.name} ${Money.format(t.people[it.key]!!, cart.currency, dc)}" })
        cart.items.forEachIndexed { i, x -> if (x.code.isNotBlank()) add("${x.name.ifBlank { "Položka ${i + 1}" }}: ${x.code}") }
    }.joinToString("\n")
    val foreign = cart.currency != account.currency
    val new = Transaction(alias = repo.suggestAlias(title), kind = TxKind.EXPENSE, accountId = account.id, amount = cost, categoryId = categoryId, timestamp = System.currentTimeMillis(),
            title = title, note = note, expression = Money.toInput(cost, account.currency, dc),
            foreignAmount = if (foreign) t.total - uses.sumOf { it.amount } else null, foreignCurrency = if (foreign) cart.currency else null, foreignEstimate = foreign)
    if (paid == null) repo.saveTransaction(new, Shopping.transactionItems(t, full, debtors, uses, full - cost))
    else {
        // částku na účtu určuje banka, cena z obchodu zůstane v „Zaplaceno v cizí měně“
        val total = if (paid.amount == cost) full else kotlin.math.round(full.toDouble() * paid.amount / cost).toLong()
        val merged = paid.copy(title = title, categoryId = categoryId ?: paid.categoryId, note = listOf(paid.note, note).filter { it.isNotBlank() }.joinToString("\n"),
            foreignAmount = new.foreignAmount, foreignCurrency = new.foreignCurrency, foreignEstimate = foreign && paid.foreignEstimate)
        repo.saveTransaction(merged, Shopping.transactionItems(t, total, debtors, uses, total - paid.amount))
        c.bankNotices.relink(paid.alias, cz.natsu.accountant.notify.LinkedBefore(cost, new.expression, null, foreign, paid.amount))
    }
    // odečte se až po zápisu pohybu, aby při chybě poukaz nepřišel o peníze
    uses.forEach { u -> c.db.evidence().update(u.voucher.copy(remaining = u.voucher.remaining!! - u.own)) }
    if (categoryId != null) cz.natsu.accountant.notify.ReminderWorker.runNow(c.context)
}

/** QR platba na podíl jednoho člověka; účet pro příjem jde změnit (musí mít číslo účtu). */
@Composable
private fun ShareQrDialog(amount: Long, currency: String, account: Account, message: String, fin: FinanceState, rates: RateProvider, dc: Boolean, onDismiss: () -> Unit) {
    val options = fin.accounts.filter { !it.archived }.mapNotNull { a -> PaymentAccounts.of(a, fin.typeById[a.typeId])?.takeIf { it.iban.isNotBlank() }?.let { a to it } }
    var id by remember { mutableStateOf((options.firstOrNull { it.first.id == account.id } ?: options.firstOrNull { it.first.currency == currency } ?: options.firstOrNull())?.first?.id) }
    val pick = options.firstOrNull { it.first.id == id }
    val value = pick?.let { moneyIn(amount, currency, it.first.currency, rates) }
    AlertDialog(
        onDismiss, title = { Text(if (value != null) Money.format(value, pick.first.currency, dc) else "QR platba") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    pick == null -> Text("Žádný účet nemá vyplněné číslo účtu nebo IBAN. Doplň ho v úpravě účtu.")
                    value == null -> Text("Chybí kurz mezi $currency a ${pick.first.currency}.", color = MaterialTheme.colorScheme.error)
                    else -> QrWithContent(Spayd.build(pick.second.iban, pick.second.swift, value, pick.first.currency, message = message), "QR Platba")
                }
                if (options.size > 1) Dropdown("Peníze přijdou na", options, pick, { it.first.name }, { id = it.first.id }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Zavřít") } },
    )
}
