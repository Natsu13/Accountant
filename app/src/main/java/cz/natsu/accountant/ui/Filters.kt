@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.Tags
import java.text.Normalizer

/** Text pro hledání: malá písmena bez diakritiky („Nájem“ najde i „najem“). */
fun searchKey(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/** Odpovídá [query] (všechna slova) některému z textů? Prázdný dotaz = vše. */
fun matchesQuery(query: String, vararg texts: String?): Boolean {
    val words = searchKey(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val hay = texts.filterNotNull().joinToString(" ") { searchKey(it) }
    return words.all { it.removePrefix("#") in hay }
}

/**
 * Vyhledávací pole + tlačítko filtrů (s počtem zapnutých). Filtry ([filters]) se ukážou pod polem
 * po klepnutí na ikonu, nebo pořád, když je nějaký zapnutý.
 */
@Composable
fun SearchFilterBar(
    query: String,
    onQuery: (String) -> Unit,
    /** Nápověda pod „?“: v čem se hledá. */
    help: String,
    activeFilters: Int,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
    filters: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text("Hledání") },
        text = { Text(help + "\n\nVíc slov = musí sedět všechna. Na velikosti písmen a diakritice nezáleží („najem“ najde „Nájem“). " +
            "Filtry (ikona vedle) zúží výsledek ještě víc.") },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Rozumím") } },
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query, onQuery, modifier = Modifier.weight(1f), singleLine = true,
                // Krátký zástupný text na jeden řádek; co se prohledává, řekne „?“
                placeholder = { Text("Hledat…", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Clear, "Smazat hledání") }
                    else IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, "Nápověda k hledání")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            IconButton(onClick = { open = !open }) {
                BadgedBox(badge = { if (activeFilters > 0) Badge { Text("$activeFilters") } }) {
                    Icon(Icons.Default.FilterList, "Filtry")
                }
            }
        }
        if (open || activeFilters > 0) {
            filters()
            if (activeFilters > 0) TextButton(onClick = onClearFilters) { Text("Zrušit filtry") }
        }
    }
}

/** Řada přepínacích čipů „jedno z“ (null = vše). */
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, label = { Text(label(o)) }) }
    }
}

/** Výběr štítku pro filtr: čipy nejčastějších štítků (null = libovolný). */
@Composable
fun TagFilterChips(all: List<String>, selected: String?, onSelect: (String?) -> Unit, max: Int = 12) {
    if (all.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOfNotNull(selected) + all.filterNot { it.equals(selected, true) }).take(max).forEach { t ->
            val on = t.equals(selected, true)
            FilterChip(on, { onSelect(if (on) null else t) }, label = { Text("#$t") })
        }
    }
}

/** Štítky v řádku seznamu (malé, jen pro čtení). */
@Composable
fun TagLine(tags: String, modifier: Modifier = Modifier) {
    val list = Tags.parse(tags)
    if (list.isEmpty()) return
    Text(list.joinToString("  ") { "#$it" }, modifier, style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary)
}

/** Úprava štítků: čipy s křížkem, pole pro nový štítek (Enter / čárka) a návrhy z už použitých. */
@Composable
fun TagsField(tags: String, onChange: (String) -> Unit, suggestions: List<String>, modifier: Modifier = Modifier) {
    val list = Tags.parse(tags)
    var input by remember { mutableStateOf("") }
    fun add(t: String) {
        val v = t.trim().removePrefix("#").trim()
        if (v.isNotEmpty()) onChange(Tags.join(list + v))
        input = ""
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (list.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            list.forEach { t ->
                InputChip(true, { onChange(Tags.join(list - t)) }, label = { Text("#$t") },
                    trailingIcon = { Icon(Icons.Default.Close, "Odebrat štítek $t", Modifier.size(16.dp)) })
            }
        }
        OutlinedTextField(
            input,
            { v -> if (v.endsWith(',')) add(v.dropLast(1)) else input = v },
            label = { Text("Štítky") }, placeholder = { Text("např. dovolená, auto") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = { if (input.isNotBlank()) IconButton(onClick = { add(input) }) { Icon(Icons.Default.Add, "Přidat štítek") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add(input) }),
        )
        val q = searchKey(input)
        val offer = suggestions.filter { s -> list.none { it.equals(s, true) } && (q.isEmpty() || searchKey(s).contains(q)) }.take(8)
        if (offer.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            offer.forEach { s -> AssistChip({ add(s) }, label = { Text("+ #$s") }) }
        }
    }
}

/** Počet zapnutých filtrů (pro odznak). */
fun activeCount(vararg on: Boolean) = on.count { it }

/** Malý text s výsledkem hledání, např. „12 z 80“. */
@Composable
fun ResultCount(shown: Int, total: Int, extra: String = "") {
    if (shown == total && extra.isEmpty()) return
    Text("Zobrazeno $shown z $total" + (if (extra.isNotEmpty()) " · $extra" else ""), Modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
