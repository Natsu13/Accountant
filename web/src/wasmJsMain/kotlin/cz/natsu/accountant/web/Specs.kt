package cz.natsu.accountant.web

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

// Popisy editovatelných tabulek pro web. Sloupce a pravidla mazání podle aplikace
// (app/.../data/Entities.kt, Debts.kt, Planned.kt, Goals.kt a FinanceRepository.delete*).

const val SETTINGS_UID = "00000000-0000-4000-8000-000000000001"

private val RedC = Color(0xFFC62828)
private val GreenC = Color(0xFF2E7D32)

private fun p(v: Any?): JsonElement = when (v) {
    null -> JsonNull; is String -> JsonPrimitive(v); is Number -> JsonPrimitive(v); is Boolean -> JsonPrimitive(if (v) 1 else 0); else -> error("typ")
}

fun Ctx.defaultCurrency(): String = store.get("shared", SETTINGS_UID)?.fields?.str("defaultCurrency") ?: "CZK"

private fun Ctx.accountOptions(current: String?) =
    fin.accounts.filter { !it.archived || it.uid == current }.map { it.uid to it.name }

private fun Ctx.accountCurrency(uid: String?) = fin.accountByUid[uid]?.currency ?: defaultCurrency()

private fun Ctx.persons() = store.all("persons").sortedBy { it.fields.str("name")?.lowercase() }

private fun Ctx.nextSort(collection: String) = (store.all(collection).maxOfOrNull { it.fields.long("sortOrder") ?: 0 } ?: -1) + 1

/** Upraví pole existujícího záznamu (např. zruší odkaz na smazaný). */
private fun VaultStore.patch(collection: String, where: (Rec) -> Boolean, change: MutableMap<String, JsonElement>.() -> Unit) {
    for (r in all(collection).filter(where)) put(collection, r.uid, LinkedHashMap(r.fields).apply(change))
}

private fun VaultStore.deleteWhere(collection: String, where: (Rec) -> Boolean) {
    for (r in all(collection).filter(where)) delete(collection, r.uid)
}

private fun Map<String, JsonElement>.refIs(key: String, uid: String) = str(key) == uid

// ---------- účty ----------

val AccountsSpec = Spec(
    collection = "accounts", title = "Účty", singular = "Účet",
    fields = listOf(
        F.Text("name", "Název", required = true),
        F.Ref("typeId", "Typ účtu", { c, _ -> c.store.all("account_types").sortedBy { it.fields.long("sortOrder") }.map { it.uid to (it.fields.str("name") ?: "?") } }),
        F.Currency("currency", "Měna"),
        F.Money("initialBalance", "Počáteční zůstatek", { v, _ -> v["currency"]?.takeIf { it.length == 3 } ?: "CZK" }, allowNegative = true),
        F.Text("groupName", "Vlastní skupina"),
        F.Colour("color", "Barva"),
        F.Bool("inOverview", "Započítat do přehledu"),
        F.Bool("archived", "Archivovaný"),
        F.Text("note", "Poznámka", multiline = true),
    ),
    defaults = { c ->
        mapOf("name" to p(""), "typeId" to p(c.store.all("account_types").minByOrNull { it.fields.long("sortOrder") ?: 0 }?.uid),
            "currency" to p(c.defaultCurrency()), "color" to p(PALETTE[5]), "redBelow" to p(null), "greenAbove" to p(null), "icon" to p(null),
            "initialBalance" to p(0), "initialExpression" to p(""), "inOverview" to p(true), "fieldValues" to p("{}"), "note" to p(""),
            "archived" to p(false), "sortOrder" to p(c.nextSort("accounts")), "createdAt" to p(nowMs()), "groupName" to p(""))
    },
    label = { r, _ -> r.fields.str("name") ?: "?" },
    sub = { r, c ->
        listOfNotNull(c.store.get("account_types", r.fields.str("typeId") ?: "")?.fields?.str("name"), r.fields.str("groupName")?.takeIf { it.isNotBlank() },
            "archivovaný".takeIf { r.fields.bool("archived") == true }).joinToString(" · ")
    },
    trailing = { r, c ->
        val b = c.fin.balances[r.uid] ?: 0
        Money.format(b, r.fields.str("currency") ?: "CZK") to (if (b < 0) RedC else null)
    },
    dot = { it.fields.long("color")?.toInt() },
    sort = { l, _ -> l.sortedWith(compareBy({ it.fields.long("sortOrder") ?: 0 }, { it.fields.str("name") })) },
    aliasFrom = "name",
    prepare = { m, old, _ -> if (old != null && old.fields.long("initialBalance") != m.long("initialBalance")) m["initialExpression"] = p("") },
    validate = { m, _ -> if (m.str("typeId") == null) "Vyber typ účtu (typy se zakládají v aplikaci)" else null },
    onDelete = { c, r ->
        val txs = c.store.all("transactions").filter { it.fields.refIs("accountId", r.uid) || it.fields.refIs("toAccountId", r.uid) }.map { it.uid }.toSet()
        c.store.deleteWhere("transaction_items") { it.fields.str("transactionId") in txs }
        c.store.deleteWhere("transactions") { it.uid in txs }
    },
    deleteWarning = { r, c ->
        val n = c.store.all("transactions").count { it.fields.refIs("accountId", r.uid) || it.fields.refIs("toAccountId", r.uid) }
        "Smaže se i $n pohybů tohoto účtu, ve všech zařízeních."
    },
)

// ---------- kategorie ----------

val CategoriesSpec = Spec(
    collection = "categories", title = "Kategorie", singular = "Kategorie",
    fields = listOf(
        F.Text("name", "Název", required = true),
        F.Choice("kind", "Druh", listOf("EXPENSE" to "Výdaje", "INCOME" to "Příjmy")),
        F.Ref("parentId", "Nadřazená kategorie", { c, v ->
            c.fin.categories.filter { it.parentUid == null && (it.income == (v["kind"] == "INCOME")) }.sortedBy { it.name }.map { it.uid to it.name }
        }, noneLabel = "Žádná (hlavní kategorie)"),
        F.Colour("color", "Barva"),
        F.Money("budget", "Měsíční rozpočet", { _, c -> c.defaultCurrency() }, nullable = true, visible = { it["kind"] != "INCOME" }),
    ),
    defaults = { c -> mapOf("name" to p(""), "parentId" to p(null), "color" to p(PALETTE[13]), "kind" to p("EXPENSE"), "sortOrder" to p(c.nextSort("categories")),
        "budget" to p(null), "budgetCurrency" to p(null)) },
    label = { r, c -> c.fin.categoryPath(r.uid).ifEmpty { r.fields.str("name") ?: "?" } },
    sub = { r, _ -> if (r.fields.str("kind") == "INCOME") "Příjmy" else "Výdaje" },
    trailing = { r, _ -> r.fields.long("budget")?.let { "rozpočet " + Money.format(it, r.fields.str("budgetCurrency") ?: "CZK") to null } },
    dot = { it.fields.long("color")?.toInt() },
    sort = { l, c -> l.sortedWith(compareBy({ it.fields.str("kind") }, { c.fin.categoryPath(it.uid).lowercase() })) },
    prepare = { m, old, c ->
        if (m.str("kind") == "INCOME") m["budget"] = JsonNull
        m["budgetCurrency"] = if (m.long("budget") != null) p(m.str("budgetCurrency") ?: c.defaultCurrency()) else JsonNull
        if (m.str("parentId") == old?.uid) m["parentId"] = JsonNull
    },
    onDelete = { c, r ->
        c.store.patch("transactions", { it.fields.refIs("categoryId", r.uid) }) { this["categoryId"] = JsonNull }
        c.store.patch("transaction_items", { it.fields.refIs("categoryId", r.uid) }) { this["categoryId"] = JsonNull }
        c.store.patch("categories", { it.fields.refIs("parentId", r.uid) }) { this["parentId"] = JsonNull }
    },
    deleteWarning = { _, _ -> "Pohyby zůstanou bez kategorie, podkategorie se stanou hlavními." },
)

// ---------- lidé a dluhy ----------

/** Zůstatek osoby po měnách: kladný = dluží mně (jako FinanceRepository v aplikaci). */
fun Ctx.personBalance(personUid: String): Map<String, Long> =
    store.all("debt_items").filter { it.fields.refIs("personId", personUid) }.groupBy { it.fields.str("currency") ?: "CZK" }
        .mapValues { (_, l) -> l.sumOf { (it.fields.long("amount") ?: 0) * (if (it.fields.str("direction") == "I_OWE") -1 else 1) } }
        .filterValues { it != 0L }

val PersonsSpec = Spec(
    collection = "persons", title = "Lidé", singular = "Osoba",
    fields = listOf(F.Text("name", "Jméno", required = true), F.Colour("color", "Barva"), F.Text("note", "Poznámka", multiline = true),
        F.Bool("archived", "Archivovaná")),
    defaults = { _ -> mapOf("name" to p(""), "color" to p(PALETTE[9]), "note" to p(""), "archived" to p(false), "createdAt" to p(nowMs())) },
    label = { r, _ -> r.fields.str("name") ?: "?" },
    sub = { r, c -> "${c.store.all("debt_items").count { it.fields.refIs("personId", r.uid) }} položek" },
    trailing = { r, c ->
        val b = c.personBalance(r.uid)
        if (b.isEmpty()) "vyrovnáno" to null
        else b.entries.joinToString(" · ") { Money.format(it.value, it.key) } to (if (b.values.all { it > 0 }) GreenC else if (b.values.all { it < 0 }) RedC else null)
    },
    dot = { it.fields.long("color")?.toInt() },
    aliasFrom = "name",
    onDelete = { c, r ->
        val items = c.store.all("debt_items").filter { it.fields.refIs("personId", r.uid) }.map { it.uid }.toSet()
        c.store.deleteWhere("debt_sub_items") { it.fields.str("debtItemId") in items }
        c.store.deleteWhere("debt_items") { it.uid in items }
        c.store.deleteWhere("debt_history") { it.fields.refIs("personId", r.uid) }
        c.store.deleteWhere("debt_imports") { it.fields.refIs("personId", r.uid) }
    },
    deleteWarning = { _, _ -> "Smažou se i všechny dluhy a historie této osoby, ve všech zařízeních." },
)

private fun Ctx.history(item: Map<String, JsonElement>, itemUid: String?, action: String) {
    val cur = item.str("currency") ?: "CZK"
    val details = listOfNotNull(Money.format(item.long("amount") ?: 0, cur), item.str("note")?.takeIf { it.isNotBlank() }?.let { "poznámka: $it" })
        .joinToString(" · ")
    store.put("debt_history", newUid(), mapOf("personId" to p(item.str("personId")), "itemId" to p(itemUid), "direction" to p(item.str("direction")),
        "action" to p(action), "itemTitle" to p(item.str("title") ?: ""), "details" to p(details), "timestamp" to p(nowMs())))
}

val DebtsSpec = Spec(
    collection = "debt_items", title = "Dluhy", singular = "Dluh",
    fields = listOf(
        F.Ref("personId", "Osoba", { c, _ -> c.persons().map { it.uid to (it.fields.str("name") ?: "?") } }),
        F.Choice("direction", "Směr", listOf("OWED_TO_ME" to "Dluží mně", "I_OWE" to "Dlužím já")),
        F.Text("title", "Název", required = true),
        F.Money("amount", "Částka", { v, _ -> v["currency"]?.takeIf { it.length == 3 } ?: "CZK" }),
        F.Currency("currency", "Měna"),
        F.DateMs("timestamp", "Datum"),
        F.Day("dueDate", "Splatnost", nullable = true),
        F.Bool("paid", "Zaplaceno"),
        F.Text("note", "Poznámka", multiline = true),
    ),
    defaults = { c -> mapOf("personId" to p(null), "direction" to p("OWED_TO_ME"), "title" to p(""), "amount" to p(0), "currency" to p(c.defaultCurrency()),
        "timestamp" to p(nowMs()), "note" to p(""), "expression" to p(""), "paid" to p(false), "relatedItemId" to p(null), "receiptImage" to p(null),
        "dueDate" to p(null), "tags" to p(""), "importId" to p(null), "receiptBox" to p(null)) },
    label = { r, _ -> r.fields.str("title") ?: "?" },
    sub = { r, c ->
        listOfNotNull(c.store.get("persons", r.fields.str("personId") ?: "")?.fields?.str("name"), formatDate(r.fields.long("timestamp") ?: 0),
            r.fields.long("dueDate")?.let { "splatnost ${formatEpochDay(it)}" }, "zaplaceno".takeIf { r.fields.bool("paid") == true }).joinToString(" · ")
    },
    trailing = { r, _ ->
        val a = (r.fields.long("amount") ?: 0) * (if (r.fields.str("direction") == "I_OWE") -1 else 1)
        Money.format(a, r.fields.str("currency") ?: "CZK") to (if (a < 0) RedC else GreenC)
    },
    sort = { l, _ -> l.sortedByDescending { it.fields.long("timestamp") ?: 0 } },
    filterKey = "personId", filterOptions = { c -> c.persons().map { it.uid to (it.fields.str("name") ?: "?") } }, filterNone = "Všichni",
    prepare = { m, old, _ -> if (old != null && old.fields.long("amount") != m.long("amount")) m["expression"] = p("") },
    validate = { m, _ -> if (m.str("personId") == null) "Vyber osobu" else null },
    onSave = { c, old, uid, m ->
        when {
            old == null -> c.history(m, uid, "CREATED")
            old.fields.bool("paid") != m.bool("paid") && old.fields.long("amount") == m.long("amount") && old.fields.str("title") == m.str("title") ->
                c.history(m, uid, if (m.bool("paid") == true) "PAID" else "UNPAID")
            else -> c.history(m, uid, "UPDATED")
        }
    },
    onDelete = { c, r ->
        c.store.deleteWhere("debt_sub_items") { it.fields.refIs("debtItemId", r.uid) }
        c.store.patch("debt_items", { it.fields.refIs("relatedItemId", r.uid) }) { this["relatedItemId"] = JsonNull }
        c.history(r.fields, null, "DELETED")
    },
)

// ---------- plány ----------

private val RECURRENCE = listOf("NONE" to "Jednorázově", "DAILY" to "Denně", "WEEKLY" to "Týdně", "MONTHLY" to "Měsíčně", "YEARLY" to "Ročně")

val PlannedSpec = Spec(
    collection = "planned", title = "Plány", singular = "Plán",
    fields = listOf(
        F.Text("title", "Název", required = true),
        F.Choice("kind", "Druh", listOf("EXPENSE" to "Výdaj", "INCOME" to "Příjem", "TRANSFER" to "Převod")),
        F.Ref("accountId", "Účet", { c, v -> c.accountOptions(v["accountId"]) }),
        F.Ref("toAccountId", "Na účet", { c, v -> c.accountOptions(v["toAccountId"]).filter { it.first != v["accountId"] } }, visible = { it["kind"] == "TRANSFER" }),
        F.Ref("categoryId", "Kategorie", { c, v -> c.fin.categoryTree(v["kind"] == "INCOME").map { it.uid to c.fin.categoryPath(it.uid) } },
            noneLabel = "Bez kategorie", visible = { it["kind"] != "TRANSFER" }),
        F.Money("amount", "Částka", { v, c -> c.accountCurrency(v["accountId"]) }),
        F.Day("startDate", "První termín"),
        F.Choice("recurrence", "Opakování", RECURRENCE),
        F.Num("interval", "Každých … (1 = každý)", min = 1, visible = { it["recurrence"] != "NONE" }),
        F.Choice("endType", "Konec", listOf("NEVER" to "Bez konce", "DATE" to "Do data", "COUNT" to "Počet opakování"), visible = { it["recurrence"] != "NONE" }),
        F.Day("endDate", "Poslední termín", nullable = true, visible = { it["recurrence"] != "NONE" && it["endType"] == "DATE" }),
        F.Num("endCount", "Počet opakování", nullable = true, min = 1, visible = { it["recurrence"] != "NONE" && it["endType"] == "COUNT" }),
        F.Num("windowDays", "Nejistý termín: přijde do … dní", min = 0),
        F.Bool("workdayOnly", "Jen pracovní den"),
        F.Bool("active", "Aktivní"),
        F.Text("note", "Poznámka", multiline = true),
    ),
    defaults = { c -> mapOf("title" to p(""), "kind" to p("EXPENSE"), "accountId" to p(c.fin.accounts.firstOrNull { !it.archived }?.uid), "categoryId" to p(null),
        "amount" to p(0), "expression" to p(""), "useFormula" to p(false), "startDate" to p(todayEpochDay()), "recurrence" to p("MONTHLY"), "interval" to p(1),
        "windowDays" to p(0), "endType" to p("NEVER"), "endDate" to p(null), "endCount" to p(null), "reminderDays" to p(null), "note" to p(""),
        "active" to p(true), "createdAt" to p(nowMs()), "workdayOnly" to p(false), "pausedFrom" to p(null), "pausedUntil" to p(null),
        "autoConfirmFrom" to p(null), "dueDateRate" to p(true), "tags" to p(""), "toAccountId" to p(null), "followsPlanId" to p(null), "followDays" to p(0)) },
    label = { r, _ -> r.fields.str("title") ?: "?" },
    sub = { r, c ->
        val rec = RECURRENCE.firstOrNull { it.first == r.fields.str("recurrence") }?.second ?: ""
        listOfNotNull(c.fin.accountByUid[r.fields.str("accountId")]?.name, rec, "od ${formatEpochDay(r.fields.long("startDate") ?: 0)}",
            "vzorec".takeIf { r.fields.bool("useFormula") == true }, "neaktivní".takeIf { r.fields.bool("active") == false }).joinToString(" · ")
    },
    trailing = { r, c ->
        val a = r.fields.long("amount") ?: 0
        val cur = c.accountCurrency(r.fields.str("accountId"))
        when (r.fields.str("kind")) { "INCOME" -> Money.format(a, cur) to GreenC; "TRANSFER" -> Money.format(a, cur) to null; else -> Money.format(-a, cur) to RedC }
    },
    sort = { l, _ -> l.sortedWith(compareBy({ it.fields.bool("active") == false }, { it.fields.str("title")?.lowercase() })) },
    aliasFrom = "title",
    prepare = { m, old, _ ->
        if (m.str("kind") != "TRANSFER") m["toAccountId"] = JsonNull else m["categoryId"] = JsonNull
        if (m.str("recurrence") == "NONE") m["endType"] = p("NEVER")
        if (old != null && old.fields.long("amount") != m.long("amount")) m["expression"] = p("")
    },
    validate = { m, _ ->
        when {
            m.str("accountId") == null -> "Vyber účet"
            m.str("kind") == "TRANSFER" && (m.str("toAccountId") == null || m.str("toAccountId") == m.str("accountId")) -> "Vyber jiný cílový účet"
            m.str("endType") == "DATE" && m.long("endDate") == null -> "Vyplň poslední termín"
            m.str("endType") == "COUNT" && m.long("endCount") == null -> "Vyplň počet opakování"
            else -> null
        }
    },
    onDelete = { c, r ->
        c.store.patch("transactions", { it.fields.refIs("plannedId", r.uid) }) { this["plannedId"] = JsonNull; this["occurrenceDate"] = JsonNull }
        for (t in listOf("planned_sub_items", "planned_exceptions", "planned_price_changes")) c.store.deleteWhere(t) { it.fields.refIs("plannedId", r.uid) }
        // navázané plány poběží samostatně (aplikace jim navíc přepočítá začátek; web jen zruší vazbu)
        c.store.patch("planned", { it.fields.refIs("followsPlanId", r.uid) }) { this["followsPlanId"] = JsonNull; this["followDays"] = p(0) }
    },
    deleteWarning = { _, _ -> "Potvrzené pohyby zůstanou, jen ztratí vazbu na plán." },
)

// ---------- cíle a poznámky ----------

val GoalsSpec = Spec(
    collection = "goals", title = "Cíle", singular = "Cíl",
    fields = listOf(
        F.Text("name", "Název", required = true),
        F.Money("target", "Cílová částka", { v, _ -> v["currency"]?.takeIf { it.length == 3 } ?: "CZK" }),
        F.Currency("currency", "Měna"),
        F.Ref("accountId", "Spořicí účet", { c, v -> c.accountOptions(v["accountId"]) }, noneLabel = "Žádný (zadávám ručně)"),
        F.Money("saved", "Naspořeno", { v, _ -> v["currency"]?.takeIf { it.length == 3 } ?: "CZK" }, visible = { it["accountId"] == null }),
        F.Day("targetDate", "Do kdy", nullable = true),
        F.Colour("color", "Barva"),
        F.Text("note", "Poznámka", multiline = true),
        F.Bool("archived", "Archivovaný"),
    ),
    defaults = { c -> mapOf("name" to p(""), "target" to p(0), "currency" to p(c.defaultCurrency()), "accountId" to p(null), "saved" to p(0),
        "targetDate" to p(null), "color" to p(PALETTE[9]), "note" to p(""), "archived" to p(false), "sortOrder" to p(c.nextSort("goals")), "createdAt" to p(nowMs())) },
    label = { r, _ -> r.fields.str("name") ?: "?" },
    sub = { r, c -> listOfNotNull(c.fin.accountByUid[r.fields.str("accountId")]?.name, r.fields.long("targetDate")?.let { "do ${formatEpochDay(it)}" }).joinToString(" · ") },
    trailing = { r, c ->
        val cur = r.fields.str("currency") ?: "CZK"
        val saved = r.fields.str("accountId")?.let { c.fin.balances[it] } ?: r.fields.long("saved") ?: 0
        "${Money.format(saved, cur)} / ${Money.format(r.fields.long("target") ?: 0, cur)}" to null
    },
    dot = { it.fields.long("color")?.toInt() },
    sort = { l, _ -> l.sortedWith(compareBy({ it.fields.bool("archived") == true }, { it.fields.long("sortOrder") ?: 0 })) },
)

val NotesSpec = Spec(
    collection = "notes", title = "Poznámky", singular = "Poznámka",
    fields = listOf(F.Text("title", "Název"), F.Text("content", "Text", multiline = true), F.Bool("pinned", "Připnout")),
    defaults = { _ -> mapOf("title" to p(""), "content" to p(""), "pinned" to p(false), "createdAt" to p(nowMs()), "updatedAt" to p(nowMs())) },
    label = { r, _ -> r.fields.str("title")?.ifBlank { null } ?: r.fields.str("content")?.lineSequence()?.firstOrNull()?.take(60) ?: "Poznámka" },
    sub = { r, _ -> "upraveno ${formatDate(r.fields.long("updatedAt") ?: 0)}" + (if (r.fields.bool("pinned") == true) " · připnuto" else "") },
    sort = { l, _ -> l.sortedWith(compareBy({ it.fields.bool("pinned") != true }, { -(it.fields.long("updatedAt") ?: 0) })) },
    prepare = { m, _, _ -> m["updatedAt"] = p(nowMs()) },
)

// ---------- sdílená nastavení ----------

val SettingsSpec = Spec(
    collection = "shared", title = "Nastavení (společné pro všechna zařízení)", singular = "Nastavení",
    fields = listOf(
        F.Currency("defaultCurrency", "Výchozí měna"),
        F.Choice("decimalMode", "Desetinný oddělovač", listOf("SYSTEM" to "Podle systému", "COMMA" to "Čárka", "DOT" to "Tečka")),
        F.Text("budgetStartDay", "Rozpočet začíná dnem (1–31)"),
        F.Text("reminderDays", "Upozornit na plán … dní předem"),
        F.Choice("accountGroup", "Seskupení účtů", listOf("TYPE" to "Podle typu", "CUSTOM" to "Vlastní skupiny", "BANK" to "Podle banky",
            "CURRENCY" to "Podle měny", "NONE" to "Neseskupovat")),
        F.Choice("accountSort", "Řazení účtů", listOf("CUSTOM" to "Vlastní pořadí", "NAME" to "Podle názvu", "BALANCE_DESC" to "Od největšího",
            "BALANCE_ASC" to "Od nejmenšího")),
        F.Bool("autoRates", "Stahovat kurzy automaticky", asText = true),
        F.Bool("ratesPer100", "Kurzy za 100 jednotek", asText = true),
        F.Bool("optimistic", "Optimistická předpověď", asText = true),
    ),
    defaults = { _ -> mapOf("defaultCurrency" to p("CZK"), "decimalMode" to p("SYSTEM"), "budgetStartDay" to p("1"), "reminderDays" to p("1"),
        "accountGroup" to p("TYPE"), "accountSort" to p("CUSTOM"), "autoRates" to p("true"), "ratesPer100" to p("false"), "optimistic" to p("false")) },
    label = { _, _ -> "Nastavení" },
    validate = { m, _ ->
        when {
            m.str("budgetStartDay")?.toIntOrNull()?.takeIf { it in 1..31 } == null -> "Den začátku rozpočtu musí být 1–31"
            m.str("reminderDays")?.toIntOrNull()?.takeIf { it >= 0 } == null -> "Počet dní upozornění musí být číslo"
            else -> null
        }
    },
)
