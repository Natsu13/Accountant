@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.BudgetStatus
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Barva podle čerpání: do 80 % zelená, do 100 % oranžová, nad červená. */
internal fun budgetColor(ratio: Double): Color = when {
    ratio >= 1.0 -> Color(0xFFE53935)
    ratio >= 0.8 -> Color(0xFFFB8C00)
    else -> Color(0xFF43A047)
}

internal fun monthLabel(ym: YearMonth): String =
    ym.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.forLanguageTag("cs")).replaceFirstChar { it.uppercase() } + " ${ym.year}"

/** „Prosinec 2026“, nebo při posunutém začátku „15. 12. – 14. 1. 2027“. */
internal fun budgetPeriodLabel(ym: YearMonth, startDay: Int): String {
    if (startDay == 1) return monthLabel(ym)
    val r = Budgets.period(ym, startDay)
    return "${r.start.dayOfMonth}. ${r.start.monthValue}. – ${r.endInclusive.dayOfMonth}. ${r.endInclusive.monthValue}. ${r.endInclusive.year}"
}

/** Řádek rozpočtu: název, utraceno / limit, pruh a (když nejde o [compact]) zbývající částka a odhad. */
@Composable
internal fun BudgetRow(b: BudgetStatus, dc: Boolean, compact: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(b.category.color, 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(b.category.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${Money.format(b.spent, b.currency, dc)} / ${Money.format(b.limit, b.currency, dc)}",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { b.ratio.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(if (compact) 6.dp else 8.dp).clip(RoundedCornerShape(4.dp)),
            color = budgetColor(b.ratio), trackColor = cs.surfaceContainerHighest, strokeCap = StrokeCap.Round,
            gapSize = 0.dp, drawStopIndicator = {},
        )
        if (!compact) {
            Spacer(Modifier.height(4.dp))
            Row {
                Text(
                    if (b.remaining >= 0) "Zbývá ${Money.format(b.remaining, b.currency, dc)}"
                    else "Přečerpáno o ${Money.format(-b.remaining, b.currency, dc)}",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = if (b.remaining >= 0) cs.onSurfaceVariant else cs.error,
                )
                Text("${(b.ratio * 100).toInt()} %", style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium, color = budgetColor(b.ratio))
            }
            if (b.projected > b.limit && b.spent <= b.limit) Text(
                "Při tomhle tempu to na konci měsíce bude ${Money.format(b.projected, b.currency, dc)}",
                style = MaterialTheme.typography.bodySmall, color = budgetColor(0.9),
            )
        }
    }
}

@Composable
fun BudgetsScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    var month by rememberSaveable { mutableStateOf(Budgets.monthOf(LocalDate.now(), s.budgetStartDay).toString()) }
    val ym = YearMonth.parse(month)
    AppScaffold(title = "Rozpočty", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        val list = remember(fin, ym, rates, s.budgetStartDay) { Budgets.compute(fin, ym, rates, s.budgetStartDay) }
        val without = categoryTree(fin, CategoryKind.EXPENSE).filter { it.parentId == null && (it.budget ?: 0) <= 0 }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = ym.minusMonths(1).toString() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí měsíc")
                    }
                    Text(budgetPeriodLabel(ym, s.budgetStartDay), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { month = ym.plusMonths(1).toString() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další měsíc")
                    }
                }
            }
            // Souhrn, jen když mají všechny rozpočty stejnou měnu
            if (list.isNotEmpty() && list.map { it.currency }.distinct().size == 1) item {
                val cur = list.first().currency
                val sum = BudgetStatus(
                    cz.natsu.accountant.data.Category(name = "Celkem", color = 0xFF607D8B.toInt()),
                    cur, list.sumOf { it.limit }, list.sumOf { it.spent }, list.sumOf { it.projected },
                )
                BudgetRow(sum, s.decimalComma, compact = false,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            if (list.isEmpty()) item {
                Text(
                    "Zatím nemáš žádný rozpočet. Klepni na kategorii níže a nastav jí měsíční limit.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(list, key = { it.category.id }) { b ->
                BudgetRow(b, s.decimalComma, compact = false, modifier = Modifier.fillMaxWidth()
                    .clickable { nav.navigate(Routes.categoryEdit(b.category.id)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp))
            }
            if (without.isNotEmpty()) {
                item {
                    Text("Bez rozpočtu", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                items(without, key = { "w" + it.id }) { c ->
                    ListItem(
                        modifier = Modifier.clickable { nav.navigate(Routes.categoryEdit(c.id)) },
                        leadingContent = { ColorDot(c.color) },
                        headlineContent = { Text(c.name) },
                        supportingContent = { Text("Klepni pro nastavení limitu") },
                    )
                }
            }
        }
    }
}

/** Obsah dlaždice „Rozpočty“ na přehledu. */
@Composable
internal fun BudgetsTile(nav: NavController, maxRows: Int, modifier: Modifier) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val ym = Budgets.monthOf(LocalDate.now(), s.budgetStartDay)
    val list = remember(fin, rates, s.budgetStartDay) { Budgets.compute(fin, ym, rates, s.budgetStartDay) }
    Column(modifier.clickable { nav.navigate(Routes.BUDGETS) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (list.isEmpty()) Text("Nastav rozpočet u kategorie (Více → Rozpočty).", style = MaterialTheme.typography.bodySmall)
        list.take(maxRows).forEach { BudgetRow(it, s.decimalComma, compact = true) }
        if (list.size > maxRows) Text("a další ${list.size - maxRows}…", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
