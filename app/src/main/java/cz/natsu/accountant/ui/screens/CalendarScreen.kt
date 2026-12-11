package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import cz.natsu.accountant.data.CzechHolidays
import cz.natsu.accountant.ui.AccountScope
import cz.natsu.accountant.ui.AccountScopePicker
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.Balances
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Projection
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.settings.AppSettings
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.formatDay
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.toLocalDate
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Zůstatky účtů ke konci dne: skutečné pohyby do toho dne + (od dneška) nepotvrzené plány. */
class DayBalances(val byAccount: Map<Long, Long>, val total: Long?, val ratio: Float?)

fun projectDays(
    fin: FinanceState, accounts: List<Account>, occ: List<Occurrence>, days: List<LocalDate>,
    today: LocalDate, optimistic: Boolean, settings: AppSettings, rates: RateProvider,
): Map<LocalDate, DayBalances> {
    val deltas = Projection.deltas(occ, today, optimistic)
    val txByDay = fin.transactions.groupBy { it.timestamp.toLocalDate() }
    val sortedTxDays = txByDay.keys.sorted()
    val out = HashMap<LocalDate, DayBalances>()
    for (day in days) {
        val txs = sortedTxDays.takeWhile { it <= day }.flatMap { txByDay.getValue(it) }
        val bal = Balances.compute(accounts, txs).toMutableMap()
        if (day >= today) {
            for ((d, m) in deltas) if (d <= day) for ((acc, v) in m) bal.computeIfPresent(acc) { _, b -> b + v }
        }
        // Součet ve výchozí měně
        var total: BigDecimal? = BigDecimal.ZERO
        for (a in accounts) {
            total = try {
                total?.add(convert(Money.fromMinor(bal[a.id] ?: 0, a.currency), a.currency, settings.defaultCurrency, rates))
            } catch (e: CalcException) {
                null
            }
        }
        val totalMinor = total?.let { Money.toMinor(it, settings.defaultCurrency) }
        // Barva: nejhorší z poměru součtu a poměrů jednotlivých účtů (podle jejich hranic)
        val ratios = buildList {
            if (totalMinor != null) ratioOf(totalMinor, settings.totalRed, settings.totalGreen)?.let { add(it) }
            for (a in accounts) ratioOf(bal[a.id] ?: 0, a.redBelow, a.greenAbove)?.let { add(it) }
        }
        out[day] = DayBalances(bal, totalMinor, ratios.minOrNull())
    }
    return out
}

private fun ratioOf(v: Long, red: Long?, green: Long?): Float? {
    if (red == null || green == null || green <= red) return null
    return ((v - red).toFloat() / (green - red)).coerceIn(0f, 1f)
}

private val RED = Color(0xFFE53935)
private val AMBER = Color(0xFFFFB300)
private val GREEN = Color(0xFF43A047)

fun ratioColor(r: Float): Color = if (r < 0.5f) lerp(RED, AMBER, r * 2) else lerp(AMBER, GREEN, (r - 0.5f) * 2)

/** 12 345 → „12,3k“, 1 234 567 → „1,2M“ (z nejmenší jednotky měny). */
fun compact(minor: Long, currency: String, decimalComma: Boolean): String {
    val v = Money.fromMinor(minor, currency).toDouble()
    val a = kotlin.math.abs(v)
    val s = when {
        a >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", v / 1_000_000)
        a >= 10_000 -> String.format(Locale.ROOT, "%.0fk", v / 1_000)
        a >= 1_000 -> String.format(Locale.ROOT, "%.1fk", v / 1_000)
        else -> String.format(Locale.ROOT, "%.0f", v)
    }
    return if (decimalComma) s.replace('.', ',') else s
}

private val ALL = Account(id = -1, alias = "", name = "Celkem", typeId = 0, currency = "", color = 0)

@Composable
fun CalendarScreen(nav: NavController) {
    val container = LocalContainer.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val today = remember { LocalDate.now() }
    // Při každém otevření kalendáře je vybraný dnešek.
    var month by remember { mutableStateOf(YearMonth.from(today).toString()) }
    val ym = YearMonth.parse(month)
    var selected by remember { mutableStateOf(today.toString()) }
    val selectedDay = LocalDate.parse(selected)
    // Výběr účtů se pamatuje v nastavení
    val scope = AccountScope.decode(s.calendarAccounts)
    val accounts = scope.resolve(fin)
    val filter = scope.single(fin) ?: ALL

    // Mřížka od pondělí
    val first = ym.atDay(1)
    val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val days = (0 until 42).map { gridStart.plusDays(it.toLong()) }.let { all ->
        if (all[35].month != ym.month) all.take(35) else all
    }
    val occAll = rememberOccurrences(today.minusYears(1), maxOf(days.last(), selectedDay))
    val occ = occAll.filter { o -> o.touches(accounts.map { it.id }) }
    val needed = (days + selectedDay).distinct()
    val cautious = remember(fin, occ, needed, s, rates, accounts) {
        projectDays(fin, accounts, occ, needed, today, false, s, rates)
    }
    val optimistic = remember(fin, occ, needed, s, rates, accounts, s.optimistic) {
        if (s.optimistic) projectDays(fin, accounts, occ, needed, today, true, s, rates) else null
    }
    val single = filter.id >= 0
    val cur = if (single) filter.currency else s.defaultCurrency
    fun valueOf(b: DayBalances?): Long? = if (single) b?.byAccount?.get(filter.id) else b?.total

    AppScaffold(
        title = "Kalendář",
        tab = true,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.PLANNED) }) { Icon(Icons.Default.EventRepeat, "Plánované pohyby") }
        },
    ) { padding ->
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Po klepnutí na den posunout seznam, ať je vidět jeho výpis pod mřížkou
        var scrollTick by remember { mutableStateOf(0) }
        LaunchedEffect(scrollTick) {
            if (scrollTick == 0) return@LaunchedEffect
            val info = listState.layoutInfo
            val grid = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@LaunchedEffect
            val headerTop = grid.offset + grid.size
            val target = (info.viewportEndOffset * 0.45f).toInt()
            if (headerTop > target) listState.animateScrollBy((headerTop - target).toFloat())
        }
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            item {
                Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountScopePicker(scope, { sc -> container.settings.update { it.copy(calendarAccounts = sc.encode()) } },
                        Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Zobrazit i optimisticky (v závorce)", Modifier.weight(1f))
                        Switch(s.optimistic, { v -> container.settings.update { it.copy(optimistic = v) } })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { month = ym.minusMonths(1).toString() }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí měsíc")
                        }
                        Text(
                            ym.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.forLanguageTag("cs"))
                                .replaceFirstChar { it.uppercase() } + " ${ym.year}",
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clickable { month = YearMonth.from(today).toString(); selected = today.toString() },
                        )
                        IconButton(onClick = { month = ym.plusMonths(1).toString() }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další měsíc")
                        }
                        TextButton(onClick = { month = YearMonth.from(today).toString(); selected = today.toString() }) {
                            Text("Dnes")
                        }
                    }
                    Row {
                        listOf("Po", "Út", "St", "Čt", "Pá", "So", "Ne").forEachIndexed { i, d ->
                            Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                                color = if (i >= 5) MaterialTheme.colorScheme.error else Color.Unspecified)
                        }
                    }
                    days.chunked(7).forEach { week ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            week.forEach { day ->
                                val b = cautious[day]
                                val o = optimistic?.get(day)
                                val ratio = (if (s.optimistic) o else b)?.ratio
                                DayCell(
                                    day, inMonth = day.month == ym.month, isToday = day == today, isSelected = day == selectedDay,
                                    value = valueOf(b)?.let { compact(it, cur, s.decimalComma) },
                                    optValue = valueOf(o)?.takeIf { it != valueOf(b) }?.let { compact(it, cur, s.decimalComma) },
                                    color = ratio?.let { ratioColor(it) },
                                    hasEvents = occ.any { it.date == day || it.windowEnd == day },
                                    tall = s.optimistic,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    selected = day.toString()
                                    // den z jiného měsíce přepne i měsíc
                                    if (day.month != ym.month) month = YearMonth.from(day).toString()
                                    scrollTick++
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        Text("Víkend a svátky červeně", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(12.dp, 3.dp).background(MaterialTheme.colorScheme.error, RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(4.dp))
                        Text("státní svátek", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (s.totalRed == null || s.totalGreen == null) Text(
                        "Barvy: nastav hranice v Nastavení (součet) nebo u účtu.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item { SectionTitle(formatDay(selectedDay)) }
            val holiday = CzechHolidays.name(selectedDay)
            val weekend = selectedDay.dayOfWeek.value >= 6
            if (holiday != null || weekend) item {
                ListItem(
                    leadingContent = {
                        Icon(if (holiday != null) Icons.Default.Celebration else Icons.Default.Weekend, null,
                            tint = MaterialTheme.colorScheme.error)
                    },
                    headlineContent = { Text(holiday ?: "Víkend") },
                    supportingContent = {
                        Text(when {
                            holiday != null && weekend -> "Státní svátek o víkendu"
                            holiday != null -> "Státní svátek – nepracovní den"
                            else -> "Nepracovní den"
                        } + " · platby s „pracovní den“ se posunou")
                    },
                )
            }
            val b = cautious[selectedDay]
            val o = optimistic?.get(selectedDay)
            item {
                val t = valueOf(b)
                if (t != null) ListItem(
                    headlineContent = { Text(if (single) filter.name else "Celkem", fontWeight = FontWeight.SemiBold) },
                    trailingContent = { Text(withOpt(t, valueOf(o), cur, s.decimalComma), fontWeight = FontWeight.SemiBold) },
                )
            }
            if (!single) items(accounts, key = { "a${it.id}" }) { a ->
                val v = b?.byAccount?.get(a.id) ?: 0
                ListItem(
                    headlineContent = { Text(a.name) },
                    trailingContent = { Text(withOpt(v, o?.byAccount?.get(a.id), a.currency, s.decimalComma)) },
                )
            }
            val dayOcc = occ.filter { selectedDay in it.date..it.windowEnd }
            if (dayOcc.isNotEmpty()) {
                item { SectionTitle("Plánováno") }
                items(dayOcc, key = { "o" + it.key }) { oc ->
                    OccurrenceRow(oc, fin, s.decimalComma, onOpen = { nav.navigate(Routes.planned(oc.planned.id)) })
                }
            }
            val dayTx = fin.transactions.filter { it.timestamp.toLocalDate() == selectedDay &&
                accounts.any { a -> a.id == it.accountId || a.id == it.toAccountId } }
            if (dayTx.isNotEmpty()) {
                item { SectionTitle("Pohyby") }
                items(dayTx, key = { "t${it.id}" }) { t -> TxRow(t, fin, s.decimalComma) { nav.navigate(Routes.txEdit(t.id)) } }
            }
        }
    }
}

private fun withOpt(v: Long, opt: Long?, cur: String, dc: Boolean): String =
    Money.format(v, cur, dc) + if (opt != null && opt != v) " (${Money.format(opt, cur, dc)})" else ""

@Composable
private fun DayCell(
    day: LocalDate, inMonth: Boolean, isToday: Boolean, isSelected: Boolean, value: String?, optValue: String?,
    color: Color?, hasEvents: Boolean, tall: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val holiday = CzechHolidays.isHoliday(day)
    val offDay = holiday || day.dayOfWeek.value >= 6
    val bg = color?.copy(alpha = if (inMonth) 0.35f else 0.15f) ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    Box(
        modifier.aspectRatio(if (tall) 0.62f else 0.8f).clipToBounds().background(bg, shape)
            .then(if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
            else if (isToday) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier)
            .clickable(onClick = onClick).padding(2.dp),
    ) {
        // Státní svátek: červený proužek nahoře
        if (holiday) Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth(0.6f).height(3.dp)
                .background(MaterialTheme.colorScheme.error.copy(alpha = if (inMonth) 1f else 0.5f), RoundedCornerShape(2.dp)),
        )
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Dnešek: číslo v plném kroužku barvy motivu
            Text(
                day.dayOfMonth.toString() + if (hasEvents) "•" else "",
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    inMonth && offDay -> MaterialTheme.colorScheme.error
                    !inMonth && offDay -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    inMonth -> Color.Unspecified
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                },
                fontSize = 13.sp,
                modifier = if (isToday) Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                    .padding(horizontal = 6.dp) else Modifier,
            )
            // Písmo se zmenší tak, aby se hodnota vešla do šířky políčka.
            val style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface)
            if (value != null) BasicText(
                value, style = style, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
            )
            if (optValue != null) BasicText(
                "($optValue)", style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant), maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 10.sp, stepSize = 0.5.sp),
            )
        }
    }
}
