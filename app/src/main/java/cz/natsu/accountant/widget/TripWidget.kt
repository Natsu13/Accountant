package cz.natsu.accountant.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.R
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.TripDebts
import cz.natsu.accountant.data.TripFigure
import cz.natsu.accountant.data.TripProgress
import cz.natsu.accountant.data.TripState
import cz.natsu.accountant.data.TripTiles
import cz.natsu.accountant.data.Trips
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.Routes
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** Zbytek v jedné měně rozpočtu. */
private data class PurseRow(val label: String, val left: String, val ratio: Float, val bad: Boolean)

/** Vše, co widget o jednom výletu ukazuje; texty jsou z [TripTiles], stejné jako v aplikaci. */
private data class TripCard(
    val id: Long, val name: String, val color: Int, val phase: String,
    val left: TripFigure, val spent: String?, val ratio: Float?,
    /** Dvojice dlaždic pod hlavičkou (dnes, na den, průměr…). */
    val cells: List<TripFigure>,
    val purses: List<PurseRow>, val note: String?,
    /** Útrata za každý den termínu; null = den ještě nebyl. */
    val days: List<Long?>, val dayLimit: Long?, val limitText: String?, val from: String, val to: String,
    /** Poslední výdaje: název a částka. */
    val recent: List<Pair<String, String>>,
)

/** Widget výletu: zbytek rozpočtu, dnešek, peníze po měnách a útrata po dnech podle toho, kolik má místa. */
class TripWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as AccountantApp).container
        val first = load(context)
        provideContent {
            val data by remember {
                combine(widgetChanges(context), c.db.trips().observeAll(), c.rates.table) { _, _, _ -> load(context) }
            }.collectAsState(first)
            val chosen = currentState<Preferences>()[TRIP]
            GlanceTheme {
                val t = data.firstOrNull { it.id == chosen } ?: data.firstOrNull()
                if (t == null) Empty(context) else Content(context, t, data.size > 1)
            }
        }
    }

    private suspend fun load(context: Context): List<TripCard> {
        val c = (context.applicationContext as AccountantApp).container
        val dc = c.settings.settings.value.decimalComma
        val fin = c.finance.state.first { it.loaded }
        val rates = c.rates.provider
        val today = LocalDate.now()
        return sorted(context).map { p -> card(p, TripTiles(p, rates, dc, today, TripDebts.build(p.trip, fin, rates)), fin, dc, today) }
    }

    private fun card(p: TripProgress, x: TripTiles, fin: FinanceState, dc: Boolean, today: LocalDate): TripCard {
        val t = p.trip
        val left = x.left()
        val count = x.countdown()
        val s = t.startDay
        val e = t.endDay
        val perDay = p.perDay?.takeIf { it > 0 }?.let { TripFigure("Na den vychází", x.main(it), x.local(it), emptyList()) }
        return TripCard(
            t.id, t.name, t.color,
            phase = when (p.state) {
                TripState.ACTIVE -> count.main
                TripState.BEFORE -> "začíná ${count.main}"
                TripState.DONE -> "skončilo"
                TripState.NO_DATES -> ""
            },
            left = left,
            spent = p.budget?.let { "Utraceno ${x.main(p.spent)} z ${x.main(it)}" },
            ratio = p.budget?.let { p.ratio.toFloat() },
            cells = when (p.state) {
                TripState.ACTIVE -> listOfNotNull(x.todayLeft().copy(lines = listOf("Utraceno ${x.main(p.today)}")), perDay)
                TripState.BEFORE -> listOfNotNull(perDay)
                TripState.DONE -> listOf(count)
                TripState.NO_DATES -> emptyList()
            },
            purses = p.purses.map {
                PurseRow(it.label.ifBlank { it.currency }, Money.format(it.remaining, it.currency, dc),
                    if (it.budget > 0) it.spent.toFloat() / it.budget else 1f, it.remaining < 0)
            },
            note = when {
                p.missingBudget.isNotEmpty() -> "Chybí kurz ${p.missingBudget.joinToString()}"
                else -> left.lines.firstOrNull { it.startsWith("Z toho ti vrátí") }
            },
            // dlouhý projekt by měl sloupce tenčí než pixel
            days = if (s == null || e == null || e - s > 60) emptyList() else p.days.toMap().let { m -> (s..e).map { d -> if (d > today.toEpochDay()) null else m[d] ?: 0 } },
            dayLimit = p.dayLimit?.takeIf { it > 0 }, limitText = p.dayLimit?.takeIf { it > 0 }?.let(x::main),
            from = s?.let(::date).orEmpty(), to = e?.let(::date).orEmpty(),
            recent = p.transactions.filter { it.kind == TxKind.EXPENSE }.take(6).map { it.title.ifBlank { "Výdaj" } to Money.format(it.amount, fin.currencyOf(it), dc) },
        )
    }

    @Composable
    private fun Empty(context: Context) {
        Column(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(16.dp).clickable(open(context, Routes.tripEdit())),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Zatím žádný výlet", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Text("Klepni a založ si ho s rozpočtem.", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
        }
    }

    @Composable
    private fun Content(context: Context, d: TripCard, more: Boolean) {
        val size = LocalSize.current
        val wide = size.width >= 230.dp
        // nízký widget je jen barevná hlavička
        val low = size.height < 120.dp
        // větší písmo v systému: oddíly se zvětší, takže se jich vejde míň
        val font = context.resources.configuration.fontScale.coerceAtLeast(1f)
        val head = ((if (d.ratio != null) 142f else 108f) - if (wide) 0 else 10) * font
        Column(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).clickable(open(context, Routes.trip(d.id)))) {
            Header(context, d, more, wide, low, if (low) GlanceModifier.fillMaxSize() else GlanceModifier.fillMaxWidth())
            if (!low) Body(d, wide, size.width.value - 32, size.height.value - head - 18, font)
        }
    }

    @Composable
    private fun Header(context: Context, d: TripCard, more: Boolean, wide: Boolean, low: Boolean, modifier: GlanceModifier) {
        val white = ColorProvider(Color.White)
        val soft = ColorProvider(Color(0xE6FFFFFF))
        Column(modifier.background(ImageProvider(gradient(d.color)), ContentScale.FillBounds).padding(horizontal = 16.dp, vertical = if (low) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(d.name + if (wide && d.phase.isNotEmpty()) "  ·  ${d.phase}" else "", style = TextStyle(color = white, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                }
                if (more) RoundButton(R.drawable.ic_next, "Další výlet", GlanceModifier.clickable(actionRunCallback<NextTripAction>()))
                if (wide) {
                    Spacer(GlanceModifier.width(8.dp))
                    RoundButton(R.drawable.ic_add, "Nový výdaj výletu", GlanceModifier.clickable(open(context, Routes.txEdit(kind = TxKind.EXPENSE.name, trip = d.id))))
                }
            }
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(d.left.main, style = TextStyle(color = white, fontSize = if (wide) 28.sp else 20.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                if (wide) d.left.local?.let { Text(it, GlanceModifier.padding(start = 8.dp, bottom = 5.dp), TextStyle(color = soft, fontSize = 13.sp), maxLines = 1) }
            }
            if (low) return@Column
            // na řádky po měnách dole nezbude místo, aspoň krátce tady
            val money = if (wide && LocalSize.current.height < 270.dp && d.purses.isNotEmpty()) ": " + d.purses.joinToString(" + ") { it.left } else ""
            Text(d.left.title.lowercase() + if (!wide && d.phase.isNotEmpty()) " · ${d.phase}" else money, style = TextStyle(color = soft, fontSize = 12.sp), maxLines = 1)
            if (d.ratio != null) {
                Spacer(GlanceModifier.height(6.dp))
                Bar(d.ratio, LocalSize.current.width.value - 32, 7f, android.graphics.Color.WHITE, 0x55FFFFFF)
                Spacer(GlanceModifier.height(4.dp))
                Text(d.spent.orEmpty().let { if (wide) it else it.substringBefore(" z ") }, style = TextStyle(color = soft, fontSize = 11.sp), maxLines = 1)
            }
        }
    }

    /** Oddíly podle důležitosti, dokud se vejdou do výšky [room]. */
    @Composable
    private fun Body(d: TripCard, wide: Boolean, width: Float, room: Float, font: Float) {
        val text = GlanceTheme.colors.onSurface
        val muted = GlanceTheme.colors.onSurfaceVariant
        val cellH = CELL * font
        val purseH = PURSE * font
        val lineH = LINE * font
        val cells = d.cells.take(if (wide) 2 else 1).takeIf { it.isNotEmpty() && room >= cellH }.orEmpty()
        var rest = room - if (cells.isEmpty()) 0f else cellH
        val fit = (rest / purseH).toInt().coerceAtLeast(0)
        val purses = d.purses.take(fit.coerceAtMost(8))
        rest -= purses.size * purseH
        val note = d.note?.takeIf { rest >= lineH }
        if (note != null) rest -= lineH
        val chart = d.days.isNotEmpty() && rest >= 2 * lineH + 40
        val chartH = if (chart) (rest - 2 * lineH).coerceAtMost(90f) else 0f
        if (chart) rest -= chartH + 2 * lineH
        // nadpis a aspoň jeden výdaj
        val recent = d.recent.take((((rest - 6) / lineH).toInt() - 1).coerceAtLeast(0))
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (cells.isNotEmpty()) Row(GlanceModifier.fillMaxWidth().height(cellH.dp)) {
                cells.forEach { f ->
                    Column(GlanceModifier.defaultWeight()) {
                        Text(f.title, style = TextStyle(color = muted, fontSize = 11.sp), maxLines = 1)
                        Text(f.main, style = TextStyle(color = if (f.bad) GlanceTheme.colors.error else text, fontSize = 17.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                        (f.local ?: f.lines.firstOrNull())?.let { Text(it, style = TextStyle(color = muted, fontSize = 11.sp), maxLines = 1) }
                    }
                }
            }
            // Glance bere v jednom sloupci nejvýš 10 prvků, proto vlastní sloupec
            if (purses.isNotEmpty()) Column(GlanceModifier.fillMaxWidth()) { purses.forEach { p ->
                Column(GlanceModifier.fillMaxWidth().height(purseH.dp)) {
                    Row(GlanceModifier.fillMaxWidth()) {
                        Text(p.label, GlanceModifier.defaultWeight(), TextStyle(color = muted, fontSize = 12.sp), maxLines = 1)
                        Text(p.left, style = TextStyle(color = if (p.bad) GlanceTheme.colors.error else text, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    }
                    Spacer(GlanceModifier.height(3.dp))
                    Bar(p.ratio, width, 5f, if (p.bad) RED else d.color, TRACK)
                }
            } }
            if (note != null) Text(note, GlanceModifier.height(lineH.dp), TextStyle(color = muted, fontSize = 11.sp), maxLines = 1)
            if (chart) {
                Text("Útrata po dnech" + (d.limitText?.takeIf { wide }?.let { ", čárka je $it na den" } ?: ""), GlanceModifier.height(lineH.dp), TextStyle(color = muted, fontSize = 11.sp), maxLines = 1)
                Image(ImageProvider(columns(d, width, chartH)), "Útrata po dnech", GlanceModifier.fillMaxWidth().height(chartH.dp), ContentScale.FillBounds)
                Row(GlanceModifier.fillMaxWidth().height(lineH.dp)) {
                    Text(d.from, GlanceModifier.defaultWeight(), TextStyle(color = muted, fontSize = 10.sp), maxLines = 1)
                    Text(d.to, style = TextStyle(color = muted, fontSize = 10.sp), maxLines = 1)
                }
            }
            if (recent.isNotEmpty()) Column(GlanceModifier.fillMaxWidth()) {
                Spacer(GlanceModifier.height(6.dp))
                Text("Poslední výdaje", GlanceModifier.height(lineH.dp), TextStyle(color = muted, fontSize = 11.sp), maxLines = 1)
                recent.forEach { (title, amount) ->
                    Row(GlanceModifier.fillMaxWidth().height(lineH.dp)) {
                        Text(title, GlanceModifier.defaultWeight(), TextStyle(color = text, fontSize = 12.sp), maxLines = 1)
                        Text(amount, style = TextStyle(color = text, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    }
                }
            }
        }
    }

    @Composable
    private fun RoundButton(icon: Int, label: String, modifier: GlanceModifier) {
        Box(modifier.size(32.dp).background(ColorProvider(Color(0x38FFFFFF))).cornerRadius(16.dp), Alignment.Center) {
            Image(ImageProvider(icon), label, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(ColorProvider(Color.White)))
        }
    }

    @Composable
    private fun Bar(ratio: Float, width: Float, height: Float, color: Int, track: Int) =
        Image(ImageProvider(bar(ratio, width, height, color, track)), null, GlanceModifier.fillMaxWidth().height(height.dp), ContentScale.FillBounds)

    private fun open(context: Context, route: String) = actionStartActivity(
        Intent(context, MainActivity::class.java).setData(Uri.parse("accountant://widget/$route")).putExtra(MainActivity.EXTRA_ROUTE, route))

    companion object {
        internal val TRIP = longPreferencesKey("trip")
        // výšky oddílů v dp při běžném písmu
        private const val CELL = 58f
        private const val PURSE = 34f
        private const val LINE = 18f
        private const val SCALE = 2f
        private const val RED = 0xFFE53935.toInt()
        private const val TRACK = 0x33888888

        suspend fun refresh(context: Context) = runCatching { TripWidget().updateAll(context) }

        private fun date(day: Long) = LocalDate.ofEpochDay(day).let { "${it.dayOfMonth}. ${it.monthValue}." }

        /** Nearchivované výlety, probíhající první. */
        internal suspend fun sorted(context: Context): List<TripProgress> {
            val c = (context.applicationContext as AccountantApp).container
            val fin = c.finance.state.first { it.loaded }
            return Trips.sort(c.db.trips().all().filter { !it.archived }.map { Trips.progress(it, fin, c.rates.provider, LocalDate.now()) })
        }

        /** Barva výletu ztmavená tak, aby na ní byl bílý text čitelný. */
        private fun readable(color: Int): Int {
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
            var c = ColorUtils.setAlphaComponent(color, 255)
            // ubírá se jen světlost, sytost zůstane
            while (ColorUtils.calculateContrast(android.graphics.Color.WHITE, c) < 4.6) { hsl[2] -= 0.02f; c = ColorUtils.HSLToColor(hsl) }
            return c
        }

        private fun gradient(color: Int): Bitmap {
            val from = readable(color)
            val to = ColorUtils.blendARGB(from, android.graphics.Color.BLACK, 0.35f)
            return Bitmap.createBitmap(96, 48, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 96f, 48f, from, to, Shader.TileMode.CLAMP) })
            }
        }

        private fun bar(ratio: Float, width: Float, height: Float, color: Int, track: Int): Bitmap {
            val w = width.coerceAtLeast(20f) * SCALE
            val h = height * SCALE
            return Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888).also {
                val g = Canvas(it)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                g.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p.apply { this.color = track })
                if (ratio > 0) g.drawRoundRect(RectF(0f, 0f, (w * ratio.coerceAtMost(1f)).coerceAtLeast(h), h), h / 2, h / 2, p.apply { this.color = color })
            }
        }

        /** Sloupec za každý den, poslední (dnešek) plný, čárkovaně denní limit. */
        private fun columns(d: TripCard, width: Float, height: Float): Bitmap {
            val w = width.coerceAtLeast(20f) * SCALE
            val h = height * SCALE
            val top = maxOf(d.days.maxOf { it ?: 0 }, d.dayLimit ?: 0, 1).toFloat()
            val step = w / d.days.size
            val gap = (step * 0.2f).coerceAtMost(8f)
            val r = ((step - gap) / 2).coerceAtMost(8f)
            val last = d.days.indexOfLast { it != null }
            return Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888).also {
                val g = Canvas(it)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                d.days.forEachIndexed { i, v ->
                    val x = i * step + gap / 2
                    val y = if (v == null || v <= 0) h - 4f else (h - (h - 4f) * v / top).coerceAtMost(h - 4f)
                    p.color = if (v == null || v <= 0) TRACK else if (i == last) d.color else ColorUtils.setAlphaComponent(d.color, 150)
                    g.drawRoundRect(RectF(x, y, x + step - gap, h), r, r, p)
                }
                d.dayLimit?.let { l ->
                    val y = (h - (h - 4f) * l / top).coerceAtLeast(1.5f)
                    g.drawLine(0f, y, w, y, Paint().apply { color = 0xFF888888.toInt(); strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f) })
                }
            }
        }
    }
}

/** Šipka v hlavičce: další výlet. Po posledním se widget vrátí k automatickému výběru (probíhající první). */
class NextTripAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val ids = TripWidget.sorted(context).map { it.trip.id }
        val now = TripWidget().getAppWidgetState<Preferences>(context, glanceId)[TripWidget.TRIP]
        val next = ids.getOrNull(ids.indexOf(now).coerceAtLeast(0) + 1)
        updateAppWidgetState(context, glanceId) { if (next == null) it.remove(TripWidget.TRIP) else it[TripWidget.TRIP] = next }
        TripWidget().update(context, glanceId)
    }
}

class TripWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TripWidget()
}
