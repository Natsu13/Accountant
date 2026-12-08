@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.imePadding
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.data.DebtExport
import cz.natsu.accountant.data.DebtSubItem
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.DateField
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

private enum class ExportPeriod(val label: String) { ALL("Vše"), THIS_YEAR("Letos"), LAST_12("Posledních 12 měsíců"), CUSTOM("Vlastní") }

/** Export dluhů: formát (HTML / CSV / JSON), koho, co a za jaké období; uložit, sdílet nebo otevřít. */
@Composable
fun DebtExportScreen(nav: NavController, presetPerson: Long) {
    val context = LocalContext.current
    val fin = rememberFinance()
    val s = rememberSettings()
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }

    var format by remember { mutableStateOf(DebtExport.Format.HTML) }
    var personId by remember { mutableStateOf(presetPerson.takeIf { it > 0 }) }
    var direction by remember { mutableStateOf<DebtDirection?>(null) } // null = oba
    var period by remember { mutableStateOf(ExportPeriod.ALL) }
    var from by remember { mutableStateOf(today.minusMonths(1)) }
    var to by remember { mutableStateOf(today) }
    var repayments by remember { mutableStateOf(true) }
    var paid by remember { mutableStateOf(true) }
    var subItems by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf(true) }
    var archived by remember { mutableStateOf(false) }
    var semicolon by remember { mutableStateOf(true) }
    var decimalComma by remember { mutableStateOf(s.decimalComma) }
    var sub by remember { mutableStateOf<Map<Long, List<DebtSubItem>>>(emptyMap()) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { sub = repo.allDebtSubItems() }

    val options = DebtExport.Options(
        personId = personId,
        directions = direction?.let { setOf(it) } ?: DebtDirection.entries.toSet(),
        from = when (period) { ExportPeriod.ALL -> null; ExportPeriod.THIS_YEAR -> today.withDayOfYear(1)
            ExportPeriod.LAST_12 -> today.minusMonths(12); ExportPeriod.CUSTOM -> from },
        to = if (period == ExportPeriod.CUSTOM) to else null,
        includeRepayments = repayments, includePaid = paid, includeSubItems = subItems, includeNotes = notes,
        includeArchived = archived, csvDelimiter = if (semicolon) ';' else ',', decimalComma = decimalComma,
    )
    val data = remember(fin.persons, fin.debtItems, sub, options) { DebtExport.prepare(fin.persons, fin.debtItems, sub, options, today) }
    val fileName = DebtExport.suggestedName(data, format)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(DebtExport.render(data, format).toByteArray()) }
                }
                "Uloženo: $fileName"
            }.getOrElse { "Uložení selhalo: ${it.message}" }
        }
    }

    /** Zapíše export do mezipaměti a vrátí ho jako content:// pro sdílení / otevření. */
    suspend fun cached(): android.net.Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, fileName).apply { writeText(DebtExport.render(data, format)) }
        FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    AppScaffold(title = "Export dluhů", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Formát", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DebtExport.Format.entries.forEachIndexed { i, f ->
                    SegmentedButton(format == f, { format = f }, SegmentedButtonDefaults.itemShape(i, DebtExport.Format.entries.size)) {
                        Text(f.label.substringBefore(' '))
                    }
                }
            }
            Text(when (format) {
                DebtExport.Format.HTML -> "Hezký přehled po lidech se součty, barvami a splatností – otevře se v prohlížeči, jde vytisknout nebo poslat."
                DebtExport.Format.CSV -> "Tabulka pro Excel / Google Tabulky, jeden řádek = jedna položka. Jde zpátky naimportovat."
                DebtExport.Format.JSON -> "Strojově čitelná data (pro jiné aplikace nebo zálohu jen dluhů)."
            }, style = MaterialTheme.typography.bodySmall)

            SectionTitle("Co exportovat", Modifier.padding(0.dp))
            Dropdown("Osoba", listOf<Long?>(null) + fin.persons.map { it.id }, personId,
                { id -> if (id == null) "Všichni" else fin.personById[id]?.name ?: "?" }, { personId = it }, Modifier.fillMaxWidth())
            Dropdown("Směr", listOf<DebtDirection?>(null) + DebtDirection.entries, direction,
                { it?.label ?: "Oba (dluží mi i dlužím)" }, { direction = it }, Modifier.fillMaxWidth())
            Dropdown("Období", ExportPeriod.entries, period, { it.label }, { period = it }, Modifier.fillMaxWidth())
            if (period == ExportPeriod.CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val zone = ZoneId.systemDefault()
                fun ms(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                DateField(ms(from), { from = day(it) }, Modifier.weight(1f), label = "Od")
                DateField(ms(to), { to = day(it) }, Modifier.weight(1f), label = "Do")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(repayments, { repayments = !repayments }, label = { Text("Splátky") })
                FilterChip(paid, { paid = !paid }, label = { Text("Zaplacené dluhy") })
                FilterChip(subItems, { subItems = !subItems }, label = { Text("Rozpis položek") })
                FilterChip(notes, { notes = !notes }, label = { Text("Poznámky") })
                if (personId == null) FilterChip(archived, { archived = !archived }, label = { Text("Archivované osoby") })
            }
            if (format == DebtExport.Format.CSV) {
                SectionTitle("CSV", Modifier.padding(0.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(semicolon, { semicolon = true }, label = { Text("Středník ; (český Excel)") })
                    FilterChip(!semicolon, { semicolon = false }, label = { Text("Čárka ,") })
                    FilterChip(decimalComma, { decimalComma = !decimalComma }, label = { Text("Desetinná čárka") })
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (data.count == 0) "Podle filtru není co exportovat"
                        else "Exportuje se ${data.count} položek · ${data.persons.size} " +
                            if (data.persons.size == 1) "osoba" else if (data.persons.size in 2..4) "osoby" else "osob",
                        style = MaterialTheme.typography.titleSmall)
                    Text(fileName, style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(enabled = data.count > 0, onClick = { save.launch(fileName) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Save, null); Spacer(Modifier.width(8.dp)); Text("Uložit do souboru")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = data.count > 0, modifier = Modifier.weight(1f), onClick = {
                    scope.launch {
                        val uri = cached()
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = format.mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, fileName.substringBeforeLast('.'))
                            clipData = android.content.ClipData.newRawUri(fileName, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, "Export dluhů"))
                    }
                }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("Sdílet") }
                OutlinedButton(enabled = data.count > 0, modifier = Modifier.weight(1f), onClick = {
                    scope.launch {
                        val uri = cached()
                        val view = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, format.mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        message = runCatching { context.startActivity(Intent.createChooser(view, fileName)); null }
                            .getOrElse { "Není aplikace, která soubor otevře." }
                    }
                }) { Icon(Icons.Default.OpenInBrowser, null); Spacer(Modifier.width(6.dp)); Text("Otevřít") }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
