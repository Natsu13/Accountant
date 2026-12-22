package cz.natsu.accountant.data

import cz.natsu.accountant.time.*

/** Položka účtenky se zárukou. [until] = poslední den záruky, [daysLeft] záporné = prošlá. */
data class Warranty(val item: TransactionItem, val tx: Transaction, val until: LocalDate, val daysLeft: Long) {
    val active get() = daysLeft >= 0
    val soon get() = active && daysLeft <= Warranties.NOTIFY_DAYS
    /** Klíč upozornění; položky se při uložení pohybu zakládají znovu, proto ne podle id. */
    val key get() = "warranty:${tx.alias}:${Aliases.slug(item.name)}:${until.toEpochDay()}"
}

/** Záruky zboží: hlídají se u položek účtenek, konec se počítá od data nákupu. */
object Warranties {
    /** Kolik dní před koncem se upozorní. */
    const val NOTIFY_DAYS = 30L
    const val MAX_MONTHS = 600
    /** Nabídka délek v měsících; 24 = běžná zákonná lhůta. */
    val PRESETS = listOf(12, 24, 36, 60)

    fun until(timestamp: Long, months: Int): LocalDate = dateOfMillis(timestamp).plusMonths(months.toLong())

    /** Platné od nejbližšího konce, za nimi prošlé od naposledy skončené. */
    fun list(items: List<TransactionItem>, transactions: List<Transaction>, today: LocalDate): List<Warranty> {
        val txById = transactions.associateBy { it.id }
        val day = today.toEpochDay()
        val (active, expired) = items.mapNotNull { i ->
            val months = i.warrantyMonths?.takeIf { it > 0 } ?: return@mapNotNull null
            val tx = txById[i.transactionId] ?: return@mapNotNull null
            val until = until(tx.timestamp, months)
            Warranty(i, tx, until, until.toEpochDay() - day)
        }.partition { it.active }
        return active.sortedBy { it.daysLeft } + expired.sortedByDescending { it.daysLeft }
    }

    /** „2 roky“, „18 měsíců“. */
    fun length(months: Int): String = if (months % 12 == 0) years(months / 12) else months(months)

    /** „končí dnes“, „zbývá 12 dní“, „zbývá 1 rok a 3 měsíce“, „skončila“. */
    fun left(w: Warranty, today: LocalDate): String {
        if (!w.active) return "skončila"
        if (w.daysLeft == 0L) return "končí dnes"
        var m = 0
        while (today.plusMonths(m + 1L).toEpochDay() <= w.until.toEpochDay()) m++
        if (m < 2) return "${verb(w.daysLeft)} ${plural(w.daysLeft, "den", "dny", "dní")}"
        val y = m / 12
        val parts = listOfNotNull(if (y > 0) years(y) else null, if (m % 12 > 0) months(m % 12) else null)
        return verb((if (y > 0) y else m).toLong()) + " " + parts.joinToString(" a ")
    }

    private fun verb(n: Long) = if (n in 2..4) "zbývají" else "zbývá"
    private fun years(n: Int) = plural(n.toLong(), "rok", "roky", "let")
    private fun months(n: Int) = plural(n.toLong(), "měsíc", "měsíce", "měsíců")
    private fun plural(n: Long, one: String, few: String, many: String) = "$n " + when (n) { 1L -> one; in 2L..4L -> few; else -> many }
}
