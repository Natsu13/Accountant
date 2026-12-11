package cz.natsu.accountant.data

import cz.natsu.accountant.money.Money

/** Texty historie dluhů (stejné v aplikaci i na webu). */
class DebtLog(private val decimalComma: Boolean) {
    private fun fmt(minor: Long, currency: String) = Money.format(minor, currency, decimalComma)

    fun describe(i: DebtItem, sub: List<DebtSubItem>): String = buildList {
        add(fmt(i.amount, i.currency))
        if (sub.isNotEmpty()) add("rozpis: " + sub.joinToString { "${it.name} ${fmt(it.amount, i.currency)}" })
        if (i.note.isNotBlank()) add("poznámka: ${i.note}")
    }.joinToString(" · ")

    /** Popis změn položky; prázdné = nic podstatného se nezměnilo. */
    fun changes(old: DebtItem, oldSub: List<DebtSubItem>, item: DebtItem, newSub: List<DebtSubItem>): String = buildList {
        if (old.title != item.title) add("název: ${old.title} → ${item.title}")
        if (old.amount != item.amount || old.currency != item.currency)
            add("částka: ${fmt(old.amount, old.currency)} → ${fmt(item.amount, item.currency)}")
        if (old.direction != item.direction) add("směr: ${old.direction.label} → ${item.direction.label}")
        if (old.timestamp != item.timestamp) add("datum změněno")
        if (old.note != item.note) add("poznámka: ${item.note.ifBlank { "(smazána)" }}")
        if (old.relatedItemId != item.relatedItemId) add("změněna položka, ke které splátka patří")
        val so = oldSub.map { it.name to it.amount }
        val sn = newSub.map { it.name to it.amount }
        if (so != sn) add("rozpis: " + newSub.joinToString { "${it.name} ${fmt(it.amount, item.currency)}" }.ifEmpty { "(prázdný)" })
    }.joinToString("\n")

    fun paid(item: DebtItem): String = fmt(item.amount, item.currency)
}
