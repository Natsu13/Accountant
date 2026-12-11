package cz.natsu.accountant.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import cz.natsu.accountant.data.DebtImport
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.formatDate
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import kotlinx.coroutines.launch
import java.io.File

/** Importy dluhů u osoby: soubor, kdy, kolik položek, zobrazení položek, otevření kopie souboru a vrácení importu. */
@Composable
fun DebtImportsScreen(nav: NavController, personId: Long) {
    val context = LocalContext.current
    val repo = LocalContainer.current.finance
    val fin = rememberFinance()
    val s = rememberSettings()
    val scope = rememberCoroutineScope()
    val all by remember { repo.observeDebtImports() }.collectAsStateWithLifecycle(emptyList())
    val imports = all.filter { it.personId == personId }
    val person = fin.personById[personId]
    var undo by remember { mutableStateOf<DebtImport?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun open(imp: DebtImport, share: Boolean) {
        val f = imp.storedPath?.let { File(it) }?.takeIf { it.isFile }
        if (f == null) { message = "Kopie souboru „${imp.fileName}“ v telefonu není."; return }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val intent = if (share) Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(imp.fileName, uri)
        } else Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, "text/plain") }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        message = runCatching { context.startActivity(Intent.createChooser(intent, imp.fileName)); null }
            .getOrElse { "Není aplikace, která soubor otevře." }
    }

    AppScaffold(
        title = "Importy" + (person?.let { " · ${it.name}" } ?: ""),
        onBack = { nav.popBackStack() },
        fab = {
            ExtendedFloatingActionButton(onClick = { nav.navigate(Routes.personImport(personId)) },
                icon = { Icon(Icons.Default.FileUpload, null) }, text = { Text("Nový import") })
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error) } }
            if (imports.isEmpty()) item {
                Text("Zatím žádný import. Importy se zaznamenávají od této verze – starší jsou jen v poznámce položek a v historii.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(imports, key = { it.id }) { imp ->
                val items = fin.debtItems.filter { it.importId == imp.id }
                var show by rememberSaveable(imp.id) { mutableStateOf(false) }
                val hasFile = imp.storedPath?.let { File(it).isFile } == true
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(imp.fileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val time = java.time.Instant.ofEpochMilli(imp.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                        Text("${formatDate(imp.timestamp)} ${"%d:%02d".format(time.hour, time.minute)} · ${imp.direction.label} · " +
                            "${nItems(imp.itemCount)}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            when {
                                imp.undoneAt != null -> "Vráceno ${formatDate(imp.undoneAt!!)} – smazáno ${nItems(imp.undoneCount)}"
                                items.size == imp.itemCount -> "Platí – všechny položky jsou v aplikaci"
                                else -> "Platí – v aplikaci zbývá ${items.size} z ${imp.itemCount} (zbytek jsi smazal)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (imp.undoneAt != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!hasFile) Text("Kopie souboru není uložená.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                            if (items.isNotEmpty()) TextButton(onClick = { show = !show }) {
                                Text(if (show) "Skrýt položky" else "Položky (${items.size})")
                            }
                            if (hasFile) TextButton(onClick = { open(imp, false) }) { Text("Otevřít") }
                            if (hasFile) TextButton(onClick = { open(imp, true) }) { Text("Sdílet") }
                            if (imp.undoneAt == null && items.isNotEmpty()) TextButton(onClick = { undo = imp }) {
                                Text("Vrátit", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (show) items.sortedByDescending { it.timestamp }.forEach { d ->
                            DebtRow(d, fin, s.decimalComma) { nav.navigate(Routes.debt(d.id)) }
                        }
                    }
                }
            }
        }
    }

    undo?.let { imp ->
        val n = fin.debtItems.count { it.importId == imp.id }
        ConfirmDialog(
            "Vrátit import?",
            "Smaže se ${nItems(n)} z importu „${imp.fileName}“ – i ty, které jsi mezitím upravil. " +
                "V historii zůstane záznam o smazání; kopie souboru zůstane a jde naimportovat znovu.",
            "Vrátit import",
            onConfirm = {
                undo = null
                scope.launch { message = null; repo.undoDebtImport(imp) }
            },
            onDismiss = { undo = null },
        )
    }
}
