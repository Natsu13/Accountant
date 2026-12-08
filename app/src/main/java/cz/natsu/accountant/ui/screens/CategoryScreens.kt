@file:OptIn(ExperimentalMaterial3Api::class)

package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cz.natsu.accountant.data.Category
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.AmountField
import cz.natsu.accountant.ui.AppScaffold
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.ColorDot
import cz.natsu.accountant.ui.ColorPicker
import cz.natsu.accountant.ui.ConfirmDialog
import cz.natsu.accountant.ui.DeleteAction
import cz.natsu.accountant.ui.Dropdown
import cz.natsu.accountant.ui.Loading
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.Routes
import cz.natsu.accountant.ui.rememberFinance
import kotlinx.coroutines.launch

@Composable
private fun KindSwitch(kind: CategoryKind, onChange: (CategoryKind) -> Unit, modifier: Modifier = Modifier) {
    val kinds = CategoryKind.entries
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        kinds.forEachIndexed { i, k ->
            SegmentedButton(
                selected = kind == k, onClick = { onChange(k) },
                shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
            ) { Text(k.label) }
        }
    }
}

@Composable
fun CategoriesScreen(nav: NavController) {
    val fin = rememberFinance()
    var kind by rememberSaveable { mutableStateOf(CategoryKind.EXPENSE) }
    AppScaffold(
        title = "Kategorie",
        onBack = { nav.popBackStack() },
        fab = {
            FloatingActionButton(onClick = { nav.navigate(Routes.categoryEdit(income = kind == CategoryKind.INCOME)) }) {
                Icon(Icons.Default.Add, "Nová kategorie")
            }
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            item { KindSwitch(kind, { kind = it }, Modifier.padding(16.dp)) }
            items(categoryTree(fin, kind), key = { it.id }) { c ->
                val child = c.parentId != null
                ListItem(
                    modifier = Modifier.clickable { nav.navigate(Routes.categoryEdit(c.id)) },
                    leadingContent = { ColorDot(c.color, modifier = Modifier.padding(start = if (child) 24.dp else 0.dp)) },
                    headlineContent = { Text(c.name) },
                )
            }
        }
    }
}

@Composable
fun CategoryEditScreen(nav: NavController, id: Long, income: Boolean) {
    val fin = rememberFinance()
    if (!fin.loaded) {
        AppScaffold(title = "Kategorie", onBack = { nav.popBackStack() }) { Loading() }
        return
    }
    val existing = fin.categoryById[id]
    val repo = LocalContainer.current.finance
    val scope = rememberCoroutineScope()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val noParent = remember { Category(id = -1, name = "Žádná (hlavní kategorie)", color = 0) }

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var kind by remember { mutableStateOf(existing?.kind ?: if (income) CategoryKind.INCOME else CategoryKind.EXPENSE) }
    var parentId by remember { mutableStateOf(existing?.parentId ?: -1L) }
    var color by remember { mutableStateOf(existing?.color ?: Palette.colors[fin.categories.size % Palette.colors.size]) }
    val settings = rememberSettings()
    val calcCtx = rememberCalcContext()
    val budgetCurrency = existing?.budgetCurrency ?: settings.defaultCurrency
    var budget by remember {
        mutableStateOf(existing?.budget?.let { Money.fromMinor(it, budgetCurrency).stripTrailingZeros().toPlainString() } ?: "")
    }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val hasChildren = existing != null && fin.categories.any { it.parentId == existing.id }
    val parents = listOf(noParent) + fin.categories.filter { it.kind == kind && it.parentId == null && it.id != existing?.id }
    val parent = parents.firstOrNull { it.id == parentId } ?: noParent

    AppScaffold(
        title = if (existing == null) "Nová kategorie" else "Upravit kategorii",
        onBack = { nav.popBackStack() },
        actions = { if (existing != null) DeleteAction { confirmDelete = true } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            KindSwitch(kind, { kind = it; parentId = -1 })
            Dropdown(
                "Nadřazená kategorie", parents, parent, { it.name }, { parentId = it.id },
                enabled = !hasChildren, modifier = Modifier.fillMaxWidth(),
            )
            if (hasChildren) Text("Má podkategorie, nemůže být sama podkategorií.", style = MaterialTheme.typography.bodySmall)
            if (kind == CategoryKind.EXPENSE) {
                AmountField(budget, { budget = it }, budgetCurrency, "Měsíční rozpočet (nepovinné)", Modifier.fillMaxWidth(),
                    hint = "Limit výdajů za měsíc včetně podkategorií. Prázdné = bez rozpočtu.")
            }
            Text("Barva", style = MaterialTheme.typography.labelLarge)
            ColorPicker(color) { color = it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                if (name.isBlank()) { error = "Vyplň název"; return@Button }
                val budgetMinor = if (kind != CategoryKind.EXPENSE || budget.isBlank()) null
                else evaluateAmount(budget, budgetCurrency, calcCtx).minor
                    ?: run { error = "Rozpočet není platná částka"; return@Button }
                scope.launch {
                    repo.saveCategory(
                        Category(
                            id = existing?.id ?: 0, name = name.trim(), parentId = parent.id.takeIf { it >= 0 },
                            color = color, kind = kind, sortOrder = existing?.sortOrder ?: 0,
                            budget = budgetMinor?.takeIf { it > 0 }, budgetCurrency = budgetMinor?.let { budgetCurrency },
                        )
                    )
                    if (budgetMinor != null) cz.natsu.accountant.notify.ReminderWorker.runNow(appContext)
                    nav.popBackStack()
                }
            }) { Text("Uložit") }
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            "Smazat kategorii?",
            "„${existing.name}“ se smaže. Pohyby zůstanou bez kategorie, podkategorie se stanou hlavními.",
            "Smazat", { scope.launch { repo.deleteCategory(existing); nav.popBackStack() } }, { confirmDelete = false },
        )
    }
}
