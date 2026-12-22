package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.IconBadge
import cz.natsu.accountant.ui.IncomeColor
import cz.natsu.accountant.ui.MoneyText
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.typeIcon
import cz.natsu.accountant.ui.accountIcon
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

/** Součet zůstatků v [currency]. Vrací i měny, pro které chybí kurz. */
fun total(accounts: List<Account>, fin: FinanceState, currency: String, rates: RateProvider): Pair<Long, List<String>> {
    var sum = BigDecimal.ZERO
    val missing = mutableSetOf<String>()
    for (a in accounts) {
        val amount = Money.fromMinor(fin.balance(a.id), a.currency)
        try {
            sum = sum.add(convert(amount, a.currency, currency, rates))
        } catch (e: CalcException) {
            missing += a.currency
        }
    }
    return Money.toMinor(sum, currency) to missing.toList()
}

@Composable
fun AccountRow(a: Account, fin: FinanceState, decimalComma: Boolean, onClick: () -> Unit) {
    val type = fin.typeById[a.typeId]
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { IconBadge(accountIcon(a, fin), a.color) },
        headlineContent = { Text(a.name) },
        supportingContent = { Text("${type?.name ?: "—"} · @${a.alias}") },
        trailingContent = {
            val b = fin.balance(a.id)
            MoneyText(b, a.currency, decimalComma, color = if (b < 0) MaterialTheme.colorScheme.error else Color.Unspecified)
        },
    )
}

/** Řádek pohybu. [perspective] = účet, z jehož pohledu se určí znaménko převodu. */
@Composable
fun TxRow(t: Transaction, fin: FinanceState, decimalComma: Boolean, perspective: Long? = null, onClick: () -> Unit) {
    val account = fin.accountById[t.accountId]
    val toAccount = t.toAccountId?.let { fin.accountById[it] }
    val category = t.categoryId?.let { fin.categoryById[it] }
    val incomingTransfer = t.kind == TxKind.TRANSFER && perspective != null && perspective == t.toAccountId

    val (amount, currency) = if (incomingTransfer) (t.toAmount ?: t.amount) to (toAccount?.currency ?: "CZK")
    else t.amount to (account?.currency ?: "CZK")
    val (prefix, color) = when {
        t.kind == TxKind.EXPENSE -> "−" to MaterialTheme.colorScheme.error
        t.kind == TxKind.INCOME -> "+" to IncomeColor
        t.kind == TxKind.ADJUSTMENT -> (if (t.amount >= 0) "+" else "") to MaterialTheme.colorScheme.onSurfaceVariant
        incomingTransfer -> "+" to IncomeColor
        perspective != null -> "−" to MaterialTheme.colorScheme.error
        else -> "" to Color.Unspecified
    }
    val auto = cz.natsu.accountant.bank.NoticeSource.isAuto(t.source)
    val where = if (t.kind == TxKind.TRANSFER) "${account?.name ?: "?"} → ${toAccount?.name ?: "?"}" else account?.name ?: "?"
    cz.natsu.accountant.ui.CenteredListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            // stejně široké místo pro ikonu i tečku, ať názvy pod sebou lícují
            when {
                t.kind == TxKind.TRANSFER -> cz.natsu.accountant.ui.LeadSlot(icon = Icons.Default.SwapHoriz)
                t.kind == TxKind.ADJUSTMENT -> cz.natsu.accountant.ui.LeadSlot(icon = Icons.Default.Tune)
                else -> cz.natsu.accountant.ui.LeadSlot(category?.color ?: 0xFF9E9E9E.toInt())
            }
        },
        headlineContent = {
            if (!auto) Text(t.title) else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, Modifier.weight(1f, fill = false))
                Icon(Icons.Default.Bolt, "Zapsáno automaticky", Modifier.padding(start = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        },
        supportingContent = {
            androidx.compose.foundation.layout.Column {
                Text(listOfNotNull(where, category?.name, formatDate(t.timestamp), "automaticky".takeIf { auto }).joinToString(" · "))
                cz.natsu.accountant.ui.TagLine(t.tags)
            }
        },
        trailingContent = { MoneyText(amount, currency, decimalComma, color = color, prefix = prefix) },
    )
}
