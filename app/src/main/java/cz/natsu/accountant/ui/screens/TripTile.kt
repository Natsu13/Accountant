package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.DashboardWidget
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.TripDebts
import cz.natsu.accountant.data.TripFigure
import cz.natsu.accountant.data.TripProgress
import cz.natsu.accountant.data.TripTiles
import cz.natsu.accountant.data.Trips
import cz.natsu.accountant.data.WidgetType
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.rates.RatePoint
import cz.natsu.accountant.ui.BarGroup
import cz.natsu.accountant.ui.BarSeries
import cz.natsu.accountant.ui.ColumnChart
import cz.natsu.accountant.ui.DonutChart
import cz.natsu.accountant.ui.HorizontalBars
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.Slice
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.foldSlices
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import java.math.BigDecimal
import java.time.LocalDate

/** Výlet dlaždice: vybraný, jinak první v pořadí (probíhající, nejbližší). [progress] null = žádný není. */
internal class TripTileData(val progress: TripProgress?, val texts: TripTiles?, val fin: FinanceState, val debts: TripDebts?) {
    /** Nadpis se mění podle stavu („Přečerpáno o“, „Začíná“); null = název druhu dlaždice. */
    fun title(type: WidgetType): String? = figure(type)?.let { f -> if (type == WidgetType.TRIP_LEFT) "${progress!!.trip.name} · ${f.title.lowercase()}" else f.title }

    fun figure(type: WidgetType): TripFigure? = when (type) {
        WidgetType.TRIP_LEFT -> texts?.left()
        WidgetType.TRIP_TODAY -> texts?.todayLeft()
        WidgetType.TRIP_COUNTDOWN -> texts?.countdown()
        WidgetType.TRIP_DEBTS -> texts?.debts()
        else -> null
    }
}

@Composable
internal fun rememberTripTile(w: DashboardWidget): TripTileData {
    val fin = rememberFinance()
    val dc = rememberSettings().decimalComma
    val rates = rememberRates() ?: NoRates
    val trips = rememberTrips()
    val today = LocalDate.now()
    return remember(w.tripId, fin, dc, rates, trips, today) {
        val t = if (w.tripId != null) trips.firstOrNull { it.id == w.tripId }
            else Trips.sort(trips.filter { !it.archived }.map { Trips.progress(it, fin, rates, today) }).firstOrNull()?.trip
        val p = t?.let { Trips.progress(it, fin, rates, today) }
        val d = t?.let { TripDebts.build(it, fin, rates) }
        TripTileData(p, p?.let { TripTiles(it, rates, dc, today, d) }, fin, d)
    }
}

@Composable
internal fun TripTile(w: DashboardWidget, d: TripTileData, nav: NavController, modifier: Modifier) {
    if (w.type == WidgetType.TRIP_RATE) { RateTile(w, d, nav, modifier); return }
    val cs = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall
    val p = d.progress
    val x = d.texts
    if (p == null || x == null) {
        Text("Vyber výlet v nastavení dlaždice, nebo ho založ (Více → Výlety a projekty).", modifier.clickable { nav.navigate(Routes.TRIPS) }, style = small)
        return
    }
    val dc = rememberSettings().decimalComma
    val cur = p.trip.currency
    val open = Modifier.clickable { nav.navigate(Routes.trip(p.trip.id)) }
    when (w.type) {
        WidgetType.TRIP_LEFT, WidgetType.TRIP_TODAY, WidgetType.TRIP_COUNTDOWN -> Column(modifier.then(open)) {
            val f = d.figure(w.type)!!
            FigureText(f, wide = w.width >= 3)
            if (w.type == WidgetType.TRIP_LEFT && p.trip.budget != null) LinearProgressIndicator(
                progress = { p.ratio.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (f.bad) cs.error else Color(p.trip.color), trackColor = cs.surfaceContainerHighest, strokeCap = StrokeCap.Round,
                gapSize = 0.dp, drawStopIndicator = {},
            )
            f.lines.forEach { Text(it, style = small, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        WidgetType.TRIP_CONVERT -> {
            val local = p.trip.local
            if (local == null) { Text("Výlet nemá měnu cílové země. Doplň ji v jeho úpravě.", modifier.then(open), style = small); return }
            val ctx = rememberCalcContext()
            var text by rememberSaveable(w.id) { mutableStateOf("") }
            val e = evaluateAmount(text, local, ctx)
            val r = e.minor?.let(x::quick)
            Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f), singleLine = true, label = { Text("Cena") }, suffix = { Text(Currencies.symbol(local)) },
                    isError = e.error != null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Column(Modifier.weight(1f)) {
                    if (r != null) {
                        Text(r.first, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        r.second?.let { Text(it, style = small, color = cs.onSurfaceVariant) }
                    } else Text(e.error ?: if (e.minor != null) "Chybí kurz, stáhni kurzy měn" else "Napiš cenu a uvidíš ji v ${Currencies.symbol(cur)}",
                        style = small, color = if (e.error != null) cs.error else cs.onSurfaceVariant)
                }
            }
        }
        WidgetType.TRIP_DEBTS -> Column(modifier.then(open).verticalScroll(rememberScrollState())) {
            FigureText(d.figure(w.type)!!, wide = w.width >= 3)
            d.debts?.groups.orEmpty().forEach { g ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val f = x.debt(g)
                    Text(g.person.name + if (g.direction == DebtDirection.I_OWE) " (dlužím já)" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (g.remaining == 0L) f.title else if (g.remaining < 0) "${f.title} ${f.main}" else f.main, style = MaterialTheme.typography.bodyMedium,
                        color = if (f.bad) cs.error else cs.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        WidgetType.TRIP_SPENDING -> Column(modifier.verticalScroll(rememberScrollState())) {
            if (p.transactions.isEmpty()) Text("Zatím žádné výdaje se štítkem „${p.trip.tag}“", style = small, color = cs.onSurfaceVariant)
            p.transactions.take(20).forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.txEdit(t.id)) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatDate(t.timestamp), style = small, color = cs.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val income = t.kind == cz.natsu.accountant.data.TxKind.INCOME
                        Text((if (income) "+" else "−") + Money.format(t.amount, d.fin.currencyOf(t), dc), style = MaterialTheme.typography.bodyMedium,
                            color = if (income) cz.natsu.accountant.ui.IncomeColor else cs.error)
                        x.txOther(t, d.fin)?.let { Text(it, style = small, color = cs.onSurfaceVariant) }
                    }
                }
            }
        }
        WidgetType.TRIP_CATEGORIES -> {
            val fmt = { v: Double -> Money.formatAmount(BigDecimal(v), cur, dc) }
            val slices = foldSlices(p.categories.map { c ->
                val k = c.categoryId?.let { d.fin.categoryById[it] }
                val v = Money.fromMinor(c.amount, cur).toDouble()
                Slice(k?.name ?: "Bez kategorie", v, k?.color ?: 0xFF9E9E9E.toInt(), fmt(v))
            }, 7, fmt)
            if (w.bars) HorizontalBars(slices, modifier)
            else DonutChart(slices, "Výdaje", fmt(slices.sumOf { it.value }), wide = w.width >= 3, modifier = modifier)
        }
        WidgetType.TRIP_DAYS -> {
            if (p.days.isEmpty()) Text("Výlet ještě nezačal", modifier, style = small, color = cs.onSurfaceVariant)
            else ColumnChart(p.days.map { (day, v) -> LocalDate.ofEpochDay(day).let { BarGroup("${it.dayOfMonth}. ${it.monthValue}.", listOf(Money.fromMinor(v, cur).toDouble())) } },
                listOf(BarSeries("Výdaje", p.trip.color)), { Money.formatAmount(BigDecimal(it), cur, dc) }, modifier,
                limit = p.dayLimit?.let { Money.fromMinor(it, cur).toDouble() })
        }
        else -> {}
    }
}

/** Velká částka a totéž v měně cílové země (v široké dlaždici vedle, v úzké pod ní). */
@Composable
internal fun FigureText(f: TripFigure, wide: Boolean) {
    val cs = MaterialTheme.colorScheme
    val main = @Composable { Text(f.main, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        color = if (f.bad) cs.error else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    val local = @Composable { m: Modifier -> if (f.local != null) Text(f.local!!, m, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (wide) Row(verticalAlignment = Alignment.CenterVertically) { main(); local(Modifier.padding(start = 10.dp)) }
    else Column { main(); local(Modifier) }
}

/** Kurz ČNB, změna za týden a graf za měsíc. */
@Composable
private fun RateTile(w: DashboardWidget, d: TripTileData, nav: NavController, modifier: Modifier) {
    val s = rememberSettings()
    val table = rememberRates()
    val repo = LocalContainer.current.rates
    val cs = MaterialTheme.colorScheme
    val code = w.config["currency"] ?: d.progress?.trip?.let { it.local ?: it.currency }?.takeIf { it != "CZK" } ?: "EUR"
    var points by remember(code) { mutableStateOf<List<RatePoint>>(emptyList()) }
    LaunchedEffect(code, table) {
        val from = LocalDate.now().minusDays(35)
        points = repo.historySince(code, from)
        // Bez automatických kurzů se nic samo nestahuje
        if (s.autoRates) { repo.ensureHistory(from); points = repo.historySince(code, from) }
    }
    val rate = points.lastOrNull()?.rate ?: table?.rates?.get(code)?.toDouble()
    Column(modifier.clickable { nav.navigate(Routes.rate(code)) }) {
        if (rate == null) { Text("Kurz $code není stažený. Klepni a stáhni kurzy.", style = MaterialTheme.typography.bodySmall); return@Column }
        val unit = Currencies.rateUnit(code, s.ratesPer100)
        val week = points.lastOrNull()?.let { l -> points.lastOrNull { it.date <= l.date - 7 } }?.let { (rate / it.rate - 1) * 100 }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$unit ${Currencies.symbol(code)} = ${number(rate * unit, 3, s.decimalComma)} Kč", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            week?.let { Text("${if (it > 0) "+" else ""}${number(it, 1, s.decimalComma)} % za týden", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        }
        if (w.height >= 2 && points.size >= 2) {
            val lo = points.minOf { it.rate }
            val hi = points.maxOf { it.rate }
            val x0 = points.first().date
            val dx = (points.last().date - x0).coerceAtLeast(1)
            Canvas(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp, bottom = 4.dp)) {
                val path = Path()
                points.forEachIndexed { i, p ->
                    val o = Offset((p.date - x0).toFloat() / dx * size.width, if (hi > lo) ((hi - p.rate) / (hi - lo) * size.height).toFloat() else size.height / 2)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, cs.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            Text("Posledních ${dx} dní: ${number(lo * unit, 3, s.decimalComma)} až ${number(hi * unit, 3, s.decimalComma)} Kč",
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun number(v: Double, digits: Int, comma: Boolean): String =
    BigDecimal(v).setScale(digits, java.math.RoundingMode.HALF_UP).toPlainString().let { if (comma) it.replace('.', ',') else it }
