package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.PlanShares
import cz.natsu.accountant.data.PlannedPayment
import cz.natsu.accountant.data.Schedule
import cz.natsu.accountant.data.Subscriptions
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlin.math.roundToInt

/** Přehled předplatného: všechny opakované výdaje za měsíc a rok, zdražení a podíly lidí. */
@Composable
fun SubscriptionsScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val dc = s.decimalComma
    val def = s.defaultCurrency
    val t = today()

    // Částka termínu ve výchozí měně: vzorec spočítat na dnešek, cizí měnu přepočítat aktuálním kurzem
    fun amountOf(p: PlannedPayment): Long {
        val cur = fin.accountById[p.accountId]?.currency ?: def
        val own = when {
            p.useFormula -> formulaAmount(p, t, fin, ctx).first ?: 0
            p.followsRate -> evaluateAmount(p.expression, cur, ctx).minor ?: p.amount
            else -> p.amount
        }
        return if (cur == def) own else evaluateAmount(Money.toInput(own, cur, dc) + " " + cur, def, ctx).minor ?: own
    }
    val rows = remember(fin, ctx) { if (fin.loaded) Subscriptions.rows(fin, t, ::amountOf) else emptyList() }
    val monthly = rows.sumOf { it.monthly }
    val others = rows.sumOf { it.othersMonthly }

    // Kdo kolik měsíčně platí (podíly ze všech plánů)
    val perPerson = remember(rows) {
        rows.flatMap { r ->
            val n = Subscriptions.perYear(r.plan.recurrence, r.plan.interval) / 12
            PlanShares.parse(r.plan.shares).map { it.alias to it.of(r.amount) * n }
        }.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.sum().toLong() }.toList().sortedByDescending { it.second }
    }

    AppScaffold(title = "Předplatné", onBack = { nav.popBackStack() }) { padding ->
        if (!fin.loaded) { Loading(); return@AppScaffold }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Pravidelné výdaje", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Money.format(monthly, def, dc) + " měsíčně", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("${Money.format(rows.sumOf { it.yearly }, def, dc)} ročně · ${rows.size} ${plural(rows.size)}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (others > 0) Text("Ostatní ti z toho platí ${Money.format(others, def, dc)} měsíčně, tvoje část je " +
                            Money.format(monthly - others, def, dc), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (rows.isEmpty()) item {
                Text("Žádný opakovaný výdaj. Přidej plán (např. Netflix každý měsíc) nebo nech najít opakované platby v historii.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(rows, key = { it.plan.id }) { r ->
                val p = r.plan
                val cat = p.categoryId?.let { fin.categoryById[it] }
                Card(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.planned(p.id)) }) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (cat != null) { ColorDot(cat.color, 8.dp); Spacer(Modifier.width(8.dp)) }
                            Text(p.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Money.format(r.monthly, def, dc) + " / měs.", fontWeight = FontWeight.Medium)
                        }
                        Text("${Money.format(r.amount, def, dc)} · ${Schedule.describe(p)} · ročně ${Money.format(r.yearly, def, dc)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        r.yearAgo?.let { old ->
                            val up = r.amount > old
                            val pct = if (old > 0) ((r.amount - old) * 100.0 / old).roundToInt() else 0
                            Text((if (up) "Zdraženo" else "Zlevněno") + " za poslední rok z ${Money.format(old, def, dc)} (" +
                                (if (pct > 0) "+" else "") + "$pct %)", style = MaterialTheme.typography.bodySmall,
                                color = if (up) MaterialTheme.colorScheme.error else Color(0xFF43A047))
                        }
                        val shares = PlanShares.parse(p.shares)
                        if (shares.isNotEmpty()) {
                            Text("Podíly: " + shares.joinToString(", ") { sh ->
                                (fin.persons.firstOrNull { it.alias == sh.alias }?.name ?: "@${sh.alias}") + " " +
                                    (sh.percent?.let { "${fmtPct(it)} %" } ?: Money.format(sh.amount!!, fin.accountById[p.accountId]?.currency ?: def, dc))
                            } + " · tvoje část ${Money.format(r.myMonthly, def, dc)} / měs.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (perPerson.isNotEmpty()) {
                item { SectionTitle("Kdo se podílí") }
                items(perPerson, key = { "p" + it.first }) { (alias, amount) ->
                    val person = fin.persons.firstOrNull { it.alias == alias }
                    Row(Modifier.fillMaxWidth().clickable(enabled = person != null) { person?.let { nav.navigate(Routes.person(it.id)) } }
                        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (person != null) { ColorDot(person.color, 10.dp); Spacer(Modifier.width(8.dp)) }
                        Text(person?.name ?: "@$alias (osoba neexistuje)", Modifier.weight(1f))
                        Text(Money.format(amount, def, dc) + " / měs.")
                    }
                }
                item {
                    Text("Za každý zaplacený termín se jim zapíše dluh „dluží mně“.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun plural(n: Int) = when (n) { 1 -> "platba"; in 2..4 -> "platby"; else -> "plateb" }

internal fun fmtPct(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString().replace('.', ',')
