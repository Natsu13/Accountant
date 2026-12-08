package cz.natsu.accountant.data

import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.Value
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

/** Nabídka pro vložení do poznámky: [token] („@fio“, „$vse“), popis a skupina pro seznam. */
data class RefOption(val token: String, val label: String, val section: String)

/** Stejné ID bez ohledu na velikost písmen a diakritiku („@Hotovost“ = „@hotovost“). */
internal fun sameAlias(a: String, b: String) = a.equals(b, ignoreCase = true) || Aliases.slug(a) == Aliases.slug(b)

/**
 * Součty účtů pro poznámky – `$` + název:
 * `$` / `$prehled` účty v přehledu, `$vse` všechny aktivní, `$eur` účty v té měně (v té měně),
 * `$<skupina>` / `$<typ účtu>` podle vlastní skupiny nebo typu, `$prijmy` / `$vydaje` tento měsíc (účty v přehledu).
 * Částky ve výchozí měně (kromě `$měna`). null = neznámá skupina.
 */
fun FinanceState.resolveGroup(key: String, rates: RateProvider, defaultCurrency: String, today: LocalDate = LocalDate.now()): Value? {
    val k = Aliases.slug(key.removePrefix("$")).let { if (key.removePrefix("$").isBlank()) "" else it }
    val active = accounts.filter { !it.archived }
    val overview = active.filter { it.inOverview }
    fun sum(list: List<Account>, cur: String): Value {
        var s = BigDecimal.ZERO
        list.forEach { a -> s = s.add(convert(Money.fromMinor(balance(a.id), a.currency), a.currency, cur, rates)) }
        return Value(s, cur)
    }
    fun flow(kind: TxKind): Value {
        val ids = overview.map { it.id }.toSet()
        val zone = ZoneId.systemDefault()
        val from = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var s = BigDecimal.ZERO
        transactions.filter { it.kind == kind && it.accountId in ids && it.timestamp in from until to }.forEach { t ->
            val cur = currencyOf(t)
            s = s.add(convert(Money.fromMinor(t.amount, cur), cur, defaultCurrency, rates))
        }
        return Value(s, defaultCurrency)
    }
    return when (k) {
        "", "prehled" -> sum(overview, defaultCurrency)
        "vse" -> sum(active, defaultCurrency)
        "prijmy" -> flow(TxKind.INCOME)
        "vydaje" -> flow(TxKind.EXPENSE)
        else -> {
            val byCurrency = active.filter { it.currency.equals(k, ignoreCase = true) }
            if (k.length == 3 && byCurrency.isNotEmpty()) return sum(byCurrency, byCurrency.first().currency)
            val byGroup = active.filter { a ->
                (a.groupName.isNotBlank() && Aliases.slug(a.groupName) == k) || typeById[a.typeId]?.let { Aliases.slug(it.name) == k } == true
            }
            if (byGroup.isNotEmpty()) sum(byGroup, defaultCurrency) else null
        }
    }
}

/** Všechna ID a skupiny, které jde v poznámce použít (pro výběr po klepnutí na @ / $). */
fun FinanceState.refOptions(): List<RefOption> = buildList {
    accounts.filter { !it.archived }.forEach { add(RefOption("@" + it.alias, "${it.name} – zůstatek", "Účty")) }
    persons.filter { !it.archived }.forEach { add(RefOption("@" + it.alias, "${it.name} – dluh (+ dluží mně)", "Lidé")) }
    planned.filter { it.active && it.alias.isNotBlank() }.sortedBy { it.kind != TxKind.INCOME }.forEach {
        val what = if (it.kind == TxKind.INCOME) "příjem" else "platba"
        add(RefOption("@" + it.alias, "${it.title} – $what" + if (it.useFormula) " (vzorec, nejbližší termín)" else "", "Plánované"))
    }
    add(RefOption("$", "Součet účtů v přehledu", "Součty účtů"))
    add(RefOption("\$vse", "Součet všech aktivních účtů", "Součty účtů"))
    add(RefOption("\$prijmy", "Příjmy tento měsíc (účty v přehledu)", "Součty účtů"))
    add(RefOption("\$vydaje", "Výdaje tento měsíc (účty v přehledu)", "Součty účtů"))
    val active = accounts.filter { !it.archived }
    active.map { it.currency }.distinct().sorted().forEach { c -> add(RefOption("$" + c.lowercase(), "Účty v $c (v $c)", "Součty účtů")) }
    active.map { it.groupName }.filter { it.isNotBlank() }.distinct().forEach { g -> add(RefOption("$" + Aliases.slug(g), "Skupina „$g“", "Součty účtů")) }
    active.mapNotNull { typeById[it.typeId]?.name }.distinct().forEach { t -> add(RefOption("$" + Aliases.slug(t), "Typ účtu „$t“", "Součty účtů")) }
}.distinctBy { it.token.lowercase() }

/** Podobná ID k neznámému [alias] (pro chybovou hlášku „myslíš…?“). */
fun FinanceState.refHint(alias: String): String? {
    val q = Aliases.slug(alias.removePrefix("$"))
    val opts = refOptions().filter { (it.token.startsWith("$")) == alias.startsWith("$") }
    val hits = opts.filter { o ->
        val t = Aliases.slug(o.token.drop(1)); t.contains(q) || q.contains(t) && t.length >= 3
    }.take(3)
    return hits.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.token }
}
