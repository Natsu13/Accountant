package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.runtime.LaunchedEffect
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.settings.QuickActions
import cz.natsu.accountant.settings.QuickTemplate
import cz.natsu.accountant.settings.ToolbarSlot
import cz.natsu.accountant.settings.updateQuick
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.QuickAction
import cz.natsu.accountant.ui.SaveTemplateDialog
import cz.natsu.accountant.ui.SectionTitle
import cz.natsu.accountant.ui.describeSlot
import cz.natsu.accountant.ui.quickSlots
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.templateIcon

/** Nastavení lišty přehledu (která tlačítka, v jakém pořadí, ikona / nabídka ⋮) a šablon pohybů. */
@Composable
fun QuickActionsScreen(nav: NavController) {
    val repo = LocalContainer.current.settings
    val q = rememberSettings().quick
    val slots = quickSlots(q)
    var editTemplate by remember { mutableStateOf<QuickTemplate?>(null) }
    var deleteTemplate by remember { mutableStateOf<QuickTemplate?>(null) }

    fun setSlots(list: List<ToolbarSlot>) = repo.updateQuick { it.copy(slots = list) }

    // Pořadí se mění tažením za úchyt (nebo dlouhým podržením řádku); uloží se po puštění
    val listState = rememberLazyListState()
    var local by remember { mutableStateOf(slots) }
    LaunchedEffect(slots) { local = slots }
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.key == from.key }
        val t = local.indexOfFirst { it.key == to.key }
        if (f >= 0 && t >= 0) local = local.toMutableList().apply { add(t, removeAt(f)) }
    }

    val unusedActions = QuickAction.entries.filter { a -> slots.none { it.key == a.key } }
    val unusedTemplates = q.templates.filter { t -> slots.none { it.key == QuickActions.TPL + t.id } }

    AppScaffold(title = "Lišta přehledu", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(Modifier.padding(padding), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Náhled", style = MaterialTheme.typography.labelLarge)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Přehled", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            slots.filter { !it.menu }.forEach { s -> describeSlot(s.key, q)?.let { (l, i) -> Icon(i, l, Modifier.padding(6.dp)) } }
                            if (slots.any { it.menu }) Icon(Icons.Default.MoreVert, null, Modifier.padding(6.dp))
                        }
                        Text("Na šířku telefonu se vejdou zhruba 4 ikony, další dej do nabídky ⋮.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { SectionTitle("Tlačítka v liště (v pořadí)") }
            item {
                Text("Pořadí změníš tažením za úchyt ≡ vlevo.", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            items(local, key = { it.key }) { slot ->
                val (label, icon) = describeSlot(slot.key, q) ?: return@items
                val required = QuickAction.of(slot.key)?.required == true
                var menu by remember { mutableStateOf(false) }
                ReorderableItem(reorder, key = slot.key) { dragging ->
                val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "drag")
                ListItem(
                    modifier = Modifier.longPressDraggableHandle(onDragStopped = { setSlots(local) }),
                    tonalElevation = elevation,
                    shadowElevation = elevation,
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DragHandle, "Přesunout $label",
                                Modifier.draggableHandle(onDragStopped = { setSlots(local) }).padding(end = 12.dp))
                            Icon(icon, null)
                        }
                    },
                    headlineContent = { Text(label) },
                    supportingContent = { Text(if (slot.menu) "V nabídce ⋮" else "Ikona v liště") },
                    trailingContent = {
                        Row {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Možnosti: $label") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(if (slot.menu) "Zobrazit jako ikonu" else "Schovat do nabídky ⋮") },
                                        onClick = { menu = false; setSlots(slots.map { if (it.key == slot.key) it.copy(menu = !it.menu) else it }) },
                                    )
                                    if (!required) DropdownMenuItem(
                                        text = { Text("Odebrat z lišty") },
                                        onClick = { menu = false; setSlots(slots.filterNot { it.key == slot.key }) },
                                    )
                                }
                            }
                        }
                    },
                )
                }
            }
            if (unusedActions.isNotEmpty() || unusedTemplates.isNotEmpty()) {
                item { SectionTitle("Přidat do lišty") }
                items(unusedTemplates, key = { "ut" + it.id }) { t ->
                    AddRow(t.name, "Šablona pohybu", templateIcon(t)) { repo.updateQuick { it.copy(slots = it.copy(slots = slots).addSlot(QuickActions.TPL + t.id)) } }
                }
                items(unusedActions, key = { "ua" + it.key }) { a ->
                    AddRow(a.label, null, a.icon) { repo.updateQuick { it.copy(slots = it.copy(slots = slots).addSlot(a.key)) } }
                }
            }
            item { SectionTitle("Šablony pohybů") }
            item {
                Text("Předvyplněný pohyb na jedno klepnutí – třeba „Káva 65 Kč z hotovosti“ nebo „Tankování“. " +
                    "Šablonu jde uložit i přímo z rozepsaného pohybu (ikona záložky nahoře).",
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            items(q.templates, key = { "t" + it.id }) { t ->
                val kind = TxKind.entries.firstOrNull { it.name == t.kind } ?: TxKind.EXPENSE
                ListItem(
                    modifier = Modifier.clickable { editTemplate = t },
                    leadingContent = { Icon(templateIcon(t), null) },
                    headlineContent = { Text(t.name) },
                    supportingContent = { Text(listOf(kind.label, t.amount.ifBlank { "částka pokaždé" }, t.title).filter { it.isNotBlank() }.joinToString(" · ")) },
                    trailingContent = { IconButton(onClick = { deleteTemplate = t }) { Icon(Icons.Default.Delete, "Smazat šablonu ${t.name}") } },
                )
            }
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editTemplate = QuickTemplate(0, "") }) {
                        Icon(Icons.Default.Add, null); Text(" Nová šablona")
                    }
                    TextButton(onClick = { setSlots(QuickActions.DEFAULT_SLOTS) }) { Text("Výchozí lišta") }
                }
            }
        }
    }

    editTemplate?.let { t -> SaveTemplateDialog(t, onDismiss = { editTemplate = null }) }
    deleteTemplate?.let { t ->
        ConfirmDialog("Smazat šablonu?", "Šablona „${t.name}“ zmizí i z lišty. Pohyby z ní zapsané zůstanou.", "Smazat",
            onConfirm = { repo.updateQuick { it.withoutTemplate(t.id) }; deleteTemplate = null },
            onDismiss = { deleteTemplate = null })
    }
}

@Composable
private fun AddRow(label: String, sub: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onAdd: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onAdd),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(label) },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = { Icon(Icons.Default.Add, "Přidat $label") },
    )
}
