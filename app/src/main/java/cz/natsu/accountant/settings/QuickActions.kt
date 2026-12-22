package cz.natsu.accountant.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Tlačítko v liště přehledu: [key] akce (např. „notes“, „tpl:3“), [menu] = schované v nabídce ⋮ místo ikony. */
@Serializable
data class ToolbarSlot(val key: String, val menu: Boolean = false)

/**
 * Šablona pohybu („rychlá platba“): po klepnutí otevře nový pohyb předvyplněný těmito hodnotami.
 * [amount] je text jako v poli částky (může být i výpočet), prázdný = zadá se ručně.
 */
@Serializable
data class QuickTemplate(
    val id: Long,
    val name: String,
    val kind: String = "EXPENSE",
    val title: String = "",
    val accountId: Long = 0,
    val toAccountId: Long = 0,
    val amount: String = "",
    val categoryId: Long = -1,
    val note: String = "",
    val tags: String = "",
    /** Ikona tlačítka (klíč z nabídky ikon); prázdné = podle typu. */
    val icon: String = "",
)

/** Nastavení lišty přehledu a šablony pohybů (v nastavení uložené jako JSON). */
@Serializable
data class QuickActions(
    val slots: List<ToolbarSlot> = DEFAULT_SLOTS,
    val templates: List<QuickTemplate> = emptyList(),
) {
    fun template(id: Long) = templates.firstOrNull { it.id == id }
    fun nextTemplateId() = (templates.maxOfOrNull { it.id } ?: 0) + 1

    /** Sloty bez neplatných (smazaná šablona, neznámá akce) a s povinnými akcemi ([required]) aspoň v nabídce. */
    fun normalized(known: Set<String>, required: List<String>): List<ToolbarSlot> {
        val ok = slots.filter { s ->
            if (s.key.startsWith(TPL)) s.key.removePrefix(TPL).toLongOrNull()?.let { template(it) } != null else s.key in known
        }.distinctBy { it.key }
        return ok + required.filter { r -> ok.none { it.key == r } }.map { ToolbarSlot(it, menu = true) }
    }

    /** Uloží (přidá nebo nahradí) šablonu; [toolbar] = přidat i tlačítko do lišty (před „Upravit“ / „Více“). */
    fun withTemplate(t: QuickTemplate, toolbar: Boolean): QuickActions {
        val nt = if (t.id == 0L) t.copy(id = nextTemplateId()) else t
        val list = if (templates.any { it.id == nt.id }) templates.map { if (it.id == nt.id) nt else it } else templates + nt
        return copy(templates = list, slots = if (toolbar) addSlot(TPL + nt.id) else slots)
    }

    fun withoutTemplate(id: Long) = copy(templates = templates.filterNot { it.id == id }, slots = slots.filterNot { it.key == TPL + id })

    /** Nový slot jako ikona – před „Upravit“ / „Více“, ať ty zůstanou na konci. */
    fun addSlot(key: String): List<ToolbarSlot> {
        if (slots.any { it.key == key }) return slots
        val i = slots.indexOfFirst { it.key == "edit" || it.key == "more" }.let { if (it < 0) slots.size else it }
        return slots.toMutableList().apply { add(i, ToolbarSlot(key)) }
    }

    companion object {
        const val TPL = "tpl:"
        val DEFAULT_SLOTS = listOf(ToolbarSlot("search"), ToolbarSlot("convert"), ToolbarSlot("notes"), ToolbarSlot("edit"), ToolbarSlot("more"))
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun parse(s: String): QuickActions =
            if (s.isBlank()) QuickActions() else runCatching { json.decodeFromString<QuickActions>(s) }.getOrDefault(QuickActions())

        fun encode(q: QuickActions): String = json.encodeToString(serializer(), q)
    }
}

/** Změní lištu / šablony a uloží do nastavení. */
fun SettingsRepository.updateQuick(f: (QuickActions) -> QuickActions) =
    update { it.copy(quickActions = QuickActions.encode(f(it.quick))) }
