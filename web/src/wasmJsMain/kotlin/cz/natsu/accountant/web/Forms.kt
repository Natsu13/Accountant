package cz.natsu.accountant.web

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Data pro popisy formulářů: úložiště a odvozené finance. */
class Ctx(val store: VaultStore, val fin: Finance)

/** Hodnoty rozpracovaného formuláře jako text (klíč → hodnota), stejně jako je vidí uživatel. */
typealias Values = Map<String, String?>

/** Pole formuláře; [visible] skryje pole podle ostatních hodnot (např. datum konce jen u „Do data“). */
sealed class F(val key: String, val label: String, val visible: (Values) -> Boolean) {
    class Text(key: String, label: String, val multiline: Boolean = false, val required: Boolean = false, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    class Money(key: String, label: String, val currency: (Values, Ctx) -> String, val nullable: Boolean = false,
                val allowNegative: Boolean = false, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    class Num(key: String, label: String, val nullable: Boolean = false, val min: Long? = null, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    /** Ano/ne; [asText] = ukládá se jako „true“/„false“ (sdílená nastavení), jinak 1/0 (sloupec SQLite). */
    class Bool(key: String, label: String, val asText: Boolean = false, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    class Choice(key: String, label: String, val options: List<Pair<String, String>>, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    class Ref(key: String, label: String, val options: (Ctx, Values) -> List<Pair<String, String>>, val noneLabel: String? = null,
              visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    /** Datum a čas v ms (čas dne se při změně data zachová). */
    class DateMs(key: String, label: String, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    /** Den od epochy (LocalDate.toEpochDay). */
    class Day(key: String, label: String, val nullable: Boolean = false, visible: (Values) -> Boolean = { true }) : F(key, label, visible)
    class Colour(key: String, label: String) : F(key, label, { true })
    class Currency(key: String, label: String) : F(key, label, { true })
}

val PALETTE: List<Int> = listOf(
    0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1, 0xFF3949AB, 0xFF1E88E5, 0xFF039BE5, 0xFF00ACC1,
    0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFC0CA33, 0xFFFDD835, 0xFFFFB300, 0xFFFB8C00, 0xFFF4511E,
    0xFF6D4C41, 0xFF757575, 0xFF546E7A,
).map { it.toInt() }

class Spec(
    val collection: String,
    val title: String,
    val singular: String,
    val fields: List<F>,
    val defaults: (Ctx) -> Map<String, JsonElement>,
    val label: (Rec, Ctx) -> String,
    val sub: (Rec, Ctx) -> String = { _, _ -> "" },
    val trailing: (Rec, Ctx) -> Pair<String, Color?>? = { _, _ -> null },
    val dot: (Rec) -> Int? = { null },
    val sort: (List<Rec>, Ctx) -> List<Rec> = { l, c -> l.sortedBy { label(it, c).lowercase() } },
    /** Pole, ze kterého se u nového záznamu vytvoří alias (ID pro kalkulačku). */
    val aliasFrom: String? = null,
    /** Výběr nad seznamem, který filtruje podle odkazu (např. dluhy podle osoby). */
    val filterKey: String? = null,
    val filterOptions: (Ctx) -> List<Pair<String, String>> = { emptyList() },
    val filterNone: String = "Vše",
    /** Úprava hodnot těsně před uložením (dopočítaná pole). */
    val prepare: (MutableMap<String, JsonElement>, Rec?, Ctx) -> Unit = { _, _, _ -> },
    val validate: (Map<String, JsonElement>, Ctx) -> String? = { _, _ -> null },
    val onSave: (Ctx, Rec?, String, Map<String, JsonElement>) -> Unit = { _, _, _, _ -> },
    /** Co smazat nebo upravit spolu se záznamem (CASCADE a pravidla aplikace). */
    val onDelete: (Ctx, Rec) -> Unit = { _, _ -> },
    val deleteWarning: (Rec, Ctx) -> String = { _, _ -> "Smaže se i v ostatních zařízeních." },
)

// ---------- převod hodnot ----------

private fun initialText(f: F, fields: Map<String, JsonElement>, ctx: Ctx, values: Values): String? = when (f) {
    is F.Text -> fields.str(f.key) ?: ""
    is F.Money -> fields.long(f.key)?.let { Money.toInput(it, f.currency(values, ctx)) } ?: ""
    is F.Num -> fields.long(f.key)?.toString() ?: ""
    is F.Bool -> if (f.asText) (if (fields.str(f.key) == "true") "1" else "0") else if (fields.bool(f.key) == true) "1" else "0"
    is F.Choice -> fields.str(f.key) ?: f.options.firstOrNull()?.first
    is F.Ref -> fields.str(f.key)
    is F.DateMs -> formatDate(fields.long(f.key) ?: nowMs())
    is F.Day -> fields.long(f.key)?.let(::formatEpochDay) ?: ""
    is F.Colour -> (fields.long(f.key) ?: PALETTE[5].toLong()).toInt().toString()
    is F.Currency -> fields.str(f.key) ?: ""
}

/** Text formuláře → hodnota záznamu; chyba = text pro uživatele. */
private fun toJson(f: F, text: String?, old: JsonElement?, values: Values, ctx: Ctx): Result<JsonElement> {
    val t = text?.trim().orEmpty()
    fun err(m: String) = Result.failure<JsonElement>(IllegalArgumentException("${f.label}: $m"))
    return when (f) {
        is F.Text -> if (f.required && t.isEmpty()) err("vyplň") else Result.success(JsonPrimitive(if (f.multiline) text.orEmpty() else t))
        is F.Money -> if (t.isEmpty()) { if (f.nullable) Result.success(JsonNull) else err("vyplň částku") }
            else Money.parse(t, f.currency(values, ctx))?.let { if (it < 0 && !f.allowNegative) err("musí být kladná") else Result.success(JsonPrimitive(it)) }
                ?: err("neplatná částka")
        is F.Num -> if (t.isEmpty()) { if (f.nullable) Result.success(JsonNull) else err("vyplň číslo") }
            else t.toLongOrNull()?.let { if (f.min != null && it < f.min) err("nejméně ${f.min}") else Result.success(JsonPrimitive(it)) } ?: err("neplatné číslo")
        is F.Bool -> Result.success(if (f.asText) JsonPrimitive((t == "1").toString()) else JsonPrimitive(if (t == "1") 1 else 0))
        is F.Choice -> Result.success(JsonPrimitive(t))
        is F.Ref -> Result.success(if (t.isEmpty()) JsonNull else JsonPrimitive(t))
        is F.DateMs -> {
            val (y, m, d) = parseDate(t) ?: return err("ve tvaru 31. 12. 2026")
            val o = (old as? JsonPrimitive)?.content?.toLongOrNull()?.let { localParts(it) }
            Result.success(JsonPrimitive(localMs(y, m, d, o?.hour ?: 12, o?.minute ?: 0)))
        }
        is F.Day -> if (t.isEmpty()) { if (f.nullable) Result.success(JsonNull) else err("vyplň datum") }
            else parseDate(t)?.let { (y, m, d) -> Result.success(JsonPrimitive(epochDay(y, m, d))) } ?: err("ve tvaru 31. 12. 2026")
        is F.Colour -> Result.success(JsonPrimitive(t.toLongOrNull() ?: PALETTE[5].toLong()))
        is F.Currency -> if (!Regex("[A-Z]{3}").matches(t.uppercase())) err("třípísmenný kód (CZK, EUR…)") else Result.success(JsonPrimitive(t.uppercase()))
    }
}

// ---------- obrazovka: seznam + formulář ----------

@Composable
fun RecordsScreen(ctx: Ctx, spec: Spec, header: (@Composable () -> Unit)? = null) {
    var selected by remember(spec) { mutableStateOf<String?>(null) }
    var creating by remember(spec) { mutableStateOf(false) }
    var query by remember(spec) { mutableStateOf("") }
    var filter by remember(spec) { mutableStateOf<String?>(null) }
    val all = remember(ctx, spec) { spec.sort(ctx.store.all(spec.collection), ctx) }
    val list = remember(all, query, filter) {
        val q = query.trim().lowercase()
        all.filter { r ->
            (filter == null || spec.filterKey == null || r.fields.str(spec.filterKey) == filter) &&
                (q.isEmpty() || spec.label(r, ctx).lowercase().contains(q) || spec.sub(r, ctx).lowercase().contains(q))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val editorWidth = if (maxWidth < 1000.dp) 360.dp else 440.dp
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Card(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, placeholder = { Text("Hledat") }, singleLine = true, modifier = Modifier.weight(1f))
                    if (spec.filterKey != null) Picker(spec.filterNone, spec.filterOptions(ctx), filter, spec.filterNone, Modifier.width(180.dp)) { filter = it }
                    Button({ creating = true; selected = null }) { Text("+ ${spec.singular}") }
                }
                header?.invoke()
                Text("${list.size} ${spec.title.lowercase()}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.uid }) { r ->
                        Row(Modifier.fillMaxWidth().background(if (r.uid == selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { selected = r.uid; creating = false }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            spec.dot(r)?.let { Dot(it, 10); Spacer(Modifier.width(12.dp)) }
                            Column(Modifier.weight(1f)) {
                                Text(spec.label(r, ctx), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                spec.sub(r, ctx).takeIf { it.isNotEmpty() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            spec.trailing(r, ctx)?.let { (t, c) -> Text(t, fontWeight = FontWeight.Medium, color = c ?: MaterialTheme.colorScheme.onSurface) }
                        }
                    }
                }
            }
            val editing = selected?.let { ctx.store.get(spec.collection, it) }
            Card(Modifier.width(editorWidth).fillMaxHeight()) {
                if (editing != null || creating) key(spec.collection, editing?.uid ?: "new") {
                    FormEditor(ctx, spec, editing, preset = if (editing == null && spec.filterKey != null && filter != null) mapOf(spec.filterKey to filter) else emptyMap(),
                        onDone = { uid -> selected = uid; creating = false })
                } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Vyber záznam nebo založ nový", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun FormEditor(ctx: Ctx, spec: Spec, rec: Rec?, preset: Values = emptyMap(), fixedUid: String? = null, onDone: (String?) -> Unit) {
    val start = remember { rec?.fields ?: spec.defaults(ctx) }
    val values = remember {
        mutableStateMapOf<String, String?>().apply {
            // dvakrát: měna peněz může záviset na jiném poli (účet)
            repeat(2) { for (f in spec.fields) put(f.key, initialText(f, start, ctx, this)) }
            putAll(preset)
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun save() {
        val out = LinkedHashMap<String, JsonElement>(start)
        for (f in spec.fields) {
            if (!f.visible(values)) continue
            out[f.key] = toJson(f, values[f.key], start[f.key], values, ctx).getOrElse { error = it.message; return }
        }
        spec.prepare(out, rec, ctx)
        spec.validate(out, ctx)?.let { error = it; return }
        val uid = rec?.uid ?: fixedUid ?: newUid()
        if (rec == null && spec.aliasFrom != null) out["alias"] = JsonPrimitive(newAlias(out.str(spec.aliasFrom) ?: spec.singular, ctx.store))
        ctx.store.put(spec.collection, uid, out)
        spec.onSave(ctx, rec, uid, out)
        ctx.store.syncInBackground()
        onDone(uid)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (fixedUid != null) spec.title else if (rec == null) "Přidat: ${spec.singular}" else rec.let { spec.label(it, ctx) }, style = MaterialTheme.typography.titleLarge,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        for (f in spec.fields) if (f.visible(values)) FieldInput(ctx, f, values)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(::save) { Text("Uložit") }
            if (fixedUid == null) OutlinedButton({ onDone(rec?.uid) }) { Text("Zrušit") }
            Spacer(Modifier.weight(1f))
            if (rec != null && fixedUid == null) TextButton({ confirmDelete = true }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmDelete && rec != null) AlertDialog({ confirmDelete = false },
        title = { Text("Smazat „${spec.label(rec, ctx)}“?") },
        text = { Text(spec.deleteWarning(rec, ctx)) },
        confirmButton = {
            TextButton({
                spec.onDelete(ctx, rec)
                ctx.store.delete(spec.collection, rec.uid)
                confirmDelete = false
                ctx.store.syncInBackground()
                onDone(null)
            }) { Text("Smazat", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Zrušit") } })
}

@Composable
private fun FieldInput(ctx: Ctx, f: F, values: MutableMap<String, String?>) {
    val v = values[f.key]
    when (f) {
        is F.Text -> OutlinedTextField(v.orEmpty(), { values[f.key] = it }, label = { Text(f.label) }, singleLine = !f.multiline,
            minLines = if (f.multiline) 2 else 1, modifier = Modifier.fillMaxWidth())
        is F.Money -> OutlinedTextField(v.orEmpty(), { values[f.key] = it }, label = { Text(f.label) }, singleLine = true,
            suffix = { Text(Money.symbol(f.currency(values, ctx))) }, modifier = Modifier.fillMaxWidth())
        is F.Num -> OutlinedTextField(v.orEmpty(), { values[f.key] = it.filter { c -> c.isDigit() || c == '-' } }, label = { Text(f.label) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        is F.Bool -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { values[f.key] = if (v == "1") "0" else "1" }) {
            Text(f.label, Modifier.weight(1f))
            Switch(v == "1", { values[f.key] = if (it) "1" else "0" })
        }
        is F.Choice -> Column {
            Text(f.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, name) in f.options) FilterChip(v == id, { values[f.key] = id }, label = { Text(name) })
            }
        }
        is F.Ref -> LabeledPicker(f.label, f.options(ctx, values), v, f.noneLabel) { values[f.key] = it }
        is F.DateMs, is F.Day -> OutlinedTextField(v.orEmpty(), { values[f.key] = it }, label = { Text(f.label) }, singleLine = true,
            placeholder = { Text("31. 12. 2026") }, modifier = Modifier.fillMaxWidth())
        is F.Colour -> Column {
            Text(f.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in PALETTE) Box(Modifier.size(26.dp).clip(CircleShape).background(Color(c))
                    .then(if (v == c.toString()) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                    .clickable { values[f.key] = c.toString() })
            }
        }
        is F.Currency -> OutlinedTextField(v.orEmpty(), { values[f.key] = it.uppercase().take(3) }, label = { Text(f.label) }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
    }
}
