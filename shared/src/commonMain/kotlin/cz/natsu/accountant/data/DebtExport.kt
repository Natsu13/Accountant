package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import cz.natsu.accountant.num.dPlain
import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.*

/** Export dluhů do CSV (tabulka), JSON (data) nebo HTML (přehled k prohlížení / tisku). */
object DebtExport {
    enum class Format(val label: String, val ext: String, val mime: String) {
        HTML("HTML přehled", "html", "text/html"),
        CSV("CSV tabulka", "csv", "text/csv"),
        JSON("JSON data", "json", "application/json"),
    }

    data class Options(
        /** null = všichni. */
        val personId: Long? = null,
        val directions: Set<DebtDirection> = DebtDirection.entries.toSet(),
        val from: LocalDate? = null,
        val to: LocalDate? = null,
        val includeRepayments: Boolean = true,
        val includePaid: Boolean = true,
        val includeSubItems: Boolean = true,
        val includeNotes: Boolean = true,
        val includeArchived: Boolean = true,
        val csvDelimiter: Char = ';',
        val decimalComma: Boolean = true,
        /** Vlastní sloupce CSV; null = výchozí sada (podle [includeNotes] a [includeSubItems]). */
        val csvColumns: List<CsvColumn>? = null,
        /** Jen dluhy výletu: jeho název a položky ([TripDebts.members]); null = všechny. */
        val trip: Pair<String, Set<Long>>? = null,
    )

    /** Sloupec CSV: nadpis a šablona s poli ve složených závorkách, např. „{datum} {nazev}“. */
    @kotlinx.serialization.Serializable
    data class CsvColumn(val header: String, val template: String)

    /** Pole použitelná v šabloně sloupce: klíč → popis. */
    val CSV_FIELDS: List<Pair<String, String>> = listOf(
        "datum" to "Datum (11. 12. 2026)",
        "datum_iso" to "Datum ISO (2026-12-11)",
        "osoba" to "Jméno osoby",
        "osoba_id" to "ID osoby",
        "smer" to "Směr (dluží mi / dlužím)",
        "typ" to "dluh / splátka",
        "nazev" to "Název",
        "castka" to "Částka (číslo)",
        "castka_abs" to "Částka bez znaménka",
        "castka_text" to "Částka s měnou (1 250,00 Kč)",
        "mena" to "Měna",
        "zaplaceno" to "Zaplaceno (ano / ne)",
        "splatnost" to "Očekávaná splátka",
        "zbyva" to "Zbývá doplatit",
        "stitky" to "Štítky",
        "poznamka" to "Poznámka",
        "rozpis" to "Rozpis položek",
        "vyraz" to "Zadaný výpočet",
    )

    fun defaultCsvColumns(includeNotes: Boolean = true, includeSubItems: Boolean = true): List<CsvColumn> = buildList {
        add(CsvColumn("Datum", "{datum}")); add(CsvColumn("Osoba", "{osoba}")); add(CsvColumn("Směr", "{smer}"))
        add(CsvColumn("Typ", "{typ}")); add(CsvColumn("Název", "{nazev}")); add(CsvColumn("Částka", "{castka}"))
        add(CsvColumn("Měna", "{mena}")); add(CsvColumn("Zaplaceno", "{zaplaceno}"))
        add(CsvColumn("Očekávaná splátka", "{splatnost}")); add(CsvColumn("Zbývá", "{zbyva}")); add(CsvColumn("Štítky", "{stitky}"))
        if (includeNotes) add(CsvColumn("Poznámka", "{poznamka}"))
        if (includeSubItems) add(CsvColumn("Rozpis", "{rozpis}"))
    }

    private val FIELD = Regex("""\{([a-z_]+)\}""")

    /** Doplní pole do šablony; neznámé pole nechá, jak je. */
    fun fill(template: String, values: Map<String, String>): String =
        FIELD.replace(template) { m -> values[m.groupValues[1]] ?: m.value }

    /** Položky po filtru, seřazené podle osoby a data. */
    data class Data(
        val persons: List<Person>,
        val items: Map<Long, List<DebtItem>>,
        val sub: Map<Long, List<DebtSubItem>>,
        val all: List<DebtItem>,
        val options: Options,
        val today: LocalDate,
    ) {
        val count get() = items.values.sumOf { it.size }
    }

    private fun dateOf(ms: Long) = dateOfMillis(ms)
    private fun LocalDate.cz() = "$dayOfMonth. $monthValue. $year"

    fun prepare(
        persons: List<Person>, all: List<DebtItem>, sub: Map<Long, List<DebtSubItem>>, o: Options,
        today: LocalDate = todayDate(),
    ): Data {
        val ps = persons.filter { (o.personId == null || it.id == o.personId) && (o.includeArchived || !it.archived || it.id == o.personId) }
        val items = ps.associate { p ->
            p.id to all.filter { d ->
                d.personId == p.id && d.direction in o.directions && (o.trip == null || d.id in o.trip.second) &&
                    (o.includeRepayments || !d.isRepayment) && (o.includePaid || !d.paid) &&
                    dateOf(d.timestamp).let { (o.from == null || !it.isBefore(o.from)) && (o.to == null || !it.isAfter(o.to)) }
            }.sortedWith(compareBy({ it.direction }, { it.timestamp }, { it.id }))
        }.filterValues { it.isNotEmpty() }
        return Data(ps.filter { it.id in items }, items, sub, all, o, today)
    }

    fun suggestedName(d: Data, f: Format): String {
        val who = d.options.personId?.let { id -> d.persons.firstOrNull { it.id == id }?.alias } ?: "vsichni"
        val trip = d.options.trip?.let { stripDiacritics(it.first).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }?.takeIf { it.isNotEmpty() }?.let { "$it-" }.orEmpty()
        return "dluhy-$trip$who-${d.today}.${f.ext}"
    }

    fun render(d: Data, f: Format): String = when (f) {
        Format.CSV -> csv(d)
        Format.JSON -> json(d)
        Format.HTML -> html(d)
    }

    // ---------------- CSV ----------------

    private fun num(minor: Long, cur: String, comma: Boolean): String {
        val s = Money.fromMinor(minor, cur).dPlain()
        return if (comma) s.replace('.', ',') else s
    }

    fun csv(d: Data): String {
        val o = d.options
        val sep = o.csvDelimiter
        fun q(s: String) = if (s.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val cols = o.csvColumns?.takeIf { it.isNotEmpty() } ?: defaultCsvColumns(o.includeNotes, o.includeSubItems)
        val sb = StringBuilder("﻿") // BOM, ať Excel pozná UTF-8
        sb.append(cols.joinToString(sep.toString()) { q(it.header) }).append("\r\n")
        d.persons.forEach { p ->
            d.items[p.id].orEmpty().forEach { i ->
                val rem = if (i.isRepayment) null else DebtDue.remaining(i, d.all)
                val date = dateOf(i.timestamp)
                val v = mapOf(
                    "datum" to date.cz(), "datum_iso" to date.toString(),
                    "osoba" to p.name, "osoba_id" to p.alias,
                    "smer" to i.direction.label, "typ" to if (i.isRepayment) "splátka" else "dluh",
                    "nazev" to i.title,
                    "castka" to num(i.amount, i.currency, o.decimalComma),
                    "castka_abs" to num(kotlin.math.abs(i.amount), i.currency, o.decimalComma),
                    "castka_text" to Money.format(i.amount, i.currency, o.decimalComma),
                    "mena" to i.currency,
                    "zaplaceno" to if (i.isRepayment) "" else if (i.paid) "ano" else "ne",
                    "splatnost" to i.dueDate?.let { dateOfEpochDay(it).cz() }.orEmpty(),
                    "zbyva" to rem?.let { num(it, i.currency, o.decimalComma) }.orEmpty(),
                    "stitky" to Tags.parse(i.tags).joinToString(", "),
                    "poznamka" to if (o.includeNotes) i.note else "",
                    "rozpis" to if (!o.includeSubItems) "" else d.sub[i.id].orEmpty().joinToString(" | ") {
                        "${it.name} ${num(it.amount, i.currency, o.decimalComma)}"
                    },
                    "vyraz" to i.expression,
                )
                sb.append(cols.joinToString(sep.toString()) { q(fill(it.template, v)) }).append("\r\n")
            }
        }
        return sb.toString()
    }

    // ---------------- JSON ----------------

    private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun json(d: Data): String {
        val o = d.options
        // Přesné desetinné číslo (200.00), ne double
        @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
        fun dec(minor: Long, cur: String) = kotlinx.serialization.json.JsonUnquotedLiteral(Money.fromMinor(minor, cur).dPlain())
        val root = buildJsonObject {
            put("exported", d.today.toString())
            put("app", "Accountant")
            put("filter", buildJsonObject {
                put("directions", JsonArray(o.directions.map { JsonPrimitive(it.name) }))
                o.from?.let { put("from", it.toString()) }
                o.to?.let { put("to", it.toString()) }
                put("repayments", o.includeRepayments)
                put("paid", o.includePaid)
            })
            put("persons", buildJsonArray {
                d.persons.forEach { p ->
                    val list = d.items[p.id].orEmpty()
                    add(buildJsonObject {
                        put("name", p.name)
                        put("alias", p.alias)
                        if (o.includeNotes && p.note.isNotBlank()) put("note", p.note)
                        put("balance", JsonObject(list.groupBy { "${it.direction.name}/${it.currency}" }.mapValues { (k, l) ->
                            dec(l.sumOf { it.amount }, k.substringAfter('/'))
                        }))
                        put("items", buildJsonArray {
                            list.forEach { i ->
                                add(buildJsonObject {
                                    put("date", dateOf(i.timestamp).toString())
                                    put("direction", i.direction.name)
                                    put("type", if (i.isRepayment) "repayment" else "debt")
                                    put("title", i.title)
                                    put("amount", dec(i.amount, i.currency))
                                    put("currency", i.currency)
                                    if (!i.isRepayment) {
                                        put("paid", i.paid)
                                        put("remaining", dec(DebtDue.remaining(i, d.all), i.currency))
                                    }
                                    i.dueDate?.let { put("dueDate", dateOfEpochDay(it).toString()) }
                                    Tags.parse(i.tags).takeIf { it.isNotEmpty() }?.let { t -> put("tags", JsonArray(t.map { JsonPrimitive(it) })) }
                                    if (o.includeNotes && i.note.isNotBlank()) put("note", i.note)
                                    val sub = d.sub[i.id].orEmpty()
                                    if (o.includeSubItems && sub.isNotEmpty()) put("subItems", buildJsonArray {
                                        sub.forEach { s -> add(buildJsonObject { put("name", s.name); put("amount", dec(s.amount, i.currency)) }) }
                                    })
                                })
                            }
                        })
                    })
                }
            })
        }
        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    // ---------------- HTML ----------------

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun html(d: Data): String {
        val o = d.options
        fun money(minor: Long, cur: String) = esc(Money.format(minor, cur, o.decimalComma))
        fun sums(list: List<DebtItem>, pick: (DebtItem) -> Long?) = list.mapNotNull { i -> pick(i)?.let { i.currency to it } }
            .groupBy({ it.first }, { it.second }).map { (c, l) -> money(l.sum(), c) }.ifEmpty { listOf("0") }.joinToString(" + ")
        val period = listOfNotNull(o.from?.cz()?.let { "od $it" }, o.to?.cz()?.let { "do $it" })
            .joinToString(" ").ifEmpty { "celé období" }
        val sb = StringBuilder()
        sb.append("""<!DOCTYPE html>
<html lang="cs"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Dluhy – přehled ${d.today.cz()}</title>
<style>
:root{--bg:#f6f7fb;--card:#fff;--text:#1d2330;--muted:#6b7280;--line:#e5e7eb;--red:#c62828;--green:#2e7d32;--amber:#b45309;--redbg:#fdecec;--amberbg:#fff4dc;--accent:#3f51b5}
@media (prefers-color-scheme:dark){:root{--bg:#111318;--card:#1b1e26;--text:#e7e9ee;--muted:#9aa1ad;--line:#2b2f3a;--red:#ef7070;--green:#6fcf7b;--amber:#f3b14b;--redbg:#3a1d1f;--amberbg:#3a2f17;--accent:#8c9eff}}
*{box-sizing:border-box}body{margin:0;font:15px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;background:var(--bg);color:var(--text)}
main{max-width:980px;margin:0 auto;padding:24px 16px 48px}
h1{margin:0 0 4px;font-size:26px}.sub{color:var(--muted);margin-bottom:20px}
.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:18px;margin:16px 0;box-shadow:0 1px 2px rgba(0,0,0,.04)}
.card h2{margin:0 0 10px;font-size:20px;display:flex;align-items:center;gap:10px}
.dot{width:12px;height:12px;border-radius:50%;display:inline-block}
.chips{display:flex;flex-wrap:wrap;gap:8px;margin:6px 0 14px}
.chip{border:1px solid var(--line);border-radius:999px;padding:4px 12px;font-size:13px}
.chip b{font-weight:600}
.chip.red{color:var(--red);border-color:var(--red)}.chip.green{color:var(--green);border-color:var(--green)}.chip.amber{color:var(--amber);border-color:var(--amber)}
h3{font-size:14px;text-transform:uppercase;letter-spacing:.04em;color:var(--muted);margin:16px 0 6px}
table{width:100%;border-collapse:collapse}th,td{text-align:left;padding:7px 8px;border-bottom:1px solid var(--line);vertical-align:top}
th{font-size:12px;color:var(--muted);font-weight:600}td.num{text-align:right;white-space:nowrap;font-variant-numeric:tabular-nums;font-weight:600}
td.date{white-space:nowrap;color:var(--muted)}
.debt{color:var(--red)}.repay,.paid{color:var(--green)}
tr.overdue td{background:var(--redbg)}tr.today td{background:var(--amberbg)}
.tag{font-size:12px;padding:1px 8px;border-radius:999px;border:1px solid currentColor;margin-left:6px;white-space:nowrap}
.note{color:var(--muted);font-size:13px;white-space:pre-line}
ul.items{margin:4px 0 0;padding-left:18px;color:var(--muted);font-size:13px}
.total{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;font-weight:600;margin-top:20px}
footer{color:var(--muted);font-size:12px;margin-top:28px;text-align:center}
.controls{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:0 0 6px}
.controls input,.controls select{font:inherit;color:var(--text);background:var(--card);border:1px solid var(--line);border-radius:10px;padding:8px 10px}
.controls input{flex:1 1 220px;min-width:0}.controls select{flex:0 1 auto}
.controls button{font:inherit;border:0;background:none;color:var(--accent);cursor:pointer;padding:8px}
#count{color:var(--muted);font-size:13px;margin-bottom:8px}
.print-only{display:none}
@media print{body{background:#fff}.card{box-shadow:none;break-inside:avoid}.controls,#count{display:none}.print-only{display:block;color:var(--muted);margin-bottom:12px}}
@media (max-width:600px){th.hide,td.hide{display:none}main{padding:16px 10px 40px}.card{padding:12px}th,td{padding:6px 4px}td.date{white-space:normal;font-size:13px}td.num{font-size:14px}}
</style></head><body><main>
""")
        val who = o.personId?.let { id -> d.persons.firstOrNull { it.id == id }?.name }
        sb.append("<h1>Dluhy").append(listOfNotNull(o.trip?.first, who).joinToString("") { " – " + esc(it) }).append("</h1>\n")
        sb.append("<div class=\"sub\">Přehled k ${d.today.cz()} · $period · ${d.count} položek</div>\n")
        if (d.persons.isEmpty()) sb.append("<div class=\"card\">Žádné položky podle zvoleného filtru.</div>\n")
        else {
            // Hledání a filtry v prohlížeči (při tisku se schovají a vypíše se jen použitý filtr)
            val tags = Tags.parse(d.items.values.flatten().joinToString(",") { it.tags })
            fun opt(v: String, label: String) = "<option value=\"${esc(v)}\">${esc(label)}</option>"
            sb.append("<div class=\"controls\"><input id=\"q\" type=\"search\" placeholder=\"Hledat…\" title=\"Hledá v názvu, poznámce, štítcích, rozpisu, částce a datu\">")
            if (d.persons.size > 1) sb.append("<select id=\"fp\">").append(opt("", "Všichni"))
                .append(d.persons.joinToString("") { opt(it.id.toString(), it.name) }).append("</select>")
            if (o.directions.size > 1) sb.append("<select id=\"fd\">").append(opt("", "Oba směry"))
                .append(DebtDirection.entries.joinToString("") { opt(it.name, it.label) }).append("</select>")
            sb.append("<select id=\"ft\">").append(opt("", "Dluhy i splátky")).append(opt("debt", "Jen dluhy"))
            if (o.includeRepayments) sb.append(opt("repay", "Jen splátky"))
            sb.append("</select><select id=\"fs\">").append(opt("", "Jakýkoli stav")).append(opt("open", "Nezaplacené"))
                .append(opt("paid", "Zaplacené")).append(opt("late", "Po splatnosti / dnes")).append(opt("due", "S očekávanou splátkou"))
                .append("</select>")
            if (tags.isNotEmpty()) sb.append("<select id=\"fg\">").append(opt("", "Všechny štítky"))
                .append(tags.joinToString("") { opt(searchKey(it), "#$it") }).append("</select>")
            sb.append("<button id=\"reset\" type=\"button\">Zrušit filtr</button></div>\n")
            sb.append("<div id=\"count\"></div><div id=\"pf\" class=\"print-only\"></div>\n")
        }

        d.persons.forEach { p ->
            val list = d.items[p.id].orEmpty()
            sb.append("<section class=\"card\" data-p=\"${p.id}\"><h2><span class=\"dot\" style=\"background:#")
                .append((p.color and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()).append("\"></span>").append(esc(p.name))
                .append(" <span class=\"note\">@").append(esc(p.alias)).append("</span></h2>\n")
            if (o.includeNotes && p.note.isNotBlank()) sb.append("<div class=\"note\">").append(esc(p.note)).append("</div>\n")
            list.groupBy { it.direction }.forEach { (dir, l) ->
                val due = DebtDue.entries(l, d.all, d.today)
                val overdue = due.filter { it.state == DebtDue.State.OVERDUE }
                sb.append("<div class=\"grp\" data-d=\"${dir.name}\"><h3>").append(esc(dir.label)).append("</h3><div class=\"chips\">")
                sb.append("<span class=\"chip red\">Dluhy: <b>").append(sums(l) { it.amount.takeIf { a -> a > 0 } }).append("</b></span>")
                if (o.includeRepayments) sb.append("<span class=\"chip green\">Splátky: <b>")
                    .append(sums(l) { if (it.isRepayment) -it.amount else null }).append("</b></span>")
                sb.append("<span class=\"chip\">Zůstatek: <b>").append(sums(l) { it.amount }).append("</b></span>")
                if (overdue.isNotEmpty()) sb.append("<span class=\"chip red\">⚠ Po splatnosti: <b>${overdue.size}</b> (")
                    .append(overdue.groupBy { it.item.currency }.map { (c, e) -> money(e.sumOf { it.remaining }, c) }.joinToString(" + ")).append(")</span>")
                due.firstOrNull { it.state != DebtDue.State.OVERDUE }?.let { e ->
                    sb.append("<span class=\"chip amber\">Další splátka: <b>").append(esc(e.item.title)).append("</b> ")
                        .append(esc(DebtDue.label(e))).append("</span>")
                }
                sb.append("</div>\n<table><thead><tr><th>Datum</th><th>Položka</th><th class=\"hide\">Splatnost</th><th style=\"text-align:right\">Částka</th></tr></thead><tbody>\n")
                l.forEach { i ->
                    val e = DebtDue.entry(i, d.all, d.today)
                    val cls = when (e?.state) { DebtDue.State.OVERDUE -> " class=\"overdue\""; DebtDue.State.TODAY -> " class=\"today\""; else -> "" }
                    val st = when {
                        i.isRepayment -> "repay"
                        i.paid -> "paid"
                        e?.state == DebtDue.State.OVERDUE -> "overdue"
                        e?.state == DebtDue.State.TODAY -> "today"
                        e != null -> "due"
                        else -> "open"
                    }
                    val q = searchKey(listOf(i.title, if (o.includeNotes) i.note else "", i.tags,
                        d.sub[i.id].orEmpty().joinToString(" ") { it.name }, Money.format(kotlin.math.abs(i.amount), i.currency, o.decimalComma),
                        Money.fromMinor(kotlin.math.abs(i.amount), i.currency).dPlain(), dateOf(i.timestamp).cz()).joinToString(" "))
                    sb.append("<tr$cls data-t=\"${if (i.isRepayment) "repay" else "debt"}\" data-s=\"$st\" data-g=\"")
                        .append(esc(Tags.parse(i.tags).joinToString(",") { searchKey(it) })).append("\" data-q=\"").append(esc(q))
                        .append("\" data-a=\"").append(Money.fromMinor(i.amount, i.currency).dPlain()).append("\" data-c=\"")
                        .append(esc(i.currency)).append("\"><td class=\"date\">").append(dateOf(i.timestamp).cz()).append("</td><td>").append(esc(i.title))
                    when {
                        i.isRepayment -> sb.append("<span class=\"tag repay\">splátka</span>")
                        i.paid -> sb.append("<span class=\"tag paid\">✓ zaplaceno</span>")
                        e?.state == DebtDue.State.OVERDUE -> sb.append("<span class=\"tag debt\">").append(esc(DebtDue.label(e))).append("</span>")
                        e?.state == DebtDue.State.TODAY -> sb.append("<span class=\"tag\" style=\"color:var(--amber)\">splatné dnes</span>")
                    }
                    Tags.parse(i.tags).forEach { t -> sb.append("<span class=\"tag\" style=\"color:var(--accent)\">#").append(esc(t)).append("</span>") }
                    if (o.includeNotes && i.note.isNotBlank()) sb.append("<div class=\"note\">").append(esc(i.note)).append("</div>")
                    val sub = d.sub[i.id].orEmpty()
                    if (o.includeSubItems && sub.isNotEmpty()) {
                        sb.append("<ul class=\"items\">")
                        sub.forEach { s -> sb.append("<li>").append(esc(s.name)).append(" – ").append(money(s.amount, i.currency)).append("</li>") }
                        sb.append("</ul>")
                    }
                    sb.append("</td><td class=\"date hide\">").append(i.dueDate?.let { dateOfEpochDay(it).cz() } ?: "")
                    sb.append("</td><td class=\"num ").append(if (i.isRepayment || i.paid) "repay" else "debt").append("\">")
                        .append(if (i.amount > 0) "+" else "").append(money(i.amount, i.currency)).append("</td></tr>\n")
                }
                sb.append("</tbody></table></div>\n")
            }
            sb.append("</section>\n")
        }
        if (d.persons.size > 1) {
            val all = d.items.values.flatten()
            sb.append("<div class=\"card total\">")
            DebtDirection.entries.filter { it in o.directions }.forEach { dir ->
                sb.append("<span>").append(esc(dir.label)).append(" celkem: ").append(sums(all.filter { it.direction == dir }) { it.amount }).append("</span>")
            }
            sb.append("</div>\n")
        }
        sb.append("<footer>Vytvořeno v aplikaci Accountant · ${d.today.cz()}</footer>\n</main>\n")
        if (d.persons.isNotEmpty()) sb.append("<script>\n").append(FILTER_JS.replace("COMMA", o.decimalComma.toString())).append("</script>\n")
        sb.append("</body></html>\n")
        return sb.toString()
    }

    /** Text pro hledání: malá písmena bez diakritiky (stejně jako v aplikaci). */
    private fun searchKey(s: String): String =
        stripDiacritics(s).lowercase()

    /** Filtrování v HTML: skryje řádky, prázdné skupiny a osoby; vypíše počet, součet a (pro tisk) použitý filtr. */
    private val FILTER_JS = """
(function(){
function n(s){return (s||'').normalize('NFD').replace(/[̀-ͯ]/g,'').toLowerCase();}
function el(id){return document.getElementById(id);}
var ids=['q','fp','fd','ft','fs','fg'];
var labels={fp:'Osoba',fd:'Směr',ft:'Typ',fs:'Stav',fg:'Štítek'};
var total=document.querySelectorAll('tr[data-t]').length;
var comma=COMMA;
function fmt(v,c){var s=Math.abs(v).toFixed(2).split('.');s[0]=s[0].replace(/\B(?=(\d{3})+(?!\d))/g,' ');
 return (v<0?'-':'')+s[0]+(comma?',':'.')+s[1]+' '+(c=='CZK'?'Kč':c);}
function val(id){var e=el(id);return e?e.value:'';}
function run(){
 var q=n(el('q').value).split(/\s+/).filter(Boolean);
 var p=val('fp'),d=val('fd'),t=val('ft'),s=val('fs'),g=val('fg');
 var shown=0,sum={};
 document.querySelectorAll('section[data-p]').forEach(function(sec){
  var secVis=0;
  sec.querySelectorAll('.grp').forEach(function(grp){
   var grpVis=0;
   grp.querySelectorAll('tr[data-t]').forEach(function(r){
    var st=r.dataset.s;
    var ok=(!p||sec.dataset.p==p)&&(!d||grp.dataset.d==d)&&(!t||r.dataset.t==t)
     &&(!s||(s=='open'&&(st=='open'||st=='overdue'||st=='today'||st=='due'))||(s=='paid'&&st=='paid')
       ||(s=='late'&&(st=='overdue'||st=='today'))||(s=='due'&&(st=='overdue'||st=='today'||st=='due')))
     &&(!g||(','+r.dataset.g+',').indexOf(','+g+',')>=0)
     &&q.every(function(w){return r.dataset.q.indexOf(w.replace(/^#/,''))>=0;});
    r.style.display=ok?'':'none';
    if(ok){grpVis++;shown++;sum[r.dataset.c]=(sum[r.dataset.c]||0)+parseFloat(r.dataset.a);}
   });
   grp.style.display=grpVis?'':'none';secVis+=grpVis;
  });
  sec.style.display=secVis?'':'none';
 });
 var parts=[];var raw=el('q').value.trim();if(raw)parts.push('hledání „'+raw+'“');
 ['fp','fd','ft','fs','fg'].forEach(function(id){var e=el(id);if(e&&e.value)parts.push(labels[id]+': '+e.options[e.selectedIndex].text);});
 var sums=Object.keys(sum).map(function(c){return fmt(sum[c],c);}).join(' + ');
 var info=shown+' z '+total+' položek'+(sums?' · součet '+sums:'');
 el('count').textContent=parts.length?'Zobrazeno '+info:'';
 el('pf').textContent=parts.length?'Filtr: '+parts.join(' · ')+' · '+info:'';
 el('reset').style.display=parts.length?'':'none';
}
ids.forEach(function(id){var e=el(id);if(e){e.addEventListener('input',run);e.addEventListener('change',run);}});
el('reset').addEventListener('click',function(){ids.forEach(function(id){var e=el(id);if(e)e.value='';});run();});
run();
})();
"""
}
