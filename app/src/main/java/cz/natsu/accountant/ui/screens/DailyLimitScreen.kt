@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.*
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Výpočet [DailyLimit] podle nastavení – stejný pro obrazovku, dlaždici i widget na ploše. */
fun dailyLimit(fin: FinanceState, goals: List<Goal>, s: cz.natsu.accountant.settings.AppSettings, ctx: cz.natsu.accountant.calc.CalcContext, today: LocalDate): DailyLimit.Result {
    val scope = AccountScope.decode(s.dailyAccounts)
    // ručně vybrané účty platí přesně, z ostatních výběrů se vynechají účty spořicích cílů
    val accounts = scope.resolve(fin).let { if (scope.kind == AccountScope.Kind.SELECTED) it else DailyLimit.withoutGoals(it, goals) }
    val occ = Occurrences.build(fin.planned, fin.plannedExceptions, fin.transactions, today.minusYears(1), today.plusDays(DailyLimit.HORIZON_DAYS),
        fin.priceChanges, fin.planned) { p, d -> formulaAmount(p, d, fin, ctx) }
    return DailyLimit.compute(fin, accounts, occ, today, s.defaultCurrency, ctx.rates, s.dailyReserve)
}

@Composable
private fun rememberDaily(): DailyLimit.Result {
    val fin = rememberFinance()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val goals = rememberGoals()
    val t = today()
    return remember(fin, s, ctx, goals, t) { dailyLimit(fin, goals, s, ctx, t) }
}

/** Řádek „popis – hodnota“ v kartách. */
@Composable
internal fun FactRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}


@Composable
internal fun DailyTile(nav: NavController, title: String?, compact: Boolean, modifier: Modifier) {
    val s = rememberSettings()
    val r = rememberDaily()
    Column(modifier.clickable { nav.navigate(Routes.DAILY) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(if (r.left < 0) DailyLimit.title(r) else title?.ifBlank { null } ?: DailyLimit.title(r), style = MaterialTheme.typography.labelMedium,
            color = if (r.left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(DailyLimit.main(r, s.decimalComma), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (r.left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (!compact) Text(DailyLimit.until(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DailyLimitScreen(nav: NavController) {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val dc = s.decimalComma
    var reserve by remember { mutableStateOf(if (s.dailyReserve == 0L) "" else Money.toInput(s.dailyReserve, s.defaultCurrency, dc)) }
    AppScaffold(title = "Kolik můžu dnes utratit", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val r = rememberDaily()
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(DailyLimit.title(r), style = MaterialTheme.typography.labelLarge)
                    Text(DailyLimit.main(r, dc), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold,
                        color = if (r.left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Text(DailyLimit.until(r), style = MaterialTheme.typography.bodyMedium)
                    Text(DailyLimit.hint(r, dc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DailyLimit.rows(r, dc).forEach { (a, b) -> FactRow(a, b) }
                    DailyLimit.notes(r).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            AccountScopePicker(AccountScope.decode(s.dailyAccounts), { sc -> container.settings.update { it.copy(dailyAccounts = sc.encode()) } },
                Modifier.fillMaxWidth(), label = "Účty na běžnou útratu")
            AmountField(reserve, { v ->
                reserve = v
                val m = if (v.isBlank()) 0L else evaluateAmount(v, s.defaultCurrency, ctx).minor
                if (m != null && m >= 0) container.settings.update { it.copy(dailyReserve = m) }
            }, s.defaultCurrency, "Rezerva, na kterou nechceš sahat", Modifier.fillMaxWidth())
            if (r.upcoming.isNotEmpty()) {
                Text("Co se do té doby zaplatí", style = MaterialTheme.typography.titleSmall)
                r.upcoming.forEach { (d, o) ->
                    FactRow("${shortDate(d)} ${o.planned.title}", o.amount?.let { Money.format(it, fin.accountById[o.planned.accountId]?.currency ?: s.defaultCurrency, dc) } ?: "?")
                }
            }
            Text("Stejné číslo jde dát na přehled jako dlaždici „Dnes můžeš utratit“ nebo jako widget na plochu telefonu.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
