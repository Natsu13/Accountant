package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.AccountType
import cz.natsu.accountant.data.Aliases
import cz.natsu.accountant.data.FieldDef
import cz.natsu.accountant.data.FieldKind
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.IconPicker
import androidx.compose.material3.Card
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.typeIcon
import kotlinx.coroutines.launch

@Composable
fun AccountTypesScreen(nav: NavController) {
    val fin = rememberFinance()
    AppScaffold(
        title = "Typy účtů",
        onBack = { nav.popBackStack() },
        fab = { FloatingActionButton(onClick = { nav.navigate(Routes.typeEdit()) }) { Icon(Icons.Default.Add, "Nový typ") } },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            items(fin.types, key = { it.id }) { t ->
                val used = fin.accounts.count { it.typeId == t.id }
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.typeEdit(t.id)) },
                    leadingContent = { Icon(typeIcon(t.icon), null) },
                    headlineContent = { Text(t.name) },
                    supportingContent = {
                        Text(
                            (if (t.fields.isEmpty()) "Bez vlastních polí" else t.fields.joinToString { it.label }) +
                                " · účtů: $used"
                        )
                    },
                )
            }
        }
    }
}

private class FieldForm(val key: String?, label: String, kind: FieldKind, options: List<String> = emptyList()) {
    var label by mutableStateOf(label)
    var kind by mutableStateOf(kind)
    /** Možnosti výběru, každá na řádku. */
    var options by mutableStateOf(options.joinToString(separator = "\n"))
}

@Composable
fun AccountTypeEditScreen(nav: NavController, id: Long) {
    val fin = rememberFinance()
    if (!fin.loaded) {
        AppScaffold(title = "Typ účtu", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val existing = fin.typeById[id]
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var icon by remember { mutableStateOf(existing?.icon ?: "other") }
    val fields = remember {
        mutableStateListOf<FieldForm>().apply { existing?.fields?.forEach { add(FieldForm(it.key, it.label, it.kind, it.options)) } }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    AppScaffold(
        title = if (existing == null) "Nový typ účtu" else "Upravit typ účtu",
        onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Ikona", style = MaterialTheme.typography.labelLarge)
            IconPicker(icon, { icon = it ?: "other" })
            Text("Vlastní pole", style = MaterialTheme.typography.labelLarge)
            fields.forEachIndexed { i, f ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(f.label, { f.label = it }, label = { Text("Název pole") }, singleLine = true,
                                modifier = Modifier.weight(1f))
                            IconButton(onClick = { fields.removeAt(i) }) { Icon(Icons.Default.Close, "Odebrat pole") }
                        }
                        Dropdown("Druh", FieldKind.entries, f.kind, { it.label }, { f.kind = it }, Modifier.fillMaxWidth())
                        if (f.kind == FieldKind.SELECT) {
                            OutlinedTextField(
                                f.options, { f.options = it }, label = { Text("Možnosti (každá na nový řádek)") },
                                minLines = 3, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            OutlinedButton(onClick = { fields.add(FieldForm(null, "", FieldKind.TEXT)) }) {
                Icon(Icons.Default.Add, null)
                Text("Přidat pole")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                if (name.isBlank()) { error = "Vyplň název"; return@Button }
                if (fields.any { it.label.isBlank() }) { error = "Každé pole musí mít název"; return@Button }
                if (fields.any { it.kind == FieldKind.SELECT && it.options.isBlank() }) {
                    error = "Pole s výběrem musí mít aspoň jednu možnost"; return@Button
                }
                // Stávající pole si klíč ponechají (hodnoty v účtech zůstanou), nová dostanou nový.
                val taken = fields.mapNotNull { it.key }.toMutableSet()
                val defs = fields.map { f ->
                    val key = f.key ?: Aliases.unique(Aliases.slug(f.label), taken).also { taken += it }
                    val options = if (f.kind == FieldKind.SELECT) {
                        f.options.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    } else emptyList()
                    FieldDef(key, f.label.trim(), f.kind, options)
                }
                scope.launch {
                    repo.saveType(
                        AccountType(
                            id = existing?.id ?: 0, name = name.trim(), icon = icon, fields = defs,
                            sortOrder = existing?.sortOrder ?: (fin.types.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                        )
                    )
                    nav.popBackStack()
                }
            }) { Text("Uložit") }
        }
    }

    if (confirmDelete && existing != null) {
        val used = fin.accounts.count { it.typeId == existing.id }
        if (used > 0) {
            ConfirmDialog("Typ nejde smazat", "Typ „${existing.name}“ používá $used účtů. Nejdřív jim změň typ.",
                "OK", {}, { confirmDelete = false })
        } else {
            ConfirmDialog("Smazat typ?", "Typ „${existing.name}“ se smaže.", "Smazat", {
                scope.launch { repo.deleteType(existing); nav.popBackStack() }
            }, { confirmDelete = false })
        }
    }
}
