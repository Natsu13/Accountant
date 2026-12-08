package cz.natsu.accountant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.Account
import cz.natsu.accountant.data.FinanceState

/**
 * Které účty se počítají: všechny v přehledu, všechny, nebo vybrané (jeden i víc).
 * Ukládá se jako text: `overview`, `all`, `ids:1,5,7`.
 */
data class AccountScope(val kind: Kind, val ids: Set<Long> = emptySet()) {
    enum class Kind { OVERVIEW, ALL, SELECTED }

    fun encode(): String = when (kind) {
        Kind.OVERVIEW -> "overview"
        Kind.ALL -> "all"
        Kind.SELECTED -> "ids:" + ids.joinToString(",")
    }

    fun resolve(fin: FinanceState): List<Account> = when (kind) {
        Kind.OVERVIEW -> fin.accounts.filter { it.inOverview && !it.archived }
        Kind.ALL -> fin.accounts.filter { !it.archived }
        Kind.SELECTED -> fin.accounts.filter { it.id in ids }
    }

    /** Jeden konkrétní účet (pak se ukazuje v jeho měně). */
    fun single(fin: FinanceState): Account? =
        if (kind == Kind.SELECTED && ids.size == 1) fin.accountById[ids.first()] else null

    fun label(fin: FinanceState): String = when (kind) {
        Kind.OVERVIEW -> "Všechny v přehledu"
        Kind.ALL -> "Všechny účty"
        Kind.SELECTED -> {
            val list = resolve(fin)
            when {
                list.isEmpty() -> "Žádný účet"
                list.size <= 2 -> list.joinToString(", ") { it.name }
                else -> "${list.size} ${if (list.size <= 4) "vybrané účty" else "vybraných účtů"}"
            }
        }
    }

    companion object {
        val OVERVIEW = AccountScope(Kind.OVERVIEW)
        val ALL = AccountScope(Kind.ALL)

        fun decode(s: String?, default: AccountScope = OVERVIEW): AccountScope = when {
            s == "overview" -> OVERVIEW
            s == "all" -> ALL
            s != null && s.startsWith("ids:") ->
                AccountScope(Kind.SELECTED, s.removePrefix("ids:").split(',').mapNotNull { it.toLongOrNull() }.toSet())
            else -> default
        }
    }
}

/** Pole „Účty“: klepnutím se otevře výběr (v přehledu / všechny / libovolné účty zaškrtnutím). */
@Composable
fun AccountScopePicker(scope: AccountScope, onChange: (AccountScope) -> Unit, modifier: Modifier = Modifier, label: String = "Účty") {
    val fin = rememberFinance()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            scope.label(fin), {}, readOnly = true, label = { Text(label) }, singleLine = true,
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }, modifier = Modifier.fillMaxWidth(),
        )
        // Průhledná vrstva přes pole, aby klepnutí otevřelo výběr
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (open) AccountScopeDialog(scope, onDismiss = { open = false }) { onChange(it); open = false }
}

@Composable
private fun AccountScopeDialog(initial: AccountScope, onDismiss: () -> Unit, onSave: (AccountScope) -> Unit) {
    val fin = rememberFinance()
    var kind by remember { mutableStateOf(initial.kind) }
    var ids by remember { mutableStateOf(initial.ids) }
    val accounts = fin.accounts.filter { !it.archived }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Které účty") },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                item {
                    ScopeRadio("Všechny v přehledu", kind == AccountScope.Kind.OVERVIEW) { kind = AccountScope.Kind.OVERVIEW }
                    ScopeRadio("Všechny účty", kind == AccountScope.Kind.ALL) { kind = AccountScope.Kind.ALL }
                    ScopeRadio("Vybrané účty", kind == AccountScope.Kind.SELECTED) { kind = AccountScope.Kind.SELECTED }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                items(accounts, key = { it.id }) { a ->
                    val checked = kind == AccountScope.Kind.SELECTED && a.id in ids
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { on ->
                            // Zaškrtnutí účtu přepne na „Vybrané účty“
                            if (kind != AccountScope.Kind.SELECTED) { kind = AccountScope.Kind.SELECTED; ids = emptySet() }
                            ids = if (on) ids + a.id else ids - a.id
                        }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked, null)
                        Spacer(Modifier.width(8.dp))
                        ColorDot(a.color, 10.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(a.name, Modifier.weight(1f))
                        if (!a.inOverview) Text("mimo přehled", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = kind != AccountScope.Kind.SELECTED || ids.isNotEmpty(),
                onClick = { onSave(if (kind == AccountScope.Kind.SELECTED) AccountScope(kind, ids) else AccountScope(kind)) },
            ) { Text("Použít") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

@Composable
private fun ScopeRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
