@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package cz.natsu.accountant.ui

import cz.natsu.accountant.data.refHint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import cz.natsu.accountant.data.Account
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.natsu.accountant.AppContainer
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Palette
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.rates.RateTable
import cz.natsu.accountant.settings.AppSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** true = obrazovka je nad dolní lištou (ta už řeší spodní okraj systému). */
val LocalBottomBar = androidx.compose.runtime.compositionLocalOf { false }

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer chybí") }

@Composable
fun rememberFinance(): FinanceState = LocalContainer.current.finance.state.collectAsStateWithLifecycle().value

@Composable
fun rememberSettings(): AppSettings = LocalContainer.current.settings.settings.collectAsStateWithLifecycle().value

@Composable
fun rememberRates(): RateTable? = LocalContainer.current.rates.table.collectAsStateWithLifecycle().value

@Composable
fun rememberCalcContext(): CalcContext {
    val fin = rememberFinance()
    val s = rememberSettings()
    val r = rememberRates()
    return remember(fin, s, r) {
        CalcContext(r ?: NoRates, s.decimalComma, s.defaultCurrency, refs = { fin.resolveRef(it, r ?: NoRates, s.defaultCurrency) },
            refHint = { fin.refHint(it) })
    }
}

/** Je aktivní tmavé schéma (podle nastavení aplikace, ne jen systému)? */
val isDarkScheme: Boolean
    @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Zelená pro příjmy – ve tmě světlejší, aby byla čitelná. */
val IncomeColor: Color
    @Composable get() = if (isDarkScheme) Color(0xFF81C784) else Color(0xFF2E7D32)

// ---- Datum ----

private val CS = Locale.forLanguageTag("cs")
private val DATE_FMT = DateTimeFormatter.ofPattern("d. M. yyyy", CS)
private val DAY_FMT = DateTimeFormatter.ofPattern("EEEE d. MMMM yyyy", CS)

fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
fun formatDate(millis: Long): String = millis.toLocalDate().format(DATE_FMT)
fun formatDate(date: LocalDate): String = date.format(DATE_FMT)
fun formatDay(date: LocalDate): String = date.format(DAY_FMT).replaceFirstChar { it.uppercase() }

// ---- Ikony ----

fun typeIcon(key: String?): ImageVector = IconCatalog.icon(key)

/** Ikona účtu: vlastní, jinak ikona jeho typu. */
fun accountIcon(a: Account, fin: FinanceState): ImageVector = typeIcon(a.icon ?: fin.typeById[a.typeId]?.icon)

/**
 * Tlačítko s vybranou ikonou; klepnutím se otevře výběr s vyhledáváním.
 * [defaultIcon] != null přidá volbu „podle typu“ (vybráno, když [selected] == null).
 */
@Composable
fun IconPicker(selected: String?, onSelect: (String?) -> Unit, defaultIcon: ImageVector? = null) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) {
        Icon(if (selected == null && defaultIcon != null) defaultIcon else typeIcon(selected), null)
        Text(if (selected == null && defaultIcon != null) "  Podle typu – změnit" else "  Změnit ikonu")
    }
    if (open) {
        var query by remember { mutableStateOf("") }
        val found = IconCatalog.search(query)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Vyber ikonu") },
            text = {
                Column {
                    OutlinedTextField(
                        query, { query = it }, singleLine = true, label = { Text("Hledat (např. auto, jídlo)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(52.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(top = 8.dp),
                    ) {
                        if (defaultIcon != null && query.isBlank()) item {
                            FilledIconToggleButton(checked = selected == null, onCheckedChange = { onSelect(null); open = false }) {
                                Icon(defaultIcon, "Podle typu")
                            }
                        }
                        items(found, key = { it.key }) { e ->
                            FilledIconToggleButton(checked = selected == e.key, onCheckedChange = { onSelect(e.key); open = false }) {
                                Icon(e.vector, e.words)
                            }
                        }
                    }
                    if (found.isEmpty()) Text("Nic nenalezeno")
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Zavřít") } },
        )
    }
}

// ---- Malé komponenty ----

@Composable
fun ColorDot(color: Int, size: Dp = 12.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(Color(color), CircleShape))
}

/**
 * Jednotné místo pro ikonu / barevnou tečku v nabídkách, aby ikony („vše“, převod)
 * a tečky ležely v jednom sloupci. [indent] = odsazení podkategorie jako v seznamu kategorií.
 */
@Composable
fun LeadSlot(color: Int? = null, icon: ImageVector? = null, indent: Boolean = false) {
    Box(Modifier.padding(start = if (indent) 24.dp else 0.dp).size(20.dp), contentAlignment = Alignment.Center) {
        when {
            icon != null -> Icon(icon, null, Modifier.size(20.dp),
                tint = color?.let { Color(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant)
            color != null -> ColorDot(color)
        }
    }
}

/**
 * Řádek seznamu jako ListItem, ale tečka / ikona vlevo i částka vpravo jsou vždy svisle
 * uprostřed (ListItem je u víceřádkového textu posune nahoru, takže by řádky nelícovaly).
 */
@Composable
fun CenteredListItem(
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            leadingContent()
            androidx.compose.foundation.layout.Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyLarge) { headlineContent() }
            if (supportingContent != null) androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
            ) { androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) { supportingContent() } }
        }
        if (trailingContent != null) {
            androidx.compose.foundation.layout.Spacer(Modifier.width(16.dp))
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelSmall) { trailingContent() }
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, color: Int) {
    Box(
        Modifier.size(40.dp).background(Color(color), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White) }
}

@Composable
fun ColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Palette.colors.forEach { c ->
            Box(
                Modifier.size(36.dp).background(Color(c), CircleShape)
                    .then(
                        if (c == selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        else Modifier
                    )
                    .clickable { onSelect(c) },
                contentAlignment = Alignment.Center,
            ) { if (c == selected) Icon(Icons.Default.Check, null, tint = Color.White) }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun MoneyText(minor: Long, currency: String, decimalComma: Boolean, modifier: Modifier = Modifier,
              color: Color = Color.Unspecified, prefix: String = "",
              style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge) {
    Text(prefix + Money.format(minor, currency, decimalComma), modifier = modifier, color = color, style = style)
}

@Composable
fun <T> Dropdown(
    label: String,
    options: List<T>,
    selected: T?,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    leading: (@Composable (T) -> Unit)? = null,
    /** Popisek a ikona v rozbalené nabídce (výchozí = stejné jako v poli). */
    itemLabel: (T) -> String = optionLabel,
    itemLeading: (@Composable (T) -> Unit)? = leading,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = selected?.let(optionLabel) ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            isError = isError,
            label = { Text(label) },
            leadingIcon = if (leading != null && selected != null) ({ leading(selected) }) else null,
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (enabled) Box(Modifier.matchParentSize().clickable { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(
                    text = { Text(itemLabel(o)) },
                    leadingIcon = itemLeading?.let { l -> { l(o) } },
                    onClick = { onSelect(o); open = false },
                )
            }
        }
    }
}

@Composable
fun DateField(millis: Long, onChange: (Long) -> Unit, modifier: Modifier = Modifier, label: String = "Datum") {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = formatDate(millis), onValueChange = {}, readOnly = true,
            label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { open = true })
    }
    if (open) {
        val zone = ZoneId.systemDefault()
        val local = Instant.ofEpochMilli(millis).atZone(zone)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = local.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { sel ->
                        val d = Instant.ofEpochMilli(sel).atZone(ZoneOffset.UTC).toLocalDate()
                        onChange(d.atTime(local.toLocalTime()).atZone(zone).toInstant().toEpochMilli())
                    }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Zrušit") } },
        ) { DatePicker(state) }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/**
 * Obrazovka s horní lištou. [tab] = obrazovka ze spodní navigace (spodní okraj řeší navigační lišta),
 * [onBack] = šipka zpět.
 */
@Composable
fun AppScaffold(
    title: String,
    tab: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                // Jeden řádek – při hodně tlačítkách v liště se nadpis zkrátí, nezalomí
                title = { Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět")
                    }
                },
                actions = { actions() },
            )
        },
        floatingActionButton = fab,
        contentWindowInsets = if (tab || LocalBottomBar.current) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        content = content,
    )
}

@Composable
fun DeleteAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(Icons.Default.Delete, "Smazat") }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
