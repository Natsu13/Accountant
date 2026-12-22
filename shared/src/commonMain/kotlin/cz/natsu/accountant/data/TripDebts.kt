package cz.natsu.accountant.data

import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.text.stripDiacritics
import cz.natsu.accountant.time.*

/** Položka výletu u jedné osoby v měně výletu; null = chybí kurz. [remaining] jen u dluhu. */
data class TripDebtRow(val item: DebtItem, val amount: Long?, val remaining: Long?)

/** Dluhy výletu jedné osoby v jednom směru, v měně výletu. Směry se nikdy nesčítají dohromady. */
data class TripDebtGroup(
    val person: Person,
    val direction: DebtDirection,
    /** Dluhy a splátky od nejstaršího. */
    val rows: List<TripDebtRow>,
    val owed: Long,
    /** Kolik zbývá doplatit; záporné = přeplaceno. Dluh označený jako zaplacený už nic nezbývá. */
    val remaining: Long,
) {
    val returned: Long get() = owed - remaining
}

class TripDebts(
    val groups: List<TripDebtGroup>,
    /** Dluhy v termínu, které k výletu nepatří – nabídka k přidání. */
    val candidates: List<DebtItem>,
    val missingRates: Int,
    /** Příjmy výletu od lidí (splátky) – útratu už snížily, do vlastní útraty se nesmí započítat podruhé. */
    val repaidIncome: Long,
) {
    val owedToMe: Long get() = groups.filter { it.direction == DebtDirection.OWED_TO_ME }.sumOf { it.owed }
    val remainingToMe: Long get() = groups.filter { it.direction == DebtDirection.OWED_TO_ME }.sumOf { it.remaining.coerceAtLeast(0) }
    fun of(personId: Long) = groups.filter { it.person.id == personId }

    companion object {
        /**
         * Položky výletu: dluhy s jeho štítkem nebo z rozpočítané účtenky jeho pohybu, splátky těchto dluhů
         * a splátky bez vazby se štítkem výletu.
         */
        fun members(t: Trip, fin: FinanceState): List<DebtItem> {
            val sources = fin.transactions.filter { it.kind == TxKind.EXPENSE && Tags.has(it.tags, t.tag) }.mapTo(HashSet()) { Repayments.itemsSource(it) }
            val debts = fin.debtItems.filter { !it.isRepayment && (Tags.has(it.tags, t.tag) || it.source in sources) }
            val ids = debts.mapTo(HashSet()) { it.id }
            return debts + fin.debtItems.filter { it.isRepayment && if (it.relatedItemId != null) it.relatedItemId in ids else Tags.has(it.tags, t.tag) }
        }

        fun build(t: Trip, fin: FinanceState, rates: RateProvider): TripDebts {
            var missing = 0
            val members = members(t, fin)
            val groups = members.groupBy { it.personId to it.direction }.mapNotNull { (key, list) ->
                val person = fin.personById[key.first] ?: return@mapNotNull null
                var owed = 0L
                var remaining = 0L
                val rows = list.sortedWith(compareBy({ it.timestamp }, { it.id })).map { d ->
                    val v = Trips.toTrip(t, d.amount, d.currency, rates)
                    if (v == null) { missing++; return@map TripDebtRow(d, null, null) }
                    if (d.isRepayment) {
                        if (d.relatedItemId == null) remaining += v
                        return@map TripDebtRow(d, v, null)
                    }
                    // Splátka ve stejné měně se odečte před převodem, ať nevznikne zbytek ze zaokrouhlení; v jiné měně až po něm
                    val left = if (d.paid) 0L else (Trips.toTrip(t, DebtDue.remaining(d, fin.debtItems), d.currency, rates) ?: 0) +
                        list.filter { it.relatedItemId == d.id && it.isRepayment && it.currency != d.currency }.sumOf { Trips.toTrip(t, it.amount, it.currency, rates) ?: 0 }
                    owed += v
                    remaining += left
                    TripDebtRow(d, v, left)
                }
                TripDebtGroup(person, key.second, rows, owed, remaining)
            }.sortedWith(compareBy<TripDebtGroup> { it.direction }.thenByDescending { it.remaining }.thenBy { it.person.name })
            val ids = members.mapTo(HashSet()) { it.id }
            val txSources = fin.transactions.mapTo(HashSet()) { Repayments.itemsSource(it) }
            val s = t.startDay
            val e = t.endDay
            return TripDebts(
                groups,
                if (s == null || e == null) emptyList() else fin.debtItems.filter {
                    // Dluh z účtenky jde s jejím pohybem, podíl na předplatném k výletu nepatří
                    !it.isRepayment && it.id !in ids && it.source !in txSources && it.source?.startsWith("plan:") != true &&
                        dateOfMillis(it.timestamp).toEpochDay() in s..e
                }.sortedByDescending { it.timestamp },
                missing,
                fin.transactions.filter { it.kind == TxKind.INCOME && it.personId != null && Tags.has(it.tags, t.tag) }
                    .sumOf { Trips.toTrip(t, it.amount, fin.currencyOf(it), rates) ?: 0 },
            )
        }

        /** Výlet, ke kterému štítky patří (první z [trips]). */
        fun tripOf(trips: List<Trip>, tags: String): Trip? = trips.firstOrNull { Tags.has(tags, it.tag) }

        /** Štítky po výběru výletu: štítky ostatních výletů zmizí, vlastní štítky zůstanou. */
        fun withTrip(trips: List<Trip>, tags: String, trip: Trip?): String =
            Tags.join(Tags.parse(tags).filter { x -> trips.none { it.tag.equals(x, ignoreCase = true) } } + listOfNotNull(trip?.tag))
    }
}

/** Vyúčtování výletu pro jednoho člověka: jen jeho položky, bez rozpočtu a ostatních výdajů. */
object TripSettlement {
    data class Options(
        val includeSubItems: Boolean = true,
        /** Poznámky u dluhů bývají soukromé, proto jen na přání. */
        val includeNotes: Boolean = false,
        val decimalComma: Boolean = true,
        /** Účet pro zaplacení a QR obrázek (data URI); prázdné = bez platby. */
        val account: String = "",
        val qrImage: String = "",
    )

    fun fileName(t: Trip, person: Person, ext: String, today: LocalDate = todayDate()): String {
        fun s(x: String) = stripDiacritics(x).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "vylet" }
        return "vyuctovani-${s(t.name)}-${s(person.name)}-$today.$ext"
    }

    /** QR platba na zbytek dluhu v měně účtu; null = není co platit, účet nemá IBAN nebo chybí kurz. */
    fun qrText(t: Trip, d: TripDebts, person: Person, account: Account, info: PaymentAccounts.Info, rates: RateProvider): String? {
        val left = d.of(person.id).firstOrNull { it.direction == DebtDirection.OWED_TO_ME }?.remaining ?: return null
        val v = Trips.toCur(left, t.currency, account.currency, rates) ?: return null
        if (v <= 0 || info.iban.isBlank()) return null
        return Spayd.build(info.iban, info.swift, v, account.currency, message = "${t.name} - ${person.name}")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun LocalDate.cz() = "$dayOfMonth. $monthValue. $year"

    fun html(t: Trip, d: TripDebts, person: Person, sub: Map<Long, List<DebtSubItem>>, rates: RateProvider, o: Options, today: LocalDate = todayDate()): String {
        val groups = d.of(person.id)
        fun m(v: Long, c: String = t.currency) = esc(Money.format(v, c, o.decimalComma))
        fun local(v: Long) = Trips.toLocal(t, v, rates)?.let { " <span class=\"muted\">≈ ${m(it, t.local!!)}</span>" }.orEmpty()
        val sb = StringBuilder("""<!DOCTYPE html>
<html lang="cs"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Vyúčtování – ${esc(t.name)} – ${esc(person.name)}</title>
<style>
*{box-sizing:border-box}body{margin:0;font:15px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;background:#fff;color:#1d2330}
main{max-width:760px;margin:0 auto;padding:28px 20px 40px}h1{margin:0 0 2px;font-size:26px}h2{font-size:17px;margin:26px 0 6px}
.muted{color:#6b7280;font-weight:400}.left{border:1px solid #d5d8e0;border-radius:12px;padding:14px 16px;margin-top:18px}
.left b{font-size:24px}.left.ok b{color:#2e7d32}table{width:100%;border-collapse:collapse}
th,td{text-align:left;padding:7px 6px;border-bottom:1px solid #e5e7eb;vertical-align:top}th{font-size:12px;color:#6b7280}
.n{text-align:right;white-space:nowrap}.date{white-space:nowrap;color:#6b7280}.rep{color:#2e7d32}tr{break-inside:avoid}
ul{margin:3px 0 0;padding-left:18px;color:#6b7280;font-size:13px}.note{color:#6b7280;font-size:13px;white-space:pre-line}
tfoot td{font-weight:600;border-bottom:0}.pay{display:flex;gap:18px;align-items:center;margin-top:18px;break-inside:avoid}.pay img{width:170px;height:170px}
footer{color:#6b7280;font-size:12px;margin-top:28px}
</style></head><body><main>
""")
        sb.append("<h1>Vyúčtování – ${esc(t.name)}</h1>\n<div class=\"muted\">${esc(person.name)}")
        val s = t.startDay
        val e = t.endDay
        if (s != null && e != null) sb.append(" · ${dateOfEpochDay(s).cz()} – ${dateOfEpochDay(e).cz()}")
        sb.append(" · stav k ${today.cz()}</div>\n")
        if (groups.isEmpty()) sb.append("<p>Žádné položky.</p>\n")
        for (g in groups) {
            val toMe = g.direction == DebtDirection.OWED_TO_ME
            val head = when {
                g.remaining == 0L -> "Vyrovnáno"
                g.remaining < 0 -> "Přeplaceno"
                toMe -> "Zbývá doplatit"
                else -> "Zbývá ti vrátit"
            }
            val abs = kotlin.math.abs(g.remaining)
            sb.append("<div class=\"left${if (g.remaining <= 0) " ok" else ""}\">$head")
            if (abs != 0L) sb.append("<br><b>${m(abs)}</b>${local(abs)}")
            sb.append("</div>\n")
            sb.append("<h2>${if (toMe) "Zaplaceno za tebe" else "Zaplatil(a) jsi za mě"}</h2>\n")
            sb.append("<table><thead><tr><th>Datum</th><th>Položka</th><th class=\"n\">Částka</th></tr></thead><tbody>\n")
            for (r in g.rows) {
                val i = r.item
                sb.append("<tr><td class=\"date\">${dateOfMillis(i.timestamp).cz()}</td><td${if (i.isRepayment) " class=\"rep\"" else ""}>${esc(i.title)}")
                if (!i.isRepayment && r.remaining == 0L) sb.append(" <span class=\"rep\">✓ zaplaceno</span>")
                val list = sub[i.id].orEmpty()
                if (o.includeSubItems && list.isNotEmpty())
                    sb.append("<ul>").append(list.joinToString("") { "<li>${esc(it.name)} – ${m(it.amount, i.currency)}</li>" }).append("</ul>")
                if (o.includeNotes && i.note.isNotBlank()) sb.append("<div class=\"note\">${esc(i.note)}</div>")
                sb.append("</td><td class=\"n${if (i.isRepayment) " rep" else ""}\">${m(i.amount, i.currency)}")
                if (i.currency != t.currency) sb.append("<br><span class=\"muted\">${r.amount?.let { "≈ " + m(it) } ?: "chybí kurz"}</span>")
                sb.append("</td></tr>\n")
            }
            sb.append("</tbody><tfoot><tr><td></td><td>Celkem</td><td class=\"n\">${m(g.owed)}</td></tr>")
            if (g.returned != 0L) sb.append("<tr><td></td><td>Už zaplaceno</td><td class=\"n rep\">${m(g.returned)}</td></tr>")
            sb.append("</tfoot></table>\n")
        }
        val foreign = groups.flatMap { g -> g.rows.map { it.item.currency } }.distinct().filter { it != t.currency }
        val lines = foreign.mapNotNull { c ->
            val unit = Currencies.rateUnit(c, true)
            Trips.toTrip(t, Money.toMinor(cz.natsu.accountant.num.decimal(unit.toLong()), c), c, rates)
                ?.let { "$unit $c = ${m(it)}" + if (c == t.local && t.localRate != null) " (skutečný kurz)" else " (ČNB)" }
        }
        if (lines.isNotEmpty()) sb.append("<p class=\"muted\">Přepočet: ${lines.joinToString(", ")}</p>\n")
        if (o.qrImage.isNotEmpty()) sb.append("<div class=\"pay\"><img src=\"${esc(o.qrImage)}\" alt=\"QR platba\"><div><b>QR platba</b><br>Naskenuj v bankovní aplikaci.<br><span class=\"muted\">${esc(o.account)}</span></div></div>\n")
        else if (o.account.isNotEmpty()) sb.append("<p>Účet: ${esc(o.account)}</p>\n")
        return sb.append("<footer>Vytvořeno v aplikaci Accountant</footer>\n</main></body></html>\n").toString()
    }
}
