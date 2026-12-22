package cz.natsu.accountant.ui.screens

import android.content.Intent
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.Budgets
import cz.natsu.accountant.data.MonthlyReport
import cz.natsu.accountant.data.YearlyReport
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberRates
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** Měsíční přehled: náhled HTML, uložení, sdílení a otevření v prohlížeči. */
@Composable
fun ReportScreen(nav: NavController, startMonth: String = "") {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val goals = rememberGoals()
    val today = remember { LocalDate.now() }
    val current = remember(s.budgetStartDay) { Budgets.monthOf(today, s.budgetStartDay) }
    var monthText by rememberSaveable { mutableStateOf(startMonth.ifBlank { current.toString() }) }
    val month = YearMonth.parse(monthText)
    val next = Budgets.period(month.plusMonths(1), s.budgetStartDay)
    val occ = rememberOccurrences(next.start.minusDays(7), next.endInclusive)
    val html = remember(fin, s, rates, goals, occ, month) {
        if (!fin.loaded) "" else MonthlyReport.render(MonthlyReport.Input(fin, month, s.budgetStartDay, rates, s.defaultCurrency,
            s.decimalComma, goals, occ, today))
    }
    HtmlReportScreen(nav, "Měsíční přehled", html, "prehled-$month.html", "Přehled – ${MonthlyReport.monthName(month)}",
        label = MonthlyReport.monthName(month).replaceFirstChar { it.uppercase() }, prevLabel = "Předchozí měsíc", nextLabel = "Další měsíc",
        canNext = month < current, loaded = fin.loaded) { monthText = month.plusMonths(it.toLong()).toString() }
}

/** Roční přehled; počítá se mimo hlavní vlákno, prochází celý rok a kus minulého. */
@Composable
fun YearReportScreen(nav: NavController) {
    val fin = rememberFinance()
    val s = rememberSettings()
    val rates = rememberRates() ?: NoRates
    val today = remember { LocalDate.now() }
    val current = YearlyReport.yearOf(today, s.budgetStartDay)
    var year by rememberSaveable { mutableStateOf(current) }
    // Číslo roku u hotové stránky, aby se pod novým rokem neuložila stránka předchozího
    val page by produceState<Pair<Int, String>?>(null, fin, s, rates, year) {
        if (fin.loaded) value = withContext(Dispatchers.Default) {
            year to YearlyReport.render(YearlyReport.Input(fin, year, s.budgetStartDay, rates, s.defaultCurrency, s.decimalComma, today))
        }
    }
    HtmlReportScreen(nav, "Roční přehled", page?.takeIf { it.first == year }?.second.orEmpty(), "prehled-$year.html", "Rok $year",
        label = "$year", prevLabel = "Předchozí rok", nextLabel = "Další rok",
        canNext = year < current, loaded = page != null) { year += it }
}

/** Náhled HTML stránky s přepínáním období, uložením, sdílením a otevřením v prohlížeči. */
@Composable
private fun HtmlReportScreen(
    nav: NavController, title: String, html: String, fileName: String, subject: String,
    label: String, prevLabel: String, nextLabel: String, canNext: Boolean, loaded: Boolean, onMove: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(html.toByteArray()) } }
                "Uloženo: $fileName"
            }.getOrElse { "Uložení selhalo: ${it.message}" }
        }
    }

    suspend fun cached(): android.net.Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, fileName).apply { writeText(html) }
        FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    AppScaffold(
        title = title, onBack = { nav.popBackStack() },
        actions = {
            IconButton(enabled = html.isNotEmpty(), onClick = { save.launch(fileName) }) { Icon(Icons.Default.Save, "Uložit do souboru") }
            IconButton(enabled = html.isNotEmpty(), onClick = {
                scope.launch {
                    val uri = cached()
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/html"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, subject)
                        clipData = android.content.ClipData.newRawUri(fileName, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, "Sdílet přehled"))
                }
            }) { Icon(Icons.Default.Share, "Sdílet") }
            IconButton(enabled = html.isNotEmpty(), onClick = {
                scope.launch {
                    val uri = cached()
                    val view = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "text/html")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    message = runCatching { context.startActivity(Intent.createChooser(view, fileName)); null }
                        .getOrElse { "Není aplikace, která soubor otevře." }
                }
            }) { Icon(Icons.Default.OpenInBrowser, "Otevřít v prohlížeči") }
        },
    ) { padding ->
        if (!loaded) { Loading(); return@AppScaffold }
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { message = null; onMove(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, prevLabel)
                }
                Text(label, Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(enabled = canNext, onClick = { message = null; onMove(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, nextLabel)
                }
            }
            message?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary) }
            AndroidView(
                factory = { ctx -> WebView(ctx).apply { settings.javaScriptEnabled = false; settings.allowFileAccess = false } },
                update = { it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}
