package cz.natsu.accountant.data

/**
 * Složení záznamu, který ukládají editory. Vychází se vždy z původního záznamu a mění se jen to, co editor ukazuje –
 * pole, o kterých editor neví (kód z banky, původ, import…), zůstanou i po přidání nového sloupce.
 * Parametry nemají výchozí hodnoty schválně: na zapomenuté pole upozorní překladač. Hlídá EditorSaveTest.
 */
object EditorSave {
    /** [link] = plán a termín ze štítku nahoře (jde odpojit); [newSource] = původ nového pohybu. */
    fun transaction(
        existing: Transaction?, newSource: String?, alias: String, kind: TxKind, accountId: Long, toAccountId: Long?, amount: Long, toAmount: Long?,
        categoryId: Long?, timestamp: Long, title: String, note: String, expression: String, receiptImage: String?, tags: String,
        attachments: List<String>, link: Pair<Long, Long?>?, personId: Long?, foreign: ForeignAmount?, foreignEstimate: Boolean,
    ): Transaction = (existing ?: Transaction(alias = alias, kind = kind, accountId = accountId, amount = amount, timestamp = timestamp, title = title)).copy(
        alias = alias, kind = kind, accountId = accountId,
        toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
        amount = amount, toAmount = toAmount,
        categoryId = if (kind == TxKind.EXPENSE || kind == TxKind.INCOME) categoryId else null,
        timestamp = timestamp, title = title, note = note.trim(), expression = expression,
        receiptImage = if (kind == TxKind.EXPENSE) receiptImage else null,
        tags = Tags.join(listOf(tags)), attachments = attachments.joinToString("\n"),
        plannedId = link?.first, occurrenceDate = link?.second,
        source = existing?.source ?: newSource,
        personId = if (kind == TxKind.INCOME) personId else null,
    ).let { t ->
        val f = foreign.takeIf { kind == TxKind.EXPENSE || kind == TxKind.INCOME }
        t.copy(foreignAmount = f?.amount, foreignCurrency = f?.currency, foreignEstimate = f != null && foreignEstimate)
    }

    /** [amount] je kladná částka, u splátky se uloží záporně. */
    fun debt(
        existing: DebtItem?, personId: Long, direction: DebtDirection, repayment: Boolean, title: String, amount: Long, currency: String, timestamp: Long,
        note: String, expression: String, paid: Boolean, relatedItemId: Long?, receiptImage: String?, dueDate: Long?, tags: String,
    ): DebtItem = (existing ?: DebtItem(personId = personId, direction = direction, title = title, amount = amount, currency = currency, timestamp = timestamp)).copy(
        personId = personId, direction = direction, title = title.trim(), amount = if (repayment) -amount else amount, currency = currency,
        timestamp = timestamp, note = note.trim(), expression = expression, paid = !repayment && paid,
        relatedItemId = if (repayment) relatedItemId else null,
        receiptImage = if (repayment) null else receiptImage, dueDate = if (repayment) null else dueDate,
        tags = Tags.join(listOf(tags)),
    )
}
